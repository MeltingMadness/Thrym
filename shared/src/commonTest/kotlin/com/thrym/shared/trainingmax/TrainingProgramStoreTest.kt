package com.thrym.shared.trainingmax

import com.thrym.shared.analytics.SharedReadinessProjection
import com.thrym.shared.analytics.SharedTrainingAnalytics
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The program rules on the way through the iOS store. `TrainingProgramRepositoryTest` runs the same
 * cases through the Android repositories.
 */
class TrainingProgramStoreTest {
    private var now = 1_000_000L
    private val disk = object : SharedStatePersistence {
        var value: String? = null
        var writes = 0
        override fun read(): String? = value
        override fun writeAtomically(serialized: String) {
            value = serialized
            writes++
        }
    }
    private val store = SharedStateStore(
        persistence = disk,
        seedExercises = listOf(
            exerciseRow(SQUAT, "Kniebeuge", "LANGHANTEL"),
            exerciseRow(BENCH, "Bankdrücken", "LANGHANTEL"),
            exerciseRow(DEADLIFT, "Kreuzheben", "LANGHANTEL"),
            exerciseRow(PRESS, "Schulterdrücken", "LANGHANTEL"),
            exerciseRow(FRONT_SQUAT, "Frontkniebeuge", "LANGHANTEL"),
            exerciseRow(PULL_UP, "Klimmzug", "EIGENGEWICHT"),
            exerciseRow(ROWING, "Rudergerät", "CARDIO"),
        ),
        nowEpochMillis = { now },
    )
    private val data get() = store.snapshot()

    // Start

