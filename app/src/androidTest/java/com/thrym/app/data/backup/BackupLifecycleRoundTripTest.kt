package com.thrym.app.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.dao.PersonalRecordDao
import com.thrym.app.data.local.dao.ProgressionDao
import com.thrym.app.data.local.dao.ReadinessDataDao
import com.thrym.app.data.local.dao.TrainingMaxDao
import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.dao.WorkoutSessionDao
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaPlanSkipEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.local.entity.PersonalRecordEntity
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionSuggestionEntity
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.TrainingMaxEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.BackupRepositoryImpl
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.repository.BackupImportPreview
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.app.domain.util.BuildInfo
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaPlanSkip
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPersonalRecord
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupProgressionSuggestion
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.plans.AlternativeExerciseIds
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Gate-3 lifecycle test: real Room database, real DAOs, real
 * [RoomTransactionRunner], real [FileRecoveryBackupStore] and the production
 * [BackupRepositoryImpl]. Only the content-provider boundary is faked
 * ([InMemoryBackupDocumentIo] keeps the export/import bytes in memory);
 * ContentResolver semantics are covered separately in
 * ContentResolverBackupDocumentIoTest.
 *
 * Flow: seed all twelve workout-domain tables -> export -> mutate/empty the
 * database -> preview + hash-guarded import -> full canonical parity of all
 * twelve tables plus PRAGMA foreign_key_check. A second test verifies that the
 * import produced a real file in the recovery store and that
 * restoring it brings back the exact pre-import state.
 */
@RunWith(AndroidJUnit4::class)
class BackupLifecycleRoundTripTest {

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var harness: Harness

    @After
    fun tearDown() {
        if (::harness.isInitialized) {
            harness.close()
        }
    }

    @Test
    fun exportMutateImport_restoresAllTwelveTablesWithCanonicalParityAndFkIntegrity() =
        runBlocking {
            harness = Harness(context)
            harness.seedFullDomain()

            // Export must produce a parseable document that describes the seeded state.
            harness.repository.exportBackup(MEMORY_URI)
            val exported = harness.documentIo.bytes
            assertTrue("export must produce bytes", exported.isNotEmpty())
            val payload = json.decodeFromString(BackupPayloadV1.serializer(), exported.decodeToString())
            assertTrue("export must contain non-seed exercises", payload.exercises.any { it.id == CUSTOM_SQUAT_ID })
            assertTrue("export must contain RPE", payload.workoutSets.any { it.rpe == 9.0 })
            assertTrue("export must contain notes", payload.exercises.any { it.notes.isNotBlank() })
            assertTrue("export must contain skip", payload.metaPlanSkips.any { it.id == SKIP_ID })
            assertTrue("export must contain targets", payload.workoutPlanTargets.any { it.id == TARGET_ID })
            assertTrue("export must contain suggestions", payload.progressionSuggestions.any { it.id == SUGGESTION_ID })
            assertEquals(19, payload.schemaVersion)
            assertEquals(2, payload.planExercises.single { it.id == PLAN_EXERCISE_ID }.progression.successThreshold)
            assertEquals(150, payload.planExercises.single { it.id == PLAN_EXERCISE_ID }.restSeconds)
            assertEquals(150, payload.workoutPlanTargets.single().restSeconds)
            assertTrue(payload.workoutSets.any { it.setType == "FAILURE" })
            assertTrue(payload.workoutSets.any { it.setType == "BACKOFF" })
            // Load distribution (schema 17): the switch and the three parts of the backoff set.
            assertTrue(payload.exercises.single { it.id == CUSTOM_SQUAT_ID }.loadDistribution)
            assertEquals(
                com.thrym.shared.workout.LoadParts(40.0, 30.0, 20.0),
                payload.workoutSets.single { it.setType == "BACKOFF" }.loadParts()
            )
            assertTrue(payload.workoutSets.filter { it.setType != "BACKOFF" }.none { it.hasLoadParts })

            // Schema 18: training maxes, program position, categories, percentages and cardio.
            assertEquals(listOf(140.0, 145.0, 180.0), payload.trainingMaxes.map { it.valueKg })
            val metaPlan = payload.metaTrainingPlans.single()
            assertEquals(listOf(2, 3), listOf(metaPlan.programCycle, metaPlan.programWeek))
            assertEquals(listOf(2400L, 2100L), listOf(metaPlan.programWeekStartedAt, metaPlan.programCycleStartedAt))
            assertEquals("Kraft", metaPlan.category)
            assertEquals("Oberkörper", payload.trainingPlans.single().category)
            assertEquals(PERCENT_TARGETS, payload.planExercises.single { it.id == PERCENT_PLAN_EXERCISE_ID }.setTargets)
            assertEquals(CARDIO_BLOCK, payload.workoutSets.single { it.id == CARDIO_SET_ID }.cardio)
            assertTrue(payload.workoutSets.filter { it.id != CARDIO_SET_ID }.all { it.cardio == null })

            // Schema 19: Ersatz am Platz, Kennzeichen am freien Satz, Alternativen in Plan und Snapshot.
            assertEquals(listOf(CUSTOM_DEADLIFT_ID), payload.planExercises.single { it.id == PLAN_EXERCISE_ID }.alternativeExerciseIds)
            assertEquals(emptyList<Long>(), payload.planExercises.single { it.id == PERCENT_PLAN_EXERCISE_ID }.alternativeExerciseIds)
            val swapped = payload.workoutPlanTargets.single()
            assertEquals(CUSTOM_DEADLIFT_ID, swapped.replacementExerciseId)
            assertEquals(false, swapped.replacementCountsForHistory)
            assertEquals(listOf(CUSTOM_DEADLIFT_ID), swapped.alternativeExerciseIds)
            assertTrue(payload.workoutSets.single { it.id == SWAP_SET_ID }.excludedFromExerciseHistory)
            assertTrue(payload.workoutSets.filter { it.id != SWAP_SET_ID }.none { it.excludedFromExerciseHistory })
            assertEquals(1, Regex("excludedFromExerciseHistory").findAll(exported.decodeToString()).count())

            // Mutate/empty the database so the imported document must prove itself.
            harness.mutateAwayFromSeededState()

            val preview = harness.repository.previewImport(MEMORY_URI)
            assertTrue("preview must validate", preview.isValid)
            assertEquals(19, preview.schemaVersion)
            assertEquals(sha256Hex(exported), preview.sha256)
            assertPreviewCounts(preview, payload)

            harness.repository.importBackup(MEMORY_URI, preview.sha256)

            // The harness seeds no built-in catalog, so the import appends the built-ins of the
            // newer catalog versions; every row of the document stays exactly as exported.
            val expected = BuiltInCatalogUpgrades.upgradeImported(payload)
            assertEquals(payload.exercises, expected.exercises.take(payload.exercises.size))
            assertEquals(
                ExerciseSeedData.getAll().map { it.name }.dropWhile { it != "Antirotations-Kabelzug (einarmig)" },
                expected.exercises.drop(payload.exercises.size).map { it.name }
            )
            assertTwelveTableParity(harness, expected)
            assertForeignKeyIntegrity()
        }

