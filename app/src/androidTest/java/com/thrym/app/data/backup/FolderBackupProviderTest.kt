package com.thrym.app.data.backup

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.DatabaseSafeguard
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.repository.BackupRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.FolderBackupFailure
import com.thrym.app.domain.repository.FolderBackupState
import com.thrym.app.domain.util.BuildInfo
import com.thrym.shared.backup.FolderBackupPolicy
import com.thrym.shared.backup.SafetyCopyKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds

private const val HOLIDAY = "holiday.jpg"
private const val LARGER_THAN_A_PIPE = 200_000

/**
 * The automatic backup against a real storage app in another process, with real permissions, the
 * real database and the real repositories. The storage app misbehaves on demand.
 */
@RunWith(AndroidJUnit4::class)
class FolderBackupProviderTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "folder-backup-${UUID.randomUUID()}.db"
    private val directory = File(context.cacheDir, "folder-backup-${UUID.randomUUID()}")
    private val app = App()

    @Before
    fun setUp() {
        control("reset")
        control("pick", "backups")
        control("add", "backups/$HOLIDAY")
    }

    @After
    fun tearDown() {
        control("reset")
        app.folderBackup.turnOff()
        waitFor { context.contentResolver.persistedUriPermissions.isEmpty() }
        app.scope.cancel()
        app.database.close()
        context.deleteDatabase(name)
        directory.deleteRecursively()
    }

    @Test
    fun finishedWorkout_isInTheFolderAndComesBackByImport() = runBlocking {
        app.folderBackup.chooseFolder(tree("backups"))
        waitFor { app.state().folderName == "backups" }
        assertEquals("nothing to save yet", setOf(HOLIDAY), files())
        assertNull(app.state().lastSuccessMillis)

        app.train("Push")
        app.awaitSuccess()
        val file = (files() - HOLIDAY).single()
        assertEquals(
            app.database.workoutSessionDao().getAllSessionsList().single().endTime,
            app.database.workoutSessionDao().getNewestEndTime()
        )

        app.backups.resetUserData()
        assertTrue(app.sessionNames().isEmpty())
        val document = document("backups/$file")
        app.backups.importBackup(document, app.backups.previewImport(document).sha256)
        assertEquals(listOf("Push"), app.sessionNames())
        // The import itself is saved as well.
        waitFor { files().size == 3 }
    }

    @Test
    fun rotation_deletesOnlyOwnExpiredFiles() = runBlocking {
        val first = app.chooseWithBackup()
        val tag = first.removePrefix("thrym-auto-").take(6)
        val foreign = FolderBackupPolicy.fileName("other1", 1_000L)
        control("add", "backups/$foreign")
        val old = (1..12).map { FolderBackupPolicy.fileName(tag, app.time.get() - it * 60_000L) }
        old.forEach { control("add", "backups/$it") }

        app.train("Pull")
        app.awaitSuccess()

        val left = files()
        assertTrue(left.containsAll(setOf(HOLIDAY, foreign, first)))
        assertEquals(FolderBackupPolicy.KEEP_NEWEST, (left - HOLIDAY - foreign).size)
    }

    @Test
    fun failedWrites_removeOnlyTheNewFileAndAreNamed() = runBlocking {
        app.chooseWithBackup()
        val before = files()
        val success = app.state().lastSuccessMillis
        listOf(
            FlakyDocumentsProvider.BREAKS_OFF to FolderBackupFailure.OTHER,
            FlakyDocumentsProvider.FULL to FolderBackupFailure.NO_SPACE,
            FlakyDocumentsProvider.CORRUPTS to FolderBackupFailure.OTHER
        ).forEach { (fault, failure) ->
            control("fault", fault)
            app.train(fault)
            waitFor { app.state().failure == failure }
            assertEquals(fault, before, files())
            assertEquals(success, app.state().lastSuccessMillis)
            // The copy inside the app does not depend on the folder.
            val workouts = app.sessionNames().size
            waitFor { app.backups.safetyCopies().any { it.kind == SafetyCopyKind.DAILY && it.workoutCount == workouts } }
        }

        control("fault", FlakyDocumentsProvider.NONE)
        app.folderBackup.onAppStart()
        app.awaitSuccess()
        assertEquals(before.size + 1, files().size)
    }

    @Test
    fun renamedFileAndRefusedDeletion_stillCountAsBackup() = runBlocking {
        val first = app.chooseWithBackup()
        control("fault", FlakyDocumentsProvider.RENAMES)
        app.train("Pull")
        app.awaitSuccess()
        assertTrue(files().containsAll(setOf(HOLIDAY, first)))
        assertEquals(3, files().size)

        control("fault", FlakyDocumentsProvider.KEEPS_FILES)
        app.train("Legs")
        app.awaitSuccess()
        assertEquals(4, files().size)
    }

    @Test
    fun missingFolderAndMissingPermission_areVisibleUntilTheNextSuccess() = runBlocking {
        app.chooseWithBackup()
        control("fault", FlakyDocumentsProvider.FOLDER_GONE)
        app.train("Pull")
        waitFor { app.state().failure == FolderBackupFailure.FOLDER_UNAVAILABLE }
        assertEquals(listOf("Pull", "Push"), app.sessionNames())

        control("fault", FlakyDocumentsProvider.NONE)
        control("revoke", "backups")
        app.folderBackup.onAppStart()
        waitFor { app.state().failure == FolderBackupFailure.NO_PERMISSION }

        control("pick", "backups")
        app.folderBackup.chooseFolder(tree("backups"))
        app.awaitSuccess()
        assertTrue(HOLIDAY in files())
    }

    @Test
    fun hangingStorageApp_disturbsNeitherWorkoutsNorAnotherFolder() = runBlocking {
        app.chooseWithBackup()
        control("fault", FlakyDocumentsProvider.HANGS)
        withTimeout(10.seconds) { app.train("Pull") }
        waitFor { app.state().failure == FolderBackupFailure.NO_RESPONSE }
        assertEquals(listOf("Pull", "Push"), app.sessionNames())

        control("pick", "other")
        app.folderBackup.chooseFolder(tree("other"))
        waitFor { app.state().folderName == "other" }
        control("fault", FlakyDocumentsProvider.NONE)
        app.awaitSuccess()
        assertEquals(1, files("other").size)
        // The stopped run removes what it had begun, then its permission goes.
        waitFor { files().size == 2 }
        waitFor { context.contentResolver.persistedUriPermissions.map { it.uri.toString() } == listOf(tree("other")) }
    }

    /** Android would end this app as well if it held a stable connection to the storage app. */
    @Test
    fun crashingStorageApp_doesNotTakeThisAppDown() = runBlocking {
        app.chooseWithBackup()
        val before = files()
        listOf(FlakyDocumentsProvider.DIES_CREATING, FlakyDocumentsProvider.DIES_WRITING).forEach { fault ->
            control("fault", fault)
            // The long name makes the backup larger than a pipe can hold. So this app is still
            // writing, and connected to the storage app, when that one dies.
            app.train(fault.padEnd(LARGER_THAN_A_PIPE))
            waitFor { app.state().failure != null }

            // The storage app is running again and behaves.
            app.folderBackup.onAppStart()
            app.awaitSuccess()
            assertTrue(files().containsAll(before))
        }
    }

    private fun tree(folder: String): String = FlakyDocumentsControl.tree(folder).toString()

    private fun document(id: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(FlakyDocumentsControl.tree("backups"), id)

    private fun files(folder: String = "backups"): Set<String> =
        control("files", folder)?.getStringArray("files").orEmpty().toSet()

    /** On a thread of its own: a call into a process that hangs never returns and cannot be cancelled. */
    private fun control(method: String, arg: String? = null): Bundle? {
        val call = FutureTask {
            context.contentResolver.call(Uri.parse("content://${FlakyDocumentsControl.AUTHORITY}"), method, arg, null)
        }
        thread(isDaemon = true, name = "control-$method") { call.run() }
        return call.get(30, TimeUnit.SECONDS)
    }

    private fun waitFor(condition: suspend () -> Boolean) = runBlocking {
        withTimeout(20.seconds) { while (!condition()) delay(50) }
    }

    private inner class App {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Every look at the clock is a minute later, so that no two files get the same name. */
        val time = AtomicLong(1_766_427_300_000L)
        val database = ThrymDatabase.create(context, DatabaseSafeguard(context.getDatabasePath(name), File(directory, "database")))
        private val transactions = RoomTransactionRunner(database)
        val folderBackup: AutomaticFolderBackup = AutomaticFolderBackup(
            folder = DocumentTreeBackupFolder(context.contentResolver),
            settings = PreferenceDataStoreFactory.create(scope = scope) { File(directory, "folder.preferences_pb") },
            exportDocument = { backups.exportDocument() },
            newestWorkoutEndMillis = { database.workoutSessionDao().getNewestEndTime() },
            scope = scope,
            responseLimit = 8.seconds,
            now = { time.addAndGet(60_000L) }
        )
        val backups: BackupRepositoryImpl = BackupRepositoryImpl(
            transactionRunner = transactions,
            documentIo = ContentResolverBackupDocumentIo(context),
            recoveryStore = FileRecoveryBackupStore(backupDir = File(directory, "copies")),
            exerciseDao = database.exerciseDao(),
            workoutSessionDao = database.workoutSessionDao(),
            workoutSetDao = database.workoutSetDao(),
            trainingPlanDao = database.trainingPlanDao(),
            metaTrainingPlanDao = database.metaTrainingPlanDao(),
            personalRecordDao = database.personalRecordDao(),
            progressionDao = database.progressionDao(),
            readinessDataDao = database.readinessDataDao(),
            trainingMaxDao = database.trainingMaxDao(),
            buildInfo = BuildInfo(versionName = "test", versionCode = 1),
            onImported = folderBackup::backUp
        )
        private val afterWorkout = FinishedWorkoutBackup(backups, scope, folderBackup::backUp)
        private val workouts = workoutRepository(afterWorkout::onWorkoutFinished)
        private var known: Long? = null

        private fun workoutRepository(onWorkoutFinished: () -> Unit) = WorkoutRepositoryImpl(
            sessionDao = database.workoutSessionDao(),
            setDao = database.workoutSetDao(),
            personalRecordDao = database.personalRecordDao(),
            trainingPlanDao = database.trainingPlanDao(),
            progressionDao = database.progressionDao(),
            transactionRunner = transactions,
            onWorkoutFinished = onWorkoutFinished
        )

        suspend fun state(): FolderBackupState = folderBackup.state.first()

        suspend fun train(name: String, workouts: WorkoutRepositoryImpl = this.workouts) {
            val session = workouts.startWorkout(name)
            val exercise = database.exerciseDao().getAllExercisesList().first().id
            workouts.addSet(WorkoutSet(sessionId = session, exerciseId = exercise, setNumber = 1, reps = 5, weightKg = 80.0))
            workouts.finishWorkout(session)
        }

        /** One finished workout and the folder chosen; returns the name of the first backup. */
        suspend fun chooseWithBackup(): String {
            // Without a backup of its own, so that the choice of the folder makes the only file.
            train("Push", workoutRepository(onWorkoutFinished = {}))
            folderBackup.chooseFolder(tree("backups"))
            awaitSuccess()
            return (files() - HOLIDAY).single()
        }

        /** Waits for a success newer than the one seen last. */
        fun awaitSuccess() {
            waitFor { state().let { it.failure == null && it.lastSuccessMillis != null && it.lastSuccessMillis != known } }
            known = runBlocking { state().lastSuccessMillis }
        }

        suspend fun sessionNames(): List<String> =
            database.workoutSessionDao().getAllSessionsList().map { it.name }.sorted()
    }
}
