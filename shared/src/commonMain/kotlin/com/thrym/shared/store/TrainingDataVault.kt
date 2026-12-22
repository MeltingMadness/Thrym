package com.thrym.shared.store

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.catalog.BuiltInCatalogVersionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

// Shown to the user; iOS looks the translations up by these texts (`ilSharedMessage`).
internal const val DATA_DAMAGED_MESSAGE =
    "Die Datei mit deinen Trainingsdaten ist beschädigt. Sie wurde nicht verändert."
internal const val DATA_MISSING_MESSAGE = "Die Datei mit deinen Trainingsdaten fehlt."
internal const val DATA_UNAVAILABLE_MESSAGE =
    "Deine Trainingsdaten lassen sich gerade nicht öffnen. Sie wurden nicht verändert."
internal const val DATA_READABLE_AGAIN_MESSAGE =
    "Deine Trainingsdaten sind wieder lesbar. Es wurde nichts ersetzt."
internal const val NOT_SET_ASIDE_MESSAGE =
    "Die beschädigte Datei konnte nicht beiseitegelegt werden. Es wurde nichts ersetzt."

/** Why there is no [TrainingDataVault.store]. */
enum class TrainingDataProblem(val message: String) {
    /** Written by a newer app. Nothing may touch it; an app update makes it readable. */
    NEWER_APP(NEWER_SCHEMA_MESSAGE),

    /** The file is there and can be opened, but its content is not valid training data. */
    DAMAGED(DATA_DAMAGED_MESSAGE),

    /** The file is gone although this device had workouts. Never seeded as a first launch. */
    MISSING(DATA_MISSING_MESSAGE),

    /** The file cannot be opened or created at the moment, for example before the first unlock. */
    UNAVAILABLE(DATA_UNAVAILABLE_MESSAGE),
}

/**
 * Owner of the training data on the device: opens the [SharedStateStore] and saves a safety copy
 * before anything replaces or deletes the data.
 *
 * If the file cannot be opened, [store] stays null and [problem] says why; the file is left alone.
 * [restore], [importBackup] and [resetUserData] still work then: they put the file aside under its
 * own name before they write a new one, except for data of a newer app, which they refuse.
 *
 * `@Throws` hands the errors to Swift; without it they would end the app there.
 */