    @Test
    fun startFreezesTheWeekWithWeightsInTheUnitOfTheApp() = runTest {
        val (squatDay, _, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        store.setProgramWeek(program, 3)
        tick()

        val session = store.startWorkout("Kniebeuge", squatDay, program)

        val target = data.workoutPlanTargets.single { it.sessionId == session }
        assertEquals(listOf(67.5, 77.5, 85.0), target.setTargets.map { it.weightKg })
        assertEquals(listOf(3, 3, 3), target.setTargets.map { it.week })
        assertEquals(listOf(90.0, 90.0, 90.0), target.setTargets.map { it.trainingMaxKg })
        assertEquals(3, target.target.sets)
        assertEquals(5 to 67.5, target.target.reps to target.target.weightKg)
        assertEquals(wave, data.planExercises.single { it.planId == squatDay }.setTargets)
    }

    @Test
    fun startWithoutTrainingMaxIsRejectedWithTheListAndWritesNothing() = runTest {
        val plan = plan("Tag 2", planExercise(SQUAT, nsunsSquat, amrapRule), planExercise(FRONT_SQUAT, frontSquat))
        store.setTrainingMaxes(mapOf(PRESS to 40.0))
        val before = disk.writes

        val error = assertFailsWith<ProgramException> { store.startWorkout("Tag 2", plan) }

        assertEquals(ProgramException.Reason.MISSING_TRAINING_MAX, error.reason)
        assertEquals(listOf(SQUAT), error.exerciseIds)
        assertEquals(before, disk.writes)
        assertTrue(data.workoutSessions.isEmpty())
        val preparation = TrainingPrograms.prepareStart(data, plan, null, null, now)
        assertEquals(listOf(SQUAT), preparation.missingExerciseIds)
        assertFalse(preparation.canStart)
    }

    @Test
    fun referencedTrainingMaxIsRequiredToo() = runTest {
        val plan = plan("Front", planExercise(FRONT_SQUAT, frontSquat))

        val error = assertFailsWith<ProgramException> { store.startWorkout("Front", plan) }
        assertEquals(listOf(SQUAT), error.exerciseIds)

        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        val session = store.startWorkout("Front", plan)
        assertEquals(listOf(45.0, 57.5, 70.0), targets(session).take(3).map { it.weightKg })
    }

    @Test
    fun percentagesNeedAnExternalLoad() = runTest {
        val plan = plan("Zug", planExercise(PULL_UP, boringButBig))
        store.setTrainingMaxes(mapOf(PULL_UP to 20.0))

        val error = assertFailsWith<ProgramException> { store.startWorkout("Zug", plan) }

        assertEquals(ProgramException.Reason.NO_EXTERNAL_LOAD, error.reason)
        assertEquals(listOf(PULL_UP), error.exerciseIds)
    }

    @Test
    fun planOfOneProgramStartsInItAlsoWithoutMetaPlan() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))

        train(squatDay, metaPlan = null)
        train(benchDay, metaPlan = null)

        assertEquals(listOf<Long?>(program, program), data.workoutSessions.map { it.metaPlanId })
        assertEquals(2, position(program).week)
    }

    @Test
    fun planWithWeeksOutsideOfAProgramAsksForTheWeek() = runTest {
        val plan = plan("Welle", planExercise(SQUAT, wave, cycleRule))
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))

        val first = TrainingPrograms.prepareStart(data, plan, null, null, now)
        assertEquals(Triple(true, 1, 3), Triple(first.chooseWeek, first.week, first.weekCount))
        assertEquals(
            ProgramException.Reason.CHOOSE_WEEK,
            assertFailsWith<ProgramException> { store.startWorkout("Welle", plan) }.reason,
        )
        assertEquals(
            ProgramException.Reason.INVALID_WEEK,
            assertFailsWith<ProgramException> { store.startWorkout("Welle", plan, week = 4) }.reason,
        )

        finishWithSets(store.startWorkout("Welle", plan, week = 2))
        tick()
        assertEquals(3, TrainingPrograms.prepareStart(data, plan, null, null, now).week)
        finishWithSets(store.startWorkout("Welle", plan, week = 3))
        tick()
        assertEquals(1, TrainingPrograms.prepareStart(data, plan, null, null, now).week)
    }

    @Test
    fun plainPlansAndMetaPlansStartAsBefore() = runTest {
        val plain = plan("Normal", BackupPlanExercise(0, 0, BENCH, 0, targetSets = 3, targetReps = 8, targetWeightKg = 60.0))
        val metaPlan = metaPlan("Rotation", plain)

        finishWithSets(store.startWorkout("Normal", plain))
        tick()
        finishWithSets(store.startWorkout("Normal", plain, metaPlan))

        assertEquals(listOf(null, metaPlan), data.workoutSessions.map { it.metaPlanId })
        assertEquals(ProgramPosition(), position(metaPlan))
        assertTrue(data.workoutPlanTargets.all { it.setTargets.isEmpty() && it.target.weightKg == 60.0 })
        assertTrue(TrainingPrograms.statuses(data).isEmpty())
    }

    // Weeks

    @Test
    fun skipAsTheLastEventFinishesTheWeekAndDoesNotCountForTheNextOne() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        train(squatDay, program)
        // The skip is stored after the last event, here later than now.
        now = data.workoutSessions.last().startTime

        assertTrue(store.skipMetaPlan(program, benchDay))

        val status = TrainingPrograms.statuses(data).single()
        assertEquals(Triple(1, 2, 3), Triple(status.cycle, status.week, status.weekCount))
        assertEquals(emptyList(), status.donePlanIds)
        tick()
        train(benchDay, program)
        assertEquals(listOf(benchDay), TrainingPrograms.statuses(data).single().donePlanIds)
        assertEquals(2, position(program).week)
    }

    @Test
    fun aSkippedPlanStaysSkippedAfterWorkoutsThatDoNotCount() = runTest {
        val (squatDay, _, program) = waveProgram()
        val other = metaPlan("Anderes Programm", squatDay)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        tick()
        assertTrue(store.skipMetaPlan(program, squatDay))
        fun status() = TrainingPrograms.statuses(data).single { it.metaPlanId == program }.let { it.donePlanIds to it.skippedPlanIds }
        val skipped = listOf(squatDay) to listOf(squatDay)

        train(squatDay, program, isDeload = true)
        assertEquals(skipped, status())
        train(squatDay, other)
        assertEquals(skipped, status())
        // Trained in the program after all.
        train(squatDay, program)
        assertEquals(listOf(squatDay) to emptyList(), status())
    }

    @Test
    fun deletingTheLastOpenPlanFinishesTheWeek() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        train(squatDay, program)
        assertEquals(1, position(program).week)

        store.deleteTrainingPlan(benchDay)

        assertEquals(2, position(program).week)
    }

    @Test
    fun takingTheLastOpenPlanOutOfTheMetaPlanFinishesTheWeek() = runTest {
        val (squatDay, _, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        train(squatDay, program)

        store.saveMetaTrainingPlan(data.metaTrainingPlans.single(), listOf(BackupMetaPlanItem(0, 0, squatDay, 0)))

        assertEquals(2, position(program).week)
    }

    @Test
    fun savingAPlanTurnsAMetaPlanIntoAProgramAndBack() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, boringButBig))
        val metaPlan = metaPlan("Programm", plan)
        assertEquals(ProgramPosition(), position(metaPlan))

        savePlan(plan, planExercise(SQUAT, wave, cycleRule))
        assertEquals(ProgramPosition(1, 1, now, now), position(metaPlan))

        savePlan(plan, planExercise(SQUAT, boringButBig))
        assertEquals(ProgramPosition(), position(metaPlan))
    }

    @Test
    fun onePlanInTwoProgramsCountsForEachOnItsOwn() = runTest {
        val shared = plan("Geteilt", planExercise(SQUAT, wave, cycleRule))
        val other = plan("Anderer", planExercise(BENCH, wave, cycleRule))
        val first = metaPlan("A", shared)
        val second = metaPlan("B", shared, other)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))

        assertEquals(listOf(first, second), TrainingPrograms.prepareStart(data, shared, null, null, now).programIds)
        assertEquals(
            ProgramException.Reason.CHOOSE_PROGRAM,
            assertFailsWith<ProgramException> { store.startWorkout("Geteilt", shared) }.reason,
        )

        train(shared, first)
        assertEquals(2 to 1, position(first).week to position(second).week)
        train(shared, second)
        assertEquals(2 to 1, position(first).week to position(second).week)
        train(other, second)
        assertEquals(2 to 2, position(first).week to position(second).week)
    }

    @Test
    fun deloadAndDeletedWorkoutsLeaveTheWeek() = runTest {
        val plan = plan("Welle", planExercise(SQUAT, wave, cycleRule))
        val program = metaPlan("Programm", plan)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))

        train(plan, program, isDeload = true)
        assertEquals(1, position(program).week)
        val session = train(plan, program)
        assertEquals(2, position(program).week)
        store.deleteSession(session)
        assertEquals(2, position(program).week)
        store.setProgramWeek(program, 1)
        assertEquals(1, position(program).week)
        assertFailsWith<ProgramException> { store.setProgramWeek(program, 4) }
    }

    @Test
    fun aDeloadSwitchedOnDuringTheWorkoutDoesNotFinishTheWeek() = runTest {
        val plan = plan("Welle", planExercise(SQUAT, wave, cycleRule))
        val program = metaPlan("Programm", plan)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        val session = store.startWorkout("Welle", plan, program, isDeload = false)
        store.markSessionDeload(session)

        store.finishWorkout(session)

        assertEquals(1, position(program).week)
    }

    @Test
    fun startBringsAnImportedProgramUpToDate() = runTest {
        val plan = plan("Welle", planExercise(SQUAT, wave, cycleRule))
        val program = metaPlan("Programm", plan)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        // Like a template or a backup: a program whose first week never began.
        store.transact { state ->
            state.copy(metaTrainingPlans = state.metaTrainingPlans.map { it.withProgramPosition(ProgramPosition()) })
        }
        tick()

        finishWithSets(store.startWorkout("Welle", plan, program))

        assertEquals(2, position(program).week)
    }

    // Training max

    @Test
    fun aCycleLeadsToSuggestionsAndEveryDecisionClosesThem() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        repeat(3) { week ->
            train(squatDay, program)
            // Bench: week 3 without its AMRAP set.
            train(benchDay, program, leaveOut = if (week == 2) setOf(2) else emptySet())
        }

        val open = TrainingPrograms.openSuggestions(data, UnitSystem.METRIC)
        assertEquals(listOf<Long?>(program, program), open.map { it.metaPlanId })
        val (squat, bench) = open.map { it.suggestion }
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED to 95.0, squat.reason to squat.suggestedKg)
        assertEquals(TrainingMaxReason.TOP_SET_MISSING to 55.0, bench.reason to bench.suggestedKg)

        assertEquals(mapOf(SQUAT to 95.0), store.applyAutomaticTrainingMaxIncreases(UnitSystem.METRIC))
        assertEquals(listOf(BENCH), open().map { it.exerciseId })
        store.setTrainingMaxes(mapOf(BENCH to 55.0))
        assertEquals(emptyList(), open())
        assertEquals(emptyMap(), store.applyAutomaticTrainingMaxIncreases(UnitSystem.METRIC))
        assertEquals(2, data.trainingMaxes.count { it.exerciseId == BENCH })
    }

    @Test
    fun aSkippedLastWeekIsNoCompletedCycle() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        repeat(2) {
            train(squatDay, program)
            train(benchDay, program)
        }
        listOf(squatDay, benchDay).forEach {
            assertTrue(store.skipMetaPlan(program, it))
            tick()
        }

        assertEquals(2 to 1, position(program).let { it.cycle to it.week })
        assertEquals(
            List(2) { TrainingMaxReason.TOP_SET_MISSING to TrainingMaxChange.KEEP },
            open().map { it.reason to it.suggested },
        )
        assertEquals(emptyMap(), store.applyAutomaticTrainingMaxIncreases(UnitSystem.METRIC))
    }

    @Test
    fun aWeekLeftOutWithChangeWeekIsNoCompletedCycle() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, wave, cycleRule))
        val program = metaPlan("5-3-1", plan)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        train(plan, program)
        store.setProgramWeek(program, 3)
        train(plan, program)

        assertEquals(2, position(program).cycle)
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, open().single().reason)
        assertEquals(emptyMap(), store.applyAutomaticTrainingMaxIncreases(UnitSystem.METRIC))
    }

    @Test
    fun aDeletedWorkoutLeavesItsWeekOut() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        val squats = (1..3).map {
            val squat = train(squatDay, program)
            train(benchDay, program)
            squat
        }
        fun reasons() = open().associate { it.exerciseId to it.reason }
        assertEquals(setOf(TrainingMaxReason.CYCLE_COMPLETED), reasons().values.toSet())

        // The bench was done in every week.
        store.deleteSession(squats[1])
        val squatAsks = mapOf(SQUAT to TrainingMaxReason.TOP_SET_MISSING, BENCH to TrainingMaxReason.CYCLE_COMPLETED)
        assertEquals(squatAsks, reasons())
        store.deleteSession(squats[2])
        assertEquals(squatAsks, reasons())
    }

    @Test
    fun aStartTakesOverTheIncreasesOfACycleThatEndedWithASkip() = runTest {
        // Squat on both days, so a skipped second day leaves no week without it.
        val first = plan("Tag 1", planExercise(SQUAT, wave, cycleRule))
        val second = plan("Tag 2", planExercise(SQUAT, wave, cycleRule))
        val program = metaPlan("5-3-1", first, second)
        store.setTrainingMaxes(mapOf(SQUAT to 90.0))
        repeat(2) {
            train(first, program)
            train(second, program)
        }
        train(first, program)
        assertTrue(store.skipMetaPlan(program, second))
        tick()
        assertEquals(listOf(95.0), open().map { it.suggestedKg })

        // A start that is rejected writes nothing, also no training max.
        val pullUps = plan("Zug", planExercise(PULL_UP, boringButBig))
        val writes = disk.writes
        assertFailsWith<ProgramException> { store.startWorkout("Zug", pullUps, autoApplyTrainingMaxes = true) }
        assertEquals(writes, disk.writes)
        assertEquals(90.0, data.trainingMaxes.currentTrainingMax(SQUAT)?.valueKg)

        val session = store.startWorkout("Tag 1", first, program, autoApplyTrainingMaxes = true)

        assertEquals(listOf(95.0, 95.0, 95.0), targets(session).map { it.trainingMaxKg })
        assertEquals(95.0, data.trainingMaxes.currentTrainingMax(SQUAT)?.valueKg)
        assertEquals(emptyList(), open())
        // The workout belongs to the new training max: its missed 5+ set counts at the end of the cycle.
        tick()
        log(session, reps = mapOf(2 to 4))
        store.finishWorkout(session)
        train(second, program)
        repeat(2) {
            train(first, program)
            train(second, program)
        }
        assertEquals(listOf(TrainingMaxReason.WEEK_MISSED to 95.0), open().map { it.reason to it.suggestedKg })
    }

    @Test
    fun aStartLeavesOpenIncreasesAloneWithoutTheSetting() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        train(plan, reps = mapOf(2 to 3))

        val session = store.startWorkout("Kniebeuge", plan)

        assertEquals(127.5, targets(session).first().trainingMaxKg)
        assertEquals(listOf(130.0), open().map { it.suggestedKg })
    }

    @Test
    fun aDecisionClosesTheSuggestionAlsoWithTheClockSetBack() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        train(plan, reps = mapOf(2 to 3))
        assertEquals(listOf(130.0), open().map { it.suggestedKg })

        now = 5
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))

        assertEquals(emptyList(), open())
        assertEquals(127.5, data.trainingMaxes.currentTrainingMax(SQUAT)?.valueKg)
    }

    @Test
    fun theUnitMayChangeBetweenTwoWorkouts() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 100.0))
        val metric = train(plan, reps = mapOf(2 to 1))
        val imperial = train(plan, unit = UnitSystem.IMPERIAL, reps = mapOf(2 to 1))

        assertEquals(listOf(75.0, 85.0, 95.0), targets(metric).take(3).map { it.weightKg })
        targets(imperial).take(3).map { it.weightKg }.zip(listOf(165.0, 185.0, 210.0)).forEach { (kg, pounds) ->
            assertEquals(lb(pounds), kg, 1e-9)
        }
        assertEquals(listOf(75.0, 85.0, 95.0), targets(metric).take(3).map { it.weightKg })
    }

    @Test
    fun aWorkoutWithoutItsTopSetLeadsToNoSuggestion() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))

        train(plan, leaveOut = setOf(2))
        assertEquals(emptyList(), open())
        train(plan, reps = mapOf(2 to 6))
        assertEquals(listOf(132.5), open().map { it.suggestedKg })
    }

    @Test
    fun aTrainingMaxChangedDuringTheWorkoutCountsFromTheNextOne() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        val session = store.startWorkout("Kniebeuge", plan)
        tick()
        val before = targets(session)

        store.setTrainingMaxes(mapOf(SQUAT to 100.0))
        assertEquals(before, targets(session))
        log(session, reps = mapOf(2 to 6))
        store.finishWorkout(session)

        assertEquals(emptyList(), open())
        tick()
        assertEquals(95.0, targets(store.startWorkout("Kniebeuge", plan))[2].weightKg)
    }

    @Test
    fun aReplacedCardIsNoMissedWeekOfTheCycle() = runTest {
        val (squatDay, benchDay, program) = waveProgram()
        store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))
        repeat(3) { week ->
            if (week == 1) {
                tick()
                val session = store.startWorkout("Training", squatDay, program)
                tick()
                store.replaceExercise(session, targetOf(session).id, FRONT_SQUAT, countsForHistory = true)
                store.addSet(BackupWorkoutSet(0, session, FRONT_SQUAT, 1, 5, 60.0, "NORMAL", now))
                store.finishWorkout(session)
                tick()
            } else {
                train(squatDay, program)
            }
            train(benchDay, program)
        }

        assertEquals(2, position(program).cycle) // the week counts as trained
        val squat = open().single { it.exerciseId == SQUAT }
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED to 95.0, squat.reason to squat.suggestedKg)
    }

    @Test
    fun aReplacedAmrapCardLeadsToNoSuggestion() = runTest {
        val plan = plan("Kniebeuge", planExercise(SQUAT, nsunsSquat, amrapRule))
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        tick()
        val session = store.startWorkout("Kniebeuge", plan)
        tick()
        log(session, reps = mapOf(2 to 6), leaveOut = (3..8).toSet())

        store.replaceExercise(session, targetOf(session).id, FRONT_SQUAT, countsForHistory = true)
        store.finishWorkout(session)

        assertEquals(emptyList(), open())
    }

    @Test
    fun firstTrainingMaxIgnoresSetsThatDoNotCount() = runTest {
        val plan = plan("Bank", planExercise(BENCH, List(3) { PlannedSet(reps = 5, weightKg = 80.0) }))
        val session = store.startWorkout("Bank", plan)
        store.replaceExercise(session, targetOf(session).id, SQUAT, countsForHistory = false)
        store.addSet(BackupWorkoutSet(0, session, SQUAT, 1, 5, 120.0, "NORMAL", now))

        store.finishWorkout(session)

        assertNull(TrainingPrograms.firstTrainingMaxKg(data, SQUAT, 90.0, UnitSystem.METRIC, now))
    }

    @Test
    fun invalidTrainingMaxIsRejected() = runTest {
        listOf(0.0, -5.0, 1_000.5, Double.NaN).forEach { value ->
            val error = assertFailsWith<ProgramException> { store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to value)) }
            assertEquals(ProgramException.Reason.INVALID_TRAINING_MAX, error.reason)
        }
        assertTrue(data.trainingMaxes.isEmpty())
    }

    @Test
    fun firstTrainingMaxComesFromWhatWasLifted() = runTest {
        val session = store.startWorkout("Frei")
        fun first() = TrainingPrograms.firstTrainingMaxKg(data, SQUAT, 90.0, UnitSystem.METRIC, now)
        assertNull(first())
        store.addSet(BackupWorkoutSet(0, session, SQUAT, 1, 5, 120.0, "NORMAL", now))

        store.finishWorkout(session)

        assertEquals(125.0, first())
    }

    // What leaves percentages alone

    @Test
    fun performedValuesSkipPercentWeeksAndCardioEvenAfterAPlanChange() = runTest {
        val cardio = listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 600)))
        val amrap = listOf(PlannedSet(reps = 5, weightKg = 40.0), PlannedSet(reps = 8, weightKg = 40.0, amrap = true))
        val plan = plan(
            "Gemischt",
            planExercise(SQUAT, nsunsSquat, amrapRule),
            planExercise(ROWING, cardio),
            planExercise(PRESS, amrap),
        )
        store.setTrainingMaxes(mapOf(SQUAT to 127.5))
        val session = store.startWorkout("Gemischt", plan)
        log(session, exerciseId = SQUAT)
        val press = data.workoutPlanTargets.single { it.sessionId == session && it.exerciseId == PRESS }
        listOf(6 to 42.5, 12 to 42.5).forEachIndexed { index, (reps, weight) ->
            store.addSet(BackupWorkoutSet(0, session, PRESS, index + 1, reps, weight, "NORMAL", now, planTargetSnapshotId = press.id))
        }
        store.finishWorkout(session)

        store.applyPerformedSetTargets(session)

        val exercises = data.planExercises.filter { it.planId == plan }.sortedBy { it.orderIndex }
        assertEquals(nsunsSquat, exercises[0].setTargets)
        assertEquals(amrapRule, exercises[0].progression)
        assertEquals(cardio, exercises[1].setTargets)
        assertEquals(listOf(6 to 42.5, 8 to 42.5), exercises[2].setTargets.map { it.reps to it.weightKg })
        assertEquals(listOf(false, true), exercises[2].setTargets.map { it.amrap })
    }

    @Test
    fun percentExercisesAreNoSignOfFatigue() = runTest {
        val day = 24L * 60 * 60 * 1_000
        now = 400 * day
        val percent = plan("Prozent", planExercise(SQUAT, nsunsSquat, amrapRule))
        val plain = plan("Normal", planExercise(BENCH, List(3) { PlannedSet(reps = 5, weightKg = 80.0) }))
        // Both lose strength week by week.
        listOf(130.0, 125.0, 115.0, 100.0).forEachIndexed { week, max ->
            now = (400 + 7 * week) * day
            store.setTrainingMaxes(mapOf(SQUAT to max))
            train(percent)
            now += day
            train(plain, weightFactor = 1.0 - week * 0.05)
        }

        val readiness = SharedTrainingAnalytics.summarize(data, now, "UTC", weekStartsSunday = false).readiness
        assertEquals(BENCH, readiness.strongestExerciseId)
        assertEquals(1, readiness.analyzedCompoundCount)
        val assessment = SharedReadinessProjection.assess(data, now, "UTC")
        assertFalse(assessment.trainingTrend.exercises.any { it.exerciseId == SQUAT })
    }

    // Helpers

    private fun exerciseRow(id: Long, name: String, category: String) =
        BackupExercise(id, name, "BRUST", "", category, isCustom = false, notes = "")

    private fun planExercise(
        exerciseId: Long,
        sets: List<PlannedSet>,
        progression: BackupProgressionConfig = manual,
    ) = BackupPlanExercise(
        id = 0, planId = 0, exerciseId = exerciseId, orderIndex = 0,
        targetSets = PlannedSets.planSetCount(sets), targetReps = sets.first().reps, targetWeightKg = 0.0,
        progression = progression, setTargets = sets,
    )

    private suspend fun plan(name: String, vararg exercises: BackupPlanExercise): Long =
        store.saveTrainingPlan(BackupTrainingPlan(0, name, 0), exercises.toList())

    private suspend fun savePlan(planId: Long, vararg exercises: BackupPlanExercise) =
        store.saveTrainingPlan(data.trainingPlans.single { it.id == planId }, exercises.toList())

    private suspend fun metaPlan(name: String, vararg planIds: Long): Long =
        store.saveMetaTrainingPlan(BackupMetaTrainingPlan(0, name, 0), planIds.map { BackupMetaPlanItem(0, 0, it, 0) })

    private suspend fun waveProgram(): Triple<Long, Long, Long> {
        val squatDay = plan("Kniebeuge", planExercise(SQUAT, wave, cycleRule))
        val benchDay = plan("Bank", planExercise(BENCH, wave, tmRule("TM_CYCLE")))
        return Triple(squatDay, benchDay, metaPlan("5-3-1", squatDay, benchDay))
    }

    private fun position(metaPlanId: Long) = data.metaTrainingPlans.single { it.id == metaPlanId }.programPosition

    private fun targets(sessionId: Long) = data.workoutPlanTargets.first { it.sessionId == sessionId }.setTargets

    private fun targetOf(sessionId: Long) = data.workoutPlanTargets.single { it.sessionId == sessionId }

    private fun open() = TrainingPrograms.openSuggestions(data, UnitSystem.METRIC).map { it.suggestion }

    private fun tick() {
        now += 60_000
    }

    /** A whole workout; [reps] and [leaveOut] change single sets by their index. */
    private suspend fun train(
        planId: Long,
        metaPlan: Long? = null,
        isDeload: Boolean = false,
        unit: UnitSystem = UnitSystem.METRIC,
        reps: Map<Int, Int> = emptyMap(),
        leaveOut: Set<Int> = emptySet(),
        weightFactor: Double = 1.0,
    ): Long {
        tick()
        val session = store.startWorkout("Training", planId, metaPlan, isDeload, unit)
        tick()
        log(session, reps, leaveOut, weightFactor)
        store.finishWorkout(session)
        tick()
        return session
    }

    /** A workout without a set would be discarded. */
    private suspend fun finishWithSets(session: Long) {
        log(session)
        if (data.workoutSets.none { it.sessionId == session }) {
            val target = targetOf(session)
            store.addSet(
                BackupWorkoutSet(
                    0, session, target.exerciseId, 1, target.target.reps, target.target.weightKg, "NORMAL", now,
                    planTargetSnapshotId = target.id,
                ),
            )
        }
        store.finishWorkout(session)
    }

    private suspend fun log(
        session: Long,
        reps: Map<Int, Int> = emptyMap(),
        leaveOut: Set<Int> = emptySet(),
        weightFactor: Double = 1.0,
        exerciseId: Long? = null,
    ) {
        data.workoutPlanTargets
            .filter { it.sessionId == session && (exerciseId == null || it.exerciseId == exerciseId) }
            .forEach { target ->
                target.setTargets.forEachIndexed { index, set ->
                    if (index in leaveOut) return@forEachIndexed
                    store.addSet(
                        BackupWorkoutSet(
                            0, session, target.exerciseId, index + 1, reps[index] ?: set.reps,
                            set.weightKg * weightFactor, "NORMAL", now, planTargetSnapshotId = target.id,
                        ),
                    )
                }
            }
    }

    private companion object {
        const val PULL_UP = 6L
        const val ROWING = 7L
        val frontSquat = nsunsSecond(5 to 35, 5 to 45, 55, of = SQUAT)
    }
}
