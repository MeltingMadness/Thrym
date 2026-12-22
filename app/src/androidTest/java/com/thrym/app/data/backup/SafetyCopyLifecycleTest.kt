package com.thrym.app.data.backup

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.DatabaseSafeguard
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.repository.BackupRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.DatabaseCondition
import com.thrym.app.domain.util.BuildInfo
import com.thrym.shared.backup.SafetyCopyKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

/** Internal copies with the real database, the real files and the real repositories. */
@RunWith(AndroidJUnit4::class)
class SafetyCopyLifecycleTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "safety-copy-${UUID.randomUUID()}.db"
    private val file = context.getDatabasePath(name)
    private val directory = File(context.cacheDir, "safety-copy-${UUID.randomUUID()}")
    private var app = App()

    @After
    fun tearDown() {
        app.database.close()
        context.deleteDatabase(name)
        directory.deleteRecursively()
    }

    @Test
    fun finishedWorkout_isSavedAndComesBackAfterTheDatabaseWasDamaged() = runBlocking {
        app.train("Push")
        app.train("Pull")
        val copy = app.backups.safetyCopies().single()
        assertEquals(SafetyCopyKind.DAILY, copy.kind)
        assertEquals(2, copy.workoutCount)

        app.database.close()
        file.writeBytes(ByteArray(8192) { 7 })
        app = App()

        assertTrue(app.sessionNames().isEmpty())
        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, app.safeguard.condition.value)
        app.backups.restoreSafetyCopy(app.backups.safetyCopies().first { it.workoutCount > 0 })

        assertEquals(listOf("Pull", "Push"), app.sessionNames())
        assertEquals(2, app.database.workoutSetDao().getAllSetsList().size)
        assertEquals(1, app.database.personalRecordDao().getAllRecordsList().count { it.type == "MAX_WEIGHT" })
    }

    @Test
    fun reset_savesACopyFirstAndTheCopyBringsEverythingBack() = runBlocking {
        app.train("Push")
        val before = app.backups.currentPayload()

        app.backups.resetUserData()

        assertTrue(app.sessionNames().isEmpty())
        val copy = app.backups.safetyCopies().first { it.kind == SafetyCopyKind.BEFORE_CHANGE }
        assertEquals(1, copy.workoutCount)
        app.backups.restoreSafetyCopy(copy)
        assertEquals(before, app.backups.currentPayload())
    }

    @Test
    fun importedData_haveACopyOfTheirOwn() = runBlocking {
        app.train("Push")
        val older = app.backups.currentPayload()
        app.train("Pull")

        app.backups.importMerged(app.backups.currentPayload(), older)

        assertEquals(
            listOf(SafetyCopyKind.DAILY to 1, SafetyCopyKind.BEFORE_CHANGE to 2),
            app.backups.safetyCopies().map { it.kind to it.workoutCount }
        )
    }

    @Test
    fun resetWithoutSpaceForTheCopy_deletesNothing() = runBlocking {
        app.train("Push")
        val before = app.backups.currentPayload()
        app.storageFull = true

        assertThrows(SafetyCopyFailedException::class.java) {
            runBlocking { app.backups.resetUserData() }
        }
        assertEquals(before, app.backups.currentPayload())

        // Nor does it disturb a workout.
        app.train("Pull")
        assertEquals(listOf("Pull", "Push"), app.sessionNames())
        assertEquals(1, app.backups.safetyCopies().single().workoutCount)
    }

    private inner class App {
        var storageFull = false
        val safeguard = DatabaseSafeguard(file, File(directory, "database"))
        val database = ThrymDatabase.create(context, safeguard)
        private val transactions = RoomTransactionRunner(database)
        val backups = BackupRepositoryImpl(
            transactionRunner = transactions,
            documentIo = ContentResolverBackupDocumentIo(context),
            recoveryStore = FileRecoveryBackupStore(
                backupDir = File(directory, "copies"),
                writeDurably = { file, bytes ->
                    if (storageFull) throw IOException("No space left on device")
                    file.writeBytes(bytes)
                }
            ),
            exerciseDao = database.exerciseDao(),
            workoutSessionDao = database.workoutSessionDao(),
            workoutSetDao = database.workoutSetDao(),
            trainingPlanDao = database.trainingPlanDao(),
            metaTrainingPlanDao = database.metaTrainingPlanDao(),
            personalRecordDao = database.personalRecordDao(),
            progressionDao = database.progressionDao(),
            readinessDataDao = database.readinessDataDao(),
            trainingMaxDao = database.trainingMaxDao(),
            buildInfo = BuildInfo(versionName = "test", versionCode = 1)
        )
        private val background = Job()
        private val afterWorkout = FinishedWorkoutBackup(backups, CoroutineScope(background + Dispatchers.IO)) {}
        private val workouts = WorkoutRepositoryImpl(
            sessionDao = database.workoutSessionDao(),
            setDao = database.workoutSetDao(),
            personalRecordDao = database.personalRecordDao(),
            trainingPlanDao = database.trainingPlanDao(),
            progressionDao = database.progressionDao(),
            transactionRunner = transactions,
            onWorkoutFinished = afterWorkout::onWorkoutFinished
        )

        suspend fun train(name: String) {
            val session = workouts.startWorkout(name)
            val exercise = database.exerciseDao().getAllExercisesList().first().id
            workouts.addSet(WorkoutSet(sessionId = session, exerciseId = exercise, setNumber = 1, reps = 5, weightKg = 80.0))
            workouts.finishWorkout(session)
            // A second call finds nothing left to finish and saves no further copy.
            workouts.finishWorkout(session)
            background.children.toList().joinAll()
        }

        suspend fun sessionNames(): List<String> =
            database.workoutSessionDao().getAllSessionsList().map { it.name }.sorted()
    }
}