    @Test
    fun importCreatesRealRecoveryFileAndRestoreReturnsPreImportState() =
        runBlocking {
            harness = Harness(context)
            harness.seedFullDomain()

            // Export the seeded state; the document is then re-imported after the
            // database was mutated (two-phase flow with a changed local state).
            harness.repository.exportBackup(MEMORY_URI)

            // Mutate the database to a non-empty decided graph so the recovery
            // snapshot must preserve edited progression state, not just absence.
            harness.mutateToAcceptedEditedRecoveryState()

            val preImportPlanName = harness.readPlanName()
            val preImportSetCount = harness.readSetCount()
            val preImportCustomExerciseIds = harness.readCustomExerciseIds()
            val preImportMetaPlanSkips = harness.readMetaPlanSkips()
            val preImportTargets = harness.readWorkoutPlanTargets()
            val preImportSuggestions = harness.readProgressionSuggestions()
            val preImportTrainingMaxes = harness.readTrainingMaxes()
            assertEquals(3, preImportTrainingMaxes.size)
            val preImportMetaPlans = harness.readMetaTrainingPlans()
            assertTrue("pre-import recovery target must be non-empty", preImportTargets.isNotEmpty())
            val preImportSuggestion = preImportSuggestions.single()
            assertEquals("ACCEPTED", preImportSuggestion.status)
            assertTrue("pre-import suggestion must preserve an edit", preImportSuggestion.wasEdited)
            assertTrue(
                "edited final target must differ from the suggestion",
                preImportSuggestion.finalTarget != preImportSuggestion.suggestedTarget
            )
            assertTrue(
                "decision timestamp must not precede creation",
                requireNotNull(preImportSuggestion.decidedAtEpochMillis) >=
                    preImportSuggestion.createdAtEpochMillis
            )

            // Two-phase import: preview (document hash) then guarded import.
            val preview = harness.repository.previewImport(MEMORY_URI)
            assertTrue("preview must validate", preview.isValid)
            harness.repository.importBackup(MEMORY_URI, preview.sha256)

            // Real FileRecoveryBackupStore files must now exist and be hash-verified: the state
            // before the import, and a daily copy of the imported data.
            val stored = harness.listRecoveryFiles()
            assertEquals("one copy from before the import, one of the imported data", 2, stored.size)
            val copies = harness.repository.safetyCopies()
            assertEquals(1, copies.count { it.kind == SafetyCopyKind.DAILY })
            val latest = copies.single { it.kind == SafetyCopyKind.BEFORE_CHANGE }
            val storedName = stored.single { "-BEFORE_CHANGE-" in it }
            val fileNameMatch = requireNotNull(RECOVERY_FILE_NAME.matchEntire(storedName)) {
                "recovery file name must match recovery-<timestamp>-<64hex>-<kind>-<workouts>.json: $storedName"
            }
            assertNotNull(
                "recovery file name must contain a numeric timestamp",
                fileNameMatch.groupValues[1].toLongOrNull()
            )
            assertEquals(latest.sha256, fileNameMatch.groupValues[2])
            assertEquals(
                sha256Hex(harness.loadRecovery(latest)),
                latest.sha256
            )

            // The imported document contains the original pending graph, proving
            // that restore later replaces a different, valid progression state.
            assertFalse(
                "imported state must differ from pre-import state",
                harness.readPlanName() == preImportPlanName &&
                    harness.readProgressionSuggestions() == preImportSuggestions
            )
            assertTrue(
                "import must have restored the exported sets",
                harness.readSetCount() == harness.exportedSetCount
            )
            assertEquals("PENDING", harness.readProgressionSuggestions().single().status)

            // Mutate again, then restore the latest recovery snapshot.
            harness.mutateAfterImport()
            assertTrue(
                "post-import mutation must be visible",
                harness.readSetCount() != harness.exportedSetCount
            )
            assertTrue(
                "post-import mutation must clear skips",
                harness.readMetaPlanSkips().isEmpty()
            )
            harness.repository.restoreSafetyCopy(latest)
            assertEquals(
                "restore must first save a fresh recovery snapshot of the current state",
                3,
                harness.listRecoveryFiles().size
            )

            // The restore must bring back the exact pre-import mutated state.
            assertEquals(preImportPlanName, harness.readPlanName())
            assertEquals(preImportSetCount, harness.readSetCount())
            assertEquals(
                preImportCustomExerciseIds,
                harness.readCustomExerciseIds()
            )
            assertEquals(preImportMetaPlanSkips, harness.readMetaPlanSkips())
            assertEquals(preImportTargets, harness.readWorkoutPlanTargets())
            assertEquals(preImportSuggestions, harness.readProgressionSuggestions())
            assertEquals(preImportTrainingMaxes, harness.readTrainingMaxes())
            assertEquals(preImportMetaPlans, harness.readMetaTrainingPlans())
            val restoredSuggestion = harness.readProgressionSuggestions().single()
            assertEquals("ACCEPTED", restoredSuggestion.status)
            assertTrue("restored suggestion must remain edited", restoredSuggestion.wasEdited)
            assertEquals(preImportSuggestion.finalTarget, restoredSuggestion.finalTarget)
            assertEquals(preImportSuggestion.decidedAtEpochMillis, restoredSuggestion.decidedAtEpochMillis)
            assertTrue("restored recovery graph must remain non-empty", harness.readSetCount() > 0)
            assertForeignKeyIntegrity()
        }

