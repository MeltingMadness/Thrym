package com.thrym.app.data.repository

import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.PersonalRecordDao
import com.thrym.app.data.local.dao.ProgressionDao
import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.dao.WorkoutSessionDao
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.PersonalRecordEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.domain.model.PreviousSessionScope
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.ReadinessRepository
import com.thrym.app.domain.util.WorkoutCalculations
import com.thrym.shared.plans.AlternativeExerciseIds
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

class WorkoutRepositoryImplTest {

    private val sessionDao: WorkoutSessionDao = mockk()
    private val setDao: WorkoutSetDao = mockk(relaxed = true)
    private val personalRecordDao: PersonalRecordDao = mockk(relaxed = true)
    private val trainingPlanDao: TrainingPlanDao = mockk(relaxed = true)
    private val progressionDao: ProgressionDao = mockk(relaxed = true)
    private val transactionRunner = object : TransactionRunner {
        override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    }
    private val repository = WorkoutRepositoryImpl(
        sessionDao,
        setDao,
        personalRecordDao,
        trainingPlanDao,
        progressionDao,
        transactionRunner
    )

    @Test
    fun `startWorkout returns existing active session id and does not insert`() = runTest {
        coEvery { sessionDao.getActiveSession() } returns WorkoutSessionEntity(
            id = 42L,
            startTime = 1_700_000_000_000,
            name = "Laufendes Training"
        )
        coEvery { sessionDao.insert(any()) } returns 99L

        val result = repository.startWorkout("Neues Training")

        assertEquals(42L, result)
        coVerify(exactly = 0) { sessionDao.insert(any()) }
    }

    @Test
    fun `startWorkout inserts new session when no active session exists`() = runTest {
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L

        val result = repository.startWorkout("Neues Training")

        assertEquals(99L, result)
        coVerify(exactly = 1) {
            sessionDao.insert(match { entity -> entity.name == "Neues Training" })
        }
    }

    @Test
    fun `startWorkout captures an active deload mode as the session context`() = runTest {
        val deloadRepository = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            transactionRunner
        ) { DeloadMode.HALVE_SET_VOLUME }
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L

        deloadRepository.startWorkout("Deload")

