package com.thrym.app.data.backup

import android.content.Context
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.shared.backup.SafetyCopyInfo
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.backup.SafetyCopyPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * One file per copy: `recovery-<timestamp>-<sha256>-<kind>-<workouts>.json`. Versions before the
 * safety copies had a kind wrote `recovery-<timestamp>-<sha256>.json`, always before a change;
 * their number of workouts is read from the content.
 *
 * A file whose content no longer fits its hash is neither listed nor counted for the retention,
 * so it cannot push out an intact copy. It is left in place, because it may only have been
 * unreadable for a moment.
 */
class FileRecoveryBackupStore(
    private val backupDir: File,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** A seam for tests that fill up the storage. */
    private val writeDurably: (File, ByteArray) -> Unit = ::writeAndSync
) : RecoveryBackupStore {

    constructor(context: Context) : this(backupDir = File(context.filesDir, BACKUP_DIR_NAME))

    private val mutex = Mutex()

    override suspend fun list(): List<RecoveryBackup> = locked {
        intactCopies().sortedWith(NEWEST_FIRST).map { it.metadata() }
    }

    override suspend fun save(
        bytes: ByteArray,
        kind: SafetyCopyKind,
        workoutCount: Int,
        keep: RecoveryBackup?
    ): RecoveryBackup = locked {
        val sha256 = bytes.sha256Hex()
        ensureDir()

        // A monotonic timestamp derived from the existing maximum keeps
        // saves unique even when the clock moves backwards or repeats.
        val existingMax = listStored().maxOfOrNull { it.timestampMillis }
        val wallClock = nowMillis()
        val timestamp = existingMax
            ?.let { max -> if (max >= wallClock) max.plusSaturated() else wallClock }
            ?: wallClock
        val name = fileName(timestamp, sha256, kind, workoutCount)
        val temp = File(backupDir, name + TEMP_SUFFIX)
        val target = File(backupDir, name + FINAL_SUFFIX)
        try {
            writeDurably(temp, bytes)
            if (!temp.renameTo(target)) {
                throw IOException("Could not move recovery backup into place")
            }

            val readBackHash = target.readBytes().sha256Hex()
            if (readBackHash != sha256) {
                target.delete()
                throw IOException(
                    "Recovery backup readback hash mismatch: expected $sha256, got $readBackHash"
                )
            }

            prune(keep = setOfNotNull(target, keep?.let(::storedFile)))
            if (!target.exists() || target.readBytes().sha256Hex() != sha256) {
                throw IOException("Recovery backup was lost or corrupted after pruning")
            }
            RecoveryBackup(
                timestampMillis = timestamp,
                sha256 = sha256,
                sizeBytes = bytes.size.toLong(),
                kind = kind,
                workoutCount = workoutCount
            )
        } catch (error: Throwable) {
            runCatching { temp.delete() }
            throw error
        }
    }

    override suspend fun load(backup: RecoveryBackup): ByteArray = locked {
        val bytes = try {
            storedFile(backup)?.readBytes()
        } catch (_: IOException) {
            null
        }
        if (bytes == null || bytes.sha256Hex() != backup.sha256) throw SafetyCopyUnavailableException()
        bytes
    }

    override suspend fun keepAsBeforeChange(backup: RecoveryBackup) = locked {
        val file = storedFile(backup) ?: throw SafetyCopyUnavailableException()
        val name = fileName(backup.timestampMillis, backup.sha256, SafetyCopyKind.BEFORE_CHANGE, backup.workoutCount)
        if (!file.renameTo(File(backupDir, name + FINAL_SUFFIX))) throw IOException("Could not rename the recovery backup")
    }

    override suspend fun delete(backup: RecoveryBackup) {
        locked { storedFile(backup)?.delete() }
    }

    private suspend fun <T> locked(block: () -> T): T =
        mutex.withLock { withContext(Dispatchers.IO) { block() } }

    private fun ensureDir() {
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            throw IOException("Could not create recovery backup directory")
        }
    }

    private fun prune(keep: Set<File>) {
        val copies = intactCopies().map {
            SafetyCopyInfo(id = it.file, kind = it.kind, timestampMillis = it.timestampMillis, workoutCount = it.workoutCount)
        }
        SafetyCopyPolicy.expired(copies, TimeZone.currentSystemDefault())
            .filterNot { it in keep }
            .forEach { it.delete() }
    }

    private fun storedFile(backup: RecoveryBackup): File? =
        listStored().firstOrNull { it.timestampMillis == backup.timestampMillis && it.sha256 == backup.sha256 }?.file

    private fun listStored(): List<StoredRecovery> {
        if (!backupDir.isDirectory) return emptyList()
        val files = backupDir.listFiles() ?: return emptyList()

        // A crash between writing the temp file and renameTo leaves an orphaned
        // recovery-*.tmp behind. Every operation runs under the store mutex, so
        // no save can be mid-write here; any leftover temp file is stale and is
        // removed eagerly instead of accumulating forever.
        files.filter { TEMP_FILE_NAME_REGEX.matches(it.name) }.forEach { it.delete() }

        return files.mapNotNull { it.toStored() }
    }

    private fun File.toStored(): StoredRecovery? {
        val (timestamp, sha256, kind, workouts) = FILE_NAME_REGEX.matchEntire(name)?.destructured ?: return null
        return StoredRecovery(
            file = this,
            timestampMillis = timestamp.toLongOrNull() ?: return null,
            sha256 = sha256,
            kind = if (kind.isEmpty()) {
                SafetyCopyKind.BEFORE_CHANGE
            } else {
                SafetyCopyKind.entries.firstOrNull { it.name == kind } ?: return null
            },
            workoutCountInName = if (workouts.isEmpty()) null else workouts.toIntOrNull() ?: return null
        )
    }

    private fun intactCopies(): List<IntactRecovery> = listStored().mapNotNull { stored ->
        val bytes = try {
            stored.file.readBytes()
        } catch (_: IOException) {
            return@mapNotNull null
        }
        if (bytes.sha256Hex() != stored.sha256) return@mapNotNull null
        IntactRecovery(
            file = stored.file,
            timestampMillis = stored.timestampMillis,
            sha256 = stored.sha256,
            sizeBytes = bytes.size.toLong(),
            kind = stored.kind,
            workoutCount = stored.workoutCountInName ?: countWorkouts(bytes)
        )
    }

    private fun countWorkouts(bytes: ByteArray): Int = runCatching {
        LENIENT_JSON.decodeFromString(WorkoutsOnly.serializer(), bytes.decodeToString()).workoutSessions.size
    }.getOrDefault(0)

    @Serializable
    private data class WorkoutsOnly(val workoutSessions: List<JsonElement> = emptyList())

    private data class StoredRecovery(
        val file: File,
        val timestampMillis: Long,
        val sha256: String,
        val kind: SafetyCopyKind,
        val workoutCountInName: Int?
    )

    private data class IntactRecovery(
        val file: File,
        val timestampMillis: Long,
        val sha256: String,
        val sizeBytes: Long,
        val kind: SafetyCopyKind,
        val workoutCount: Int
    ) {
        fun metadata() = RecoveryBackup(
            timestampMillis = timestampMillis,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            kind = kind,
            workoutCount = workoutCount
        )
    }

    private fun Long.plusSaturated(): Long = if (this == Long.MAX_VALUE) this else this + 1

    private companion object {
        const val BACKUP_DIR_NAME = "recovery_backups"
        const val TEMP_SUFFIX = ".tmp"
        const val FINAL_SUFFIX = ".json"
        const val NAME_PATTERN = "recovery-(\\d+)-([0-9a-f]{64})(?:-([A-Z_]+)-(\\d+))?"
        val FILE_NAME_REGEX = Regex("^$NAME_PATTERN\\.json$")
        val TEMP_FILE_NAME_REGEX = Regex("^$NAME_PATTERN\\.tmp$")
        val NEWEST_FIRST =
            compareByDescending<IntactRecovery> { it.timestampMillis }.thenByDescending { it.sha256 }
        val LENIENT_JSON = Json { ignoreUnknownKeys = true }

        fun fileName(timestampMillis: Long, sha256: String, kind: SafetyCopyKind, workoutCount: Int): String =
            "recovery-$timestampMillis-$sha256-${kind.name}-$workoutCount"

        fun writeAndSync(file: File, bytes: ByteArray) {
            RandomAccessFile(file, "rw").use { output ->
                output.write(bytes)
                output.fd.sync()
            }
        }
    }
}
