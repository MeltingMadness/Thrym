package com.thrym.shared.store

import com.thrym.shared.backup.SafetyCopyInfo
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.backup.SafetyCopyPolicy
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// Shown to the user; iOS looks the translations up by these texts (`ilSharedMessage`).
internal const val COPY_NOT_SAVED_MESSAGE =
    "Der Wiederherstellungspunkt konnte nicht gespeichert werden. Deine Trainingsdaten wurden nicht verändert."
internal const val COPY_NOT_READABLE_MESSAGE = "Wiederherstellungspunkt konnte nicht gelesen werden."
internal const val COPY_DAMAGED_MESSAGE = "Dieser Wiederherstellungspunkt ist beschädigt. Wähle einen anderen."

/** A file that could not be opened, written, copied or deleted. Says nothing about its content. */
class TrainingFileException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * The flat folder with the training data and its safety copies. Failures of the file system are
 * [TrainingFileException]s; the platform does nothing but file operations.
 */
interface TrainingDataFiles {
    /** The names of all files; empty while the folder does not exist. */
    fun names(): List<String>

    /**
     * The text of a file, null when there is none.
     *
     * @throws TrainingFileException when the file is there but cannot be opened at the moment
     * @throws IllegalArgumentException when the file is not UTF-8 text
     */
    fun read(name: String): String?

    /** Replaces the file as a whole. On failure the old file stays as it was. */
    fun writeAtomically(name: String, content: String)

    /** Copies the bytes to a new file. On failure there is no file [to]. */
    fun copy(from: String, to: String)

    fun delete(name: String)
}

/** One stored copy. Everything here comes from the file name, so a list reads no file. */
data class SafetyCopy(
    val fileName: String,
    val kind: SafetyCopyKind,
    val timestampMillis: Long,
    val workoutCount: Int,
    /** See [RecoverySnapshot.catalogVersion]. */
    val catalogVersion: Int?,
)

/**
 * The internal safety copies: one file per copy with exactly the bytes of the training data, so a
 * damaged one never affects the others. Which copies stay is decided by [SafetyCopyPolicy].
 *
 * Not synchronized; [TrainingDataVault] serializes the calls.
 */