    private fun assertPreviewCounts(preview: BackupImportPreview, payload: BackupPayloadV1) {
        assertEquals(payload.exercises.size, preview.counts.exercises)
        assertEquals(payload.workoutSessions.size, preview.counts.workoutSessions)
        assertEquals(payload.workoutSets.size, preview.counts.workoutSets)
        assertEquals(payload.trainingPlans.size, preview.counts.trainingPlans)
        assertEquals(payload.planExercises.size, preview.counts.planExercises)
        assertEquals(payload.personalRecords.size, preview.counts.personalRecords)
        assertEquals(payload.metaTrainingPlans.size, preview.counts.metaTrainingPlans)
        assertEquals(payload.metaPlanItems.size, preview.counts.metaPlanItems)
        assertEquals(payload.metaPlanSkips.size, preview.counts.metaPlanSkips)
        assertEquals(payload.workoutPlanTargets.size, preview.counts.workoutPlanTargets)
        assertEquals(payload.progressionSuggestions.size, preview.counts.progressionSuggestions)
    }

    private suspend fun assertTwelveTableParity(harness: Harness, payload: BackupPayloadV1) {
        assertEquals(payload.exercises, harness.readExercises())
        assertEquals(payload.workoutSessions, harness.readWorkoutSessions())
        assertEquals(payload.workoutSets, harness.readWorkoutSets())
        assertEquals(payload.trainingPlans, harness.readTrainingPlans())
        assertEquals(payload.planExercises, harness.readPlanExercises())
        assertEquals(payload.personalRecords, harness.readPersonalRecords())
        assertEquals(payload.metaTrainingPlans, harness.readMetaTrainingPlans())
        assertEquals(payload.metaPlanItems, harness.readMetaPlanItems())
        assertEquals(payload.metaPlanSkips, harness.readMetaPlanSkips())
        assertEquals(payload.workoutPlanTargets, harness.readWorkoutPlanTargets())
        assertEquals(payload.progressionSuggestions, harness.readProgressionSuggestions())
        assertEquals(payload.trainingMaxes, harness.readTrainingMaxes())
    }

