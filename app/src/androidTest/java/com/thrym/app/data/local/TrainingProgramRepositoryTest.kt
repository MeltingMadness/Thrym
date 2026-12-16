package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.DeloadRepositoryImpl
import com.thrym.app.data.repository.MetaTrainingPlanRepositoryImpl
import com.thrym.app.data.repository.TrainingMaxRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.trainingmax.ProgramException
import com.thrym.shared.trainingmax.TrainingMaxReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The program rules on the way through the Android repositories and Room. `TrainingProgramStoreTest`
 * in `:shared` runs the same cases through the iOS store.
 */
@RunWith(AndroidJUnit4::class)
class TrainingProgramRepositoryTest {

    private lateinit var database: ThrymDatabase
    private lateinit var programs: TrainingMaxRepositoryImpl
    private lateinit var workouts: WorkoutRepositoryImpl
    private lateinit var plans: TrainingPlanRepositoryImpl
    private lateinit var metaPlans: MetaTrainingPlanRepositoryImpl
    private val unit = MutableStateFlow(UnitSystem.METRIC)
    private val autoApply = MutableStateFlow(false)
    private var deload: DeloadMode? = null
    private var squat = 0L
    private var bench = 0L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        ).build()
        val transactions = RoomTransactionRunner(database)
        programs = TrainingMaxRepositoryImpl(database, transactions, unit, autoApply)
        workouts = WorkoutRepositoryImpl(
            database.workoutSessionDao(), database.workoutSetDao(), database.personalRecordDao(),
            database.trainingPlanDao(), database.progressionDao(), transactions,
            trainingMaxRepository = programs
        ) { deload }
        plans = TrainingPlanRepositoryImpl(database.trainingPlanDao(), programs)
        metaPlans = MetaTrainingPlanRepositoryImpl(database.metaTrainingPlanDao(), programs)
        runBlocking {
            squat = exercise("Squat")
            bench = exercise("Bench")
        }
    }

    @After
    fun tearDown() = database.close()

    // Start

    @Test
    fun startFreezesTheWeekWithWeightsInTheUnitOfTheApp() = runBlocking {
        val (squatDay, _, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))
        programs.setProgramWeek(program, 3)

        val session = workouts.startWorkout("Squat", squatDay, program)

        val stored = database.progressionDao().getTargetsForSession(session).single()
        val targets = PlannedSets.decode(stored.setTargetsJson)
        assertEquals(listOf(67.5, 77.5, 85.0), targets.map { it.weightKg })
        assertEquals(listOf(3, 3, 3), targets.map { it.week })
        assertEquals(listOf(90.0, 90.0, 90.0), targets.map { it.trainingMaxKg })
        assertEquals(Triple(3, 5, 67.5), Triple(stored.target.sets, stored.target.reps, stored.target.weightKg))
        assertEquals(wave, plans.getPlanById(squatDay)!!.exercises.single().setTargets)
    }

    @Test
    fun startWithoutTrainingMaxIsRejectedWithTheListAndWritesNothing() = runBlocking {
        val plan = plan("Front", planExercise(bench, listOf(PlannedSet(reps = 5, percent = 70.0, percentOfExerciseId = squat))))

        val error = rejected { workouts.startWorkout("Front", plan) }

        assertEquals(ProgramException.Reason.MISSING_TRAINING_MAX, error.reason)
        assertEquals(listOf(squat), error.exerciseIds)
        assertTrue(database.workoutSessionDao().getAllSessionsList().isEmpty())
        assertTrue(database.progressionDao().getAllTargets().isEmpty())
        assertEquals(listOf(squat), programs.prepareStart(plan).missingExerciseIds)
    }

    @Test
    fun percentagesNeedAnExternalLoad() = runBlocking {
        val pullUp = exercise("Pull-up", "EIGENGEWICHT")
        val plan = plan("Pull", planExercise(pullUp, listOf(PlannedSet(reps = 5, percent = 70.0))))
        programs.setTrainingMaxes(mapOf(pullUp to 20.0))

        val error = rejected { workouts.startWorkout("Pull", plan) }

        assertEquals(ProgramException.Reason.NO_EXTERNAL_LOAD, error.reason)
        assertEquals(listOf(pullUp), error.exerciseIds)
    }

    @Test
    fun planOfOneProgramStartsInItAlsoWithoutMetaPlan() = runBlocking {
        val (squatDay, benchDay, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))

        train(squatDay)
        train(benchDay)

        assertEquals(listOf<Long?>(program, program), database.workoutSessionDao().getAllSessionsList().map { it.metaPlanId })
        assertEquals(2, week(program))
    }

    @Test
    fun planWithWeeksOutsideOfAProgramAsksForTheWeek() = runBlocking {
        val plan = plan("Wave", planExercise(squat, wave, cycleRule))
        programs.setTrainingMaxes(mapOf(squat to 90.0))

        val first = programs.prepareStart(plan)
        assertEquals(Triple(true, 1, 3), Triple(first.chooseWeek, first.week, first.weekCount))
        assertEquals(ProgramException.Reason.CHOOSE_WEEK, rejected { workouts.startWorkout("Wave", plan) }.reason)

        workouts.finishWorkout(workouts.startWorkout("Wave", plan, week = 2))
        assertEquals(3, programs.prepareStart(plan).week)
    }

    @Test
    fun plainPlansKeepTheirStoredTargetsAndMetaPlan() = runBlocking {
        val sets = listOf(PlannedSet(kind = "WARMUP", reps = 10, weightKg = 20.0), PlannedSet(reps = 8, weightKg = 60.0))
        val plan = plan("Plain", planExercise(bench, sets))
        val metaPlan = metaPlan("Rotation", plan)

        train(plan)
        val session = train(plan, metaPlan)

        assertEquals(listOf(null, metaPlan), database.workoutSessionDao().getAllSessionsList().map { it.metaPlanId })
        val planned = database.trainingPlanDao().getExercisesForPlan(plan).single()
        assertEquals(planned.setTargetsJson, database.progressionDao().getTargetsForSession(session).single().setTargetsJson)
        assertNull(database.metaTrainingPlanDao().getMetaPlanById(metaPlan)!!.programWeekStartedAt)
        assertTrue(programs.observePrograms().first().isEmpty())
    }

    // Weeks

    @Test
    fun skipAsTheLastEventFinishesTheWeek() = runBlocking {
        val (squatDay, benchDay, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))
        train(squatDay, program)

        assertTrue(metaPlans.skipCurrentSubPlan(program, benchDay))

        val status = programs.observePrograms().first().single()
        assertEquals(Triple(1, 2, 3), Triple(status.cycle, status.week, status.weekCount))
        assertEquals(emptyList<Long>(), status.donePlanIds)
    }

    @Test
    fun deletingTheLastOpenPlanFinishesTheWeek() = runBlocking {
        val (squatDay, benchDay, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0))
        train(squatDay, program)
        assertEquals(1, week(program))

        plans.deletePlan(benchDay)

        assertEquals(2, week(program))
    }

    @Test
    fun savingPlansAndMetaPlansMovesTheWeekToo() = runBlocking {
        val (squatDay, _, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0))
        train(squatDay, program)
        metaPlans.saveMetaPlan(
            metaPlans.getMetaPlanById(program)!!.copy(items = listOf(MetaTrainingPlanItem(trainingPlanId = squatDay, orderIndex = 0)))
        )
        assertEquals(2, week(program))

        // Without weeks and training max progression it is an ordinary meta plan again.
        val plan = plans.getPlanById(squatDay)!!
        plans.savePlan(plan.copy(exercises = listOf(planExercise(squat, listOf(PlannedSet(reps = 5, percent = 80.0))))))
        val stored = database.metaTrainingPlanDao().getMetaPlanById(program)!!
        assertEquals(1, stored.programWeek)
        assertNull(stored.programWeekStartedAt)
    }

    @Test
    fun onePlanInTwoProgramsCountsForEachOnItsOwn() = runBlocking {
        val shared = plan("Shared", planExercise(squat, wave, cycleRule))
        val other = plan("Other", planExercise(bench, wave, cycleRule))
        val first = metaPlan("A", shared)
        val second = metaPlan("B", shared, other)
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))

        assertEquals(listOf(first, second), programs.prepareStart(shared).programIds)
        assertEquals(ProgramException.Reason.CHOOSE_PROGRAM, rejected { workouts.startWorkout("Shared", shared) }.reason)
        train(shared, first)
        assertEquals(2 to 1, week(first) to week(second))
        train(shared, second)
        train(other, second)
        assertEquals(2 to 2, week(first) to week(second))
    }

    @Test
    fun deloadAndDeletedWorkoutsLeaveTheWeek() = runBlocking {
        val plan = plan("Wave", planExercise(squat, wave, cycleRule))
        val program = metaPlan("Program", plan)
        programs.setTrainingMaxes(mapOf(squat to 90.0))

        deload = DeloadMode.HALVE_SET_VOLUME
        train(plan, program)
        assertEquals(1, week(program))
        deload = null
        val session = train(plan, program)
        assertEquals(2, week(program))
        workouts.deleteSession(session)
        assertEquals(2, week(program))
        assertEquals(ProgramException.Reason.INVALID_WEEK, rejected { programs.setProgramWeek(program, 4) }.reason)
    }

    // Training max

    @Test
    fun aCycleLeadsToSuggestionsAndEveryDecisionClosesThem() = runBlocking {
        val (squatDay, benchDay, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))
        repeat(3) { week ->
            train(squatDay, program)
            // Bench: week 3 without its AMRAP set.
            train(benchDay, program, leaveOut = if (week == 2) setOf(2) else emptySet())
        }

        val open = programs.observeSuggestions().first()
        assertEquals(listOf<Long?>(program, program), open.map { it.metaPlanId })
        val (squatSuggestion, benchSuggestion) = open.map { it.suggestion }
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED to 95.0, squatSuggestion.reason to squatSuggestion.suggestedKg)
        assertEquals(TrainingMaxReason.TOP_SET_MISSING to 55.0, benchSuggestion.reason to benchSuggestion.suggestedKg)

        assertEquals(mapOf(squat to 95.0), programs.applyAutomaticIncreases())
        assertEquals(listOf(bench), programs.observeSuggestions().first().map { it.suggestion.exerciseId })
        programs.setTrainingMaxes(mapOf(bench to 55.0))
        assertTrue(programs.observeSuggestions().first().isEmpty())
    }

    @Test
    fun aSkippedLastWeekIsNoCompletedCycle() = runBlocking {
        val (squatDay, benchDay, program) = waveProgram()
        programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 55.0))
        repeat(2) {
            train(squatDay, program)
            train(benchDay, program)
        }
        val reasons = async(Dispatchers.IO) {
            programs.observeSuggestions().first { it.isNotEmpty() }.map { it.suggestion.reason }
        }
        listOf(squatDay, benchDay).forEach {
            assertTrue(metaPlans.skipCurrentSubPlan(program, it))
            delay(2)
        }

        assertEquals(1, week(program))
        assertEquals(List(2) { TrainingMaxReason.TOP_SET_MISSING }, withTimeout(10_000) { reasons.await() })
        assertTrue(programs.applyAutomaticIncreases().isEmpty())
    }

    @Test
    fun aStartTakesOverTheIncreasesOfACycleThatEndedWithASkip() = runBlocking {
        // Squat on both days, so a skipped second day leaves no week without it.
        val first = plan("Day 1", planExercise(squat, wave, cycleRule))
        val second = plan("Day 2", planExercise(squat, wave, cycleRule))
        val program = metaPlan("5-3-1", first, second)
        programs.setTrainingMaxes(mapOf(squat to 90.0))
        repeat(2) {
            train(first, program)
            train(second, program)
        }
        train(first, program)
        assertTrue(metaPlans.skipCurrentSubPlan(program, second))
        delay(2)
        autoApply.value = true

        // A start that is rejected writes nothing, also no training max.
        val pullUps = plan("Pull", planExercise(exercise("Pull-up", "EIGENGEWICHT"), listOf(PlannedSet(reps = 5, percent = 70.0))))
        rejected { workouts.startWorkout("Pull", pullUps) }
        assertEquals(90.0, programs.observeTrainingMaxes().first().currentTrainingMax(squat)!!.valueKg, 0.0)

        val session = workouts.startWorkout("Day 1", first, program)

        assertEquals(listOf(95.0, 95.0, 95.0), targets(session).map { it.trainingMaxKg })
        val entry = programs.observeTrainingMaxes().first().currentTrainingMax(squat)!!
        assertEquals(95.0, entry.valueKg, 0.0)
        // The workout belongs to the new training max.
        assertTrue(database.workoutSessionDao().getSessionById(session)!!.startTime >= entry.recordedAt)
        assertTrue(programs.observeSuggestions().first().isEmpty())
    }

    @Test
    fun theUnitMayChangeBetweenTwoWorkouts() = runBlocking {
        val plan = plan("Squat", planExercise(squat, amrapSets, amrapRule))
        programs.setTrainingMaxes(mapOf(squat to 100.0))
        val metric = train(plan)
        unit.value = UnitSystem.IMPERIAL
        val imperial = train(plan)

        assertEquals(listOf(75.0, 85.0, 95.0), targets(metric).map { it.weightKg })
        targets(imperial).map { it.weightKg }.zip(listOf(165.0, 185.0, 210.0)).forEach { (kg, pounds) ->
            assertEquals(WeightFormatting.convertToKg(pounds, UnitSystem.IMPERIAL), kg, 1e-9)
        }
    }

    @Test
    fun aWorkoutWithoutItsTopSetLeadsToNoSuggestion() = runBlocking {
        val plan = plan("Squat", planExercise(squat, amrapSets, amrapRule))
        programs.setTrainingMaxes(mapOf(squat to 127.5))

        train(plan, leaveOut = setOf(2))
        assertTrue(programs.observeSuggestions().first().isEmpty())
        train(plan, reps = mapOf(2 to 6))
        assertEquals(listOf(132.5), programs.observeSuggestions().first().map { it.suggestion.suggestedKg })
    }

    @Test
    fun aReplacedTrainingMaxSlotLeadsToNoSuggestion() = runBlocking {
        val plan = plan("Squat", planExercise(squat, amrapSets, amrapRule))
        programs.setTrainingMaxes(mapOf(squat to 127.5))
        val session = workouts.startWorkout("Squat", plan)
        // Without the swap this would lead to 132.5 (see aWorkoutWithoutItsTopSetLeadsToNoSuggestion).
        log(session, reps = mapOf(2 to 6))
        val target = database.progressionDao().getTargetsForSession(session).single()

        workouts.replaceExercise(session, target.id, bench, true)
        workouts.finishWorkout(session)

        assertTrue(programs.observeSuggestions().first().isEmpty())
    }

    @Test
    fun theFirstTrainingMaxIgnoresSetsThatDoNotCount() = runBlocking {
        val separate = database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1_000L, endTime = 2_000L))
        database.workoutSetDao().insert(
            WorkoutSetEntity(
                sessionId = separate, exerciseId = squat, setNumber = 1, reps = 5, weightKg = 140.0,
                setType = "NORMAL", completedAt = 1_500L, excludedFromExerciseHistory = true
            )
        )
        val session = workouts.startWorkout("Free")
        workouts.addSet(WorkoutSet(sessionId = session, exerciseId = squat, setNumber = 1, reps = 5, weightKg = 120.0, completedAt = LocalDateTime.now()))
        workouts.finishWorkout(session)

        assertEquals(125.0, programs.firstTrainingMaxKg(squat, 90.0)!!, 0.0)
    }

    @Test
    fun aTrainingMaxChangedDuringTheWorkoutCountsFromTheNextOne() = runBlocking {
        val plan = plan("Squat", planExercise(squat, amrapSets, amrapRule))
        programs.setTrainingMaxes(mapOf(squat to 127.5))
        val session = workouts.startWorkout("Squat", plan)
        delay(2)
        val before = targets(session)

        programs.setTrainingMaxes(mapOf(squat to 100.0))
        assertEquals(before, targets(session))
        log(session, reps = mapOf(2 to 6))
        workouts.finishWorkout(session)

        assertTrue(programs.observeSuggestions().first().isEmpty())
        assertEquals(95.0, targets(workouts.startWorkout("Squat", plan))[2].weightKg, 0.0)
    }

    @Test
    fun trainingMaxesAreValidatedAndOfferedFromWhatWasLifted() = runBlocking {
        val error = rejected { programs.setTrainingMaxes(mapOf(squat to 90.0, bench to 1_000.5)) }
        assertEquals(ProgramException.Reason.INVALID_TRAINING_MAX, error.reason)
        assertTrue(programs.observeTrainingMaxes().first().isEmpty())

        assertNull(programs.firstTrainingMaxKg(squat, 90.0))
        val session = workouts.startWorkout("Free")
        workouts.addSet(WorkoutSet(sessionId = session, exerciseId = squat, setNumber = 1, reps = 5, weightKg = 120.0, completedAt = LocalDateTime.now()))
        workouts.finishWorkout(session)
        assertEquals(125.0, programs.firstTrainingMaxKg(squat, 90.0)!!, 0.0)

        programs.setTrainingMaxes(mapOf(squat to 125.0))
        assertEquals(125.0, programs.observeTrainingMaxes().first().currentTrainingMax(squat)!!.valueKg, 0.0)
    }

    // What leaves percentages alone

    @Test
    fun performedValuesAndTheNormalProgressionSkipPercentages() = runBlocking {
        val amrap = listOf(PlannedSet(reps = 5, weightKg = 40.0), PlannedSet(reps = 8, weightKg = 40.0, amrap = true))
        val plan = plan("Mixed", planExercise(squat, amrapSets, amrapRule), planExercise(bench, amrap).copy(orderIndex = 1))
        programs.setTrainingMaxes(mapOf(squat to 127.5))
        val session = train(plan, reps = mapOf(0 to 6, 1 to 12))

        plans.applyPerformedSetTargets(session)

        val exercises = plans.getPlanById(plan)!!.exercises
        assertEquals(amrapSets, exercises[0].setTargets)
        assertEquals(amrapRule, exercises[0].progressionConfig)
        assertEquals(listOf(6, 8), exercises[1].setTargets.map { it.reps })
        assertTrue(database.progressionDao().getCompletedSessionIdsWithMissingOutcomes().isEmpty())
        assertFalse(database.progressionDao().getTargetsWithPercentages(listOf(session)).isEmpty())
        val deloadRepository = DeloadRepositoryImpl(
            database.workoutSessionDao(), database.workoutSetDao(), database.exerciseDao(), database.progressionDao()
        )
        assertTrue(deloadRepository.assess().strongestExerciseId != squat)
    }

    // Helpers

    private suspend fun exercise(name: String, category: String = "LANGHANTEL"): Long = database.exerciseDao().insert(
        ExerciseEntity(name = name, primaryMuscleGroup = "BEINE", secondaryMuscleGroups = "", category = category, isCustom = true)
    )

    private fun planExercise(
        exerciseId: Long,
        sets: List<PlannedSet>,
        config: ProgressionConfig = ProgressionConfig.Manual()
    ) = PlanExercise(
        exerciseId = exerciseId, orderIndex = 0, targetSets = PlannedSets.planSetCount(sets),
        targetReps = sets.first().reps, targetWeightKg = 0.0, progressionConfig = config, setTargets = sets
    )

    private suspend fun plan(name: String, vararg exercises: PlanExercise): Long =
        plans.savePlan(TrainingPlan(name = name, exercises = exercises.toList()))

    private suspend fun metaPlan(name: String, vararg planIds: Long): Long = metaPlans.saveMetaPlan(
        MetaTrainingPlan(name = name, items = planIds.mapIndexed { index, id -> MetaTrainingPlanItem(trainingPlanId = id, orderIndex = index) })
    )

    private suspend fun waveProgram(): Triple<Long, Long, Long> {
        val squatDay = plan("Squat", planExercise(squat, wave, cycleRule))
        val benchDay = plan("Bench", planExercise(bench, wave, rule(ProgressionScheme.TM_CYCLE, 2.5)))
        return Triple(squatDay, benchDay, metaPlan("5-3-1", squatDay, benchDay))
    }

    private suspend fun week(metaPlanId: Long) = database.metaTrainingPlanDao().getMetaPlanById(metaPlanId)!!.programWeek

    private suspend fun targets(sessionId: Long) =
        PlannedSets.decode(database.progressionDao().getTargetsForSession(sessionId).first().setTargetsJson)

    private suspend fun train(
        planId: Long,
        metaPlanId: Long? = null,
        reps: Map<Int, Int> = emptyMap(),
        leaveOut: Set<Int> = emptySet()
    ): Long {
        val session = workouts.startWorkout("Workout", planId, metaPlanId)
        log(session, reps, leaveOut)
        delay(2)
        workouts.finishWorkout(session)
        delay(2)
        return session
    }

    private suspend fun log(session: Long, reps: Map<Int, Int> = emptyMap(), leaveOut: Set<Int> = emptySet()) {
        database.progressionDao().getTargetsForSession(session).forEach { target ->
            PlannedSets.decode(target.setTargetsJson).filter { it.isWorkSet }.forEachIndexed { index, set ->
                if (index in leaveOut) return@forEachIndexed
                workouts.addSet(
                    WorkoutSet(
                        sessionId = session, exerciseId = target.exerciseId, setNumber = index + 1,
                        reps = reps[index] ?: set.reps, weightKg = set.weightKg, completedAt = LocalDateTime.now(),
                        planTargetSnapshotId = target.id
                    )
                )
            }
        }
    }

    private suspend fun rejected(block: suspend () -> Unit): ProgramException {
        try {
            block()
        } catch (error: ProgramException) {
            return error
        }
        fail("Expected a ProgramException")
        throw AssertionError()
    }

    private companion object {
        fun rule(scheme: ProgressionScheme, step: Double, stallThreshold: Int = 2) = ProgressionConfig.TrainingMax(
            scheme, WeightStep(step, UnitSystem.METRIC, step), FailurePolicy(stallThreshold = stallThreshold)
        )

        val cycleRule = rule(ProgressionScheme.TM_CYCLE, 5.0)
        val amrapRule = rule(ProgressionScheme.TM_AMRAP, 2.5, stallThreshold = 3)

        /** 5/3/1: three top sets a week, the last one AMRAP. */
        val wave = listOf(
            listOf(5 to 65.0, 5 to 75.0, 5 to 85.0),
            listOf(3 to 70.0, 3 to 80.0, 3 to 90.0),
            listOf(5 to 75.0, 3 to 85.0, 1 to 95.0)
        ).flatMapIndexed { week, sets ->
            sets.mapIndexed { index, (reps, percent) ->
                PlannedSet(reps = reps, percent = percent, amrap = index == 2, week = week + 1)
            }
        }

        /** The first three sets of nSuns: the AMRAP set at 95 % decides. */
        val amrapSets = listOf(
            PlannedSet(reps = 5, percent = 75.0),
            PlannedSet(reps = 3, percent = 85.0),
            PlannedSet(reps = 1, percent = 95.0, amrap = true)
        )
    }
}