class TrainingDataVault(
    private val files: TrainingDataFiles,
    private val appVersion: String,
    private val catalogVersionStore: BuiltInCatalogVersionStore?,
    private val log: (String) -> Unit = {},
    timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val archive = SafetyCopyArchive(files, nowEpochMillis, timeZone, log)
    private val persistence = object : SharedStatePersistence {
        override fun read(): String? = files.read(STATE_FILE)
        override fun writeAtomically(serialized: String) = files.writeAtomically(STATE_FILE, serialized)
    }

    /** One restore, import, reset or repeated load at a time. */
    private val replaceMutex = Mutex()

    /** Guards the files of the copies: a daily copy may run in the background. */
    private val copyMutex = Mutex()

    private val mutableStore = MutableStateFlow<SharedStateStore?>(null)
    val storeFlow: StateFlow<SharedStateStore?> = mutableStore.asStateFlow()
    val store: SharedStateStore? get() = mutableStore.value

    var problem: TrainingDataProblem? = null
        private set

    init {
        open()
    }

    /** Tries again to open data that could not be opened. */
    @Throws(Throwable::class)
    suspend fun reopen(): Unit = replaceMutex.withLock { if (store == null) open() }

    /** All copies, newest first. Reads no copy, so a damaged one is listed like the others. */
    fun copies(): List<SafetyCopy> = archive.list()

    /** The copy to offer when the data cannot be opened; it was read and validated. */
    fun newestGoodCopy(): SafetyCopy? = archive.newestGood()

    /** Replaces the training data by the copy [fileName]. */
    @Throws(Throwable::class)
    suspend fun restore(fileName: String): Unit = replaceMutex.withLock {
        val candidate = archive.read(fileName)
        val active = store
        if (active == null) {
            replaceUnopened { it.restoreWithRecovery(candidate, it.snapshot()) {} }
        } else {
            withSafetyCopy { save -> active.restoreWithRecovery(candidate, active.snapshot(), save) }
        }
    }

    /**
     * Replaces the training data by a backup. [expected] is the graph the user saw in the preview,
     * null if there was none; a different current graph is not replaced.
     */
    @Throws(Throwable::class)
    suspend fun importBackup(serialized: String, expected: BackupPayloadV1?): Unit = replaceMutex.withLock {
        val active = store
        if (active == null) {
            replaceUnopened { it.importJson(serialized) }
        } else {
            withSafetyCopy { save ->
                active.importJsonIfUnchangedWithRecovery(serialized, expected ?: active.snapshot(), save)
            }
        }
    }

    @Throws(Throwable::class)
    suspend fun resetUserData(): Unit = replaceMutex.withLock {
        val active = store
        if (active == null) {
            replaceUnopened { }
        } else {
            withSafetyCopy { save -> active.resetUserData(save) }
        }
    }

    /**
     * Runs a write of the store that replaces data. [replace] has to hand the given function to the
     * store as `saveRecovery`. Old copies go only after the write succeeded: attempts that fail
     * must not push out good ones.
     */
    suspend fun <T> withSafetyCopy(replace: suspend (saveRecovery: suspend (RecoverySnapshot) -> Unit) -> T): T {
        val result = replace { snapshot ->
            copyMutex.withLock { archive.save(SafetyCopyKind.BEFORE_CHANGE, snapshot) }
        }
        copyMutex.withLock { archive.prune() }
        return result
    }

    /**
     * The copy after a finished workout or an import; of one day only the newest stays. Without a
     * workout there is none, it could push out the last copy of somebody who only has plans.
     */
    @Throws(Throwable::class)
    suspend fun saveDailyCopy() {
        val snapshot = store?.recoverySnapshot() ?: return
        if (snapshot.payload.workoutSessions.isEmpty()) return
        copyMutex.withLock {
            archive.save(SafetyCopyKind.DAILY, snapshot)
            archive.prune()
        }
    }

    /** For data from before there were copies: they need not wait for the next workout. */
    @Throws(Throwable::class)
    suspend fun saveFirstCopy() {
        if (copies().none { it.workoutCount > 0 }) saveDailyCopy()
    }

    private fun open() {
        runCatching { archive.adoptLegacyFile() }
            .onFailure { log("The old restore points stay in their file: ${it.logText()}") }
        problem = try {
            if (STATE_FILE !in files.names() && archive.hasTracesOfTrainingData()) {
                TrainingDataProblem.MISSING
            } else {
                mutableStore.value = SharedStateStore(
                    persistence = persistence,
                    appVersion = appVersion,
                    nowEpochMillis = nowEpochMillis,
                    catalogVersionStore = catalogVersionStore,
                    saveOriginal = { archive.save(it) },
                )
                null
            }
        } catch (error: Throwable) {
            log("The training data cannot be opened: ${error.logText()}")
            when (error) {
                is NewerSchemaException -> TrainingDataProblem.NEWER_APP
                is TrainingFileException -> TrainingDataProblem.UNAVAILABLE
                else -> TrainingDataProblem.DAMAGED
            }
        }
        if (problem == null) archive.prune()
    }

    /** Writes the graph that [build] makes in memory over a file that could not be opened. */
    private suspend fun replaceUnopened(build: suspend (SharedStateStore) -> Unit) {
        // It may be readable by now, for example after the device was unlocked.
        open()
        check(store == null) { DATA_READABLE_AGAIN_MESSAGE }
        if (problem == TrainingDataProblem.NEWER_APP) throw NewerSchemaException()
        val staging = MemoryPersistence()
        build(SharedStateStore(staging))
        val content = requireNotNull(staging.read())
        try {
            archive.setAside(STATE_FILE)
        } catch (error: TrainingFileException) {
            log("The damaged file could not be put aside: ${error.logText()}")
            throw TrainingFileException(NOT_SET_ASIDE_MESSAGE, error)
        }
        files.writeAtomically(STATE_FILE, content)
        open()
        problem?.let { throw TrainingFileException(it.message) }
    }

    private class MemoryPersistence : SharedStatePersistence {
        private var value: String? = null

        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
        }
    }

    companion object {
        const val STATE_FILE = "training-state.json"
    }
}