    private fun assertForeignKeyIntegrity() {
        // Room connections already enforce foreign keys; opening a raw connection
        // proves it for the persisted file, matching the migration-test pattern.
        val helper = openRawConnection(harness.dbName)
        helper.writableDatabase.use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            db.query("PRAGMA foreign_key_check").use { cursor ->
                assertFalse(
                    "foreign_key_check must be empty after import",
                    cursor.moveToFirst()
                )
            }
        }
        helper.close()
    }

    private fun openRawConnection(dbName: String): SupportSQLiteOpenHelper {
        // Current Room version; an older one makes SQLite refuse to open the file ("downgrade").
        val callback = object : SupportSQLiteOpenHelper.Callback(19) {
            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit

            override fun onUpgrade(
                db: androidx.sqlite.db.SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) = Unit
        }
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
    }

    private class InMemoryBackupDocumentIo : BackupDocumentIo {
        var bytes: ByteArray = ByteArray(0)
            private set

        override suspend fun writeVerified(uri: Uri, bytes: ByteArray) {
            require(bytes.isNotEmpty()) { "backup document must not be empty" }
            this.bytes = bytes.copyOf()
        }

        override suspend fun readBytes(uri: Uri): ByteArray = bytes.copyOf()
    }

    /**
     * Real database + DAOs + transaction runner + recovery store. Only the
     * content-provider document boundary is in-memory.
     */
    private class Harness(private val context: Context) {
        val dbName = "backup-lifecycle-${UUID.randomUUID()}.db"
        val documentIo = InMemoryBackupDocumentIo()
        val recoveryDir = File(
            context.cacheDir,
            "backup-lifecycle-recovery-${UUID.randomUUID()}"
        )

        val database: ThrymDatabase = Room.databaseBuilder(
            context.applicationContext,
            ThrymDatabase::class.java,
            dbName
        ).build()

        private val transactionRunner = RoomTransactionRunner(database)
        private val recoveryStore: FileRecoveryBackupStore = FileRecoveryBackupStore(recoveryDir)

        val exerciseDao: ExerciseDao = database.exerciseDao()
        val workoutSessionDao: WorkoutSessionDao = database.workoutSessionDao()
        val workoutSetDao: WorkoutSetDao = database.workoutSetDao()
        val trainingPlanDao: TrainingPlanDao = database.trainingPlanDao()
        val metaTrainingPlanDao: MetaTrainingPlanDao = database.metaTrainingPlanDao()
        val personalRecordDao: PersonalRecordDao = database.personalRecordDao()
        val progressionDao: ProgressionDao = database.progressionDao()
        val readinessDataDao: ReadinessDataDao = database.readinessDataDao()
        val trainingMaxDao: TrainingMaxDao = database.trainingMaxDao()

        val repository: BackupRepositoryImpl = BackupRepositoryImpl(
            transactionRunner = transactionRunner,
            documentIo = documentIo,
            recoveryStore = recoveryStore,
            exerciseDao = exerciseDao,
            workoutSessionDao = workoutSessionDao,
            workoutSetDao = workoutSetDao,
            trainingPlanDao = trainingPlanDao,
            metaTrainingPlanDao = metaTrainingPlanDao,
            personalRecordDao = personalRecordDao,
            progressionDao = progressionDao,
            readinessDataDao = readinessDataDao,
            trainingMaxDao = trainingMaxDao,
            buildInfo = BuildInfo(versionName = "test", versionCode = 1)
        )

        var exportedSetCount: Int = 0

        private fun progressionConfigColumns() = ProgressionConfigColumns(
            scheme = "LINEAR",
            incrementValue = 2.5,
            incrementUnit = "METRIC",
            incrementKg = 2.5,
            stallThreshold = 2,
            backoffPercent = 10.0,
            ruleRevision = 2,
            successThreshold = 2
        )

        suspend fun seedFullDomain() {
            // Explicit, referentially valid IDs across all twelve tables.
            val squat = ExerciseEntity(
                id = CUSTOM_SQUAT_ID,
                name = "Custom Squat",
                primaryMuscleGroup = "BEINE",
                secondaryMuscleGroups = "GESAESS,CORE",
                category = "LANGHANTEL",
                isCustom = true,
                notes = "Tiefe Kniebeuge mit Pause",
                isArchived = false,
                loadDistribution = true
            )
            val deadlift = ExerciseEntity(
                id = CUSTOM_DEADLIFT_ID,
                name = "Custom Deadlift",
                primaryMuscleGroup = "RUECKEN",
                secondaryMuscleGroups = "BEINE,GESAESS",
                category = "LANGHANTEL",
                isCustom = true,
                notes = "",
                isArchived = true
            )
            val rowing = ExerciseEntity(
                id = CUSTOM_ROWING_ID,
                name = "Custom Rowing",
                primaryMuscleGroup = "RUECKEN",
                secondaryMuscleGroups = "",
                category = "CARDIO",
                isCustom = true
            )
            exerciseDao.replaceAll(listOf(squat, deadlift, rowing))
            listOf(
                TrainingMaxEntity(id = 1, exerciseId = CUSTOM_SQUAT_ID, valueKg = 140.0, recordedAt = 1100L),
                TrainingMaxEntity(id = 2, exerciseId = CUSTOM_SQUAT_ID, valueKg = 145.0, recordedAt = 2100L),
                TrainingMaxEntity(id = 3, exerciseId = CUSTOM_DEADLIFT_ID, valueKg = 180.0, recordedAt = 2100L)
            ).forEach { trainingMaxDao.insert(it) }

            val plan = TrainingPlanEntity(
                id = PLAN_ID,
                name = "Gate3 Upper Body",
                createdAt = 1000L,
                category = "Oberkörper"
            )
            trainingPlanDao.insertPlan(plan)

            val metaPlan = MetaTrainingPlanEntity(
                id = META_PLAN_ID,
                name = "Gate3 Block",
                createdAt = 2000L,
                programCycle = 2,
                programWeek = 3,
                programWeekStartedAt = 2400L,
                programCycleStartedAt = 2100L,
                category = "Kraft"
            )
            metaTrainingPlanDao.insertMetaPlan(metaPlan)

            val session = WorkoutSessionEntity(
                id = SESSION_ID,
                startTime = 3000L,
                endTime = 3600L,
                durationSeconds = 600L,
                name = "Gate3 Session",
                notes = "notes survived",
                planId = PLAN_ID,
                metaPlanId = META_PLAN_ID
            )
            workoutSessionDao.insert(session)

            trainingPlanDao.insertExercise(
                PlanExerciseEntity(
                    id = PLAN_EXERCISE_ID,
                    planId = PLAN_ID,
                    exerciseId = CUSTOM_SQUAT_ID,
                    orderIndex = 0,
                    supersetGroupId = 7,
                    targetSets = 3,
                    targetReps = 6,
                    targetWeightKg = 120.0,
                    progression = progressionConfigColumns(),
                    restSeconds = 150,
                    alternativeExerciseIdsJson = AlternativeExerciseIds.encode(listOf(CUSTOM_DEADLIFT_ID))
                )
            )
            trainingPlanDao.insertExercise(
                PlanExerciseEntity(
                    id = PERCENT_PLAN_EXERCISE_ID,
                    planId = PLAN_ID,
                    exerciseId = CUSTOM_DEADLIFT_ID,
                    orderIndex = 1,
                    supersetGroupId = 7,
                    targetSets = 2,
                    targetReps = 5,
                    targetWeightKg = 0.0,
                    progression = progressionConfigColumns().copy(
                        scheme = "TM_CYCLE", incrementValue = 5.0, incrementKg = 5.0, ruleRevision = 1, successThreshold = 1
                    ),
                    setTargetsJson = PlannedSets.encode(PERCENT_TARGETS)
                )
            )
            progressionDao.replaceAllTargets(
                listOf(
                    WorkoutPlanTargetEntity(
                        id = TARGET_ID,
                        sessionId = SESSION_ID,
                        planId = PLAN_ID,
                        exerciseId = CUSTOM_SQUAT_ID,
                        orderIndex = 0,
                        supersetGroupId = 7,
                        target = ProgressionTargetColumns(sets = 3, reps = 6, weightKg = 120.0),
                        progression = progressionConfigColumns(),
                        restSeconds = 150,
                        replacementExerciseId = CUSTOM_DEADLIFT_ID,
                        replacementCountsForHistory = false,
                        alternativeExerciseIdsJson = AlternativeExerciseIds.encode(listOf(CUSTOM_DEADLIFT_ID))
                    )
                )
            )
            metaTrainingPlanDao.insertItems(
                listOf(
                    MetaPlanItemEntity(
                        id = META_PLAN_ITEM_ID,
                        metaPlanId = META_PLAN_ID,
                        trainingPlanId = PLAN_ID,
                        orderIndex = 0
                    )
                )
            )
            metaTrainingPlanDao.insertMetaPlanSkip(
                MetaPlanSkipEntity(
                    id = SKIP_ID,
                    metaPlanId = META_PLAN_ID,
                    trainingPlanId = PLAN_ID,
                    skippedAt = 2500L
                )
            )
            listOf(SET_1_ID, SET_2_ID, SET_3_ID).forEachIndexed { index, id ->
                workoutSetDao.insert(
                    WorkoutSetEntity(
                        id = id,
                        sessionId = SESSION_ID,
                        exerciseId = CUSTOM_SQUAT_ID,
                        setNumber = index + 1,
                        reps = 6,
                        weightKg = 120.0,
                        setType = if (id == SET_3_ID) "FAILURE" else "NORMAL",
                        completedAt = 3100L + index,
                        rpe = if (id == SET_2_ID) 9.0 else 8.0,
                        planTargetSnapshotId = TARGET_ID
                    )
                )
            }
            workoutSetDao.insert(
                WorkoutSetEntity(
                    id = SET_3_ID + 1, sessionId = SESSION_ID, exerciseId = CUSTOM_SQUAT_ID,
                    setNumber = 4, reps = 10, weightKg = 90.0, setType = "BACKOFF",
                    completedAt = 3200L, planTargetSnapshotId = TARGET_ID,
                    loadTopKg = 40.0, loadMidKg = 30.0, loadBottomKg = 20.0
                )
            )
            workoutSetDao.insert(
                WorkoutSetEntity(
                    id = CARDIO_SET_ID, sessionId = SESSION_ID, exerciseId = CUSTOM_ROWING_ID,
                    setNumber = 1, reps = 0, weightKg = 0.0, setType = "NORMAL", completedAt = 3300L
                ).withCardio(CARDIO_BLOCK)
            )
            // Free set of the replacement, kept out of its history (replacementCountsForHistory = false).
            workoutSetDao.insert(
                WorkoutSetEntity(
                    id = SWAP_SET_ID, sessionId = SESSION_ID, exerciseId = CUSTOM_DEADLIFT_ID,
                    setNumber = 1, reps = 5, weightKg = 100.0, setType = "NORMAL", completedAt = 3400L,
                    excludedFromExerciseHistory = true
                )
            )
            progressionDao.replaceAllSuggestions(
                listOf(
                    ProgressionSuggestionEntity(
                        id = SUGGESTION_ID,
                        sourceSessionId = SESSION_ID,
                        sourceTargetSnapshotId = TARGET_ID,
                        planId = PLAN_ID,
                        exerciseId = CUSTOM_SQUAT_ID,
                        orderIndex = 0,
                        supersetGroupId = 7,
                        sourceTarget = ProgressionTargetColumns(sets = 3, reps = 6, weightKg = 120.0),
                        sourceProgression = progressionConfigColumns(),
                        outcomeType = "PROPOSE_CHANGE",
                        reasonCode = "LOAD_ADVANCED",
                        reasonArgumentsJson = "{\"actualWeightKg\":120.0,\"expectedWeightKg\":120.0}",
                        countedSetIdsJson = "[$SET_1_ID,$SET_2_ID,$SET_3_ID]",
                        streakEffect = "RESET",
                        suggestedTarget = ProgressionTargetColumns(sets = 3, reps = 6, weightKg = 122.5),
                        status = "PENDING",
                        wasEdited = false,
                        finalTarget = null,
                        createdAtEpochMillis = 3700L,
                        decidedAtEpochMillis = null
                    )
                )
            )
            personalRecordDao.replaceAll(
                listOf(
                    PersonalRecordEntity(
                        id = RECORD_ID,
                        exerciseId = CUSTOM_SQUAT_ID,
                        type = "MAX_WEIGHT",
                        value = 130.0,
                        achievedAt = 3200L
                    )
                )
            )

            exportedSetCount = workoutSetDao.getAllSetsList().size
        }

        suspend fun mutateAwayFromSeededState() {
            progressionDao.deleteAllSuggestions()
            workoutSetDao.deleteAll()
            progressionDao.deleteAllTargets()
            val plan = requireNotNull(trainingPlanDao.getPlanById(PLAN_ID)) {
                "seeded plan must exist before mutation"
            }
            trainingPlanDao.updatePlan(plan.copy(name = MUTATED_PLAN_NAME, category = null))
            trainingMaxDao.deleteAll()
            val metaPlan = requireNotNull(metaTrainingPlanDao.getMetaPlanById(META_PLAN_ID))
            metaTrainingPlanDao.updateMetaPlan(metaPlan.copy(programCycle = 1, programWeek = 1, programWeekStartedAt = null, category = null))
        }

        suspend fun mutateToAcceptedEditedRecoveryState() {
            val pending = progressionDao.getAllSuggestions().single()
            val suggested = requireNotNull(pending.suggestedTarget) {
                "seeded suggestion must propose a target"
            }
            progressionDao.deleteAllSuggestions()
            progressionDao.replaceAllSuggestions(
                listOf(
                    pending.copy(
                        status = "ACCEPTED",
                        wasEdited = true,
                        finalTarget = suggested.copy(weightKg = 125.0),
                        decidedAtEpochMillis = 3800L
                    )
                )
            )
            val plan = requireNotNull(trainingPlanDao.getPlanById(PLAN_ID)) {
                "seeded plan must exist before recovery mutation"
            }
            trainingPlanDao.updatePlan(plan.copy(name = MUTATED_PLAN_NAME))
        }

        suspend fun mutateAfterImport() {
            // Change sets and skips so the post-import state clearly differs
            // from the pre-import recovery snapshot.
            progressionDao.deleteAllSuggestions()
            workoutSetDao.deleteAll()
            progressionDao.deleteAllTargets()
            metaTrainingPlanDao.deleteAllMetaPlanSkips()
            trainingMaxDao.deleteAll()
            workoutSetDao.insert(
                WorkoutSetEntity(
                    id = POST_IMPORT_SET_ID,
                    sessionId = SESSION_ID,
                    exerciseId = CUSTOM_SQUAT_ID,
                    setNumber = 3,
                    reps = 2,
                    weightKg = 140.0,
                    setType = "NORMAL",
                    completedAt = 9999L,
                    rpe = 10.0
                )
            )
        }

        suspend fun readExercises(): List<BackupExercise> =
            exerciseDao.getAllExercisesList().map { it.toBackup() }

        suspend fun readWorkoutSessions(): List<BackupWorkoutSession> =
            workoutSessionDao.getAllSessionsList().map { it.toBackup() }

        suspend fun readWorkoutSets(): List<BackupWorkoutSet> =
            workoutSetDao.getAllSetsList().map { it.toBackup() }

        suspend fun readTrainingPlans(): List<BackupTrainingPlan> =
            trainingPlanDao.getAllPlansList().map { it.toBackup() }

        suspend fun readPlanExercises(): List<BackupPlanExercise> =
            trainingPlanDao.getAllPlanExercisesList().map { it.toBackup() }

        suspend fun readPersonalRecords(): List<BackupPersonalRecord> =
            personalRecordDao.getAllRecordsList().map { it.toBackup() }

        suspend fun readMetaTrainingPlans(): List<BackupMetaTrainingPlan> =
            metaTrainingPlanDao.getAllMetaPlansList().map { it.toBackup() }

        suspend fun readMetaPlanItems(): List<BackupMetaPlanItem> =
            metaTrainingPlanDao.getAllMetaPlanItemsList().map { it.toBackup() }

        suspend fun readMetaPlanSkips(): List<BackupMetaPlanSkip> =
            metaTrainingPlanDao.getAllMetaPlanSkipsList().map { it.toBackup() }

        suspend fun readWorkoutPlanTargets(): List<BackupWorkoutPlanTarget> =
            progressionDao.getAllTargets().map { it.toBackup() }

        suspend fun readProgressionSuggestions(): List<BackupProgressionSuggestion> =
            progressionDao.getAllSuggestions().map { it.toBackup() }

        suspend fun readTrainingMaxes(): List<BackupTrainingMax> = trainingMaxDao.getAll().map {
            BackupTrainingMax(id = it.id, exerciseId = it.exerciseId, valueKg = it.valueKg, recordedAt = it.recordedAt)
        }

        suspend fun readPlanName(): String =
            trainingPlanDao.getAllPlansList().single().name

        suspend fun readSetCount(): Int = workoutSetDao.getAllSetsList().size

        suspend fun readCustomExerciseIds(): List<Long> =
            exerciseDao.getAllExercisesList()
                .filter { it.isCustom }
                .map { it.id }

        fun listRecoveryFiles(): List<String> =
            recoveryDir.listFiles()
                ?.filter { it.name.startsWith("recovery-") && it.name.endsWith(".json") }
                ?.map { it.name }
                ?: emptyList()

        suspend fun loadRecovery(copy: RecoveryBackup): ByteArray = recoveryStore.load(copy)

        fun close() {
            database.close()
            context.deleteDatabase(dbName)
            recoveryDir.deleteRecursively()
        }
    }

    private companion object {
        val MEMORY_URI: Uri = Uri.parse("memory://backup/gate3-export.json")
        val json = Json { ignoreUnknownKeys = false }

        const val CUSTOM_SQUAT_ID = 1001L
        const val CUSTOM_DEADLIFT_ID = 1002L
        const val CUSTOM_ROWING_ID = 1003L
        const val PERCENT_PLAN_EXERCISE_ID = 5002L
        const val CARDIO_SET_ID = 7005L
        const val SWAP_SET_ID = 7006L
        val CARDIO_BLOCK = CardioBlock(durationSeconds = 1_200, distanceMeters = 4_000.0, rounds = 8, workSeconds = 60, restSeconds = 0)

        /** Two weeks with one own and one borrowed percentage each. */
        val PERCENT_TARGETS = listOf(
            PlannedSet(reps = 5, percent = 65.0, week = 1),
            PlannedSet(reps = 5, percent = 75.5, percentOfExerciseId = CUSTOM_SQUAT_ID, amrap = true, week = 1),
            PlannedSet(reps = 3, percent = 70.0, week = 2),
            PlannedSet(reps = 3, percent = 80.0, percentOfExerciseId = CUSTOM_SQUAT_ID, amrap = true, week = 2)
        )
        const val PLAN_ID = 2001L
        const val META_PLAN_ID = 3001L
        const val SESSION_ID = 4001L
        const val PLAN_EXERCISE_ID = 5001L
        const val META_PLAN_ITEM_ID = 6001L
        const val SKIP_ID = 9001L
        const val SET_1_ID = 7001L
        const val SET_2_ID = 7002L
        const val SET_3_ID = 7003L
        const val TARGET_ID = 10_001L
        const val SUGGESTION_ID = 10_002L
        const val RECORD_ID = 8001L
        const val POST_IMPORT_SET_ID = 7004L
        const val MUTATED_PLAN_NAME = "Gate3 Renamed Before Import"
        val RECOVERY_FILE_NAME = Regex("^recovery-(\\d+)-([0-9a-f]{64})-BEFORE_CHANGE-\\d+\\.json$")
    }
}