        coVerify(exactly = 1) { sessionDao.insert(match { it.isDeload == true }) }
    }

    @Test
    fun `startWorkout records an explicit non-deload session without an active deload mode`() = runTest {
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L

        repository.startWorkout("Normal")

        coVerify(exactly = 1) { sessionDao.insert(match { it.isDeload == false }) }
    }

    @Test
    fun `getPreviousSessionDataForExercises returns empty map for empty exercise ids`() = runTest {
        val result = repository.getPreviousSessionDataForExercises(
            currentSessionId = 1L,
            exerciseIds = emptyList(),
            scope = PreviousSessionScope.Global
        )

        assertEquals(emptyMap<Long, com.thrym.app.domain.model.PreviousExerciseSession>(), result)
        coVerify(exactly = 0) { setDao.getMostRecentCompletedSetsForExercises(any(), any()) }
    }

    @Test
    fun `getPreviousSessionDataForExercises maps session and last work set`() = runTest {
        val currentSessionId = 1L
        val exerciseId = 11L
        val previousSessionId = 42L

        coEvery {
            setDao.getMostRecentCompletedSetsForExercises(currentSessionId, listOf(exerciseId))
        } returns listOf(
            WorkoutSetEntity(
                id = 100L,
                sessionId = previousSessionId,
                exerciseId = exerciseId,
                setNumber = 1,
                reps = 10,
                weightKg = 30.0,
                setType = "WARMUP",
                completedAt = 1_000L
            ),
            WorkoutSetEntity(
                id = 101L,
                sessionId = previousSessionId,
                exerciseId = exerciseId,
                setNumber = 2,
                reps = 6,
                weightKg = 80.0,
                setType = "NORMAL",
                completedAt = 2_000L
            )
        )
        coEvery { sessionDao.getSessionsByIds(listOf(previousSessionId)) } returns listOf(
            WorkoutSessionEntity(
                id = previousSessionId,
                startTime = 1_700_000_000_000,
                endTime = 1_700_000_300_000
            )
        )

        val result = repository.getPreviousSessionDataForExercises(
            currentSessionId = currentSessionId,
            exerciseIds = listOf(exerciseId),
            scope = PreviousSessionScope.Global
        )

        val previous = result[exerciseId]
        assertEquals(1, result.size)
        assertEquals(previousSessionId, previous?.sessionId)
        assertEquals(80.0, previous?.lastWorkSetWeightKg ?: 0.0, 0.01)
        assertEquals(2, previous?.sets?.size)
    }

    @Test
    fun `getPreviousSessionDataForExercises uses plan scoped query when plan id is provided`() = runTest {
        val currentSessionId = 1L
        val exerciseId = 11L
        val planId = 55L
        val previousSessionId = 42L

        coEvery {
            setDao.getMostRecentCompletedSetsForPlanExercises(currentSessionId, listOf(exerciseId), planId)
        } returns listOf(
            WorkoutSetEntity(
                id = 101L,
                sessionId = previousSessionId,
                exerciseId = exerciseId,
                setNumber = 1,
                reps = 6,
                weightKg = 80.0,
                setType = "NORMAL",
                completedAt = 2_000L
            )
        )
        coEvery { sessionDao.getSessionsByIds(listOf(previousSessionId)) } returns listOf(
            WorkoutSessionEntity(
                id = previousSessionId,
                startTime = 1_700_000_000_000,
                endTime = 1_700_000_300_000,
                planId = planId
            )
        )

        val result = repository.getPreviousSessionDataForExercises(
            currentSessionId = currentSessionId,
            exerciseIds = listOf(exerciseId),
            scope = PreviousSessionScope.SharedPlan(planId)
        )

        assertEquals(previousSessionId, result[exerciseId]?.sessionId)
        coVerify(exactly = 1) {
            setDao.getMostRecentCompletedSetsForPlanExercises(currentSessionId, listOf(exerciseId), planId)
        }
        coVerify(exactly = 0) {
            setDao.getMostRecentCompletedSetsForExercises(any(), any())
        }
    }

    @Test
    fun `planned workout snapshots every plan position including duplicate exercises`() = runTest {
        val insertedTargets = slot<List<WorkoutPlanTargetEntity>>()
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L
        coEvery { trainingPlanDao.getPlanById(3L) } returns TrainingPlanEntity(
            id = 3L,
            name = "Two squats",
            createdAt = 1_700_000_000_000
        )
        coEvery { trainingPlanDao.getExercisesForPlan(3L) } returns listOf(
            PlanExerciseEntity(
                id = 11L,
                planId = 3L,
                exerciseId = 7L,
                orderIndex = 0,
                targetWeightKg = 100.0,
                restSeconds = 150
            ),
            PlanExerciseEntity(
                id = 12L,
                planId = 3L,
                exerciseId = 7L,
                orderIndex = 1,
                targetWeightKg = 80.0
            )
        )
        coEvery { progressionDao.insertTargets(capture(insertedTargets)) } returns listOf(101L, 102L)

        val sessionId = repository.startWorkout("Two squats", planId = 3L, metaPlanId = null)

        assertEquals(2, insertedTargets.captured.size)
        assertEquals(listOf(0, 1), insertedTargets.captured.map { it.orderIndex })
        assertEquals(listOf(100.0, 80.0), insertedTargets.captured.map { it.target.weightKg })
        // The plan's own rest time is frozen with the snapshot; null keeps the global setting.
        assertEquals(listOf(150, null), insertedTargets.captured.map { it.restSeconds })
        assertTrue(insertedTargets.captured.all { it.sessionId == sessionId && it.planId == 3L })
    }

    @Test
    fun `free workout creates no plan target snapshots`() = runTest {
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L

        repository.startWorkout("Free", planId = null, metaPlanId = null)

        coVerify(exactly = 0) { progressionDao.insertTargets(any()) }
    }

    @Test
    fun `getPreviousSessionDataForExercises dispatches normal plan scope to context query`() = runTest {
        repository.getPreviousSessionDataForExercises(
            currentSessionId = 99L,
            exerciseIds = listOf(7L),
            scope = PreviousSessionScope.NormalPlan(3L)
        )

        coVerify {
            setDao.getMostRecentCompletedSetsForNormalPlanExercises(99L, listOf(7L), 3L)
        }
    }

    @Test
    fun `getPreviousSessionDataForExercises dispatches meta plan scope to context query`() = runTest {
        repository.getPreviousSessionDataForExercises(
            currentSessionId = 99L,
            exerciseIds = listOf(7L),
            scope = PreviousSessionScope.MetaPlan(3L, 8L)
        )

        coVerify {
            setDao.getMostRecentCompletedSetsForMetaPlanExercises(99L, listOf(7L), 3L, 8L)
        }
    }

    @Test
    fun `getPreviousSessionDataForExercises dispatches shared plan scope to plan query`() = runTest {
        repository.getPreviousSessionDataForExercises(
            currentSessionId = 99L,
            exerciseIds = listOf(7L),
            scope = PreviousSessionScope.SharedPlan(3L)
        )

        coVerify {
            setDao.getMostRecentCompletedSetsForPlanExercises(99L, listOf(7L), 3L)
        }
    }

    @Test
    fun `deleteSession lowers personal record to remaining set after deletion`() = runTest {
        val sessionId = 5L
        val exerciseId = 1L
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns listOf(exerciseId)
        coEvery { sessionDao.deleteSession(sessionId) } returns Unit
        // After the session (and its 120kg PR set) is deleted, only an 80kg set remains.
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 2L,
                exerciseId = exerciseId,
                setNumber = 1,
                reps = 5,
                weightKg = 80.0,
                setType = "NORMAL",
                completedAt = 1_000L
            )
        )
        // The remaining set belongs to a completed session and therefore counts for records.
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_WEIGHT.name) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_REPS.name) } returns null
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_E1RM.name) } returns null
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_VOLUME.name) } returns null

        repository.deleteSession(sessionId)

        // The stale 120kg MAX_WEIGHT record (id 9) is updated in place to the new 80kg max.
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.id == 9L && it.type == RecordType.MAX_WEIGHT.name && it.value == 80.0 }
            )
        }
    }

    @Test
    fun `deleteSession baut Rekorde ohne Saetze auf, die nicht zum Uebungsverlauf zaehlen`() = runTest {
        val sessionId = 5L
        val exerciseId = 1L
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns listOf(exerciseId)
        coEvery { sessionDao.deleteSession(sessionId) } returns Unit
        // The mock bypasses the SQL filter: the repository must drop the excluded set itself.
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns listOf(
            WorkoutSetEntity(
                id = 1L, sessionId = 2L, exerciseId = exerciseId, setNumber = 1, reps = 5,
                weightKg = 80.0, setType = "NORMAL", completedAt = 1_000L
            ),
            WorkoutSetEntity(
                id = 2L, sessionId = 3L, exerciseId = exerciseId, setNumber = 1, reps = 5,
                weightKg = 120.0, setType = "NORMAL", completedAt = 2_000L,
                excludedFromExerciseHistory = true
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L, 3L)
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_WEIGHT.name) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_REPS.name) } returns null
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_E1RM.name) } returns null
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_VOLUME.name) } returns null

        repository.deleteSession(sessionId)

        coVerify(exactly = 1) {
            personalRecordDao.insert(match { it.id == 9L && it.type == RecordType.MAX_WEIGHT.name && it.value == 80.0 })
        }
        coVerify(exactly = 0) { personalRecordDao.insert(match { it.value == 120.0 }) }
        coVerify { personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name && it.value == 400.0 }) }
    }

    @Test
    fun `deleteSession entfernt auch die Absichten der geloeschten Saetze`() = runTest {
        val readiness = mockk<ReadinessRepository>(relaxed = true)
        val repo = WorkoutRepositoryImpl(
            sessionDao, setDao, personalRecordDao, trainingPlanDao, progressionDao, transactionRunner,
            readinessRepository = readiness
        )
        val stored = storedSet()
        coEvery { setDao.getExerciseIdsForSession(stored.sessionId) } returns emptyList()
        coEvery { setDao.getSetsForSessionList(stored.sessionId) } returns listOf(stored)
        coEvery { sessionDao.deleteSession(stored.sessionId) } returns Unit

        repo.deleteSession(stored.sessionId)

        coVerify(exactly = 1) { readiness.pruneSetIntentions(listOf(stored.id)) }
    }

    /** 0.3 + 0.2 + 0.1 is 0.6, the other way round it is 0.6000000000000001 like in the iOS store. */
    @Test
    fun `das Volumen wird in der Reihenfolge der Saetze summiert`() = runTest {
        coEvery { setDao.getExerciseIdsForSession(9L) } returns listOf(1L)
        coEvery { sessionDao.deleteSession(9L) } returns Unit
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(3L, 2L, 1L).map {
            storedSet().copy(id = it, exerciseId = 1L, reps = 1, weightKg = listOf(0.1, 0.2, 0.3)[it.toInt() - 1])
        }
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)
        coEvery { personalRecordDao.getRecord(any(), any()) } returns null

        repository.deleteSession(9L)

        coVerify {
            personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name && it.value == 0.1 + 0.2 + 0.3 })
        }
    }

    @Test
    fun `restoreSet bringt einen importierten Satz mit RPE 0 und ohne Wiederholungen zurueck`() = runTest {
        stubSwap()
        val imported = storedSet().copy(id = 0L, planTargetSnapshotId = null, rpe = 0.0, reps = 0).toDomain()
        repository.restoreSet(imported)

        coVerify(exactly = 1) { setDao.insert(match { it.rpe == 0.0 && it.reps == 0 }) }
        assertFailsWith<IllegalArgumentException> { repository.addSet(imported.copy(rpe = null)) }
    }

    @Test
    fun `bei gleichem Wert zaehlt der spaetere Satz und das spaetere Training als Rekord`() = runTest {
        fun set(id: Long, session: Long, completedAt: Long) =
            storedSet().copy(id = id, sessionId = session, reps = 5, weightKg = 80.0, completedAt = completedAt)
        coEvery { setDao.getExerciseIdsForSession(9L) } returns listOf(1L)
        coEvery { sessionDao.deleteSession(9L) } returns Unit
        // Session 3 was started later but holds the older sets: the clock went back in between.
        coEvery { setDao.getSetsForExerciseList(1L) } returns
            listOf(set(1L, 2L, 5_000L), set(2L, 3L, 1_000L))
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L, 3L)
        coEvery { personalRecordDao.getRecord(any(), any()) } returns null

        repository.deleteSession(9L)

        coVerify { personalRecordDao.insert(match { it.type == RecordType.MAX_WEIGHT.name && it.achievedAt == 5_000L }) }
        coVerify { personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name && it.achievedAt == 1_000L }) }
    }

    @Test
    fun `deleteSession removes personal record when no sets remain for exercise`() = runTest {
        val sessionId = 5L
        val exerciseId = 1L
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns listOf(exerciseId)
        coEvery { sessionDao.deleteSession(sessionId) } returns Unit
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns emptyList()
        coEvery { personalRecordDao.getRecord(exerciseId, any()) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)

        repository.deleteSession(sessionId)

        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_WEIGHT.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_REPS.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_E1RM.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_VOLUME.name) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
    }

    @Test
    fun `deleteSession does not touch personal records for unaffected exercises`() = runTest {
        val sessionId = 5L
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns emptyList()
        coEvery { sessionDao.deleteSession(sessionId) } returns Unit

        repository.deleteSession(sessionId)

        coVerify(exactly = 0) { personalRecordDao.getRecord(any(), any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `updateSet lowers MAX_WEIGHT personal record after lowering the set`() = runTest {
        val set = WorkoutSetEntity(
            id = 10L,
            sessionId = 2L,
            exerciseId = 1L,
            setNumber = 1,
            reps = 5,
            weightKg = 60.0,
            setType = "NORMAL",
            completedAt = 1_000L
        )
        coEvery { setDao.getSetById(10L) } returns set
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(set)
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)
        coEvery { personalRecordDao.getRecord(1L, RecordType.MAX_WEIGHT.name) } returns
            PersonalRecordEntity(id = 9L, exerciseId = 1L, type = RecordType.MAX_WEIGHT.name, value = 100.0, achievedAt = 500L)

        repository.updateSet(set.toDomain())

        coVerify(exactly = 1) { setDao.update(match { it.weightKg == 60.0 }) }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.id == 9L && it.type == RecordType.MAX_WEIGHT.name && it.value == 60.0 }
            )
        }
    }

    @Test
    fun `deleteSet rebuilds MAX_WEIGHT personal record from remaining sets after delete`() = runTest {
        val setId = 10L
        val exerciseId = 1L
        coEvery { setDao.getSetById(setId) } returns storedSet().copy(
            id = setId,
            exerciseId = exerciseId,
            planTargetSnapshotId = null
        )
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns listOf(
            WorkoutSetEntity(
                id = 11L,
                sessionId = 2L,
                exerciseId = exerciseId,
                setNumber = 1,
                reps = 5,
                weightKg = 80.0,
                setType = "NORMAL",
                completedAt = 1_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)
        coEvery { personalRecordDao.getRecord(exerciseId, RecordType.MAX_WEIGHT.name) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)

        repository.deleteSet(setId)

        coVerifyOrder {
            setDao.getSetById(setId)
            setDao.deleteSet(setId)
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.id == 9L && it.type == RecordType.MAX_WEIGHT.name && it.value == 80.0 }
            )
        }
    }

    @Test
    fun `deleteSet removes personal records when it was the only work set`() = runTest {
        val setId = 10L
        val exerciseId = 1L
        coEvery { setDao.getSetById(setId) } returns storedSet().copy(
            id = setId,
            exerciseId = exerciseId,
            planTargetSnapshotId = null
        )
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns emptyList()
        coEvery { personalRecordDao.getRecord(exerciseId, any()) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)

        repository.deleteSet(setId)

        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_WEIGHT.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_REPS.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_E1RM.name) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_VOLUME.name) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
    }

    @Test
    fun `deleteSet does nothing when the set no longer exists`() = runTest {
        coEvery { setDao.getSetById(10L) } returns null

        repository.deleteSet(10L)

        coVerify(exactly = 0) { setDao.deleteSet(10L) }
        coVerify(exactly = 0) { personalRecordDao.getRecord(any(), any()) }
    }

    @Test
    fun `updateSet runs update and record rebuild through one transaction`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner
        )
        val set = WorkoutSetEntity(
            id = 10L,
            sessionId = 2L,
            exerciseId = 1L,
            setNumber = 1,
            reps = 5,
            weightKg = 60.0,
            setType = "NORMAL",
            completedAt = 1_000L
        )
        coEvery { setDao.getSetById(10L) } returns set
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(set)
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)

        repo.updateSet(set.toDomain())

        assertEquals(1, runner.invocations)
        coVerify(exactly = 1) { setDao.update(any()) }
        coVerify(atLeast = 1) { personalRecordDao.insert(any()) }
    }

    @Test
    fun `deleteSession runs session delete and record rebuild through one transaction`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner
        )
        val sessionId = 5L
        val exerciseId = 1L
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns listOf(exerciseId)
        coEvery { sessionDao.deleteSession(sessionId) } returns Unit
        coEvery { setDao.getSetsForExerciseList(exerciseId) } returns emptyList()
        coEvery { personalRecordDao.getRecord(exerciseId, any()) } returns
            PersonalRecordEntity(id = 9L, exerciseId = exerciseId, type = RecordType.MAX_WEIGHT.name, value = 120.0, achievedAt = 500L)

        repo.deleteSession(sessionId)

        assertEquals(1, runner.invocations)
        coVerify(exactly = 1) { sessionDao.deleteSession(sessionId) }
        coVerify { personalRecordDao.deleteRecord(exerciseId, RecordType.MAX_WEIGHT.name) }
    }

    @Test
    fun `updateSet propagates errors thrown inside the transaction block`() = runTest {
        val boom = IllegalStateException("DB boom")
        val set = WorkoutSetEntity(
            id = 10L,
            sessionId = 2L,
            exerciseId = 1L,
            setNumber = 1,
            reps = 5,
            weightKg = 60.0,
            setType = "NORMAL",
            completedAt = 1_000L
        )
        coEvery { setDao.getSetById(10L) } returns set
        coEvery { setDao.update(any()) } throws boom

        try {
            repository.updateSet(set.toDomain())
            fail("Expected updateSet to propagate the DAO failure")
        } catch (e: IllegalStateException) {
            assertEquals(boom, e)
        }

        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
    }

    @Test
    fun `addSet rekalkuliert alle vier PR-Typen exakt in einer Transaktion`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner
        )
        val newSet = WorkoutSet(
            sessionId = 3L,
            exerciseId = 1L,
            setNumber = 1,
            reps = 8,
            weightKg = 100.0,
            setType = SetType.NORMAL,
            completedAt = LocalDateTime.of(2026, 8, 6, 12, 0)
        )
        // After the insert, the rebuild reads exactly these sets (existing 80x5 + the new 100x8).
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 5,
                weightKg = 80.0,
                setType = "NORMAL",
                completedAt = 1_000L
            ),
            WorkoutSetEntity(
                id = 2L,
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 8,
                weightKg = 100.0,
                setType = "NORMAL",
                completedAt = 2_000L
            )
        )
        // Both sessions are completed, so all sets are eligible for personal records.
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L, 3L)

        repo.addSet(newSet)

        assertEquals(1, runner.invocations)
        coVerify(exactly = 1) {
            setDao.insert(match { !it.isWarmup && it.weightKg == 100.0 && it.exerciseId == 1L })
        }
        coVerifyOrder {
            setDao.insert(any())
            setDao.getSetsForExerciseList(1L)
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_WEIGHT.name &&
                        it.value == 100.0 &&
                        it.achievedAt == 2_000L
                }
            )
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_REPS.name &&
                        it.value == 8.0 &&
                        it.achievedAt == 2_000L
                }
            )
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_E1RM.name &&
                        it.value == WorkoutCalculations.calculateE1RM(100.0, 8) &&
                        it.achievedAt == 2_000L
                }
            )
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_VOLUME.name &&
                        it.value == 800.0 &&
                        it.achievedAt == 2_000L
                }
            )
        }
    }

    @Test
    fun `addSet setzt MAX_E1RM bei 1 Wiederholung auf das Gewicht`() = runTest {
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 1,
                weightKg = 120.0,
                setType = "NORMAL",
                completedAt = 1_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)

        repository.addSet(
            WorkoutSet(
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 1,
                weightKg = 120.0,
                setType = SetType.NORMAL
            )
        )

        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.type == RecordType.MAX_E1RM.name && it.value == 120.0 }
            )
        }
    }

    @Test
    fun `addSet behandelt Warmup-Satz ohne PR-Rekalkulation`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner
        )

        repo.addSet(
            WorkoutSet(
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 10,
                weightKg = 50.0,
                setType = SetType.WARMUP
            )
        )

        assertEquals(1, runner.invocations)
        coVerify(exactly = 1) { setDao.insert(match { it.isWarmup }) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.getRecord(any(), any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `aktive Session zaehlt fuer Einzel-Rekorde aber nicht fuer MAX_VOLUME`() = runTest {
        // Session 3L is still active (endTime null): its heavy set counts for the per-set
        // records (weight/reps/E1RM are live achievements) but must never set the
        // per-session MAX_VOLUME record.
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 10,
                weightKg = 120.0,
                setType = "NORMAL",
                completedAt = 2_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns emptyList()

        repository.addSet(
            WorkoutSet(
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 2,
                reps = 10,
                weightKg = 120.0,
                setType = SetType.NORMAL
            )
        )

        // Per-set records derive from the active session's set ...
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.type == RecordType.MAX_WEIGHT.name && it.value == 120.0 }
            )
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.type == RecordType.MAX_REPS.name && it.value == 10.0 }
            )
        }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match { it.type == RecordType.MAX_E1RM.name }
            )
        }
        // ... but the volume record requires a completed session.
        coVerify(exactly = 0) {
            personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name })
        }
    }

    @Test
    fun `addSet uebernimmt MAX_VOLUME nur aus abgeschlossener Session`() = runTest {
        // Completed session 2L holds 5x100 = 500 volume; active session 3L holds 10x100 = 1000.
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 5,
                weightKg = 100.0,
                setType = "NORMAL",
                completedAt = 1_000L
            ),
            WorkoutSetEntity(
                id = 2L,
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 10,
                weightKg = 100.0,
                setType = "NORMAL",
                completedAt = 2_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)

        repository.addSet(
            WorkoutSet(
                sessionId = 3L,
                exerciseId = 1L,
                setNumber = 2,
                reps = 10,
                weightKg = 100.0,
                setType = SetType.NORMAL
            )
        )

        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_VOLUME.name &&
                        it.value == 500.0 &&
                        it.achievedAt == 1_000L
                }
            )
        }
    }

    @Test
    fun `Wert 0 wird als kein Rekord behandelt und raeumt bestehenden Rekord`() = runTest {
        // A zero-weight work set produces 0.0 volume - must clear instead of "Rekord: 0,0 kg".
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 10,
                weightKg = 0.0,
                setType = "NORMAL",
                completedAt = 1_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)
        coEvery { personalRecordDao.getRecord(1L, RecordType.MAX_VOLUME.name) } returns
            PersonalRecordEntity(
                id = 9L,
                exerciseId = 1L,
                type = RecordType.MAX_VOLUME.name,
                value = 500.0,
                achievedAt = 500L
            )

        repository.addSet(
            WorkoutSet(
                sessionId = 2L,
                exerciseId = 1L,
                setNumber = 2,
                reps = 10,
                weightKg = 0.0,
                setType = SetType.NORMAL
            )
        )

        coVerify { personalRecordDao.deleteRecord(1L, RecordType.MAX_VOLUME.name) }
        coVerify(exactly = 0) {
            personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name })
        }
    }

    @Test
    fun `finishWorkout rechnet Rekorde nach Session-Abschluss neu`() = runTest {
        val finishedSessionId = 2L
        coEvery { sessionDao.getSessionById(finishedSessionId) } returns activeSession(finishedSessionId)
        coEvery { sessionDao.update(any()) } returns Unit
        coEvery { setDao.getExerciseIdsForSession(finishedSessionId) } returns listOf(1L)
        // After finishing, the session is completed: its sets become eligible for records.
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(
            WorkoutSetEntity(
                id = 1L,
                sessionId = finishedSessionId,
                exerciseId = 1L,
                setNumber = 1,
                reps = 8,
                weightKg = 100.0,
                setType = "NORMAL",
                completedAt = 1_000L
            )
        )
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(finishedSessionId)

        repository.finishWorkout(finishedSessionId)

        coVerify(exactly = 1) { sessionDao.update(match { it.endTime != null }) }
        coVerify(exactly = 1) {
            personalRecordDao.insert(
                match {
                    it.type == RecordType.MAX_VOLUME.name &&
                        it.value == 800.0 &&
                        it.achievedAt == 1_000L
                }
            )
        }
    }

    /** SQLite before 3.32 (Android 8 to 11) binds at most 999 values per statement. */
    @Test
    fun `Rekorde einer Uebung mit 1000 Trainings brauchen keine Liste von Session-IDs`() = runTest {
        val sets = (1L..1_000L).map { storedSet().copy(id = it, sessionId = it) }
        coEvery { setDao.getSetById(1L) } returns sets.first()
        coEvery { setDao.getSetsForExerciseList(7L) } returns sets
        coEvery { setDao.getCompletedSessionIdsForExercise(7L) } returns sets.map { it.sessionId }
        coEvery { sessionDao.getSessionById(1L) } returns completedSession(1L)
        coEvery { personalRecordDao.getRecord(any(), any()) } returns null
        coEvery { sessionDao.getSessionsByIds(any()) } answers {
            check(firstArg<List<Long>>().size <= 999) { "too many SQL variables" }
            emptyList()
        }

        repository.updateCompletedSet(sets.first().toDomain().copy(reps = 6))

        coVerify(exactly = 1) {
            personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name && it.value == 800.0 })
        }
    }

    @Test
    fun `finishWorkout ist transaktional und idempotent`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner
        )
        val sessionId = 12L
        val active = activeSession(sessionId)
        val completed = completedSession(sessionId)
        coEvery { sessionDao.getSessionById(sessionId) } returnsMany listOf(active, completed)
        coEvery { sessionDao.update(any()) } returns Unit
        coEvery { setDao.getExerciseIdsForSession(sessionId) } returns listOf(1L)
        coEvery { setDao.getSetsForExerciseList(1L) } returns emptyList()

        repo.finishWorkout(sessionId)
        repo.finishWorkout(sessionId)

        assertEquals(2, runner.invocations)
        coVerify(exactly = 1) { sessionDao.update(any()) }
        coVerify(exactly = 1) { setDao.getExerciseIdsForSession(sessionId) }
        coVerify(exactly = 1) { setDao.getSetsForExerciseList(1L) }
    }

    @Test
    fun `finishWorkout meldet ein beendetes Training genau einmal und erst nach dem Speichern`() = runTest {
        val runner = TrackingTransactionRunner()
        val committedAtCall = mutableListOf<Int>()
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            runner,
            onWorkoutFinished = { committedAtCall += runner.completed }
        )
        coEvery { sessionDao.getSessionById(12L) } returnsMany listOf(activeSession(12L), completedSession(12L), null)
        coEvery { sessionDao.update(any()) } returns Unit
        coEvery { setDao.getExerciseIdsForSession(12L) } returns emptyList()

        repeat(3) { repo.finishWorkout(12L) }

        assertEquals(listOf(1), committedAtCall)
    }

    @Test
    fun `addSet weist nicht endliche oder ungueltige RPE-Werte vor Insert zurueck`() = runTest {
        val invalidValues = listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.0, 10.5)

        invalidValues.forEach { rpe ->
            try {
                repository.addSet(
                    WorkoutSet(
                        sessionId = 3L,
                        exerciseId = 1L,
                        setNumber = 1,
                        reps = 8,
                        weightKg = 100.0,
                        setType = SetType.NORMAL,
                        rpe = rpe
                    )
                )
                fail("Expected invalid RPE $rpe to be rejected")
            } catch (_: IllegalArgumentException) {
                // Expected fail-closed repository boundary.
            }
        }

        coVerify(exactly = 0) { setDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
    }

    /** Same rules as in the shared store: see `SetContent`. */
    @Test
    fun `nur ein Satz bis zum Versagen darf 0 Wiederholungen haben`() = runTest {
        val stored = storedSet()
        coEvery { setDao.getSetById(stored.id) } returns stored
        assertFailsWith<IllegalArgumentException> { repository.updateSet(stored.toDomain().copy(reps = 0)) }

        val failure = stored.copy(setType = SetType.FAILURE.name)
        coEvery { setDao.getSetById(stored.id) } returns failure
        repository.updateSet(failure.toDomain().copy(reps = 0))

        coVerify(exactly = 1) { setDao.update(match { it.reps == 0 && it.setType == SetType.FAILURE.name }) }
    }

    @Test
    fun `eine importierte RPE von 0 bleibt beim Korrigieren erhalten, eine neue wird abgelehnt`() = runTest {
        val stored = storedSet().copy(rpe = 0.0)
        coEvery { setDao.getSetById(stored.id) } returns stored
        repository.updateSet(stored.toDomain().copy(reps = 6))
        coVerify(exactly = 1) { setDao.update(match { it.reps == 6 && it.rpe == 0.0 }) }

        coEvery { setDao.getSetById(stored.id) } returns stored.copy(rpe = 7.0)
        assertFailsWith<IllegalArgumentException> { repository.updateSet(stored.toDomain()) }
    }

    @Test
    fun `addSet propagates errors thrown by insert and skips record rebuild`() = runTest {
        val boom = IllegalStateException("DB boom")
        coEvery { setDao.insert(any()) } throws boom

        try {
            repository.addSet(
                WorkoutSet(
                    sessionId = 3L,
                    exerciseId = 1L,
                    setNumber = 1,
                    reps = 8,
                    weightKg = 100.0,
                    setType = SetType.NORMAL
                )
            )
            fail("Expected addSet to propagate the DAO failure")
        } catch (e: IllegalStateException) {
            assertEquals(boom, e)
        }

        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.getRecord(any(), any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
    }

    @Test
    fun `addSet rejects snapshot link from another session before mutations`() = runTest {
        val requestedSet = linkedSet()
        coEvery { sessionDao.getSessionById(requestedSet.sessionId) } returns activeSession(requestedSet.sessionId)
        coEvery { progressionDao.getTargetById(41L) } returns targetEntity(
            sessionId = requestedSet.sessionId + 1,
            exerciseId = requestedSet.exerciseId
        )

        expectIllegalState { repository.addSet(requestedSet) }

        coVerify(exactly = 0) { setDao.insert(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `addSet rejects snapshot link for another exercise before mutations`() = runTest {
        val requestedSet = linkedSet()
        coEvery { sessionDao.getSessionById(requestedSet.sessionId) } returns activeSession(requestedSet.sessionId)
        coEvery { progressionDao.getTargetById(41L) } returns targetEntity(
            sessionId = requestedSet.sessionId,
            exerciseId = requestedSet.exerciseId + 1
        )

        expectIllegalState { repository.addSet(requestedSet) }

        coVerify(exactly = 0) { setDao.insert(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `updateSet rejects every identity field change before mutations`() = runTest {
        val stored = storedSet()
        coEvery { setDao.getSetById(stored.id) } returns stored
        coEvery { sessionDao.getSessionById(stored.sessionId) } returns activeSession(stored.sessionId)
        val domain = stored.toDomain()
        val identityMutations = listOf(
            domain.copy(sessionId = domain.sessionId + 1),
            domain.copy(exerciseId = domain.exerciseId + 1),
            domain.copy(setNumber = domain.setNumber + 1),
            domain.copy(setType = if (domain.isWarmup) SetType.NORMAL else SetType.WARMUP),
            domain.copy(completedAt = domain.completedAt.plusSeconds(1)),
            domain.copy(planTargetSnapshotId = null)
        )

        identityMutations.forEach { mutation ->
            expectIllegalState { repository.updateSet(mutation) }
        }

        coVerify(exactly = 0) { setDao.update(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `addSet rejects completed session before set or record mutation`() = runTest {
        val requestedSet = linkedSet().copy(planTargetSnapshotId = null)
        coEvery { sessionDao.getSessionById(requestedSet.sessionId) } returns completedSession(requestedSet.sessionId)

        expectIllegalState { repository.addSet(requestedSet) }

        coVerify(exactly = 0) { progressionDao.getTargetById(any()) }
        coVerify(exactly = 0) { setDao.insert(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `updateSet rejects completed owning session before set or record mutation`() = runTest {
        val stored = storedSet()
        coEvery { setDao.getSetById(stored.id) } returns stored
        coEvery { sessionDao.getSessionById(stored.sessionId) } returns completedSession(stored.sessionId)

        expectIllegalState {
            repository.updateSet(stored.toDomain().copy(reps = 12, weightKg = 105.0, rpe = 8.5))
        }

        coVerify(exactly = 0) { setDao.update(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    @Test
    fun `deleteSet rejects completed owning session before set or record mutation`() = runTest {
        val stored = storedSet()
        coEvery { setDao.getSetById(stored.id) } returns stored
        coEvery { sessionDao.getSessionById(stored.sessionId) } returns completedSession(stored.sessionId)

        expectIllegalState { repository.deleteSet(stored.id) }

        coVerify(exactly = 0) { setDao.deleteSet(any()) }
        coVerify(exactly = 0) { setDao.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { personalRecordDao.insert(any()) }
        coVerify(exactly = 0) { personalRecordDao.deleteRecord(any(), any()) }
    }

    /**
     * The tri-state contract the Android UI relies on (mirrors SharedStateStore.updateSet
     * on iOS): a plain reps/weight edit must not erase an intention it never touched, an
     * explicit UNKNOWN clears it, and a concrete value replaces it.
     */
    @Test
    fun `updateSet preserves, clears or replaces the stored intention`() = runTest {
        val readiness = mockk<ReadinessRepository>(relaxed = true)
        val repo = WorkoutRepositoryImpl(
            sessionDao,
            setDao,
            personalRecordDao,
            trainingPlanDao,
            progressionDao,
            transactionRunner,
            readinessRepository = readiness
        )
        val stored = storedSet()
        coEvery { setDao.getSetById(stored.id) } returns stored

        // No intention argument: the previously stored answer must survive the edit.
        repo.updateSet(stored.toDomain().copy(reps = 12, weightKg = 105.0))
        coVerify(exactly = 0) { readiness.clearSetIntention(any()) }
        coVerify(exactly = 0) { readiness.setSetIntention(any(), any(), any()) }

        // Explicit UNKNOWN is the user clearing the answer.
        repo.updateSet(
            stored.toDomain().copy(reps = 12, weightKg = 105.0),
            SetIntention.UNKNOWN
        )
        coVerify(exactly = 1) { readiness.clearSetIntention(stored.id) }

        // A concrete value replaces whatever was stored.
        repo.updateSet(
            stored.toDomain().copy(reps = 12, weightKg = 105.0),
            SetIntention.PLANNED_FAILURE
        )
        coVerify(exactly = 1) {
            readiness.setSetIntention(stored.id, SetIntention.PLANNED_FAILURE, any())
        }
    }

    @Test
    fun `replaceExercise speichert Ersatz und Antwort am Snapshot`() = runTest {
        stubSwap()

        repository.replaceExercise(2L, 41L, 8L, countsForHistory = false)
        repository.replaceExercise(2L, 41L, 8L, countsForHistory = null)

        coVerify(exactly = 1) {
            progressionDao.updateTarget(match {
                it.id == 41L && it.exerciseId == 7L && it.replacementExerciseId == 8L &&
                    it.replacementCountsForHistory == false
            })
        }
        coVerify(exactly = 1) {
            progressionDao.updateTarget(match { it.replacementExerciseId == 8L && it.replacementCountsForHistory == true })
        }
    }

    @Test
    fun `replaceExercise zurueck zu A leert beide Ersatzfelder`() = runTest {
        stubSwap(target = targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = false))

        repository.replaceExercise(2L, 41L, null, null)

        coVerify(exactly = 1) {
            progressionDao.updateTarget(match {
                it.id == 41L && it.replacementExerciseId == null && it.replacementCountsForHistory == null
            })
        }
    }

    @Test
    fun `replaceExercise ohne Aenderung schreibt nichts`() = runTest {
        // Back to A on a slot that was never replaced.
        stubSwap()
        repository.replaceExercise(2L, 41L, null, null)
        // The same replacement again.
        stubSwap(target = targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = false))
        repository.replaceExercise(2L, 41L, 8L, true)

        coVerify(exactly = 0) { progressionDao.updateTarget(any()) }
    }

    @Test
    fun `replaceExercise nimmt bei freien Saetzen von B deren Gegenteil`() = runTest {
        stubSwap(sets = listOf(freeSet(8L, excluded = true)))

        repository.replaceExercise(2L, 41L, 8L, countsForHistory = true)

        coVerify(exactly = 1) {
            progressionDao.updateTarget(match { it.replacementExerciseId == 8L && it.replacementCountsForHistory == false })
        }
    }

    @Test
    fun `replaceExercise lehnt gleiche, archivierte, unbekannte Uebung, andere Art und doppelten Ersatz ab`() = runTest {
        stubSwap()
        expectIllegalArgument { repository.replaceExercise(2L, 41L, 7L, true) }

        stubSwap()
        coEvery { trainingPlanDao.getCardioExerciseIds() } returns listOf(8L)
        expectIllegalArgument { repository.replaceExercise(2L, 41L, 8L, true) }

        stubSwap()
        coEvery { trainingPlanDao.getExistingExerciseIds(listOf(8L)) } returns emptyList()
        expectIllegalArgument { repository.replaceExercise(2L, 41L, 8L, true) }

        stubSwap()
        coEvery { trainingPlanDao.getArchivedExerciseIds(listOf(8L)) } returns listOf(8L)
        expectIllegalArgument { repository.replaceExercise(2L, 41L, 8L, true) }

        stubSwap(
            otherTargets = listOf(
                targetEntity(2L, 9L, id = 42L, orderIndex = 1, replacementExerciseId = 8L, replacementCountsForHistory = true)
            )
        )
        expectIllegalArgument { repository.replaceExercise(2L, 41L, 8L, true) }

        coVerify(exactly = 0) { progressionDao.updateTarget(any()) }
    }

    @Test
    fun `replaceExercise lehnt beendete Session und fremden Platz ab`() = runTest {
        stubSwap()
        coEvery { sessionDao.getSessionById(2L) } returns completedSession(2L)
        expectIllegalState { repository.replaceExercise(2L, 41L, 8L, true) }

        stubSwap(target = targetEntity(3L, 7L))
        expectIllegalState { repository.replaceExercise(2L, 41L, 8L, true) }

        coVerify(exactly = 0) { progressionDao.updateTarget(any()) }
    }

    @Test
    fun `addSet kennzeichnet freien Satz des Ersatzes bei Nein`() = runTest {
        stubSwap(target = targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = false))

        repository.addSet(
            WorkoutSet(sessionId = 2L, exerciseId = 8L, setNumber = 1, reps = 8, weightKg = 60.0, setType = SetType.NORMAL)
        )

        coVerify(exactly = 1) { setDao.insert(match { it.excludedFromExerciseHistory }) }
        coVerify(exactly = 0) { progressionDao.updateTarget(any()) }
    }

    @Test
    fun `addSet uebernimmt das Kennzeichen vorhandener freier Saetze`() = runTest {
        stubSwap(sets = listOf(freeSet(8L, excluded = true)))

        repository.addSet(
            WorkoutSet(sessionId = 2L, exerciseId = 8L, setNumber = 2, reps = 8, weightKg = 60.0, setType = SetType.NORMAL)
        )

        coVerify(exactly = 1) { setDao.insert(match { it.excludedFromExerciseHistory }) }
    }

    @Test
    fun `addSet ignoriert das Kennzeichen des Aufrufers`() = runTest {
        stubSwap()

        repository.addSet(
            WorkoutSet(
                sessionId = 2L, exerciseId = 9L, setNumber = 1, reps = 8, weightKg = 60.0,
                setType = SetType.NORMAL, excludedFromExerciseHistory = true
            )
        )
        repository.addSet(linkedSet().copy(excludedFromExerciseHistory = true))

        coVerify(exactly = 2) { setDao.insert(match { !it.excludedFromExerciseHistory }) }
        coVerify(exactly = 0) { setDao.insert(match { it.excludedFromExerciseHistory }) }
    }

    @Test
    fun `addSet vergibt keine Satz-ID, auf die ein Progressionsergebnis noch verweist`() = runTest {
        // After an import on a new device the id counter only knows the imported sets. The
        // counted sets 20 and 21 were deleted before the export.
        stubSwap()
        coEvery { setDao.getHighestSetId() } returns 19L
        coEvery { progressionDao.getCountedSetIdsJson() } returns listOf("[3,4]", "[20,21]")

        repository.addSet(linkedSet())
        coVerify(exactly = 1) { setDao.insert(match { it.id == 22L }) }

        // Once a set has a higher id, the database counts on by itself.
        coEvery { setDao.getHighestSetId() } returns 22L
        repository.addSet(linkedSet())
        coVerify(exactly = 1) { setDao.insert(match { it.id == 0L }) }
    }

    @Test
    fun `addSet liest die Progressionsergebnisse nicht bei jedem Satz neu`() = runTest {
        val highestCounted = HighestCountedSetId(progressionDao)
        val repo = WorkoutRepositoryImpl(
            sessionDao, setDao, personalRecordDao, trainingPlanDao, progressionDao, transactionRunner,
            highestCountedSetId = highestCounted
        )
        stubSwap()
        coEvery { setDao.getHighestSetId() } returns 19L
        coEvery { progressionDao.getCountedSetIdsJson() } returns listOf("[20,21]")

        repeat(3) { repo.addSet(linkedSet()) }
        coVerify(exactly = 3) { setDao.insert(match { it.id == 22L }) }
        coVerify(exactly = 1) { progressionDao.getCountedSetIdsJson() }

        // The workout with set 22 got an outcome, then the set was deleted again.
        coEvery { progressionDao.getCountedSetIdsJson() } returns listOf("[20,21]", "[22]")
        highestCounted.invalidate()
        repo.addSet(linkedSet())
        coVerify(exactly = 1) { setDao.insert(match { it.id == 23L }) }
    }

    @Test
    fun `restoreSet gibt das urspruengliche Kennzeichen mit`() = runTest {
        val restored = WorkoutSet(
            sessionId = 2L, exerciseId = 9L, setNumber = 1, reps = 8, weightKg = 60.0,
            setType = SetType.NORMAL, excludedFromExerciseHistory = true
        )
        stubSwap()
        repository.restoreSet(restored)
        coVerify(exactly = 1) { setDao.insert(match { it.exerciseId == 9L && it.excludedFromExerciseHistory }) }

        // Earlier free sets of the session win over the restored flag.
        stubSwap(sets = listOf(freeSet(9L, excluded = false)))
        repository.restoreSet(restored)
        coVerify(exactly = 1) { setDao.insert(match { it.exerciseId == 9L && !it.excludedFromExerciseHistory }) }
    }

    @Test
    fun `restoreSet vergibt eine freie Satznummer, wenn die alte inzwischen belegt ist`() = runTest {
        stubSwap(sets = listOf(storedSet(), storedSet().copy(id = 11L, setNumber = 2), freeSet(7L, excluded = false)))

        repository.restoreSet(linkedSet().copy(setNumber = 2))
        coVerify(exactly = 1) { setDao.insert(match { it.planTargetSnapshotId == 41L && it.setNumber == 3 }) }

        // The free set of the same exercise has its own numbers, and a free number stays.
        repository.restoreSet(linkedSet().copy(setNumber = 2, planTargetSnapshotId = null))
        coVerify(exactly = 1) { setDao.insert(match { it.planTargetSnapshotId == null && it.setNumber == 2 }) }
    }

    @Test
    fun `restoreSet richtet den ersetzten Platz am wiederhergestellten Kennzeichen aus`() = runTest {
        // Undo after going back and forth: the restored "no" set brings its flag back, and the
        // slot follows it, so the exercise keeps one flag in this workout.
        stubSwap(target = targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = true))
        repository.restoreSet(
            WorkoutSet(
                sessionId = 2L, exerciseId = 8L, setNumber = 1, reps = 8, weightKg = 60.0,
                setType = SetType.NORMAL, excludedFromExerciseHistory = true
            )
        )
        coVerify(exactly = 1) { setDao.insert(match { it.excludedFromExerciseHistory }) }
        coVerify(exactly = 1) {
            progressionDao.updateTarget(match { it.id == 41L && it.replacementExerciseId == 8L && it.replacementCountsForHistory == false })
        }

        // With other free sets of the exercise the slot already matches them: nothing changes.
        stubSwap(
            target = targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = true),
            sets = listOf(freeSet(8L, excluded = false))
        )
        repository.restoreSet(
            WorkoutSet(
                sessionId = 2L, exerciseId = 8L, setNumber = 2, reps = 8, weightKg = 60.0,
                setType = SetType.NORMAL, excludedFromExerciseHistory = true
            )
        )
        coVerify(exactly = 1) { progressionDao.updateTarget(any()) }
    }

    @Test
    fun `updateSet und updateCompletedSet behalten das gespeicherte Kennzeichen`() = runTest {
        val stored = storedSet().copy(planTargetSnapshotId = null, excludedFromExerciseHistory = true)
        coEvery { setDao.getSetById(stored.id) } returns stored

        repository.updateSet(stored.toDomain().copy(reps = 9, excludedFromExerciseHistory = false))
        coEvery { sessionDao.getSessionById(2L) } returns completedSession(2L)
        repository.updateCompletedSet(stored.toDomain().copy(reps = 10, excludedFromExerciseHistory = false))

        coVerify(exactly = 1) { setDao.update(match { it.reps == 9 && it.excludedFromExerciseHistory }) }
        coVerify(exactly = 1) { setDao.update(match { it.reps == 10 && it.excludedFromExerciseHistory }) }
    }

    @Test
    fun `startWorkout friert die Alternativen in den Snapshot ein`() = runTest {
        val insertedTargets = slot<List<WorkoutPlanTargetEntity>>()
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(any()) } returns 99L
        coEvery { trainingPlanDao.getPlanById(3L) } returns TrainingPlanEntity(id = 3L, name = "Plan", createdAt = 1L)
        // Archived alternatives are frozen too; the workout screen leaves them out.
        coEvery { trainingPlanDao.getExercisesForPlan(3L) } returns listOf(
            PlanExerciseEntity(id = 11L, planId = 3L, exerciseId = 7L, orderIndex = 0, alternativeExerciseIdsJson = "[8,9]"),
            PlanExerciseEntity(id = 12L, planId = 3L, exerciseId = 10L, orderIndex = 1)
        )
        coEvery { progressionDao.insertTargets(capture(insertedTargets)) } returns listOf(101L, 102L)

        repository.startWorkout("Plan", planId = 3L, metaPlanId = null)

        assertEquals(listOf("[8,9]", "[]"), insertedTargets.captured.map { it.alternativeExerciseIdsJson })
    }

    @Test
    fun `finishWorkout merkt B als Alternative in derselben Transaktion`() = runTest {
        val runner = TrackingTransactionRunner()
        val repo = WorkoutRepositoryImpl(sessionDao, setDao, personalRecordDao, trainingPlanDao, progressionDao, runner)
        stubFinishWithReplacement()

        repo.finishWorkout(2L, listOf(ReplacementDecisionInput(41L, ReplacementDecision.REMEMBER_AS_ALTERNATIVE)))

        assertEquals(1, runner.invocations)
        coVerify(exactly = 1) {
            trainingPlanDao.updateExercise(match {
                it.id == 11L && it.exerciseId == 7L &&
                    AlternativeExerciseIds.decode(it.alternativeExerciseIdsJson) == listOf(9L, 8L)
            })
        }
        coVerify(exactly = 1) { sessionDao.update(match { it.endTime != null }) }
    }

    @Test
    fun `finishWorkout ersetzt A durch B im Plan ohne Gewichte`() = runTest {
        val row = stubFinishWithReplacement()

        repository.finishWorkout(2L, listOf(ReplacementDecisionInput(41L, ReplacementDecision.REPLACE_IN_PLAN)))

        coVerify(exactly = 1) {
            trainingPlanDao.updateExercise(match {
                it.id == 11L && it.exerciseId == 8L && it.targetWeightKg == 0.0 &&
                    PlannedSets.decode(it.setTargetsJson) == List(2) { PlannedSet(reps = 8, weightKg = 0.0) } &&
                    it.targetSets == 2 && it.targetReps == 8 &&
                    it.progression == row.progression && it.restSeconds == 120 && it.supersetGroupId == 1 &&
                    AlternativeExerciseIds.decode(it.alternativeExerciseIdsJson) == listOf(7L, 9L)
            })
        }
        coVerify(exactly = 1) { sessionDao.update(match { it.endTime != null }) }
    }

    @Test
    fun `finishWorkout ueberspringt Planentscheidungen still`() = runTest {
        val remember = listOf(ReplacementDecisionInput(41L, ReplacementDecision.REMEMBER_AS_ALTERNATIVE))
        val replace = listOf(ReplacementDecisionInput(41L, ReplacementDecision.REPLACE_IN_PLAN))
        suspend fun skipped(decisions: List<ReplacementDecisionInput>, arrange: () -> Unit) {
            clearMocks(sessionDao, trainingPlanDao, progressionDao, answers = false, recordedCalls = true)
            stubFinishWithReplacement()
            arrange()

            repository.finishWorkout(2L, decisions)

            coVerify(exactly = 0) { trainingPlanDao.updateExercise(any()) }
            coVerify(exactly = 1) { sessionDao.update(any()) }
        }

        // The plan was changed or deleted during the workout.
        skipped(replace) {
            coEvery { trainingPlanDao.getPlanExerciseAt(3L, 7L, 0) } returns null
        }
        // Already an alternative.
        skipped(remember) {
            coEvery { trainingPlanDao.getPlanExerciseAt(3L, 7L, 0) } returns finishRow().copy(alternativeExerciseIdsJson = "[8]")
        }
        // Training max in the snapshot.
        skipped(replace) {
            coEvery { progressionDao.getTargetsForSession(2L) } returns listOf(
                finishTarget().copy(progression = ProgressionConfigColumns(scheme = "TM_AMRAP"))
            )
        }
        // Percentages in the current plan row.
        skipped(replace) {
            coEvery { trainingPlanDao.getPlanExerciseAt(3L, 7L, 0) } returns finishRow().copy(
                setTargetsJson = PlannedSets.encode(listOf(PlannedSet(reps = 5, percent = 70.0)))
            )
        }
        // The slot is not replaced.
        skipped(remember) {
            coEvery { progressionDao.getTargetsForSession(2L) } returns listOf(targetEntity(2L, 7L))
        }
        // A target of no slot of this session.
        skipped(listOf(ReplacementDecisionInput(99L, ReplacementDecision.REPLACE_IN_PLAN))) {}
        // Keep the plan.
        skipped(listOf(ReplacementDecisionInput(41L, ReplacementDecision.KEEP_PLAN))) {}

        // Two decisions for the same slot: only the first one counts.
        clearMocks(sessionDao, trainingPlanDao, progressionDao, answers = false, recordedCalls = true)
        stubFinishWithReplacement()
        repository.finishWorkout(2L, remember + replace)
        coVerify(exactly = 1) { trainingPlanDao.updateExercise(any()) }
        coVerify(exactly = 1) { trainingPlanDao.updateExercise(match { it.exerciseId == 7L }) }
    }

    @Test
    fun `finishWorkout wendet Entscheidungen bei schon beendeter Session nicht an`() = runTest {
        stubFinishWithReplacement()
        coEvery { sessionDao.getSessionById(2L) } returns completedSession(2L)

        repository.finishWorkout(2L, listOf(ReplacementDecisionInput(41L, ReplacementDecision.REPLACE_IN_PLAN)))

        coVerify(exactly = 0) { trainingPlanDao.getPlanExerciseAt(any(), any(), any()) }
        coVerify(exactly = 0) { trainingPlanDao.updateExercise(any()) }
        coVerify(exactly = 0) { sessionDao.update(any()) }
    }

    @Test
    fun `hasCountedHistory fragt gezaehlte Saetze abgeschlossener Trainings`() = runTest {
        coEvery { setDao.hasCountedCompletedSets(8L) } returns true
        assertTrue(repository.hasCountedHistory(8L))

        coEvery { setDao.hasCountedCompletedSets(8L) } returns false
        assertFalse(repository.hasCountedHistory(8L))
    }

    /** Slot 41 of session 2: exercise 7, replaced by 8 that counts. */
    private fun finishTarget() =
        targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = true)

    /** The plan row of slot 41: 2 x 8 @ 100 kg, linear, with the alternative 9. */
    private fun finishRow() = PlanExerciseEntity(
        id = 11L,
        planId = 3L,
        exerciseId = 7L,
        orderIndex = 0,
        targetSets = 2,
        targetReps = 8,
        targetWeightKg = 100.0,
        setTargetsJson = PlannedSets.encode(List(2) { PlannedSet(reps = 8, weightKg = 100.0) }),
        progression = ProgressionConfigColumns(scheme = "LINEAR", incrementKg = 2.5),
        restSeconds = 120,
        supersetGroupId = 1,
        alternativeExerciseIdsJson = "[9]"
    )

    private fun stubFinishWithReplacement(): PlanExerciseEntity {
        val row = finishRow()
        coEvery { sessionDao.getSessionById(2L) } returns activeSession(2L)
        coEvery { sessionDao.update(any()) } returns Unit
        coEvery { progressionDao.getTargetsForSession(2L) } returns listOf(finishTarget())
        coEvery { trainingPlanDao.getPlanExerciseAt(3L, 7L, 0) } returns row
        return row
    }

    private fun linkedSet() = WorkoutSet(
        id = 0L,
        sessionId = 2L,
        exerciseId = 7L,
        setNumber = 1,
        reps = 8,
        weightKg = 100.0,
        planTargetSnapshotId = 41L
    )

    @Before
    fun allowActiveSetMutationsByDefault() {
        coEvery { sessionDao.getSessionById(any()) } returns activeSession(0L)
    }

    private fun storedSet() = WorkoutSetEntity(
        id = 10L,
        sessionId = 2L,
        exerciseId = 7L,
        setNumber = 1,
        reps = 8,
        weightKg = 100.0,
        setType = "NORMAL",
        completedAt = 1_000L,
        rpe = 8.0,
        planTargetSnapshotId = 41L
    )

    private fun targetEntity(
        sessionId: Long,
        exerciseId: Long,
        id: Long = 41L,
        orderIndex: Int = 0,
        replacementExerciseId: Long? = null,
        replacementCountsForHistory: Boolean? = null
    ) = WorkoutPlanTargetEntity(
        id = id,
        sessionId = sessionId,
        planId = 3L,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = null,
        target = ProgressionTargetColumns(sets = 3, reps = 8, weightKg = 100.0),
        progression = ProgressionConfigColumns(),
        replacementExerciseId = replacementExerciseId,
        replacementCountsForHistory = replacementCountsForHistory
    )

    /** A set of session 2 without a plan slot. */
    private fun freeSet(exerciseId: Long, excluded: Boolean, id: Long = 90L) = WorkoutSetEntity(
        id = id,
        sessionId = 2L,
        exerciseId = exerciseId,
        setNumber = 1,
        reps = 8,
        weightKg = 60.0,
        setType = "NORMAL",
        completedAt = 1_000L,
        planTargetSnapshotId = null,
        excludedFromExerciseHistory = excluded
    )

    /** Session 2 with the slot 41 of exercise 7 and exercise 8 as a known strength exercise. */
    private fun stubSwap(
        target: WorkoutPlanTargetEntity = targetEntity(2L, 7L),
        otherTargets: List<WorkoutPlanTargetEntity> = emptyList(),
        sets: List<WorkoutSetEntity> = emptyList()
    ) {
        coEvery { sessionDao.getSessionById(2L) } returns activeSession(2L)
        coEvery { progressionDao.getTargetById(target.id) } returns target
        coEvery { progressionDao.getTargetsForSession(2L) } returns listOf(target) + otherTargets
        coEvery { trainingPlanDao.getExistingExerciseIds(listOf(8L)) } returns listOf(8L)
        coEvery { trainingPlanDao.getArchivedExerciseIds(listOf(8L)) } returns emptyList()
        coEvery { trainingPlanDao.getCardioExerciseIds() } returns emptyList()
        coEvery { setDao.getSetsForSessionList(2L) } returns sets
    }

    private suspend fun expectIllegalArgument(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected: nothing is written.
        }
    }

    private fun activeSession(id: Long) = WorkoutSessionEntity(id = id, startTime = 500L)

    private fun completedSession(id: Long) = WorkoutSessionEntity(
        id = id,
        startTime = 500L,
        endTime = 2_000L
    )

    private suspend fun expectIllegalState(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
            // Expected fail-closed repository boundary.
        }
    }

    private class TrackingTransactionRunner : TransactionRunner {
        var invocations = 0
        var completed = 0

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            invocations++
            return block().also { completed++ }
        }
    }

    @Test
    fun `assistierte Saetze ergeben die geringste Unterstuetzung als Rekord und kein Volumen`() = runTest {
        fun assistedSet(id: Long, weightKg: Double) = WorkoutSetEntity(
            id = id,
            sessionId = 2L,
            exerciseId = 1L,
            setNumber = id.toInt(),
            reps = 8,
            weightKg = weightKg,
            setType = "NORMAL",
            completedAt = id * 1_000L
        )
        coEvery { setDao.getSetsForExerciseList(1L) } returns listOf(assistedSet(1L, -25.0), assistedSet(2L, -20.0))
        coEvery { setDao.getCompletedSessionIdsForExercise(any()) } returns listOf(2L)

        repository.addSet(
            WorkoutSet(sessionId = 2L, exerciseId = 1L, setNumber = 2, reps = 8, weightKg = -20.0, setType = SetType.NORMAL)
        )

        coVerify(exactly = 1) { setDao.insert(match { it.weightKg == -20.0 }) }
        coVerify(exactly = 1) {
            personalRecordDao.insert(match { it.type == RecordType.MAX_WEIGHT.name && it.value == -20.0 })
        }
        coVerify(exactly = 0) {
            personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name || it.type == RecordType.MAX_E1RM.name })
        }
    }
}
