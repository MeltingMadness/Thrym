package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.repository.ProgressionRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionDecisionResult
import com.thrym.app.domain.model.ProgressionOutcome
import com.thrym.app.domain.model.ProgressionSuggestionStatus
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.progression.ProgressionEngine
import com.thrym.shared.workout.CardioBlock
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgressionCoachLifecycleTest {

    private lateinit var database: ThrymDatabase
    private lateinit var workoutRepository: WorkoutRepositoryImpl
    private lateinit var progressionRepository: ProgressionRepositoryImpl
    private lateinit var trainingPlanRepository: TrainingPlanRepositoryImpl
    private var exerciseId: Long = 0L
    private var nextNowEpochMillis = FIXED_NOW_EPOCH_MILLIS

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()

        val transactionRunner = RoomTransactionRunner(database)
        workoutRepository = WorkoutRepositoryImpl(
            database.workoutSessionDao(),
            database.workoutSetDao(),
            database.personalRecordDao(),
            database.trainingPlanDao(),
            database.progressionDao(),
            transactionRunner
        )
        progressionRepository = ProgressionRepositoryImpl(
            progressionDao = database.progressionDao(),
            sessionDao = database.workoutSessionDao(),
            setDao = database.workoutSetDao(),
            trainingPlanDao = database.trainingPlanDao(),
            engine = ProgressionEngine(),
            transactionRunner = transactionRunner,
            nowEpochMillis = { nextNowEpochMillis++ }
        )
        trainingPlanRepository = TrainingPlanRepositoryImpl(database.trainingPlanDao())
        exerciseId = database.exerciseDao().insert(
            ExerciseEntity(
                name = "Lifecycle squat",
                primaryMuscleGroup = "BEINE",
                secondaryMuscleGroups = "",
                category = "LANGHANTEL"
            )
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun acceptedLinearSuggestionUpdatesReopenedPlanButPreservesSourceSnapshot() = runBlocking {
        val planId = trainingPlanRepository.savePlan(linearPlan(weightKg = 100.0, stepKg = 2.5))
        val sessionId = workoutRepository.startWorkout("Progression lifecycle", planId, null)
        val source = database.progressionDao().getTargetsForSession(sessionId).single()
        assertEquals(exerciseId, source.exerciseId)
        assertEquals(ProgressionTarget(sets = 3, reps = 8, weightKg = 100.0), source.target.toDomain())
        assertEquals(linearConfig(stepKg = 2.5), source.progression.toDomain())

        val sets = (1..3).map { setNumber ->
            workoutSet(
                sessionId = sessionId,
                exerciseId = source.exerciseId,
                setNumber = setNumber,
                reps = 8,
                weightKg = 100.0,
                snapshotId = source.id
            )
        }
        val setIds = sets.map { set -> workoutRepository.addSet(set) }
        val persistedSets = database.workoutSetDao().getSetsForSessionList(sessionId)
        assertEquals(setIds, persistedSets.map { it.id })
        assertEquals(List(3) { exerciseId }, persistedSets.map { it.exerciseId })
        assertEquals(List(3) { source.id }, persistedSets.map { it.planTargetSnapshotId })
        assertEquals(sets.map { it.completedAt }, persistedSets.map { it.toDomain().completedAt })
        assertEquals(persistedSets.map { it.completedAt }.sorted(), persistedSets.map { it.completedAt })

        workoutRepository.finishWorkout(sessionId)
        val completedSession = requireNotNull(database.workoutSessionDao().getSessionById(sessionId))
        assertNotNull(completedSession.endTime)

        val generated = progressionRepository.generateOutcomesForSession(sessionId)
        assertEquals(1, generated.insertedCount)
        assertEquals(1, generated.reviewItemCount)
        assertEquals(1, generated.pendingCount)
        val persistedAfterFirstGeneration = database.progressionDao().getAllSuggestions().single()
        val repeated = progressionRepository.generateOutcomesForSession(sessionId)
        assertEquals(0, repeated.insertedCount)
        val persistedAfterSecondGeneration = database.progressionDao().getAllSuggestions().single()
        assertEquals(persistedAfterFirstGeneration, persistedAfterSecondGeneration)
        assertEquals(1, progressionRepository.observeReviewItems(sessionId).first().size)
        val suggestion = progressionRepository.observeReviewItems(sessionId).first().single()
        assertEquals(setIds, suggestion.countedSets.map { it.id })
        val proposedTarget = requireNotNull(
            (suggestion.outcome as ProgressionOutcome.ProposeChange).proposedTarget
        )
        assertEquals(102.5, proposedTarget.weightKg, 0.000001)

        val accepted = progressionRepository.acceptSuggestions(
            mapOf(suggestion.id to proposedTarget)
        )
        assertEquals(ProgressionDecisionResult.Accepted(setOf(suggestion.id)), accepted)

        val reopened = requireNotNull(trainingPlanRepository.getPlanById(planId))
        assertEquals(102.5, reopened.exercises.single().targetWeightKg, 0.000001)
        assertEquals(
            100.0,
            database.progressionDao().getTargetsForSession(sessionId).single().target.weightKg,
            0.0
        )
        assertEquals(
            ProgressionSuggestionStatus.ACCEPTED,
            progressionRepository.observeReviewItems(sessionId).first().single().status
        )
    }

    @Test
    fun historyCorrectionMarksPendingSuggestionStaleAndRebuildsRecords() = runBlocking {
        val planId = trainingPlanRepository.savePlan(linearPlan(weightKg = 100.0, stepKg = 2.5))
        val sessionId = workoutRepository.startWorkout("History correction", planId, null)
        val source = database.progressionDao().getTargetsForSession(sessionId).single()
        val setIds = (1..3).map { setNumber ->
            workoutRepository.addSet(
                workoutSet(sessionId, source.exerciseId, setNumber, reps = 8, weightKg = 100.0, snapshotId = source.id)
            )
        }
        workoutRepository.finishWorkout(sessionId)
        progressionRepository.generateOutcomesForSession(sessionId)
        assertEquals(
            ProgressionSuggestionStatus.PENDING,
            progressionRepository.observeReviewItems(sessionId).first().single().status
        )

        // Active-session mutations stay locked for completed workouts.
        val stored = database.workoutSetDao().getSetsForSessionList(sessionId).first().toDomain()
        assertEquals(true, runCatching { workoutRepository.updateSet(stored.copy(reps = 5)) }.isFailure)

        workoutRepository.updateCompletedSet(stored.copy(weightKg = 110.0))

        assertEquals(
            ProgressionSuggestionStatus.STALE,
            progressionRepository.observeReviewItems(sessionId).first().single().status
        )
        val maxWeight = database.personalRecordDao().getRecordsForExercisesList(listOf(exerciseId))
            .single { it.type == "MAX_WEIGHT" }
        assertEquals(110.0, maxWeight.value, 0.0)

        workoutRepository.deleteCompletedSet(setIds.first())
        val maxAfterDelete = database.personalRecordDao().getRecordsForExercisesList(listOf(exerciseId))
            .single { it.type == "MAX_WEIGHT" }
        assertEquals(100.0, maxAfterDelete.value, 0.0)
        assertEquals(2, database.workoutSetDao().getSetsForSessionList(sessionId).size)

        workoutRepository.updateSessionNotes(sessionId, "  Knie ok  ")
        assertEquals("Knie ok", database.workoutSessionDao().getSessionById(sessionId)?.notes)
    }

    @Test
    fun historyCorrectionOfCardioKeepsPendingSuggestions() = runBlocking {
        val runId = database.exerciseDao().insert(
            ExerciseEntity(name = "Lifecycle run", primaryMuscleGroup = "BEINE", secondaryMuscleGroups = "", category = "CARDIO")
        )
        val strength = linearPlan(weightKg = 100.0, stepKg = 2.5)
        val planId = trainingPlanRepository.savePlan(
            strength.copy(exercises = strength.exercises + PlanExercise(exerciseId = runId, orderIndex = 1, targetSets = 1, targetReps = 1))
        )
        val sessionId = workoutRepository.startWorkout("Mixed", planId, null)
        val targets = database.progressionDao().getTargetsForSession(sessionId).associateBy { it.exerciseId }
        val setIds = (1..3).map { setNumber ->
            workoutRepository.addSet(
                workoutSet(sessionId, exerciseId, setNumber, reps = 8, weightKg = 100.0, snapshotId = targets.getValue(exerciseId).id)
            )
        }
        val run = workoutSet(sessionId, runId, 1, reps = 0, weightKg = 0.0, snapshotId = targets.getValue(runId).id)
            .copy(cardio = CardioBlock(durationSeconds = 1_530))
        val runSetId = workoutRepository.addSet(run)
        workoutRepository.finishWorkout(sessionId)
        progressionRepository.generateOutcomesForSession(sessionId)
        suspend fun status() = database.progressionDao().getAllSuggestions().single().status

        val corrected = CardioBlock(durationSeconds = 1_560)
        workoutRepository.updateCompletedSet(run.copy(id = runSetId, cardio = corrected))
        assertEquals(corrected, requireNotNull(database.workoutSetDao().getSetById(runSetId)).toDomain().cardio)
        assertEquals(ProgressionSuggestionStatus.PENDING.name, status())
        workoutRepository.deleteCompletedSet(runSetId)
        assertEquals(setIds, database.workoutSetDao().getSetsForSessionList(sessionId).map { it.id })
        assertEquals(ProgressionSuggestionStatus.PENDING.name, status())

        workoutRepository.deleteCompletedSet(setIds.last())
        assertEquals(ProgressionSuggestionStatus.STALE.name, status())
    }

    @Test
    fun historySearchMatchesNotesPlanAndExerciseNamesLiterally() = runBlocking {
        val planId = trainingPlanRepository.savePlan(linearPlan(weightKg = 100.0, stepKg = 2.5))
        val sessionId = workoutRepository.startWorkout("Montag", planId, null)
        val source = database.progressionDao().getTargetsForSession(sessionId).single()
        workoutRepository.addSet(workoutSet(sessionId, source.exerciseId, 1, reps = 5, weightKg = 90.0, snapshotId = source.id))
        workoutRepository.finishWorkout(sessionId)
        workoutRepository.updateSessionNotes(sessionId, "100% gegeben")

        suspend fun search(query: String, exerciseNames: List<String> = emptyList()): List<Long> {
            val pattern = com.thrym.app.data.repository.historySearchPattern(query)
            val result = database.workoutSessionDao()
                .getPagedCompletedSessionsWithSetsFiltered(null, null, null, pattern, exerciseNames)
                .load(androidx.paging.PagingSource.LoadParams.Refresh(null, 20, false))
            return (result as androidx.paging.PagingSource.LoadResult.Page).data.map { it.session.id }
        }

        assertEquals(listOf(sessionId), search("lifecycle squat"))
        assertEquals(listOf(sessionId), search("Linear"))
        assertEquals(listOf(sessionId), search("100%"))
        assertEquals(emptyList<Long>(), search("50%"))
        assertEquals(emptyList<Long>(), search("Kreuzheben"))
        assertEquals(listOf(sessionId), search("   "))

        // Built-ins are found by their localized name: the ViewModel translates the query
        // into the stored canonical names and passes them along.
        val storedName = requireNotNull(database.exerciseDao().getExerciseById(exerciseId)).name
        assertEquals(listOf(sessionId), search("Hocke", listOf(storedName)))
        assertEquals(emptyList<Long>(), search("Hocke", listOf("Kreuzheben")))
    }

    private fun linearPlan(weightKg: Double, stepKg: Double) = TrainingPlan(
        name = "Linear lifecycle",
        exercises = listOf(
            PlanExercise(
                exerciseId = exerciseId,
                orderIndex = 0,
                targetSets = 3,
                targetReps = 8,
                targetWeightKg = weightKg,
                progressionConfig = linearConfig(stepKg)
            )
        )
    )

    private fun linearConfig(stepKg: Double) = ProgressionConfig.Linear(
        step = WeightStep(
            originalValue = stepKg,
            originalUnit = UnitSystem.METRIC,
            kilograms = stepKg
        ),
        failurePolicy = FailurePolicy(),
        ruleRevision = 1
    )

    private fun workoutSet(
        sessionId: Long,
        exerciseId: Long,
        setNumber: Int,
        reps: Int,
        weightKg: Double,
        snapshotId: Long
    ) = WorkoutSet(
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        completedAt = FIXED_SET_TIME.plusSeconds(setNumber.toLong()),
        planTargetSnapshotId = snapshotId
    )

    private companion object {
        const val FIXED_NOW_EPOCH_MILLIS = 1_786_262_400_000L
        val FIXED_SET_TIME: LocalDateTime = LocalDateTime.of(2026, 8, 9, 12, 0)
    }
}