private fun ExerciseEntity.toBackup() = BackupExercise(
    id = id,
    name = name,
    primaryMuscleGroup = primaryMuscleGroup,
    secondaryMuscleGroups = secondaryMuscleGroups,
    category = category,
    isCustom = isCustom,
    notes = notes,
    isArchived = isArchived,
    loadDistribution = loadDistribution
)

private fun WorkoutSessionEntity.toBackup() = BackupWorkoutSession(
    id = id,
    startTime = startTime,
    endTime = endTime,
    durationSeconds = durationSeconds,
    name = name,
    notes = notes,
    planId = planId,
    metaPlanId = metaPlanId
)

private fun WorkoutSetEntity.toBackup() = BackupWorkoutSet(
    id = id,
    sessionId = sessionId,
    exerciseId = exerciseId,
    setNumber = setNumber,
    reps = reps,
    weightKg = weightKg,
    setType = setType,
    completedAt = completedAt,
    rpe = rpe,
    planTargetSnapshotId = planTargetSnapshotId,
    loadTopKg = loadTopKg,
    loadMidKg = loadMidKg,
    loadBottomKg = loadBottomKg,
    cardio = cardio,
    excludedFromExerciseHistory = excludedFromExerciseHistory
)

private fun TrainingPlanEntity.toBackup() = BackupTrainingPlan(
    id = id,
    name = name,
    createdAt = createdAt,
    category = category
)

