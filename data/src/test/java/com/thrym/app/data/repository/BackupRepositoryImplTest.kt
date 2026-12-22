package com.thrym.app.data.repository

import android.net.Uri
import com.thrym.app.data.backup.BackupConcurrentModificationException
import com.thrym.app.data.backup.BackupDocumentIo
import com.thrym.app.data.backup.BackupHashMismatchException
import com.thrym.app.data.backup.BackupPayloadValidator
import com.thrym.app.data.backup.BackupSchemaTooNewException
import com.thrym.app.data.backup.RecoveryBackupStore
import com.thrym.app.data.backup.SafetyCopyFailedException
import com.thrym.app.data.backup.SafetyCopyUnavailableException
import com.thrym.app.data.backup.sha256Hex
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.dao.PersonalRecordDao
import com.thrym.app.data.local.dao.ProgressionDao
import com.thrym.app.data.local.dao.ReadinessDataDao
import com.thrym.shared.backup.BackupTrainingMax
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
import com.thrym.app.data.local.entity.ReadinessDataEntity
import com.thrym.app.data.local.entity.TrainingMaxEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.app.domain.util.AppLogger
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
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.importing.ForeignImport
import com.thrym.shared.importing.ForeignImportResult
import com.thrym.shared.importing.ForeignPlanImportReview
import com.thrym.shared.importing.ForeignPlanImportSession
import com.thrym.shared.importing.ForeignPlanImportTexts
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.store.DefaultExerciseCatalog
import com.thrym.shared.readinessdata.ReadinessCheckIn
import com.thrym.shared.readinessdata.ReadinessData
import com.thrym.shared.readinessdata.ReadinessDataCodec
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.readinessdata.SetIntentionRecord
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class BackupRepositoryImplTest {

    @Test
    fun `export serializes one snapshot transaction before writing the document`() {
        val harness = Harness()
        val exercise = ExerciseEntity(
            id = 1L,
            name = "Bankdruecken",
            primaryMuscleGroup = "BRUST",
            secondaryMuscleGroups = "TRIZEPS",
            category = "LANGHANTEL",
            isCustom = false,
            notes = "notiz",
            isArchived = false
        )
        val session = WorkoutSessionEntity(
            id = 10L,
            startTime = 1000L,
            endTime = 2000L,
            durationSeconds = 1L,
            name = "Push",
            notes = "notes",
            planId = 5L,
            metaPlanId = null
        )
        val sets = progressionSetEntities()
        val skip = MetaPlanSkipEntity(
            id = 30L,
            metaPlanId = 40L,
            trainingPlanId = 50L,
            skippedAt = 1500L
        )
        harness.stubSnapshotReads(
            exercise = exercise,
            session = session,
            sets = sets,
            trainingPlan = progressionPlanEntity(),
            planExercise = progressionPlanExerciseEntity().copy(restSeconds = 150),
            target = progressionTargetEntity().copy(restSeconds = 90),
            suggestion = progressionSuggestionEntity(),
            skip = skip
        )

        runBlocking { harness.repository.exportBackup(URI) }

        val written = harness.documentIo.writtenBytes ?: throw AssertionError("no document written")
        val payload = json.decodeFromString(BackupPayloadV1.serializer(), written.decodeToString())
        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, payload.schemaVersion)
        assertEquals(8.5, payload.workoutSets.single().rpe)
        assertEquals(30L, payload.workoutSets.single().planTargetSnapshotId)
        assertEquals("notiz", payload.exercises.single().notes)
        assertEquals("LINEAR", payload.planExercises.single().progression.scheme)
        assertEquals(150, payload.planExercises.single().restSeconds)
        assertEquals(90, payload.workoutPlanTargets.single().restSeconds)
        assertEquals(listOf(20L), payload.progressionSuggestions.single().countedSetIds)
        assertEquals(
            listOf("actualWorkSets", "targetSets"),
            payload.progressionSuggestions.single().reasonArguments.keys.toList()
        )
        assertEquals(1, payload.workoutPlanTargets.size)
        assertEquals(1, payload.progressionSuggestions.size)
        assertEquals(
            BackupMetaPlanSkip(id = 30L, metaPlanId = 40L, trainingPlanId = 50L, skippedAt = 1500L),
            payload.metaPlanSkips.single()
        )
        val txnEndIndex = harness.order.indexOf("txn-end")
        val writeIndex = harness.order.indexOf("write")
        assertTrue(
            "transaction must complete before the document write, saw $harness.order",
            txnEndIndex in 0 until writeIndex
        )
        assertEquals(1, harness.documentIo.writes)
    }

    @Test
    fun `verified export failure propagates without writing a document`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.documentIo.failWrite = IOException("disk full")

        assertThrows(IOException::class.java) {
            runBlocking { harness.repository.exportBackup(URI) }
        }

        assertNull(harness.documentIo.writtenBytes)
        assertTrue(harness.recoveryStore.saved.isEmpty())
    }

    @Test
    fun `preview of a backup from a newer schema fails with a clear error instead of a serialization exception`() {
        val harness = Harness()
        val newerJson = """
            {
              "formatVersion": 1,
              "schemaVersion": ${CURRENT_BACKUP_SCHEMA_VERSION + 1},
              "appVersion": "2.0",
              "exportedAtEpochMillis": 1000,
              "exercises": [
                {
                  "id": 1,
                  "name": "Bankdruecken",
                  "primaryMuscleGroup": "BRUST",
                  "secondaryMuscleGroups": "TRIZEPS",
                  "category": "LANGHANTEL",
                  "isCustom": false,
                  "notes": "",
                  "isArchived": false,
                  "someFutureField": true
                }
              ],
              "workoutSessions": [],
              "workoutSets": [],
              "trainingPlans": [],
              "planExercises": [],
              "personalRecords": [],
              "metaTrainingPlans": [],
              "metaPlanItems": [],
              "metaPlanSkips": [],
              "workoutPlanTargets": [],
              "progressionSuggestions": [],
              "anotherFutureField": "value"
            }
        """.trimIndent()
        harness.documentIo.bytes = newerJson.encodeToByteArray()

        val error = assertThrows(BackupSchemaTooNewException::class.java) {
            runBlocking { harness.repository.previewImport(URI) }
        }

        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION + 1, error.backupSchemaVersion)
        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, error.appSchemaVersion)
        assertTrue(error.message.orEmpty().contains("newer than this app", ignoreCase = true))
        assertTrue(harness.transactionRunner.events.isEmpty())
        coVerify(exactly = 0) { harness.exerciseDao.getAllExercisesList() }
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
    }

    @Test
    fun `legacy document without readiness or deload fields decodes to defaults`() {
        val legacy = """
            {
              "formatVersion": 1,
              "schemaVersion": 12,
              "appVersion": "1.0",
              "exportedAtEpochMillis": 42,
              "exercises": [],
              "workoutSessions": [
                {
                  "id": 10,
                  "startTime": 1000,
                  "endTime": 2000,
                  "durationSeconds": 1,
                  "name": "Push",
                  "notes": ""
                }
              ],
              "workoutSets": [],
              "trainingPlans": [],
              "planExercises": [],
              "personalRecords": [],
              "metaTrainingPlans": [],
              "metaPlanItems": [],
              "metaPlanSkips": [],
              "workoutPlanTargets": [],
              "progressionSuggestions": []
            }
        """.trimIndent()

        val decoded = json.decodeFromString(BackupPayloadV1.serializer(), legacy)

        // A pre-readiness backup has no key and must resolve to "no data" rather than a
        // guessed check-in, and a pre-deload session stays unknown instead of "not a deload".
        assertEquals(ReadinessData(), decoded.readinessData)
        assertNull(decoded.workoutSessions.single().isDeload)
    }

    @Test
    fun `current readiness document survives an export and import round trip`() {
        val stored = ReadinessData(
            checkIns = listOf(
                ReadinessCheckIn(
                    localDate = LocalDate(2026, 9, 11),
                    sleepQuality = 4,
                    energy = 3,
                    muscleSoreness = mapOf(MuscleGroup.BEINE to 5),
                    recordedAtEpochMillis = 1_757_500_000_000
                )
            ),
            setIntentions = listOf(
                SetIntentionRecord(
                    setId = 20L,
                    intention = SetIntention.PLANNED_FAILURE,
                    note = "geplant"
                )
            )
        )

        val exporter = Harness()
        exporter.readinessPayload = ReadinessDataCodec.encode(stored)
        exporter.stubSnapshotReads(
            exercise = ExerciseEntity(
                id = 1L,
                name = "Bankdruecken",
                primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "TRIZEPS",
                category = "LANGHANTEL",
                isCustom = false,
                notes = "",
                isArchived = false
            ),
            session = WorkoutSessionEntity(
                id = 10L,
                startTime = 1000L,
                endTime = 2000L,
                durationSeconds = 1L,
                name = "Push",
                notes = "",
                planId = null,
                metaPlanId = null
            ),
            sets = listOf(
                WorkoutSetEntity(
                    id = 20L,
                    sessionId = 10L,
                    exerciseId = 1L,
                    setNumber = 1,
                    reps = 8,
                    weightKg = 80.0,
                    setType = "NORMAL",
                    completedAt = 1200L
                )
            )
        )

        runBlocking { exporter.repository.exportBackup(URI) }
        val document = exporter.documentIo.writtenBytes ?: throw AssertionError("no document written")
        val exported = json.decodeFromString(BackupPayloadV1.serializer(), document.decodeToString())
        assertEquals(stored, exported.readinessData)

        val importer = Harness()
        importer.stubSnapshotReads()
        importer.stubMutations()
        importer.documentIo.bytes = document

        runBlocking { importer.repository.importBackup(URI, document.sha256Hex()) }

        val restored = ReadinessDataCodec.decode(
            importer.readinessPayload ?: throw AssertionError("no readiness row written")
        )
        assertEquals(stored, restored)
    }

    @Test
    fun `preview reads and validates without touching the database`() {
        val harness = Harness()
        val payload = validPayload()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), payload).encodeToByteArray()

        val preview = runBlocking { harness.repository.previewImport(URI) }

        assertTrue(preview.isValid)
        assertEquals(
            harness.documentIo.bytes.sha256Hex(),
            preview.sha256
        )
        assertEquals(1, preview.counts.exercises)
        assertEquals(1, preview.counts.workoutSessions)
        assertEquals(1, preview.counts.workoutSets)
        assertTrue(harness.transactionRunner.events.isEmpty())
        coVerify(exactly = 0) { harness.exerciseDao.getAllExercisesList() }
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
    }

    @Test
    fun `load distribution is exported and a contradicting one is dropped on import instead of failing`() {
        val harness = Harness()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(
                id = 1L, name = "Prime Press", primaryMuscleGroup = "BRUST", secondaryMuscleGroups = "",
                category = "MASCHINE", isCustom = true, loadDistribution = true
            ),
            sets = progressionSetEntities().map {
                it.copy(loadTopKg = 30.0, loadMidKg = 30.0, loadBottomKg = 20.0)
            }
        )
        runBlocking { harness.repository.exportBackup(URI) }
        val exported = json.decodeFromString(
            BackupPayloadV1.serializer(),
            requireNotNull(harness.documentIo.writtenBytes).decodeToString()
        )
        assertTrue(exported.exercises.single().loadDistribution)
        assertEquals(com.thrym.shared.workout.LoadParts(30.0, 30.0, 20.0), exported.workoutSets.single().loadParts())

        // 30 + 30 + 30 is not 80 kg: the preview stays valid and the import keeps the set without parts.
        val contradicting = validPayload().copy(
            schemaVersion = 17,
            workoutSets = validPayload().workoutSets.map {
                it.copy(isWarmup = null, setType = "NORMAL", loadTopKg = 30.0, loadMidKg = 30.0, loadBottomKg = 30.0)
            }
        )
        val importer = Harness()
        importer.stubSnapshotReads()
        importer.stubMutations()
        importer.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), contradicting).encodeToByteArray()

        val preview = runBlocking { importer.repository.previewImport(URI) }
        assertTrue(preview.validationErrors.joinToString(), preview.isValid)
        runBlocking { importer.repository.importBackup(URI, preview.sha256) }

        coVerify(exactly = 1) {
            importer.workoutSetDao.replaceAll(
                match { sets ->
                    sets.single().weightKg == 80.0 &&
                        sets.single().loadTopKg == null &&
                        sets.single().loadMidKg == null &&
                        sets.single().loadBottomKg == null
                }
            )
        }
    }

    @Test
    fun `preview and verified import preserve progression counts mapping and foreign key order`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val payload = validProgressionPayload()
        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            payload
        ).encodeToByteArray()

        val preview = runBlocking { harness.repository.previewImport(URI) }

        assertTrue(preview.isValid)
        assertEquals(1, preview.counts.workoutPlanTargets)
        assertEquals(1, preview.counts.progressionSuggestions)

        runBlocking { harness.repository.importBackup(URI, preview.sha256) }

        coVerifyOrder {
            harness.progressionDao.deleteAllSuggestions()
            harness.workoutSetDao.deleteAll()
            harness.progressionDao.deleteAllTargets()
            harness.progressionDao.replaceAllTargets(any())
            harness.workoutSetDao.replaceAll(any())
            harness.progressionDao.replaceAllSuggestions(any())
        }
        coVerify(exactly = 1) {
            harness.progressionDao.replaceAllSuggestions(
                match { suggestions ->
                    suggestions.single().reasonArgumentsJson ==
                        "{\"actualWorkSets\":3.0,\"targetSets\":3.0}" &&
                        suggestions.single().countedSetIdsJson == "[20,21,22]"
                }
            )
        }
    }

    @Test
    fun `progression validation failure performs no progression mutation`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val valid = validProgressionPayload()
        val invalid = valid.copy(
            progressionSuggestions = valid.progressionSuggestions.map {
                it.copy(countedSetIds = listOf(999L))
            }
        )
        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            invalid
        ).encodeToByteArray()

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex())
            }
        }

        coVerify(exactly = 0) { harness.progressionDao.deleteAllSuggestions() }
        coVerify(exactly = 0) { harness.progressionDao.deleteAllTargets() }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllTargets(any()) }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllSuggestions(any()) }
    }

    @Test
    fun `import saves recovery snapshot then runs guard before deletes in one transaction`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()
        val expectedSha256 = harness.documentIo.bytes.sha256Hex()

        runBlocking { harness.repository.importBackup(URI, expectedSha256) }

        assertEquals(1, harness.recoveryStore.saved.size)
        val events = harness.transactionRunner.events
        val firstDelete = events.indexOf("delete-records")
        val secondTxnStart = events.subList(0, firstDelete).lastIndexOf("txn-start")
        val secondTxnEnd = firstDelete + events.drop(firstDelete).indexOf("txn-end")
        val guardRead = events.subList(secondTxnStart, secondTxnEnd).indexOf("read-exercises")
        val delete = events.subList(secondTxnStart, secondTxnEnd).indexOf("delete-records")
        assertTrue("guard read must precede deletes", guardRead in 0 until delete)
        coVerify(exactly = 1) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 1) { harness.exerciseDao.replaceAll(any()) }
    }

    @Test
    fun `import writes training maxes after their exercises and replaces the old ones`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val payload = validPayload().copy(
            schemaVersion = 18,
            workoutSets = validPayload().workoutSets.map { it.copy(isWarmup = null, setType = "NORMAL") },
            trainingMaxes = listOf(BackupTrainingMax(id = 3L, exerciseId = 1L, valueKg = 102.5, recordedAt = 1500L))
        )
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), payload).encodeToByteArray()

        runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }

        coVerifyOrder {
            harness.trainingMaxDao.deleteAll()
            harness.exerciseDao.replaceAll(any())
            harness.trainingMaxDao.replaceAll(
                listOf(TrainingMaxEntity(id = 3L, exerciseId = 1L, valueKg = 102.5, recordedAt = 1500L))
            )
        }
    }

    @Test
    fun `export carries the exercise swap fields of schema 19`() {
        val harness = Harness()
        harness.stubSnapshotReads(
            planExercise = progressionPlanExerciseEntity().copy(alternativeExerciseIdsJson = "[2]"),
            target = progressionTargetEntity().copy(
                replacementExerciseId = 2L,
                replacementCountsForHistory = false,
                alternativeExerciseIdsJson = "[2]"
            ),
            sets = progressionSetEntities() + WorkoutSetEntity(
                id = 23L,
                sessionId = 10L,
                exerciseId = 2L,
                setNumber = 1,
                reps = 8,
                weightKg = 60.0,
                setType = "NORMAL",
                completedAt = 1300L,
                excludedFromExerciseHistory = true
            )
        )

        runBlocking { harness.repository.exportBackup(URI) }

        val document = requireNotNull(harness.documentIo.writtenBytes).decodeToString()
        val payload = json.decodeFromString(BackupPayloadV1.serializer(), document)
        assertEquals(listOf(2L), payload.planExercises.single().alternativeExerciseIds)
        val target = payload.workoutPlanTargets.single()
        assertEquals(2L, target.replacementExerciseId)
        assertEquals(false, target.replacementCountsForHistory)
        assertEquals(listOf(2L), target.alternativeExerciseIds)
        assertEquals(listOf(23L), payload.workoutSets.filter { it.excludedFromExerciseHistory }.map { it.id })
        assertEquals(1, Regex("excludedFromExerciseHistory").findAll(document).count())
    }

    @Test
    fun `import writes the exercise swap fields of schema 19 to Room`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val base = validProgressionPayload()
        val payload = base.copy(
            schemaVersion = 19,
            exercises = base.exercises + BackupExercise(
                id = 2L,
                name = "Schraegbankdruecken",
                primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "",
                category = "LANGHANTEL",
                isCustom = false
            ),
            workoutSets = base.workoutSets.map { it.copy(isWarmup = null, setType = "NORMAL") } + BackupWorkoutSet(
                id = 23L,
                sessionId = 10L,
                exerciseId = 2L,
                setNumber = 1,
                reps = 8,
                weightKg = 60.0,
                setType = "NORMAL",
                completedAt = 1300L,
                excludedFromExerciseHistory = true
            ),
            planExercises = base.planExercises.map { it.copy(alternativeExerciseIds = listOf(2L)) },
            workoutPlanTargets = base.workoutPlanTargets.map {
                it.copy(
                    replacementExerciseId = 2L,
                    replacementCountsForHistory = false,
                    alternativeExerciseIds = listOf(2L)
                )
            }
        )
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), payload).encodeToByteArray()

        val preview = runBlocking { harness.repository.previewImport(URI) }
        assertTrue(preview.validationErrors.joinToString(), preview.isValid)
        runBlocking { harness.repository.importBackup(URI, preview.sha256) }

        coVerify { harness.trainingPlanDao.replaceAllExercises(match { it.single().alternativeExerciseIdsJson == "[2]" }) }
        coVerify {
            harness.progressionDao.replaceAllTargets(
                match { t ->
                    t.single().replacementExerciseId == 2L &&
                        t.single().replacementCountsForHistory == false &&
                        t.single().alternativeExerciseIdsJson == "[2]"
                }
            )
        }
        coVerify {
            harness.workoutSetDao.replaceAll(
                match { s ->
                    s.single { it.id == 23L }.excludedFromExerciseHistory &&
                        s.filter { it.id != 23L }.none { it.excludedFromExerciseHistory }
                }
            )
        }
    }

    @Test
    fun `import deletes skips before referenced plans and inserts them after plans exist`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val payload = validPayload().copy(
            trainingPlans = listOf(
                BackupTrainingPlan(id = 5L, name = "Push", createdAt = 1000L)
            ),
            metaTrainingPlans = listOf(
                BackupMetaTrainingPlan(
                    id = 40L,
                    name = "Meta",
                    createdAt = 1000L
                )
            ),
            metaPlanItems = listOf(
                BackupMetaPlanItem(
                    id = 41L,
                    metaPlanId = 40L,
                    trainingPlanId = 5L,
                    orderIndex = 0
                )
            ),
            metaPlanSkips = listOf(
                BackupMetaPlanSkip(id = 42L, metaPlanId = 40L, trainingPlanId = 5L, skippedAt = 1500L)
            )
        )
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), payload).encodeToByteArray()

        runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }

        val events = harness.transactionRunner.events
        val deleteSkips = events.indexOf("delete-meta-skips")
        val deleteItems = events.indexOf("delete-meta-items")
        val deleteMetaPlans = events.indexOf("delete-meta-plans")
        val deletePlans = events.indexOf("delete-plans")
        assertTrue("skips must be deleted before meta plan items", deleteSkips in 0 until deleteItems)
        assertTrue("items must be deleted before meta plans", deleteItems in 0 until deleteMetaPlans)
        assertTrue("meta plans must be deleted before training plans", deleteMetaPlans in 0 until deletePlans)

        val insertPlans = events.indexOf("insert-plans")
        val insertMetaPlans = events.indexOf("insert-meta-plans")
        val insertSkips = events.indexOf("insert-meta-skips")
        assertTrue("plans must be inserted before skips", insertPlans in 0 until insertSkips)
        assertTrue("meta plans must be inserted before skips", insertMetaPlans in 0 until insertSkips)
        coVerify(exactly = 1) { harness.metaTrainingPlanDao.deleteAllMetaPlanSkips() }
        coVerify(exactly = 1) { harness.metaTrainingPlanDao.replaceAllMetaPlanSkips(any()) }
    }

    @Test
    fun `import repairs only e1RM records that older iOS builds stored by plain Epley`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val written = slot<List<PersonalRecordEntity>>()
        coEvery { harness.personalRecordDao.replaceAll(capture(written)) } answers {
            harness.events += "insert-records"
        }
        // Both exercises have 100 kg × 1 and 90 kg × 4. Older iOS builds rated the single at
        // 100 × (1 + 1/30) = 103.3 kg. Today it counts as 100 kg, so 90 × 4 = 102 kg is the best.
        val base = validPayload()
        val squat = base.exercises.single().copy(id = 2L, name = "Kniebeuge", primaryMuscleGroup = "BEINE")
        val sets = listOf(1L, 2L).flatMap { exerciseId ->
            listOf(1 to 100.0, 4 to 90.0).mapIndexed { index, (reps, weightKg) ->
                BackupWorkoutSet(
                    id = exerciseId * 10L + index,
                    sessionId = 10L,
                    exerciseId = exerciseId,
                    setNumber = index + 1,
                    reps = reps,
                    weightKg = weightKg,
                    isWarmup = false,
                    completedAt = 1200L + index * 300L
                )
            }
        }
        val legacyE1rm = PersonalRecordEntity(
            id = 30L,
            exerciseId = 1L,
            type = "MAX_E1RM",
            value = 100.0 * (1.0 + 1.0 / 30.0),
            achievedAt = 1200L
        )
        val maxWeight = PersonalRecordEntity(id = 31L, exerciseId = 1L, type = "MAX_WEIGHT", value = 100.0, achievedAt = 1200L)
        // Not a value of the old rule, e.g. from a set deleted later: it stays as it is.
        val otherE1rm = PersonalRecordEntity(id = 32L, exerciseId = 2L, type = "MAX_E1RM", value = 110.0, achievedAt = 1200L)
        val payload = base.copy(
            exercises = base.exercises + squat,
            workoutSets = sets,
            personalRecords = listOf(legacyE1rm, maxWeight, otherE1rm).map {
                BackupPersonalRecord(
                    id = it.id,
                    exerciseId = it.exerciseId,
                    type = it.type,
                    value = it.value,
                    achievedAt = it.achievedAt
                )
            }
        )
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), payload).encodeToByteArray()

        runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }

        val records = written.captured.associateBy { it.id }
        assertEquals(setOf(30L, 31L, 32L), records.keys)
        val repaired = records.getValue(30L)
        assertEquals(102.0, repaired.value, 1e-9)
        assertEquals(1500L, repaired.achievedAt)
        assertEquals(legacyE1rm.copy(value = repaired.value, achievedAt = 1500L), repaired)
        assertEquals(maxWeight, records.getValue(31L))
        assertEquals(otherE1rm, records.getValue(32L))
    }

    @Test
    fun `recovery snapshot failure produces zero deletes`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()
        harness.recoveryStore.failSave = IOException("no space")

        assertThrows(IOException::class.java) {
            runBlocking {
                harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex())
            }
        }

        assertTrue(harness.transactionRunner.events.none { it.startsWith("delete-") })
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 0) { harness.progressionDao.deleteAllSuggestions() }
        coVerify(exactly = 0) { harness.progressionDao.deleteAllTargets() }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllTargets(any()) }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllSuggestions(any()) }
        coVerify(exactly = 0) { harness.exerciseDao.replaceAll(any()) }
    }

    @Test
    fun `source hash change between preview and import is rejected without mutation`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val original = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()
        harness.documentIo.bytes = original
        val preview = runBlocking { harness.repository.previewImport(URI) }

        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            validPayload().copy(exportedAtEpochMillis = 999L)
        ).encodeToByteArray()

        val error = assertThrows(BackupHashMismatchException::class.java) {
            runBlocking { harness.repository.importBackup(URI, preview.sha256) }
        }

        assertEquals(preview.sha256, error.expectedSha256)
        assertTrue(harness.recoveryStore.saved.isEmpty())
        assertTrue(harness.transactionRunner.events.isEmpty())
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 0) { harness.progressionDao.deleteAllSuggestions() }
        coVerify(exactly = 0) { harness.progressionDao.deleteAllTargets() }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllTargets(any()) }
        coVerify(exactly = 0) { harness.progressionDao.replaceAllSuggestions(any()) }
    }

    @Test
    fun `repository serializes concurrent import calls`() {
        val harness = Harness(slowDocumentIo = true)
        harness.stubSnapshotReads()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()
        val expectedSha256 = harness.documentIo.bytes.sha256Hex()

        runBlocking {
            val jobs = List(5) {
                launch {
                    runCatching {
                        harness.repository.importBackup(URI, expectedSha256)
                    }
                }
            }
            jobs.forEach { it.join() }
        }

        assertEquals(1, harness.documentIo.maxActive.get())
    }

    @Test
    fun `restoring a damaged copy changes nothing`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()

        assertThrows(SafetyCopyUnavailableException::class.java) {
            runBlocking { harness.repository.restoreSafetyCopy(RecoveryBackup(1L, "gone", 1L)) }
        }

        assertTrue(harness.events.isEmpty())
        assertTrue(harness.recoveryStore.saved.isEmpty())
    }

    @Test
    fun `restore replaces the data with the chosen copy and never prunes it`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val copies = listOf("Älter", "Neuer").map { name ->
            val payload = validPayload()
            val bytes = json.encodeToString(
                BackupPayloadV1.serializer(),
                payload.copy(exercises = payload.exercises.map { it.copy(notes = name) })
            ).encodeToByteArray()
            runBlocking { harness.recoveryStore.save(bytes, SafetyCopyKind.DAILY, workoutCount = 1) }
        }
        val restored = slot<List<ExerciseEntity>>()
        coEvery { harness.exerciseDao.replaceAll(capture(restored)) } returns Unit

        var reported = 0
        harness.onImported = { reported++ }

        runBlocking { harness.repository.restoreSafetyCopy(copies.first()) }

        assertEquals("goes into the chosen folder like an import", 1, reported)
        assertEquals("Älter", restored.captured.first().notes)
        assertEquals(copies.first(), harness.recoveryStore.kept.last())
        assertEquals(SafetyCopyKind.BEFORE_CHANGE, harness.recoveryStore.metas.last().kind)
    }

    @Test
    fun `copy after a workout holds the current data and its number of workouts`() {
        val harness = Harness()
        harness.stubSnapshotReads(session = WorkoutSessionEntity(id = 10L, startTime = 1000L, endTime = 2000L, name = "Push"))

        val copy = runBlocking { harness.repository.saveSafetyCopy(SafetyCopyKind.DAILY) }

        assertEquals(SafetyCopyKind.DAILY, copy?.kind)
        assertEquals(1, copy?.workoutCount)
        val payload = json.decodeFromString(BackupPayloadV1.serializer(), harness.recoveryStore.saved.single().decodeToString())
        assertEquals(listOf("Push"), payload.workoutSessions.map { it.name })
    }

    @Test
    fun `an import is saved again with the new data and succeeds without that copy`() {
        mockkObject(AppLogger)
        every { AppLogger.e(any(), any(), any()) } returns Unit
        try {
            listOf(null, SafetyCopyKind.DAILY).forEach { failing ->
                val harness = Harness()
                harness.stubSnapshotReads(session = WorkoutSessionEntity(id = 10L, startTime = 1000L, endTime = 2000L, name = "Push"))
                harness.stubMutations()
                harness.recoveryStore.failSaveOf = failing
                harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()

                runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }

                assertEquals(
                    listOf(SafetyCopyKind.BEFORE_CHANGE, SafetyCopyKind.DAILY) - setOfNotNull(failing),
                    harness.recoveryStore.metas.map { it.kind }
                )
            }
        } finally {
            unmockkObject(AppLogger)
        }
    }

    @Test
    fun `an import is reported once the repository is free again, a failed one is not`() {
        val harness = Harness()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(
                id = 1L, name = "Bankdrücken (Langhantel)", primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "TRIZEPS", category = "LANGHANTEL", isCustom = false
            ),
            session = WorkoutSessionEntity(id = 10L, startTime = 1000L, endTime = 2000L, name = "Push")
        )
        harness.stubMutations()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()
        var reported = 0
        harness.onImported = {
            // Would wait for ever if the import still held the lock.
            runBlocking { withTimeout(2_000) { harness.repository.saveSafetyCopy(SafetyCopyKind.DAILY) } }
            reported++
        }

        runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }
        assertEquals(1, reported)

        runBlocking {
            val current = harness.repository.currentPayload()
            harness.repository.importMerged(current, current)
        }
        assertEquals(2, reported)

        assertThrows(BackupHashMismatchException::class.java) {
            runBlocking { harness.repository.importBackup(URI, "other") }
        }
        assertEquals(2, reported)
    }

    @Test
    fun `document for the automatic backup is the normal export, and none without a workout`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        assertNull(runBlocking { harness.repository.exportDocument() })

        harness.stubSnapshotReads(session = WorkoutSessionEntity(id = 10L, startTime = 1000L, endTime = 2000L, name = "Push"))
        val document = runBlocking { harness.repository.exportDocument() }!!

        harness.documentIo.bytes = document
        assertEquals(1, runBlocking { harness.repository.previewImport(URI) }.counts.workoutSessions)
    }

    @Test
    fun `without a workout there is no copy after a workout`() {
        val harness = Harness()
        harness.stubSnapshotReads()

        assertNull(runBlocking { harness.repository.saveSafetyCopy(SafetyCopyKind.DAILY) })
        assertTrue(harness.recoveryStore.saved.isEmpty())
    }

    @Test
    fun `reset without a safety copy deletes nothing`() {
        val harness = Harness()
        harness.stubSnapshotReads(session = WorkoutSessionEntity(id = 10L, startTime = 1000L, endTime = 2000L, name = "Push"))
        harness.stubMutations()
        harness.recoveryStore.failSave = IOException("No space left on device")

        assertThrows(SafetyCopyFailedException::class.java) {
            runBlocking { harness.repository.resetUserData() }
        }

        assertTrue(harness.events.none { it.startsWith("delete-") })
        coVerify(exactly = 0) { harness.trainingMaxDao.deleteAll() }
        coVerify(exactly = 0) { harness.readinessDataDao.deleteAll() }

        harness.recoveryStore.failSave = null
        runBlocking { harness.repository.resetUserData() }

        assertEquals(1, harness.recoveryStore.metas.single().workoutCount)
        assertEquals(SafetyCopyKind.BEFORE_CHANGE, harness.recoveryStore.metas.single().kind)
        coVerify(exactly = 1) { harness.workoutSessionDao.deleteAll() }
    }

    @Test
    fun `restore saves a fresh recovery snapshot before replacing current state`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        val recoveryBytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            validPayload()
        ).encodeToByteArray()
        runBlocking {
            val copy = harness.recoveryStore.save(recoveryBytes, SafetyCopyKind.BEFORE_CHANGE, workoutCount = 1)
            harness.repository.restoreSafetyCopy(copy)
        }

        assertEquals(2, harness.recoveryStore.saved.size)
        coVerify(exactly = 1) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 2) { harness.exerciseDao.getAllExercisesList() }
    }

    @Test
    fun `restore recovers exact edited progression state after importing another graph`() {
        val harness = Harness()
        val recoveryTarget = progressionTargetEntity()
        val recoverySuggestion = acceptedEditedProgressionSuggestionEntity()
        val recoverySets = progressionSetEntities()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(
                id = 1L,
                name = "Bankdruecken",
                primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "TRIZEPS",
                category = "LANGHANTEL",
                isCustom = false
            ),
            session = WorkoutSessionEntity(
                id = 10L,
                startTime = 1000L,
                endTime = 2000L,
                durationSeconds = 1L,
                name = "Push",
                notes = "",
                planId = 5L,
                metaPlanId = null
            ),
            sets = recoverySets,
            trainingPlan = progressionPlanEntity(),
            planExercise = progressionPlanExerciseEntity(),
            target = recoveryTarget,
            suggestion = recoverySuggestion
        )
        harness.stubMutations()
        harness.stubMutableProgressionState(
            sets = recoverySets,
            targets = listOf(recoveryTarget),
            suggestions = listOf(recoverySuggestion)
        )
        val importedPayload = validProgressionPayload()
        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            importedPayload
        ).encodeToByteArray()

        runBlocking {
            harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex())
        }

        val recovery = harness.recoveryStore.metas.single { it.kind == SafetyCopyKind.BEFORE_CHANGE }
        val recoveryPayload = json.decodeFromString(
            BackupPayloadV1.serializer(),
            harness.recoveryStore.saved.first().decodeToString()
        )
        assertEquals(BackupProgressionTarget(sets = 1, reps = 8, weightKg = 80.0), recoveryPayload.workoutPlanTargets.single().target)
        val savedSuggestion = recoveryPayload.progressionSuggestions.single()
        assertEquals("ACCEPTED", savedSuggestion.status)
        assertEquals(BackupProgressionTarget(sets = 1, reps = 8, weightKg = 82.5), savedSuggestion.suggestedTarget)
        assertEquals(BackupProgressionTarget(sets = 1, reps = 8, weightKg = 85.0), savedSuggestion.finalTarget)
        assertTrue(savedSuggestion.wasEdited)
        assertEquals(2300L, savedSuggestion.decidedAtEpochMillis)
        assertTrue(savedSuggestion.decidedAtEpochMillis!! >= savedSuggestion.createdAtEpochMillis)

        assertEquals(importedPayload.workoutPlanTargets.single().target.sets, harness.currentProgressionTargets.single().target.sets)
        assertEquals("PENDING", harness.currentProgressionSuggestions.single().status)
        assertEquals(3, harness.currentProgressionSets.size)

        runBlocking { harness.repository.restoreSafetyCopy(recovery) }

        assertEquals(listOf(recoveryTarget), harness.currentProgressionTargets)
        assertEquals(recoverySets, harness.currentProgressionSets)
        assertEquals(listOf(recoverySuggestion), harness.currentProgressionSuggestions)
        val restoredSuggestion = harness.currentProgressionSuggestions.single()
        assertEquals(ProgressionTargetColumns(sets = 1, reps = 8, weightKg = 85.0), restoredSuggestion.finalTarget)
        assertTrue(restoredSuggestion.wasEdited)
        assertEquals(2300L, restoredSuggestion.decidedAtEpochMillis)
        assertTrue(restoredSuggestion.decidedAtEpochMillis!! >= restoredSuggestion.createdAtEpochMillis)
        val fkCycle = listOf(
            "delete-suggestions",
            "delete-sets",
            "delete-targets",
            "insert-targets",
            "insert-sets",
            "insert-suggestions"
        )
        assertEquals(
            fkCycle + fkCycle,
            harness.events.filter { it in fkCycle }
        )
    }

    @Test
    fun `database change between recovery and guard snapshot aborts with zero deletes and removes recovery`() {
        val harness = Harness()
        var snapshotReadCount = 0
        val firstSnapshotExercise = ExerciseEntity(
            id = 1L,
            name = "Bankdruecken",
            primaryMuscleGroup = "BRUST",
            secondaryMuscleGroups = "TRIZEPS",
            category = "LANGHANTEL",
            isCustom = false
        )
        val secondSnapshotExercise = firstSnapshotExercise.copy(name = "Changed after snapshot")
        coEvery { harness.exerciseDao.getAllExercisesList() } answers {
            snapshotReadCount += 1
            if (snapshotReadCount == 1) {
                listOf(firstSnapshotExercise)
            } else {
                listOf(secondSnapshotExercise)
            }
        }
        coEvery { harness.workoutSessionDao.getAllSessionsList() } returns emptyList()
        coEvery { harness.workoutSetDao.getAllSetsList() } returns emptyList()
        coEvery { harness.trainingPlanDao.getAllPlansList() } returns emptyList()
        coEvery { harness.trainingPlanDao.getAllPlanExercisesList() } returns emptyList()
        coEvery { harness.personalRecordDao.getAllRecordsList() } returns emptyList()
        coEvery { harness.metaTrainingPlanDao.getAllMetaPlansList() } returns emptyList()
        coEvery { harness.metaTrainingPlanDao.getAllMetaPlanItemsList() } returns emptyList()
        coEvery { harness.metaTrainingPlanDao.getAllMetaPlanSkipsList() } returns emptyList()
        coEvery { harness.progressionDao.getAllTargets() } returns emptyList()
        coEvery { harness.progressionDao.getAllSuggestions() } returns emptyList()
        harness.stubMutations()
        harness.documentIo.bytes = json.encodeToString(BackupPayloadV1.serializer(), validPayload()).encodeToByteArray()

        val error = assertThrows(BackupConcurrentModificationException::class.java) {
            runBlocking { harness.repository.importBackup(URI, harness.documentIo.bytes.sha256Hex()) }
        }

        assertTrue(error.message.orEmpty().contains("no rows were deleted"))
        assertTrue(harness.transactionRunner.events.none { it.startsWith("delete-") })
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 0) { harness.exerciseDao.replaceAll(any()) }
        assertEquals(1, harness.recoveryStore.deleted.size)
        assertEquals(1, harness.recoveryStore.saved.size)
        assertEquals(
            harness.recoveryStore.saved.single().sha256Hex(),
            harness.recoveryStore.deleted.single().sha256
        )
        assertEquals(2, snapshotReadCount)
    }

    @Test
    fun `merged import from another app saves recovery then replaces everything with the merged graph`() {
        val harness = Harness()
        val bench = ExerciseEntity(
            id = 1L,
            name = "Bankdrücken (Langhantel)",
            primaryMuscleGroup = "BRUST",
            secondaryMuscleGroups = "TRIZEPS",
            category = "LANGHANTEL",
            isCustom = false
        )
        harness.stubSnapshotReads(exercise = bench)
        harness.stubMutations()
        val current = runBlocking { harness.repository.currentPayload() }
        val merged = current.copy(
            workoutSessions = listOf(
                BackupWorkoutSession(id = 1L, startTime = 1_000L, endTime = 61_000L, durationSeconds = 60L, name = "Liftin", notes = "")
            ),
            workoutSets = listOf(
                BackupWorkoutSet(
                    id = 1L, sessionId = 1L, exerciseId = 1L, setNumber = 1, reps = 5, weightKg = 80.0,
                    setType = "NORMAL", completedAt = 61_000L
                )
            )
        )
        val insertedSets = slot<List<WorkoutSetEntity>>()
        coEvery { harness.workoutSetDao.replaceAll(capture(insertedSets)) } returns Unit

        runBlocking { harness.repository.importMerged(current, merged) }

        assertEquals(1, harness.recoveryStore.saved.size)
        coVerify(exactly = 1) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 1) { harness.workoutSessionDao.replaceAll(any()) }
        assertEquals(listOf(80.0), insertedSets.captured.map { it.weightKg })
    }

    @Test
    fun `plan import from another app writes plans and meta plan in the one transaction`() {
        val harness = Harness()
        val bench = ExerciseEntity(
            id = 1L,
            name = "Bankdrücken (Langhantel)",
            primaryMuscleGroup = "BRUST",
            secondaryMuscleGroups = "TRIZEPS",
            category = "LANGHANTEL",
            isCustom = false
        )
        harness.stubSnapshotReads(exercise = bench)
        harness.stubMutations()
        val current = runBlocking { harness.repository.currentPayload() }
        val csv = """
            "Block · 4 Wochen";2026-01-05
            "Tag 1 · A"
            "1. Bankdrücken · Langhantel · Superset 1";"3 Sätze";"8 Wdh"
            "2. Jefferson Curl · Kurzhanteln · Superset 1";"3 Sätze";"1 Dropset";"10 Wdh"
            "Tag 2 · B"
            "1. Bankdrücken · Langhantel";"4 Sätze";"6-8 Wdh"
        """.trimIndent()
        val parsed = (ForeignImport.parse(csv.encodeToByteArray()) as ForeignImportResult.PlansSuccess).import
        val review = ForeignPlanImportReview(ForeignPlanImportSession(current, parsed))
        val merged = review.merge(ForeignPlanImportTexts("Tag"), nowMillis = 5_000L).payload
        val plans = slot<List<TrainingPlanEntity>>()
        val planExercises = slot<List<PlanExerciseEntity>>()
        val metaPlans = slot<List<MetaTrainingPlanEntity>>()
        val metaItems = slot<List<MetaPlanItemEntity>>()
        coEvery { harness.trainingPlanDao.replaceAllPlans(capture(plans)) } answers { harness.events += "plans" }
        coEvery { harness.trainingPlanDao.replaceAllExercises(capture(planExercises)) } returns Unit
        coEvery { harness.metaTrainingPlanDao.replaceAllMetaPlans(capture(metaPlans)) } returns Unit
        coEvery { harness.metaTrainingPlanDao.replaceAllItems(capture(metaItems)) } answers { harness.events += "meta-items" }

        runBlocking { harness.repository.importMerged(current, merged) }

        assertEquals(1, harness.recoveryStore.saved.size)
        assertEquals(listOf("Block · Tag 1: A", "Block · Tag 2: B"), plans.captured.map { it.name })
        assertEquals(listOf("Block"), metaPlans.captured.map { it.name })
        assertEquals(plans.captured.map { it.id }, metaItems.captured.sortedBy { it.orderIndex }.map { it.trainingPlanId })
        assertEquals(listOf(3, 3, 4), planExercises.captured.map { it.targetSets })
        assertEquals(listOf(8, 10, 6), planExercises.captured.map { it.targetReps })
        assertEquals(listOf(1, 1, null), planExercises.captured.map { it.supersetGroupId })
        val events = harness.transactionRunner.events
        val start = events.subList(0, events.indexOf("plans")).lastIndexOf("txn-start")
        val end = start + events.drop(start).indexOf("txn-end")
        assertTrue(events.indexOf("plans") in start..end)
        assertTrue(events.indexOf("meta-items") in start..end)
    }

    @Test
    fun `merged import is refused without any write when the data changed since the preview`() {
        val harness = Harness()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(
                id = 1L,
                name = "Kreuzheben",
                primaryMuscleGroup = "RUECKEN",
                secondaryMuscleGroups = "",
                category = "LANGHANTEL",
                isCustom = false
            )
        )
        harness.stubMutations()
        val current = runBlocking { harness.repository.currentPayload() }
        val stale = current.copy(exercises = current.exercises.map { it.copy(notes = "old") })

        assertThrows(BackupConcurrentModificationException::class.java) {
            runBlocking { harness.repository.importMerged(stale, current) }
        }

        assertTrue(harness.recoveryStore.saved.isEmpty())
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
        coVerify(exactly = 0) { harness.exerciseDao.replaceAll(any()) }
    }

    @Test
    fun `import and reset make new sets ask again for the highest counted set id`() {
        val harness = Harness()
        harness.stubSnapshotReads()
        harness.stubMutations()
        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            validProgressionPayload()
        ).encodeToByteArray()
        coEvery { harness.progressionDao.getCountedSetIdsJson() } returns emptyList()
        runBlocking {
            assertEquals(0L, harness.highestCountedSetId.get())

            coEvery { harness.progressionDao.getCountedSetIdsJson() } returns listOf("[20,21,22]")
            harness.repository.importBackup(URI, harness.repository.previewImport(URI).sha256)
            assertEquals(22L, harness.highestCountedSetId.get())

            coEvery { harness.progressionDao.getCountedSetIdsJson() } returns emptyList()
            harness.repository.resetUserData()
            assertEquals(0L, harness.highestCountedSetId.get())
        }
    }

    @Test
    fun `reset deletes user data and custom exercises in one transaction without wiping the catalog`() {
        val harness = Harness()
        harness.stubMutations()

        runBlocking { harness.repository.resetUserData() }

        coVerify(exactly = 1) { harness.personalRecordDao.deleteAll() }
        coVerify(exactly = 1) { harness.workoutSetDao.deleteAll() }
        coVerify(exactly = 1) { harness.progressionDao.deleteAllSuggestions() }
        coVerify(exactly = 1) { harness.progressionDao.deleteAllTargets() }
        coVerify(exactly = 1) { harness.metaTrainingPlanDao.deleteAllMetaPlanSkips() }
        coVerify(exactly = 1) { harness.metaTrainingPlanDao.deleteAllMetaPlanItems() }
        coVerify(exactly = 1) { harness.trainingPlanDao.deleteAllPlanExercises() }
        coVerify(exactly = 1) { harness.workoutSessionDao.deleteAll() }
        coVerify(exactly = 1) { harness.metaTrainingPlanDao.deleteAllMetaPlans() }
        coVerify(exactly = 1) { harness.trainingPlanDao.deleteAllPlans() }
        // Built-in exercises stay, so no cascade would clear their training maxes.
        coVerify(exactly = 1) { harness.trainingMaxDao.deleteAll() }
        coVerify(exactly = 1) { harness.exerciseDao.deleteAllCustomExercises() }
        coVerify(exactly = 1) { harness.exerciseDao.clearAllLoadDistribution() }
        coVerify(exactly = 0) { harness.exerciseDao.deleteAll() }
        val events = harness.transactionRunner.events
        assertEquals("txn-start", events.first())
        assertEquals("txn-end", events.last())
        assertTrue("delete-custom-exercises" in events)
        assertTrue("clear-load-distribution" in events)
        coVerifyOrder {
            harness.progressionDao.deleteAllSuggestions()
            harness.workoutSetDao.deleteAll()
            harness.progressionDao.deleteAllTargets()
        }
    }

    @Test
    fun `reset brings back a built-in the catalog upgrade skipped for a custom exercise of its name`() {
        val harness = Harness()
        harness.stubMutations()
        // State after deleteAllCustomExercises: the custom "Pallof Press" was the reason the
        // catalog upgrade skipped the built-in, so only the other built-ins remain.
        val remaining = DefaultExerciseCatalog.exercises().filterNot { it.name == "Pallof Press" }
        coEvery { harness.exerciseDao.getAllExercisesList() } answers {
            harness.events += "read-exercises"
            remaining.map { it.toEntityForTest() }
        }
        val inserted = mutableListOf<ExerciseEntity>()
        coEvery { harness.exerciseDao.insert(capture(inserted)) } answers {
            harness.events += "insert-exercise"
            1L
        }

        runBlocking { harness.repository.resetUserData() }

        assertEquals(
            listOf(ExerciseEntity(0L, "Pallof Press", "CORE", "", "KABEL", isCustom = false)),
            inserted,
        )
        val events = harness.transactionRunner.events
        assertTrue(events.indexOf("delete-custom-exercises") < events.indexOf("insert-exercise"))
        assertEquals("txn-end", events.last())
    }

    @Test
    fun `reset inserts nothing when every built-in is present`() {
        val harness = Harness()
        harness.stubMutations()
        coEvery { harness.exerciseDao.getAllExercisesList() } answers {
            DefaultExerciseCatalog.exercises().map { it.toEntityForTest() }
        }

        runBlocking { harness.repository.resetUserData() }

        coVerify(exactly = 0) { harness.exerciseDao.insert(any()) }
    }

    private fun BackupExercise.toEntityForTest() = ExerciseEntity(
        id = id,
        name = name,
        primaryMuscleGroup = primaryMuscleGroup,
        secondaryMuscleGroups = secondaryMuscleGroups,
        category = category,
        isCustom = isCustom,
        notes = notes,
        isArchived = isArchived,
    )

    /**
     * The rows of a device that gave the id of a deleted counted set (20) to a new set, which
     * could happen after an import on a new device.
     */
    @Test
    fun `export whose counted set id belongs to another set can be imported again`() {
        val harness = Harness()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(1L, "Bankdruecken", "BRUST", "TRIZEPS", "LANGHANTEL", false),
            session = WorkoutSessionEntity(
                id = 10L, startTime = 1000L, endTime = 2000L, durationSeconds = 1L, name = "Push",
                notes = "", planId = 5L, metaPlanId = null
            ),
            sets = listOf(progressionSetEntities().single().copy(planTargetSnapshotId = null, completedAt = 1900L)),
            trainingPlan = progressionPlanEntity(),
            planExercise = progressionPlanExerciseEntity(),
            target = progressionTargetEntity(),
            suggestion = acceptedEditedProgressionSuggestionEntity()
        )
        runBlocking { harness.repository.exportBackup(URI) }
        harness.documentIo.bytes = requireNotNull(harness.documentIo.writtenBytes)

        val preview = runBlocking { harness.repository.previewImport(URI) }

        assertEquals(emptyList<String>(), preview.validationErrors)
    }

    @Test
    fun `a stored decision dated before its suggestion is exported and backed up as valid`() {
        // Older versions stored the bare clock time, which can lie before the creation.
        val harness = Harness()
        val suggestion = acceptedEditedProgressionSuggestionEntity()
        harness.stubSnapshotReads(
            exercise = ExerciseEntity(1L, "Bankdruecken", "BRUST", "TRIZEPS", "LANGHANTEL", false),
            session = WorkoutSessionEntity(
                id = 10L, startTime = 1000L, endTime = 2000L, durationSeconds = 1L, name = "Push",
                notes = "", planId = 5L, metaPlanId = null
            ),
            sets = progressionSetEntities(),
            trainingPlan = progressionPlanEntity(),
            planExercise = progressionPlanExerciseEntity(),
            target = progressionTargetEntity(),
            suggestion = suggestion.copy(decidedAtEpochMillis = suggestion.createdAtEpochMillis - 1_000L)
        )

        val exported = runBlocking { harness.repository.currentPayload() }

        assertEquals(suggestion.createdAtEpochMillis, exported.progressionSuggestions.single().decidedAtEpochMillis)
        assertEquals(
            emptyList<String>(),
            BackupPayloadValidator.validate(exported, CURRENT_BACKUP_SCHEMA_VERSION).errors
        )
    }

    @Test
    fun `a backup with a decision dated before its suggestion can be imported`() {
        val harness = Harness()
        val valid = validProgressionPayload()
        val suggestion = valid.progressionSuggestions.single()
        harness.documentIo.bytes = json.encodeToString(
            BackupPayloadV1.serializer(),
            valid.copy(
                progressionSuggestions = listOf(
                    suggestion.copy(
                        status = "REJECTED",
                        decidedAtEpochMillis = suggestion.createdAtEpochMillis - 1_000L
                    )
                )
            )
        ).encodeToByteArray()

        val preview = runBlocking { harness.repository.previewImport(URI) }

        assertEquals(emptyList<String>(), preview.validationErrors)
    }

    private fun validPayload(): BackupPayloadV1 = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = 11,
        appVersion = "1.0",
        exportedAtEpochMillis = 42L,
        exercises = listOf(
            BackupExercise(
                id = 1L,
                name = "Bankdruecken",
                primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "TRIZEPS",
                category = "LANGHANTEL",
                isCustom = false
            )
        ),
        workoutSessions = listOf(
            BackupWorkoutSession(
                id = 10L,
                startTime = 1000L,
                endTime = 2000L,
                durationSeconds = 1L,
                name = "Push",
                notes = ""
            )
        ),
        workoutSets = listOf(
            BackupWorkoutSet(
                id = 20L,
                sessionId = 10L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 8,
                weightKg = 80.0,
                isWarmup = false,
                completedAt = 1200L,
                rpe = 8.5
            )
        ),
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = emptyList(),
        metaTrainingPlans = emptyList(),
        metaPlanItems = emptyList(),
        metaPlanSkips = emptyList()
    )

    private fun validProgressionPayload(): BackupPayloadV1 {
        val progression = backupProgressionConfig()
        val target = BackupProgressionTarget(sets = 3, reps = 8, weightKg = 80.0)
        return validPayload().copy(
            workoutSessions = listOf(
                BackupWorkoutSession(
                    id = 10L,
                    startTime = 1000L,
                    endTime = 2000L,
                    durationSeconds = 1L,
                    name = "Push",
                    notes = "",
                    planId = 5L
                )
            ),
            workoutSets = listOf(20L, 21L, 22L).mapIndexed { index, id ->
                BackupWorkoutSet(
                    id = id,
                    sessionId = 10L,
                    exerciseId = 1L,
                    setNumber = index + 1,
                    reps = 8,
                    weightKg = 80.0,
                    isWarmup = false,
                    completedAt = 1200L + index,
                    rpe = 8.5,
                    planTargetSnapshotId = 30L
                )
            },
            trainingPlans = listOf(BackupTrainingPlan(id = 5L, name = "Push", createdAt = 1000L)),
            planExercises = listOf(
                BackupPlanExercise(
                    id = 15L,
                    planId = 5L,
                    exerciseId = 1L,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 8,
                    targetWeightKg = 80.0,
                    progression = progression
                )
            ),
            workoutPlanTargets = listOf(
                BackupWorkoutPlanTarget(
                    id = 30L,
                    sessionId = 10L,
                    planId = 5L,
                    exerciseId = 1L,
                    orderIndex = 0,
                    target = target,
                    progression = progression
                )
            ),
            progressionSuggestions = listOf(
                BackupProgressionSuggestion(
                    id = 40L,
                    sourceSessionId = 10L,
                    sourceTargetSnapshotId = 30L,
                    planId = 5L,
                    exerciseId = 1L,
                    orderIndex = 0,
                    sourceTarget = target,
                    sourceProgression = progression,
                    outcomeType = "PROPOSE_CHANGE",
                    reasonCode = "LOAD_ADVANCED",
                    reasonArguments = linkedMapOf("targetSets" to 3.0, "actualWorkSets" to 3.0),
                    countedSetIds = listOf(20L, 21L, 22L),
                    streakEffect = "INCREMENT",
                    suggestedTarget = target.copy(weightKg = 82.5),
                    status = "PENDING",
                    createdAtEpochMillis = 2200L
                )
            )
        )
    }

    private fun backupProgressionConfig() = BackupProgressionConfig(
        scheme = "LINEAR",
        incrementValue = 2.5,
        incrementUnit = "METRIC",
        incrementKg = 2.5,
        stallThreshold = 2,
        backoffPercent = 10.0,
        ruleRevision = 1
    )

    private fun progressionConfigColumns() = ProgressionConfigColumns(
        scheme = "LINEAR",
        incrementValue = 2.5,
        incrementUnit = "METRIC",
        incrementKg = 2.5,
        stallThreshold = 2,
        backoffPercent = 10.0,
        ruleRevision = 1
    )

    private fun progressionPlanEntity() = TrainingPlanEntity(
        id = 5L,
        name = "Push",
        createdAt = 1000L
    )

    private fun progressionPlanExerciseEntity() = PlanExerciseEntity(
        id = 15L,
        planId = 5L,
        exerciseId = 1L,
        orderIndex = 0,
        targetSets = 1,
        targetReps = 8,
        targetWeightKg = 80.0,
        progression = progressionConfigColumns()
    )

    private fun progressionTargetEntity() = WorkoutPlanTargetEntity(
        id = 30L,
        sessionId = 10L,
        planId = 5L,
        exerciseId = 1L,
        orderIndex = 0,
        supersetGroupId = null,
        target = ProgressionTargetColumns(sets = 1, reps = 8, weightKg = 80.0),
        progression = progressionConfigColumns()
    )

    private fun progressionSuggestionEntity() = ProgressionSuggestionEntity(
        id = 40L,
        sourceSessionId = 10L,
        sourceTargetSnapshotId = 30L,
        planId = 5L,
        exerciseId = 1L,
        orderIndex = 0,
        supersetGroupId = null,
        sourceTarget = ProgressionTargetColumns(sets = 1, reps = 8, weightKg = 80.0),
        sourceProgression = progressionConfigColumns(),
        outcomeType = "PROPOSE_CHANGE",
        reasonCode = "LOAD_ADVANCED",
        reasonArgumentsJson = "{\"actualWorkSets\":1.0,\"targetSets\":1.0}",
        countedSetIdsJson = "[20]",
        streakEffect = "INCREMENT",
        suggestedTarget = ProgressionTargetColumns(sets = 1, reps = 8, weightKg = 82.5),
        status = "PENDING",
        wasEdited = false,
        finalTarget = null,
        createdAtEpochMillis = 2200L,
        decidedAtEpochMillis = null
    )

    private fun acceptedEditedProgressionSuggestionEntity() = progressionSuggestionEntity().copy(
        status = "ACCEPTED",
        wasEdited = true,
        finalTarget = ProgressionTargetColumns(sets = 1, reps = 8, weightKg = 85.0),
        decidedAtEpochMillis = 2300L
    )

    private fun progressionSetEntities() = listOf(
        WorkoutSetEntity(
            id = 20L,
            sessionId = 10L,
            exerciseId = 1L,
            setNumber = 1,
            reps = 8,
            weightKg = 80.0,
            setType = "NORMAL",
            completedAt = 1200L,
            rpe = 8.5,
            planTargetSnapshotId = 30L
        )
    )

    private class Harness(
        slowDocumentIo: Boolean = false
    ) {
        var onImported: () -> Unit = {}
        val events = mutableListOf<String>()
        val order = mutableListOf<String>()
        val transactionRunner = FakeTransactionRunner(events, order)
        val documentIo = FakeDocumentIo().apply {
            readDelayMillis = if (slowDocumentIo) 20 else 0
            orderRef = this@Harness.order
        }
        val recoveryStore = FakeRecoveryStore()
        val exerciseDao = mockk<ExerciseDao>(relaxed = true)
        val workoutSessionDao = mockk<WorkoutSessionDao>(relaxed = true)
        val workoutSetDao = mockk<WorkoutSetDao>(relaxed = true)
        val trainingPlanDao = mockk<TrainingPlanDao>(relaxed = true)
        val metaTrainingPlanDao = mockk<MetaTrainingPlanDao>(relaxed = true)
        val personalRecordDao = mockk<PersonalRecordDao>(relaxed = true)
        val progressionDao = mockk<ProgressionDao>(relaxed = true)
        val readinessDataDao = mockk<ReadinessDataDao>(relaxed = true)
        val trainingMaxDao = mockk<TrainingMaxDao>(relaxed = true)

        /** Raw readiness row; `null` mirrors "no row yet" and decodes to the empty document. */
        var readinessPayload: String? = null
        var currentProgressionSets = emptyList<WorkoutSetEntity>()
            private set
        var currentProgressionTargets = emptyList<WorkoutPlanTargetEntity>()
            private set
        var currentProgressionSuggestions = emptyList<ProgressionSuggestionEntity>()
            private set
        val highestCountedSetId = HighestCountedSetId(progressionDao)
        val repository = BackupRepositoryImpl(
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
            buildInfo = BuildInfo(versionName = "1.0", versionCode = 1),
            highestCountedSetId = highestCountedSetId,
            onImported = { onImported() }
        )

        init {
            // A relaxed mock would answer "" here, which is malformed JSON. Be explicit
            // so export/import guard snapshots see the real "missing row" contract.
            coEvery { readinessDataDao.getPayload() } answers { readinessPayload }
            coEvery { readinessDataDao.upsert(any()) } answers {
                readinessPayload = firstArg<ReadinessDataEntity>().payload
            }
        }

        fun stubSnapshotReads(
            exercise: ExerciseEntity? = null,
            session: WorkoutSessionEntity? = null,
            set: WorkoutSetEntity? = null,
            sets: List<WorkoutSetEntity> = listOfNotNull(set),
            trainingPlan: TrainingPlanEntity? = null,
            planExercise: PlanExerciseEntity? = null,
            target: WorkoutPlanTargetEntity? = null,
            suggestion: ProgressionSuggestionEntity? = null,
            skip: MetaPlanSkipEntity? = null
        ) {
            coEvery { exerciseDao.getAllExercisesList() } answers {
                events += "read-exercises"
                listOfNotNull(exercise)
            }
            coEvery { workoutSessionDao.getAllSessionsList() } answers {
                events += "read-sessions"
                listOfNotNull(session)
            }
            coEvery { workoutSetDao.getAllSetsList() } answers {
                events += "read-sets"
                sets
            }
            coEvery { trainingPlanDao.getAllPlansList() } answers {
                events += "read-plans"
                listOfNotNull(trainingPlan)
            }
            coEvery { trainingPlanDao.getAllPlanExercisesList() } answers {
                events += "read-plan-exercises"
                listOfNotNull(planExercise)
            }
            coEvery { personalRecordDao.getAllRecordsList() } answers {
                events += "read-records"
                emptyList()
            }
            coEvery { metaTrainingPlanDao.getAllMetaPlansList() } answers {
                events += "read-meta-plans"
                emptyList()
            }
            coEvery { metaTrainingPlanDao.getAllMetaPlanItemsList() } answers {
                events += "read-meta-items"
                emptyList()
            }
            coEvery { metaTrainingPlanDao.getAllMetaPlanSkipsList() } answers {
                events += "read-meta-skips"
                listOfNotNull(skip)
            }
            coEvery { progressionDao.getAllTargets() } answers {
                events += "read-targets"
                listOfNotNull(target)
            }
            coEvery { progressionDao.getAllSuggestions() } answers {
                events += "read-suggestions"
                listOfNotNull(suggestion)
            }
        }

        fun stubMutations() {
            coEvery { progressionDao.deleteAllSuggestions() } answers {
                events += "delete-suggestions"
            }
            coEvery { personalRecordDao.deleteAll() } answers {
                events += "delete-records"
            }
            coEvery { workoutSetDao.deleteAll() } answers {
                events += "delete-sets"
            }
            coEvery { progressionDao.deleteAllTargets() } answers {
                events += "delete-targets"
            }
            coEvery { metaTrainingPlanDao.deleteAllMetaPlanItems() } answers {
                events += "delete-meta-items"
            }
            coEvery { metaTrainingPlanDao.deleteAllMetaPlanSkips() } answers {
                events += "delete-meta-skips"
            }
            coEvery { trainingPlanDao.deleteAllPlanExercises() } answers {
                events += "delete-plan-exercises"
            }
            coEvery { workoutSessionDao.deleteAll() } answers {
                events += "delete-sessions"
            }
            coEvery { metaTrainingPlanDao.deleteAllMetaPlans() } answers {
                events += "delete-meta-plans"
            }
            coEvery { trainingPlanDao.deleteAllPlans() } answers {
                events += "delete-plans"
            }
            coEvery { exerciseDao.deleteAll() } answers {
                events += "delete-exercises"
            }
            coEvery { exerciseDao.deleteAllCustomExercises() } answers {
                events += "delete-custom-exercises"
            }
            coEvery { exerciseDao.clearAllLoadDistribution() } answers {
                events += "clear-load-distribution"
            }
            coEvery { exerciseDao.replaceAll(any()) } answers {
                events += "insert-exercises"
            }
            coEvery { trainingPlanDao.replaceAllPlans(any()) } answers {
                events += "insert-plans"
            }
            coEvery { metaTrainingPlanDao.replaceAllMetaPlans(any()) } answers {
                events += "insert-meta-plans"
            }
            coEvery { metaTrainingPlanDao.replaceAllMetaPlanSkips(any()) } answers {
                events += "insert-meta-skips"
            }
            coEvery { metaTrainingPlanDao.replaceAllItems(any()) } answers {
                events += "insert-meta-items"
            }
            coEvery { progressionDao.replaceAllTargets(any()) } answers {
                events += "insert-targets"
            }
            coEvery { workoutSetDao.replaceAll(any()) } answers {
                events += "insert-sets"
            }
            coEvery { progressionDao.replaceAllSuggestions(any()) } answers {
                events += "insert-suggestions"
            }
        }

        fun stubMutableProgressionState(
            sets: List<WorkoutSetEntity>,
            targets: List<WorkoutPlanTargetEntity>,
            suggestions: List<ProgressionSuggestionEntity>
        ) {
            currentProgressionSets = sets
            currentProgressionTargets = targets
            currentProgressionSuggestions = suggestions
            coEvery { workoutSetDao.getAllSetsList() } answers {
                events += "read-sets"
                currentProgressionSets
            }
            coEvery { progressionDao.getAllTargets() } answers {
                events += "read-targets"
                currentProgressionTargets
            }
            coEvery { progressionDao.getAllSuggestions() } answers {
                events += "read-suggestions"
                currentProgressionSuggestions
            }
            coEvery { progressionDao.deleteAllSuggestions() } answers {
                events += "delete-suggestions"
                currentProgressionSuggestions = emptyList()
            }
            coEvery { workoutSetDao.deleteAll() } answers {
                events += "delete-sets"
                currentProgressionSets = emptyList()
            }
            coEvery { progressionDao.deleteAllTargets() } answers {
                events += "delete-targets"
                currentProgressionTargets = emptyList()
            }
            coEvery { progressionDao.replaceAllTargets(any()) } answers {
                events += "insert-targets"
                currentProgressionTargets = firstArg()
            }
            coEvery { workoutSetDao.replaceAll(any()) } answers {
                events += "insert-sets"
                currentProgressionSets = firstArg()
            }
            coEvery { progressionDao.replaceAllSuggestions(any()) } answers {
                events += "insert-suggestions"
                currentProgressionSuggestions = firstArg()
            }
        }
    }

    private class FakeTransactionRunner(
        val events: MutableList<String>,
        private val order: MutableList<String>
    ) : TransactionRunner {
        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            events += "txn-start"
            order += "txn-start"
            val result = block()
            events += "txn-end"
            order += "txn-end"
            return result
        }
    }

    private open class FakeDocumentIo : BackupDocumentIo {
        lateinit var orderRef: MutableList<String>
        var bytes: ByteArray = ByteArray(0)
        var writtenBytes: ByteArray? = null
        var failWrite: Throwable? = null
        var writes = 0
        var readDelayMillis = 0L
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        override suspend fun writeVerified(uri: Uri, bytes: ByteArray) {
            failWrite?.let { throw it }
            writtenBytes = bytes
            writes += 1
            orderRef += "write"
        }

        override suspend fun readBytes(uri: Uri): ByteArray {
            val current = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, current) }
            if (readDelayMillis > 0) delay(readDelayMillis)
            active.decrementAndGet()
            orderRef += "read"
            return bytes
        }
    }

    private class FakeRecoveryStore : RecoveryBackupStore {
        var failSave: Throwable? = null
        var failSaveOf: SafetyCopyKind? = null
        val saved = mutableListOf<ByteArray>()
        val deleted = mutableListOf<RecoveryBackup>()
        val metas = mutableListOf<RecoveryBackup>()
        val kept = mutableListOf<RecoveryBackup?>()

        override suspend fun list(): List<RecoveryBackup> = metas.reversed()

        override suspend fun save(
            bytes: ByteArray,
            kind: SafetyCopyKind,
            workoutCount: Int,
            keep: RecoveryBackup?
        ): RecoveryBackup {
            failSave?.let { throw it }
            if (kind == failSaveOf) throw IOException("No space left on device")
            saved += bytes
            val meta = RecoveryBackup(
                timestampMillis = saved.size.toLong(),
                sha256 = bytes.sha256Hex(),
                sizeBytes = bytes.size.toLong(),
                kind = kind,
                workoutCount = workoutCount
            )
            metas += meta
            kept += keep
            return meta
        }

        override suspend fun load(backup: RecoveryBackup): ByteArray =
            saved.firstOrNull { it.sha256Hex() == backup.sha256 } ?: throw SafetyCopyUnavailableException()

        override suspend fun keepAsBeforeChange(backup: RecoveryBackup) = Unit

        override suspend fun delete(backup: RecoveryBackup) {
            deleted += backup
            metas -= backup
        }
    }

    private companion object {
        val URI = mockk<Uri>()
        val json = Json {
            prettyPrint = true
            encodeDefaults = true
        }
    }
}