internal class SafetyCopyArchive(
    private val files: TrainingDataFiles,
    private val nowEpochMillis: () -> Long,
    private val timeZone: () -> TimeZone,
    private val log: (String) -> Unit,
) {
    /** Newest first. */
    fun list(): List<SafetyCopy> =
        files.names().mapNotNull(::parseName).sortedByDescending { it.timestampMillis }

    /** Saves [snapshot] and reads it back; throws without a copy, so the caller must not go on. */
    fun save(kind: SafetyCopyKind, snapshot: RecoverySnapshot): SafetyCopy = saving {
        // Not the whole graph: reading may bring an older progression rule up to date.
        val readable = SharedStateStore.decodeAndUpgradeForPreview(snapshot.serialized)
        check(
            readable.workoutSessions == snapshot.payload.workoutSessions &&
                readable.workoutSets.size == snapshot.payload.workoutSets.size,
        ) { "The snapshot does not match its bytes" }
        write(kind, newestTimestamp(), snapshot.payload.workoutSessions.size, snapshot.catalogVersion, snapshot.serialized)
    }

    /** Saves the bytes of a file that loading is about to rewrite. They were just decoded. */
    fun save(original: SharedStateStore.StoredOriginal): SafetyCopy = saving {
        write(
            SafetyCopyKind.BEFORE_UPGRADE,
            newestTimestamp(),
            original.workoutCount,
            original.catalogVersion,
            original.serialized,
        )
    }

    /** Reads and validates one copy. */
    fun read(fileName: String): RecoverySnapshot {
        val copy = parseName(fileName)
        val serialized = try {
            copy?.let { files.read(fileName) }
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException(COPY_DAMAGED_MESSAGE, error)
        } catch (error: TrainingFileException) {
            throw TrainingFileException(COPY_NOT_READABLE_MESSAGE, error)
        } ?: throw TrainingFileException(COPY_NOT_READABLE_MESSAGE)
        val payload = try {
            SharedStateStore.decodeAndUpgradeForPreview(serialized)
        } catch (error: NewerSchemaException) {
            throw error
        } catch (error: Exception) {
            throw IllegalArgumentException(COPY_DAMAGED_MESSAGE, error)
        }
        return RecoverySnapshot(payload, serialized, copy?.catalogVersion)
    }

    /** The newest copy that can be restored; one without a workout only if no other is left. */
    fun newestGood(): SafetyCopy? =
        list().sortedByDescending { it.workoutCount > 0 }.firstOrNull { copy ->
            runCatching { read(copy.fileName) }
                .onFailure { log("${copy.fileName} cannot be restored: ${it.logText()}") }
                .isSuccess
        }

    /** Deletes what [SafetyCopyPolicy] no longer keeps. A failure only leaves too many copies. */
    fun prune() {
        runCatching {
            val copies = list().map { SafetyCopyInfo(it.fileName, it.kind, it.timestampMillis, it.workoutCount) }
            SafetyCopyPolicy.expired(copies, timeZone()).forEach(files::delete)
        }.onFailure { log("Old safety copies could not be deleted: ${it.logText()}") }
    }

    /**
     * Takes over the restore points that earlier app versions kept in one common file. The file
     * goes only after every point has its own verified copy. If one of them is damaged, the old
     * file stays under another name. A failure leaves everything for the next launch.
     */
    fun adoptLegacyFile() {
        if (LEGACY_FILE !in files.names()) return
        val points = try {
            files.read(LEGACY_FILE)
                ?.let { lenientJson.parseToJsonElement(it).jsonObject.getValue("backups").jsonArray }
                ?.map { point -> runCatching { adoptable(point) }.getOrNull() }
        } catch (error: TrainingFileException) {
            throw error
        } catch (_: Exception) {
            null
        } ?: listOf(null)
        points.filterNotNull().forEach { (point, workoutCount) ->
            write(
                SafetyCopyKind.BEFORE_CHANGE,
                point.timestampMillis,
                workoutCount,
                point.catalogVersion,
                point.serializedPayload,
            )
        }
        if (null in points) files.copy(LEGACY_FILE, freeName("$LEGACY_DAMAGED_PREFIX${nowEpochMillis()}"))
        files.delete(LEGACY_FILE)
    }

    @Serializable
    private data class LegacyPoint(
        val timestampMillis: Long,
        val serializedPayload: String,
        val catalogVersion: Int? = null,
    )

    private fun adoptable(element: JsonElement): Pair<LegacyPoint, Int> {
        val point = lenientJson.decodeFromJsonElement<LegacyPoint>(element)
        require(point.timestampMillis >= 0L) { "Invalid date" }
        return point to SharedStateStore.decodeAndUpgradeForPreview(point.serializedPayload).workoutSessions.size
    }

    /**
     * The current time, but always after every other copy. The rotation and the offered copy go by
     * time, so after the clock was set back a new copy would otherwise count as the oldest one.
     */
    private fun newestTimestamp(): Long =
        maxOf(nowEpochMillis(), (list().firstOrNull()?.timestampMillis ?: 0L) + 1L)

    private inline fun saving(write: () -> SafetyCopy): SafetyCopy = try {
        write()
    } catch (error: Exception) {
        log("Safety copy failed: ${error.logText()}")
        throw TrainingFileException(COPY_NOT_SAVED_MESSAGE, error)
    }

    /** Writes a new file and reads it back. An identical copy that is already there counts. */
    private fun write(
        kind: SafetyCopyKind,
        timestampMillis: Long,
        workoutCount: Int,
        catalogVersion: Int?,
        serialized: String,
    ): SafetyCopy {
        var copy = SafetyCopy("", kind, timestampMillis, workoutCount, catalogVersion).named()
        val names = files.names().toSet()
        while (copy.fileName in names) {
            if (runCatching { files.read(copy.fileName) }.getOrNull() == serialized) return copy
            copy = copy.copy(timestampMillis = copy.timestampMillis + 1).named()
        }
        files.writeAtomically(copy.fileName, serialized)
        if (runCatching { files.read(copy.fileName) }.getOrNull() != serialized) {
            runCatching { files.delete(copy.fileName) }
            throw TrainingFileException("The safety copy differs from what was written")
        }
        return copy
    }

    private fun freeName(base: String): String {
        val names = files.names().toSet()
        return generateSequence(0) { it + 1 }
            .map { if (it == 0) "$base.json" else "$base-$it.json" }
            .first { it !in names }
    }

    /** Puts the unreadable [fileName] aside under its own name, before anything replaces it. */
    fun setAside(fileName: String) {
        if (fileName !in files.names()) return
        val target = freeName("$DAMAGED_PREFIX${nowEpochMillis()}")
        files.copy(fileName, target)
        if (target !in files.names()) throw TrainingFileException("$target is missing after the copy")
    }

    /** True if there were training data on this device before, also if the file itself is gone. */
    fun hasTracesOfTrainingData(): Boolean = files.names().any { name ->
        name == LEGACY_FILE || name.startsWith(DAMAGED_PREFIX) || (parseName(name)?.workoutCount ?: 0) > 0
    }

    private companion object {
        const val LEGACY_FILE = "recovery-backups.json"
        const val LEGACY_DAMAGED_PREFIX = "recovery-backups.damaged-"
        const val DAMAGED_PREFIX = "training-state.damaged-"
        const val COPY_PREFIX = "safety-copy-"
        const val NO_CATALOG_VERSION = "none"
        val COPY_NAME = Regex("$COPY_PREFIX(\\d+)-([A-Z_]+)-(\\d+)-(\\d+|$NO_CATALOG_VERSION)\\.json")
        val lenientJson = Json { ignoreUnknownKeys = true }

        /** For example `safety-copy-1797955200000-DAILY-128-6.json`. */
        fun SafetyCopy.named(): SafetyCopy = copy(
            fileName = "$COPY_PREFIX$timestampMillis-${kind.name}-$workoutCount-" +
                "${catalogVersion ?: NO_CATALOG_VERSION}.json",
        )

        fun parseName(fileName: String): SafetyCopy? {
            val (time, kindName, workouts, catalog) = COPY_NAME.matchEntire(fileName)?.destructured ?: return null
            return SafetyCopy(
                fileName = fileName,
                kind = SafetyCopyKind.entries.firstOrNull { it.name == kindName } ?: return null,
                timestampMillis = time.toLongOrNull() ?: return null,
                workoutCount = workouts.toIntOrNull() ?: return null,
                catalogVersion = catalog.toIntOrNull(),
            )
        }
    }
}

/** Type and message only: a cause may quote the training data. */
internal fun Throwable.logText(): String = "${this::class.simpleName}: ${message?.take(200)}"