private fun PlanExerciseEntity.toBackup() = BackupPlanExercise(
    id = id,
    planId = planId,
    exerciseId = exerciseId,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    targetSets = targetSets,
    targetReps = targetReps,
    targetWeightKg = targetWeightKg,
    progression = progression.toBackup(),
    setTargets = PlannedSets.decode(setTargetsJson),
    restSeconds = restSeconds,
    alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)
)

private fun ProgressionConfigColumns.toBackup() = BackupProgressionConfig(
    scheme = scheme,
    incrementValue = incrementValue,
    incrementUnit = incrementUnit,
    incrementKg = incrementKg,
    minReps = minReps,
    maxReps = maxReps,
    targetTotalReps = targetTotalReps,
    targetRpe = targetRpe,
    rpeTolerance = rpeTolerance,
    stallThreshold = stallThreshold,
    backoffPercent = backoffPercent,
    ruleRevision = ruleRevision,
    successThreshold = successThreshold
)

private fun ProgressionTargetColumns.toBackup() = BackupProgressionTarget(
    sets = sets,
    reps = reps,
    weightKg = weightKg
)

private fun WorkoutPlanTargetEntity.toBackup() = BackupWorkoutPlanTarget(
    id = id,
    sessionId = sessionId,
    planId = planId,
    exerciseId = exerciseId,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    target = target.toBackup(),
    progression = progression.toBackup(),
    restSeconds = restSeconds,
    replacementExerciseId = replacementExerciseId,
    replacementCountsForHistory = replacementCountsForHistory,
    alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)
)

