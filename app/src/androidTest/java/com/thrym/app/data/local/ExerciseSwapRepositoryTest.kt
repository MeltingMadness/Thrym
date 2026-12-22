package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.ExerciseRepositoryImpl
import com.thrym.app.data.repository.ProgressionRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionSuggestionStatus
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.progression.ProgressionEngine
import com.thrym.shared.plans.AlternativeExerciseIds
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The exercise swap on the way through the Android repositories and Room. `ExerciseSwapStoreTest`
 * in `:shared` runs the same rules through the iOS store.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseSwapRepositoryTest {

    private lateinit var database: ThrymDatabase
    private lateinit var workouts: WorkoutRepositoryImpl
    private lateinit var plans: TrainingPlanRepositoryImpl
    private lateinit var progression: ProgressionRepositoryImpl
    private var next = 1_800_000_000_000L
    private var bench = 0L
    private var dumbbell = 0L
    private var curl = 0L

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        ).allowMainThreadQueries().build()
        val transactions = RoomTransactionRunner(database)
        workouts = WorkoutRepositoryImpl(
            database.workoutSessionDao(), database.workoutSetDao(), database.personalRecordDao(),
            database.trainingPlanDao(), database.progressionDao(), transactions
        )
        plans = TrainingPlanRepositoryImpl(database.trainingPlanDao())
        progression = ProgressionRepositoryImpl(
            progressionDao = database.progressionDao(),
            sessionDao = database.workoutSessionDao(),
            setDao = database.workoutSetDao(),
            trainingPlanDao = database.trainingPlanDao(),
            engine = ProgressionEngine(),
            transactionRunner = transactions,
            nowEpochMillis = { next++ }
        )
        bench = exercise("Bench")
        dumbbell = exercise("Dumbbell press", "KURZHANTEL")
        curl = exercise("Curl", "KURZHANTEL")
    }

    @After
    fun tearDown() = database.close()

    // Finishing with decisions

    @Test
    fun rememberedAlternativeAppearsInTheNextSnapshot() = runBlocking {
        val plan = plans.savePlan(linearPlan())
        val session = workouts.startWorkout("Bench", plan)
        val target = slot(session)
        workouts.replaceExercise(session, target.id, dumbbell, true)

        workouts.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, ReplacementDecision.REMEMBER_AS_ALTERNATIVE)))

        val row = plans.getPlanById(plan)!!.exercises.single()
        assertEquals(bench, row.exerciseId)
        assertEquals(listOf(dumbbell), row.alternativeExerciseIds)
        val nextSession = workouts.startWorkout("Bench", plan)
        assertEquals(listOf(dumbbell), AlternativeExerciseIds.decode(slot(nextSession).alternativeExerciseIdsJson))
    }

    @Test
    fun replaceInPlanMovesTheSlotToTheReplacement() = runBlocking {
        // A linear rule takes no per-set targets; the unit test covers their weights.
        val plan = plans.savePlan(linearPlan(alternatives = listOf(curl)))
        val session = workouts.startWorkout("Bench", plan)
        val target = slot(session)
        workouts.replaceExercise(session, target.id, dumbbell, true)

        workouts.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, ReplacementDecision.REPLACE_IN_PLAN)))

        val row = plans.getPlanById(plan)!!.exercises.single()
        assertEquals(dumbbell, row.exerciseId)
        assertEquals(Triple(3, 8, 0.0), Triple(row.targetSets, row.targetReps, row.targetWeightKg))
        assertEquals(listOf(bench, curl), row.alternativeExerciseIds)
        assertEquals(linearConfig, row.progressionConfig)
    }

    @Test
    fun aPlanChangedDuringTheWorkoutSkipsTheDecisionAndStillFinishes() = runBlocking {
        val plan = plans.savePlan(linearPlan())
        val session = workouts.startWorkout("Bench", plan)
        val target = slot(session)
        workouts.replaceExercise(session, target.id, dumbbell, true)
        val stored = plans.getPlanById(plan)!!
        plans.savePlan(stored.copy(exercises = listOf(stored.exercises.single().copy(exerciseId = curl))))

        workouts.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, ReplacementDecision.REPLACE_IN_PLAN)))

        assertEquals(curl, plans.getPlanById(plan)!!.exercises.single().exerciseId)
        assertNotNull(database.workoutSessionDao().getSessionById(session)!!.endTime)
    }

    @Test
    fun noAnswerKeepsFreeSetsOutOfTheRecordsOfTheReplacement() = runBlocking {
        val plan = plans.savePlan(linearPlan())
        val session = workouts.startWorkout("Bench", plan)
        val target = slot(session)
        workouts.replaceExercise(session, target.id, dumbbell, false)

        val first = workouts.addSet(freeSet(session, dumbbell, setNumber = 1))
        workouts.replaceExercise(session, target.id, null, null)
        val second = workouts.addSet(freeSet(session, dumbbell, setNumber = 2))
        workouts.finishWorkout(session)

        val stored = database.workoutSetDao().getSetsForSessionList(session).associateBy { it.id }
        assertTrue(stored.getValue(first).excludedFromExerciseHistory)
        assertTrue(stored.getValue(second).excludedFromExerciseHistory)
        assertTrue(database.personalRecordDao().getRecordsForExercisesList(listOf(dumbbell)).isEmpty())
    }

    // Observed plans

    /** Both write only `plan_exercises`; the dashboard and the plan lists collect this flow for long. */
    @Test
    fun observedPlansFollowANewTargetAndAReplacedExercise() = runBlocking {
        val plan = plans.savePlan(linearPlan())
        val observed = plans.getAllPlans().stateIn(this)
        suspend fun awaitExercise(matches: (PlanExercise) -> Boolean) = withTimeout(5_000) {
            observed.first { matches(it.single().exercises.single()) }
        }

        val row = database.trainingPlanDao().getExercisesForPlan(plan).single()
        database.trainingPlanDao().updatePlanExerciseTargetsById(row.id, sets = 3, reps = 5, weightKg = 102.5)
        awaitExercise { it.targetWeightKg == 102.5 }

        val session = workouts.startWorkout("Bench", plan)
        workouts.replaceExercise(session, slot(session).id, dumbbell, true)
        workouts.finishWorkout(session, listOf(ReplacementDecisionInput(slot(session).id, ReplacementDecision.REPLACE_IN_PLAN)))
        awaitExercise { it.exerciseId == dumbbell }

        coroutineContext.cancelChildren()
    }

    // Progression

    @Test
    fun replacedSlotIsSkippedAndTheChainOfAContinues() = runBlocking {
        val plan = plans.savePlan(linearPlan())

        val s1 = workouts.startWorkout("Bench", plan)
        logPlanned(s1, count = 3)
        workouts.finishWorkout(s1)
        progression.generateOutcomesForSession(s1)
        val pending = database.progressionDao().getAllSuggestions().single()
        assertEquals(ProgressionSuggestionStatus.PENDING.name, pending.status)
        delay(2)

        val s2 = workouts.startWorkout("Bench", plan)
        logPlanned(s2, count = 1)
        workouts.replaceExercise(s2, slot(s2).id, dumbbell, true)
        workouts.addSet(freeSet(s2, dumbbell, setNumber = 1))
        workouts.addSet(freeSet(s2, dumbbell, setNumber = 2))
        workouts.finishWorkout(s2)
        assertEquals(0, progression.generateOutcomesForSession(s2).insertedCount)
        assertTrue(database.progressionDao().getCompletedSessionIdsWithMissingOutcomes().isEmpty())
        // The replaced slot is no newer work of A: the suggestion of s1 stays open.
        assertEquals(ProgressionSuggestionStatus.PENDING.name, database.progressionDao().getSuggestionsByIds(setOf(pending.id)).single().status)
        delay(2)

        val s3 = workouts.startWorkout("Bench", plan)
        logPlanned(s3, count = 3)
        workouts.finishWorkout(s3)
        progression.generateOutcomesForSession(s3)

        val s3End = database.workoutSessionDao().getSessionById(s3)!!.endTime!!
        assertEquals(
            listOf(s1),
            database.progressionDao().getPreviousTargets(plan, bench, 0, s3End, s3).map { it.sessionId }
        )
    }

    // History question and delete protection

    @Test
    fun countedHistoryNeedsACountedSetOfAFinishedWorkout() = runBlocking {
        val finished = database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1_000L, endTime = 2_000L))
        database.workoutSetDao().insert(storedSet(finished, dumbbell, excluded = true))
        assertFalse(workouts.hasCountedHistory(dumbbell))

        val running = workouts.startWorkout("Free")
        workouts.addSet(freeSet(running, dumbbell, setNumber = 1))
        assertFalse(workouts.hasCountedHistory(dumbbell))

        database.workoutSetDao().insert(storedSet(finished, dumbbell, excluded = false, setNumber = 2))
        assertTrue(workouts.hasCountedHistory(dumbbell))
    }

    @Test
    fun alternativesAndReplacementsKeepAnExerciseReferenced() = runBlocking {
        listOf(5L, 7L, 17L, 70L, 71L).forEach { id ->
            database.exerciseDao().insert(
                ExerciseEntity(id = id, name = "Custom $id", primaryMuscleGroup = "BRUST", secondaryMuscleGroups = "", category = "LANGHANTEL", isCustom = true)
            )
        }
        val plan = database.trainingPlanDao().insertPlan(TrainingPlanEntity(name = "Push", createdAt = 1_000L))
        database.trainingPlanDao().insertExercise(
            PlanExerciseEntity(planId = plan, exerciseId = 5L, orderIndex = 0, alternativeExerciseIdsJson = "[17]")
        )
        val session = database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1_000L, endTime = 2_000L, planId = plan))
        database.progressionDao().insertTargets(
            listOf(
                WorkoutPlanTargetEntity(
                    sessionId = session, planId = plan, exerciseId = 5L, orderIndex = 0, supersetGroupId = null,
                    target = ProgressionTargetColumns(3, 8, 0.0), progression = ProgressionConfigColumns(),
                    alternativeExerciseIdsJson = "[70]", replacementExerciseId = 71L, replacementCountsForHistory = true
                )
            )
        )
        val exerciseDao = database.exerciseDao()

        assertTrue(exerciseDao.isExerciseReferenced(17L))
        assertTrue(exerciseDao.isExerciseReferenced(70L))
        assertTrue(exerciseDao.isExerciseReferenced(71L))
        // No substring match: 7 is neither 17 nor 70 nor 71.
        assertFalse(exerciseDao.isExerciseReferenced(7L))

        val exercises = ExerciseRepositoryImpl(exerciseDao)
        exercises.deleteCustomExercise(17L)
        assertTrue(exerciseDao.getExerciseById(17L)!!.isArchived)
        exercises.deleteCustomExercise(7L)
        assertNull(exerciseDao.getExerciseById(7L))
    }

    // Helpers

    private suspend fun exercise(name: String, category: String = "LANGHANTEL"): Long =
        database.exerciseDao().insert(
            ExerciseEntity(name = name, primaryMuscleGroup = "BRUST", secondaryMuscleGroups = "", category = category)
        )

    /** Linear 3 x 8 @ 100 kg like `ProgressionCoachLifecycleTest.linearPlan`. */
    private fun linearPlan(alternatives: List<Long> = emptyList()) = TrainingPlan(
        name = "Bench",
        exercises = listOf(
            PlanExercise(
                exerciseId = bench,
                orderIndex = 0,
                targetSets = 3,
                targetReps = 8,
                targetWeightKg = 100.0,
                progressionConfig = linearConfig,
                alternativeExerciseIds = alternatives
            )
        )
    )

    private fun storedSet(session: Long, exerciseId: Long, excluded: Boolean, setNumber: Int = 1) = WorkoutSetEntity(
        sessionId = session, exerciseId = exerciseId, setNumber = setNumber, reps = 8, weightKg = 30.0,
        setType = "NORMAL", completedAt = 1_500L, excludedFromExerciseHistory = excluded
    )

    private suspend fun slot(session: Long) = database.progressionDao().getTargetsForSession(session).single()

    /** [count] sets of 8 @ 100 kg on the slot of A. */
    private suspend fun logPlanned(session: Long, count: Int) {
        val target = slot(session)
        repeat(count) { index ->
            workouts.addSet(
                WorkoutSet(
                    sessionId = session, exerciseId = bench, setNumber = index + 1, reps = 8, weightKg = 100.0,
                    completedAt = LocalDateTime.now(), planTargetSnapshotId = target.id
                )
            )
        }
    }

    private fun freeSet(session: Long, exerciseId: Long, setNumber: Int, weightKg: Double = 30.0) = WorkoutSet(
        sessionId = session, exerciseId = exerciseId, setNumber = setNumber, reps = 8, weightKg = weightKg,
        completedAt = LocalDateTime.now()
    )

    private companion object {
        val linearConfig = ProgressionConfig.Linear(
            step = WeightStep(originalValue = 2.5, originalUnit = UnitSystem.METRIC, kilograms = 2.5),
            failurePolicy = FailurePolicy(),
            ruleRevision = 1
        )
    }
}
