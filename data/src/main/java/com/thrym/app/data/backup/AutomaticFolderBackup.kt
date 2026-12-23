package com.thrym.app.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.thrym.app.domain.repository.FolderBackup
import com.thrym.app.domain.repository.FolderBackupFailure
import com.thrym.app.domain.repository.FolderBackupState
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.backup.FolderBackupPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.security.SecureRandom
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

val Context.folderBackupDataStore by preferencesDataStore(
    name = "folder_backup",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * Writes the normal backup into the folder the user picked: a new file each time, read back and
 * compared, and only then are old files of this installation removed. Names and rotation are up
 * to [FolderBackupPolicy].
 *
 * There is never more than one run per chosen folder. A run that is asked for meanwhile follows
 * afterwards. Nothing here throws to the caller or waits for the storage app.
 */
class AutomaticFolderBackup(
    private val folder: BackupFolder,
    private val settings: DataStore<Preferences>,
    /** The document to write, or null without any workout. */
    private val exportDocument: suspend () -> ByteArray?,
    private val newestWorkoutEndMillis: suspend () -> Long?,
    private val scope: CoroutineScope,
    /** After this the app says that the storage does not answer. The run itself goes on. */
    private val responseLimit: Duration = 2.minutes,
    private val now: () -> Long = System::currentTimeMillis
) : FolderBackup {

    /** Guards [worker] and the choice of the folder. Never held while the storage app works. */
    private val lock = Mutex()
    private var worker: Worker? = null

    /** The last failure with its device tag. On a full device it cannot be stored as well. */
    private val lastFailure = MutableStateFlow<Pair<String, FolderBackupFailure>?>(null)

    override val state: Flow<FolderBackupState> = combine(
        settings.data.catch { error ->
            AppLogger.e(TAG, "Settings of the folder backup unreadable", error)
            emit(emptyPreferences())
        },
        lastFailure
    ) { prefs, unsaved ->
        val choice = prefs.choice()
        FolderBackupState(
            folderChosen = choice != null,
            folderName = prefs[FOLDER_NAME]?.ifBlank { null },
            lastSuccessMillis = prefs[LAST_SUCCESS],
            failure = unsaved?.takeIf { it.first == choice?.deviceTag }?.second ?: prefs.failure(),
            hintAnswered = prefs[HINT_ANSWERED] ?: false
        )
    }

    /** After the data changed: a finished workout, an import or a restored copy. */
    fun backUp() = change {
        val worker = currentWorker() ?: return@change
        // Imported workouts are older than the last backup. Should the app be closed before they
        // are saved, only this tells the next start.
        store(worker.choice) { it[CHANGED_AT] = now() }
        worker.request()
    }

    /** Catches up on what an earlier run of the app did not get done. */
    fun onAppStart() = change {
        val prefs = settings.data.first()
        val choice = prefs.choice()
        folder.releasePermissionsExcept(choice?.folder)
        if (choice == null) return@change
        when {
            // Shows at once after moving to a new device, not only after the next workout.
            !folder.hasPermission(choice.folder) ->
                record(choice, Outcome.Failed(FolderBackupFailure.NO_PERMISSION))
            prefs.failure() != null || isCatchUpDue(prefs) ->
                currentWorker()?.request()
        }
    }

    private suspend fun isCatchUpDue(prefs: Preferences): Boolean {
        val newestWorkout = newestWorkoutEndMillis() ?: return false
        return listOfNotNull(newestWorkout, prefs[CHANGED_AT]).any { changedAt ->
            FolderBackupPolicy.isCatchUpDue(prefs[LAST_SUCCESS], changedAt, now())
        }
    }

    override fun chooseFolder(folderUri: String) = change {
        try {
            folder.keepPermission(folderUri)
        } catch (e: RuntimeException) {
            // The first run finds the permission missing and says so.
            AppLogger.e(TAG, "Permission for the chosen folder not kept", e)
        }
        settings.edit { prefs ->
            prefs.forgetFolder()
            prefs[FOLDER] = folderUri
            prefs[DEVICE_TAG] = newDeviceTag()
            prefs[HINT_ANSWERED] = true
        }
        val previous = replaceWorker()
        currentWorker()?.request()
        releaseUnusedPermissions(previous)
    }

    override fun turnOff() = change {
        settings.edit { it.forgetFolder() }
        releaseUnusedPermissions(replaceWorker())
    }

    override fun dismissHint() = change { settings.edit { it[HINT_ANSWERED] = true } }

    private fun change(block: suspend () -> Unit) {
        scope.launch {
            try {
                lock.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Folder backup not updated", e)
            }
        }
    }

    private suspend fun currentWorker(): Worker? =
        worker ?: settings.data.first().choice()?.let(::Worker).also { worker = it }

    private fun replaceWorker(): Worker? = worker.also {
        it?.stop()
        worker = null
    }

    /** Waits for the stopped worker, which may still have to remove its unfinished file. */
    private fun releaseUnusedPermissions(previous: Worker?) {
        scope.launch {
            previous?.awaitEnd()
            change { folder.releasePermissionsExcept(settings.data.first().choice()?.folder) }
        }
    }

    private inner class Worker(val choice: Choice) {
        private val requests = Channel<Unit>(Channel.CONFLATED)

        @Volatile
        private var running: Deferred<Outcome>? = null
        private val loop = scope.launch { for (request in requests) backUpOnce() }

        fun request() {
            requests.trySend(Unit)
        }

        fun stop() = loop.cancel()

        suspend fun awaitEnd() {
            loop.join()
            running?.join()
        }

        private suspend fun backUpOnce() {
            // Not a child of the loop: a call into a storage app that does not answer cannot be
            // cancelled, and neither the limit nor another folder may have to wait for it.
            val attempt = scope.async { attempt(choice) }
            running = attempt
            try {
                val inTime = withTimeoutOrNull(responseLimit) { attempt.await() }
                if (inTime == null) record(choice, Outcome.Failed(FolderBackupFailure.NO_RESPONSE))
                record(choice, inTime ?: attempt.await())
            } finally {
                attempt.cancel()
            }
        }
    }

    private suspend fun attempt(choice: Choice): Outcome {
        try {
            if (!folder.hasPermission(choice.folder)) return Outcome.Failed(FolderBackupFailure.NO_PERMISSION)
            val found = folder.find(choice.folder) ?: return Outcome.Failed(FolderBackupFailure.FOLDER_UNAVAILABLE)
            store(choice) { it[FOLDER_NAME] = found.name }
            // Before the data are read, so that a workout finished meanwhile counts as newer.
            val startedAt = now()
            val document = exportDocument() ?: return Outcome.NothingToSave
            val file = writeVerified(choice, document, startedAt)
            return Outcome.Saved(startedAt, unverified = cleanUp(choice, file))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return failed(choice, e)
        } catch (e: OutOfMemoryError) {
            // Would end the app, and with the catching up again at every start.
            return failed(choice, e)
        }
    }

    private suspend fun failed(choice: Choice, error: Throwable): Outcome {
        AppLogger.e(TAG, "Backup into the folder failed", error)
        return Outcome.Failed(reasonFor(choice, error))
    }

    /** Creates a new file and returns it once its content was read back correctly. */
    private suspend fun writeVerified(choice: Choice, bytes: ByteArray, timestampMillis: Long): FolderDocument {
        // Not cancellable, otherwise nobody would know about a file that was created meanwhile.
        val file = withContext(NonCancellable) {
            folder.create(choice.folder, FolderBackupPolicy.fileName(choice.deviceTag, timestampMillis))
        }
        try {
            // Should the app be closed before the check, the next run recognises the file by this.
            store(choice) { it[UNVERIFIED] = it[UNVERIFIED].orEmpty() + file.key }
            folder.write(choice.folder, file, bytes)
            verify(choice, file, bytes)
            return file
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                if (delete(choice, file)) store(choice) { it[UNVERIFIED] = it[UNVERIFIED].orEmpty() - file.key }
            }
            throw e
        }
    }

    private suspend fun verify(choice: Choice, file: FolderDocument, bytes: ByteArray) {
        val expected = bytes.sha256Hex()
        repeat(READ_ATTEMPTS) { attempt ->
            // Some storage apps still take in the last bytes after the file was closed.
            if (attempt > 0) delay(READ_PAUSE)
            val readBack = folder.read(choice.folder, file, limitBytes = bytes.size + 1)
            if (readBack.sha256Hex() == expected) return
        }
        throw IOException("Backup file differs from what was written")
    }

    /**
     * Deletes what is no longer needed after [written] was verified: files an earlier run could
     * not finish and what [FolderBackupPolicy] calls expired. Returns the unfinished files that
     * are still there. A failure only leaves too many files behind.
     */
    private suspend fun cleanUp(choice: Choice, written: FolderDocument): Set<String> {
        var unfinished = emptySet<String>()
        try {
            unfinished = settings.data.first()[UNVERIFIED].orEmpty() - written.key
            val (leftovers, complete) = folder.files(choice.folder)
                .filter { it.id != written.id }
                .partition { it.key in unfinished }
            // The leftovers must not count, they could push out good files.
            val expired = FolderBackupPolicy
                .expired(complete.map { it.name } + written.name, choice.deviceTag, justWritten = written.name)
                .toSet()
            complete.filter { it.name in expired }.forEach { delete(choice, it) }
            unfinished = leftovers.filterNot { delete(choice, it) }.mapTo(mutableSetOf()) { it.key }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Old backup files not cleaned up", e)
        }
        return unfinished
    }

    private suspend fun delete(choice: Choice, file: FolderDocument): Boolean = try {
        folder.delete(choice.folder, file)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "Backup file not deleted", e)
        false
    }

    private suspend fun reasonFor(choice: Choice, error: Throwable): FolderBackupFailure = try {
        when {
            error.isOutOfSpace() -> FolderBackupFailure.NO_SPACE
            !folder.hasPermission(choice.folder) -> FolderBackupFailure.NO_PERMISSION
            folder.find(choice.folder) == null -> FolderBackupFailure.FOLDER_UNAVAILABLE
            else -> FolderBackupFailure.OTHER
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        FolderBackupFailure.FOLDER_UNAVAILABLE
    }

    private suspend fun record(choice: Choice, outcome: Outcome) {
        lastFailure.value = (outcome as? Outcome.Failed)?.let { choice.deviceTag to it.reason }
        store(choice) { prefs ->
            when (outcome) {
                is Outcome.Failed -> prefs[FAILURE] = outcome.reason.name
                is Outcome.Saved -> {
                    prefs[LAST_SUCCESS] = outcome.dataFromMillis
                    prefs[UNVERIFIED] = outcome.unverified
                    prefs.remove(FAILURE)
                }
                Outcome.NothingToSave -> prefs.remove(FAILURE)
            }
        }
    }

    /**
     * Changes the settings, but only while [choice] still holds: a stopped run must not report
     * anything about the next folder. Never fails, on a full device the backup goes on.
     */
    private suspend fun store(choice: Choice, change: (MutablePreferences) -> Unit) {
        try {
            settings.edit { prefs -> if (prefs.choice() == choice) change(prefs) }
        } catch (e: IOException) {
            AppLogger.e(TAG, "State of the folder backup not stored", e)
        }
    }

    /** The chosen folder. The tag is new with every choice, so it also identifies the choice. */
    private data class Choice(val folder: String, val deviceTag: String)

    private sealed interface Outcome {
        data class Saved(val dataFromMillis: Long, val unverified: Set<String>) : Outcome
        data object NothingToSave : Outcome
        data class Failed(val reason: FolderBackupFailure) : Outcome
    }

    private companion object {
        const val TAG = "FolderBackup"

        const val READ_ATTEMPTS = 3
        val READ_PAUSE = 2.seconds

        val FOLDER = stringPreferencesKey("folder")
        val DEVICE_TAG = stringPreferencesKey("device_tag")
        val FOLDER_NAME = stringPreferencesKey("folder_name")
        val LAST_SUCCESS = longPreferencesKey("last_success_epoch_millis")
        val FAILURE = stringPreferencesKey("failure")
        /** When the data last changed in a way that has to be backed up. */
        val CHANGED_AT = longPreferencesKey("changed_at_epoch_millis")

        /** The [key] of files that were created but not verified yet. */
        val UNVERIFIED = stringSetPreferencesKey("unverified_files")
        val HINT_ANSWERED = booleanPreferencesKey("hint_answered")

        fun Preferences.choice(): Choice? {
            val folder = this[FOLDER] ?: return null
            val tag = this[DEVICE_TAG]?.takeIf(FolderBackupPolicy::isDeviceTag) ?: return null
            return Choice(folder, tag)
        }

        fun Preferences.failure(): FolderBackupFailure? = this[FAILURE]?.let { stored ->
            FolderBackupFailure.entries.firstOrNull { it.name == stored } ?: FolderBackupFailure.OTHER
        }

        fun MutablePreferences.forgetFolder() {
            listOf(FOLDER, DEVICE_TAG, FOLDER_NAME, LAST_SUCCESS, FAILURE, UNVERIFIED, CHANGED_AT).forEach { remove(it) }
        }

        /** With the name, because a storage app may give the ID of a deleted file to one of the user. */
        val FolderDocument.key: String get() = "$name\n$id"

        fun newDeviceTag(): String {
            val random = SecureRandom()
            return (1..6).map { TAG_CHARACTERS[random.nextInt(TAG_CHARACTERS.length)] }.joinToString("")
        }

        const val TAG_CHARACTERS = "0123456789abcdefghijklmnopqrstuvwxyz"

        fun Throwable.isOutOfSpace(): Boolean = generateSequence(this) { it.cause }.take(10).any { error ->
            OUT_OF_SPACE.any { error.message.orEmpty().contains(it) }
        }

        val OUT_OF_SPACE = listOf("ENOSPC", "EDQUOT", "No space left")
    }
}