private fun ProgressionSuggestionEntity.toBackup() = BackupProgressionSuggestion(
    id = id,
    sourceSessionId = sourceSessionId,
    sourceTargetSnapshotId = sourceTargetSnapshotId,
    planId = planId,
    exerciseId = exerciseId,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    sourceTarget = sourceTarget.toBackup(),
    sourceProgression = sourceProgression.toBackup(),
    outcomeType = outcomeType,
    reasonCode = reasonCode,
    reasonArguments = lifecycleJson.decodeFromString<Map<String, Double>>(reasonArgumentsJson).toSortedMap(),
    countedSetIds = lifecycleJson.decodeFromString<List<Long>>(countedSetIdsJson),
    streakEffect = streakEffect,
    suggestedTarget = suggestedTarget?.toBackup(),
    status = status,
    wasEdited = wasEdited,
    finalTarget = finalTarget?.toBackup(),
    createdAtEpochMillis = createdAtEpochMillis,
    decidedAtEpochMillis = decidedAtEpochMillis
)

private fun PersonalRecordEntity.toBackup() = BackupPersonalRecord(
    id = id,
    exerciseId = exerciseId,
    type = type,
    value = value,
    achievedAt = achievedAt
)

private fun MetaTrainingPlanEntity.toBackup() = BackupMetaTrainingPlan(
    id = id,
    name = name,
    createdAt = createdAt,
    programCycle = programCycle,
    programWeek = programWeek,
    programWeekStartedAt = programWeekStartedAt,
    programCycleStartedAt = programCycleStartedAt,
    category = category
)

private fun MetaPlanItemEntity.toBackup() = BackupMetaPlanItem(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    orderIndex = orderIndex
)

private fun MetaPlanSkipEntity.toBackup() = BackupMetaPlanSkip(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    skippedAt = skippedAt
)

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }

private val lifecycleJson = Json { ignoreUnknownKeys = false }
