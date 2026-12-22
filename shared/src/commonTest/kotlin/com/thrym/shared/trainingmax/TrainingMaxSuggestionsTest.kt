package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.model.UnitSystem.IMPERIAL
import com.thrym.shared.model.UnitSystem.METRIC
import com.thrym.shared.plans.PlannedSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrainingMaxSuggestionsTest {
    // --- TM_CYCLE ---

    private val topSet = 2
    private val squatWave = wave + firstSetLast
    private val squatMax = max(SQUAT, 90.0, recordedAt = 100)
    private val secondCycle = ProgramPosition(cycle = 2, week = 1, weekStartedAt = 1_000, cycleStartedAt = 1_000)

    /** A squat workout of [week]; [topReps] null leaves the top set out. */
    private fun squat(
        week: Int,
        startTime: Long = 100L + week * 100,
        topReps: Int? = 5,
        metaPlanId: Long? = PROGRAM,
        isDeload: Boolean = false,
    ) = card(
        startTime, startTime, SQUAT, squatWave, 90.0, cycleRule, week, 3, metaPlanId, isDeload,
        reps = mapOf(topSet to topReps),
    )

    private fun afterCycle(
        vararg cards: TrainingMaxCard,
        position: ProgramPosition = secondCycle,
        exercises: List<ProgramExercise> = listOf(exercise(SQUAT, squatWave, cycleRule)),
        trainingMaxes: List<BackupTrainingMax> = listOf(squatMax),
        unit: UnitSystem = METRIC,
        skips: List<ProgramEvent> = emptyList(),
    ) = TrainingMaxSuggestions.afterCycle(
        PROGRAM, position, exercises.map { it.planId }.distinct(), exercises,
        cards.filter { it.metaPlanId == PROGRAM && !it.isDeload }.map { ProgramEvent(1, it.startTime, isSkip = false) } + skips,
        trainingMaxes, cards.toList(), unit,
    )

    private fun skip(at: Long, planId: Long = 1) = ProgramEvent(planId, at, isSkip = true)

    @Test
    fun aCompletedCycleRaisesEachExerciseOnce() {
        val result = afterCycle(squat(1), squat(1, 210), squat(2, topReps = 3), squat(3, topReps = 1)).single()

        assertEquals(TrainingMaxChange.INCREASE, result.suggested)
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, result.reason)
        assertEquals(90.0, result.currentKg)
        assertEquals(95.0, result.suggestedKg)
        assertEquals(80.0, result.reducedKg)
        assertTrue(result.isSafeIncrease)
    }

    @Test
    fun benchAndPressGoUpBySmallerSteps() {
        val bench = (1..3).map { card(it.toLong(), 200L * it, BENCH, wave, 55.0, tmRule("TM_CYCLE", 2.5), week = it, weekCount = 3) }
        val result = afterCycle(
            *bench.toTypedArray(),
            exercises = listOf(exercise(BENCH, wave, tmRule("TM_CYCLE", 2.5))),
            trainingMaxes = listOf(max(BENCH, 55.0, 100)),
        )
        assertEquals(57.5, result.single().suggestedKg)
    }

    @Test
    fun oneMissedWeekKeepsTwoReduce() {
        // Missed twice in the same week, as the beginner version trains the squat on two days.
        val one = afterCycle(squat(1), squat(2, 300, topReps = 2), squat(2, 310, topReps = 2), squat(3)).single()
        assertEquals(TrainingMaxReason.WEEK_MISSED to TrainingMaxChange.KEEP, one.reason to one.suggested)
        assertEquals(1, one.missedWeeks)
        assertEquals(90.0, one.suggestedKg)

        val two = afterCycle(squat(1), squat(2, topReps = 2), squat(3, 400, topReps = null), squat(1, 500, topReps = 4)).single()
        assertEquals(TrainingMaxReason.WEEKS_MISSED to TrainingMaxChange.REDUCE, two.reason to two.suggested)
        assertEquals(2, two.missedWeeks)
        assertEquals(80.0, two.suggestedKg) // 81, down to the grid
        assertTrue(!one.isSafeIncrease && !two.isSafeIncrease)
    }

    @Test
    fun theSameWeekOfTwoCyclesCountsTwice() {
        // "Later" was chosen after the first cycle, so both cycles are judged together.
        val result = afterCycle(
            squat(1), squat(2), squat(3, topReps = null), squat(3, 410, topReps = 0),
            squat(1, 500, topReps = 4), squat(2, 600), squat(3, 700), squat(1, 800, topReps = 4),
        )
        assertEquals(2, result.single().missedWeeks)
    }

    @Test
    fun aMissingOrTooLightTopSetAsks() {
        // Zero reps cannot be recorded, so a failed 1+ set is simply not there.
        val missing = afterCycle(squat(1), squat(2), squat(3, topReps = null)).single()
        assertEquals(TrainingMaxReason.TOP_SET_MISSING to TrainingMaxChange.KEEP, missing.reason to missing.suggested)
        assertEquals(95.0, missing.increasedKg)
        assertEquals(80.0, missing.reducedKg)

        fun withTopWeight(weightKg: Double): TrainingMaxReason {
            val third = squat(3)
            val sets = third.sets.mapIndexed { index, set -> if (index == topSet) set.copy(weightKg = weightKg) else set }
            return afterCycle(squat(1), squat(2), third.copy(sets = sets)).single().reason
        }
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, withTopWeight(82.5))
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, withTopWeight(84.8))
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, withTopWeight(84.9)) // tolerance 0.1 kg
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, withTopWeight(90.0))
        // Nothing of this program was trained, for example after deload workouts only.
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, afterCycle(squat(1, isDeload = true)).single().reason)
    }

    @Test
    fun aSkippedWeekAsks() {
        fun reason(vararg cards: TrainingMaxCard, skips: List<ProgramEvent>) =
            afterCycle(*cards, skips = skips).single().let { it.reason to it.suggested }

        val asks = TrainingMaxReason.TOP_SET_MISSING to TrainingMaxChange.KEEP
        // The last week, with the time at which the new cycle began, and one in the middle.
        assertEquals(asks, reason(squat(1), squat(2), skips = listOf(skip(1_000))))
        assertEquals(asks, reason(squat(1), squat(3), skips = listOf(skip(300))))
        // A missed week says more than a skipped one.
        assertEquals(
            TrainingMaxReason.WEEK_MISSED to TrainingMaxChange.KEEP,
            reason(squat(1), squat(2, topReps = 2), skips = listOf(skip(1_000))),
        )
        // Skipped before the last decision or in the new cycle.
        val done = TrainingMaxReason.CYCLE_COMPLETED to TrainingMaxChange.INCREASE
        assertEquals(done, reason(squat(1), squat(2), squat(3), skips = listOf(skip(100), skip(1_001))))
    }

    @Test
    fun aWeekThatWasLeftOutAsks() {
        fun reason(vararg cards: TrainingMaxCard, trainingMax: BackupTrainingMax = squatMax) =
            afterCycle(*cards, trainingMaxes = listOf(trainingMax)).single().reason

        val asks = TrainingMaxReason.TOP_SET_MISSING
        assertEquals(asks, reason(squat(1), squat(3)))
        assertEquals(asks, reason(squat(1), squat(2)))
        assertEquals(asks, reason(squat(1), squat(2), squat(3), squat(1, 500), squat(3, 600)))
        assertEquals(asks, reason(squat(1), squat(2), squat(3), squat(2, 500), squat(3, 600)))
        // The training max was corrected after the first week or after the cycle before.
        assertEquals(asks, reason(squat(1), squat(3), trainingMax = max(SQUAT, 90.0, 250)))
        assertEquals(asks, reason(squat(1), squat(2), squat(3), squat(2, 500), squat(3, 600), trainingMax = max(SQUAT, 90.0, 450)))

        val done = TrainingMaxReason.CYCLE_COMPLETED
        // Twice the same week, back to an earlier one, and a program that began in the last week.
        assertEquals(done, reason(squat(1), squat(1, 210), squat(2), squat(3)))
        assertEquals(done, reason(squat(1), squat(2), squat(1, 310), squat(2, 320), squat(3)))
        assertEquals(done, reason(squat(3)))
        // Corrected in the middle of a cycle.
        assertEquals(done, reason(squat(1), squat(2), squat(3), trainingMax = max(SQUAT, 90.0, 250)))
    }

    @Test
    fun aSkippedWorkoutIsFineIfTheExerciseWasDoneInThatWeek() {
        // As in the beginner version: squat on days 1 and 3, day 2 has another exercise.
        val exercises = listOf(
            exercise(SQUAT, squatWave, cycleRule, planId = 1),
            exercise(DEADLIFT, wave, cycleRule, planId = 2),
            exercise(SQUAT, squatWave, cycleRule, planId = 3),
        )
        val maxes = listOf(squatMax, max(DEADLIFT, 107.5, 100))
        fun lift(exerciseId: Long, week: Int, startTime: Long) =
            card(startTime, startTime, exerciseId, wave, 90.0, cycleRule, week, 3)
        fun reasons(skips: List<ProgramEvent>, vararg trained: Pair<Long, TrainingMaxCard>) = TrainingMaxSuggestions.afterCycle(
            PROGRAM, secondCycle, listOf(1, 2, 3), exercises,
            trained.map { (planId, card) -> ProgramEvent(planId, card.startTime, isSkip = false) } + skips,
            maxes, trained.map { it.second }, METRIC,
        ).associate { it.exerciseId to it.reason }
        fun week(number: Int) = arrayOf(
            1L to lift(SQUAT, number, number * 200L),
            2L to lift(DEADLIFT, number, number * 200L + 10),
            3L to lift(SQUAT, number, number * 200L + 20),
        )

        val third = week(3)
        assertEquals(
            mapOf(SQUAT to TrainingMaxReason.CYCLE_COMPLETED, DEADLIFT to TrainingMaxReason.CYCLE_COMPLETED),
            reasons(listOf(skip(1_000, planId = 3)), *week(1), *week(2), third[0], third[1]),
        )
        // Nobody else covers the deadlift.
        assertEquals(
            mapOf(SQUAT to TrainingMaxReason.CYCLE_COMPLETED, DEADLIFT to TrainingMaxReason.TOP_SET_MISSING),
            reasons(listOf(skip(615, planId = 2)), *week(1), *week(2), third[0], third[2]),
        )
    }

    @Test
    fun onlyWorkoutsOfThisProgramSinceTheLastEntryCount() {
        val others = arrayOf(
            squat(1, 90, topReps = 1), // before the training max
            squat(2, 300, topReps = 1, metaPlanId = 11), // another program
            squat(2, 310, topReps = 1, metaPlanId = null),
            squat(2, 320, topReps = 1, isDeload = true),
            squat(1, 1_000, topReps = 1), // the new cycle
        )
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, afterCycle(*others, squat(1, 100), squat(2, 305), squat(3)).single().reason)
    }

    @Test
    fun nothingIsOpenInTheFirstCycleOrAfterADecision() {
        val cards = arrayOf(squat(1), squat(2), squat(3))
        assertEquals(emptyList(), afterCycle(*cards, position = ProgramPosition(1, 3, 900, 50)))
        assertEquals(emptyList(), afterCycle(*cards, trainingMaxes = emptyList()))
        assertEquals(emptyList(), afterCycle(*cards, exercises = listOf(exercise(SQUAT, squatWave, manual))))

        val open = afterCycle(*cards).single()
        // Every decision closes it, also with a clock that was set back.
        listOf(1_200L, 50L).forEach { now ->
            val entry = max(SQUAT, open.valueKg(TrainingMaxChange.KEEP), TrainingMaxWeights.entryTime(now, squatMax, open.decisionNotBefore))
            assertEquals(emptyList(), afterCycle(*cards, trainingMaxes = listOf(squatMax, entry)))
        }
    }

    @Test
    fun theMostCarefulRuleOfSeveralCardsCounts() {
        val exercises = listOf(
            exercise(SQUAT, squatWave, tmRule("TM_CYCLE", 5.0), planId = 1),
            exercise(SQUAT, squatWave, tmRule("TM_CYCLE", 2.5, stallThreshold = 3, backoffPercent = 5.0), planId = 3),
        )
        val done = afterCycle(squat(1), squat(2), squat(3), exercises = exercises).single()
        assertEquals(92.5, done.suggestedKg)
        assertEquals(85.0, done.reducedKg) // 85.5
        assertEquals(TrainingMaxReason.WEEK_MISSED, afterCycle(squat(1, topReps = 1), squat(2, topReps = 1), exercises = exercises).single().reason)
    }

    @Test
    fun aWeekWithoutAmrapSetNeedsAllItsSets() {
        val withEasyWeek = wave + listOf(40.0, 50.0, 60.0).map { PlannedSet(reps = 5, percent = it, week = 4) }
        fun fourth(reps: Map<Int, Int?> = emptyMap()) = afterCycle(
            squat(1), squat(2), squat(3), card(9, 500, SQUAT, withEasyWeek, 90.0, cycleRule, week = 4, weekCount = 4, reps = reps),
            exercises = listOf(exercise(SQUAT, withEasyWeek, cycleRule)),
        ).single().reason

        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, fourth())
        assertEquals(TrainingMaxReason.WEEK_MISSED, fourth(mapOf(1 to 4)))
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, fourth(mapOf(1 to null)))
        // A week without a percentage of the own training max says nothing at all.
        val fixed = listOf(PlannedSet(reps = 5, weightKg = 40.0, week = 1))
        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, afterCycle(squat(1), card(9, 210, SQUAT, fixed, 90.0, cycleRule, reps = mapOf(0 to null)), squat(2), squat(3)).single().reason)
    }

    @Test
    fun twoProgramsShareTheTrainingMax() {
        val second = (1..3).map { squat(it, 1_400L + it * 100, metaPlanId = 11) }
        val exercises = listOf(exercise(SQUAT, squatWave, cycleRule))
        val accepted = listOf(squatMax, max(SQUAT, 95.0, 1_200))
        val position = ProgramPosition(2, 1, 2_000, 2_000)

        val result = TrainingMaxSuggestions.afterCycle(
            11, position, listOf(1), exercises, second.map { ProgramEvent(1, it.startTime, isSkip = false) }, accepted,
            listOf(squat(1)) + second, METRIC,
        )
        assertEquals(100.0, result.single().suggestedKg)
    }

    @Test
    fun poundsAfterACycleInKilograms() {
        val result = afterCycle(squat(1), squat(2), squat(3), unit = IMPERIAL).single()
        assertEquals(lb(210.0), result.increasedKg, 1e-6) // 198.4 + 10
        assertEquals(lb(175.0), result.reducedKg, 1e-6) // 178.6
    }

    // --- TM_AMRAP ---

    private val squat127 = max(SQUAT, 127.5, recordedAt = 100)

    private fun nsuns(startTime: Long, topReps: Int?, isDeload: Boolean = false, unit: UnitSystem = METRIC) = card(
        startTime, startTime, SQUAT, nsunsSquat, 127.5, amrapRule, metaPlanId = null, isDeload = isDeload, unit = unit,
        reps = mapOf(topSet to topReps),
    )

    private fun afterWorkout(
        vararg cards: TrainingMaxCard,
        trainingMaxes: List<BackupTrainingMax> = listOf(squat127),
        unit: UnitSystem = METRIC,
    ) = TrainingMaxSuggestions.afterWorkout(SQUAT, trainingMaxes, cards.toList(), unit)

    @Test
    fun theRepsOfTheTopSetDecideTheStep() {
        val inKg = mapOf(1 to null, 2 to 130.0, 3 to 130.0, 4 to 130.0, 5 to 130.0, 6 to 132.5, 12 to 132.5)
        inKg.forEach { (reps, expected) ->
            val result = afterWorkout(nsuns(200, reps))
            assertEquals(expected, result?.suggestedKg, "$reps reps")
            if (result != null) assertEquals(reps to 200L, result.topSetReps to result.sourceSessionId)
        }
        val pounds = card(
            1, 200, SQUAT, nsunsSquat, lb(280.0), tmRule("TM_AMRAP", 5.0, IMPERIAL, stallThreshold = 3), unit = IMPERIAL,
            reps = mapOf(topSet to 6),
        )
        val result = afterWorkout(pounds, trainingMaxes = listOf(max(SQUAT, lb(280.0), 100)), unit = IMPERIAL)
        assertEquals(lb(290.0), assertNotNull(result).suggestedKg, 1e-6)
    }

    @Test
    fun theTopSetIsFoundByItsWeightNotByItsPosition() {
        val done = nsuns(200, 4)
        // The first set was left out: by position the 90 % set would be taken.
        assertEquals(4, TrainingMaxSuggestions.controllingSet(done.copy(sets = done.sets.drop(1)))?.reps)
        // Warm-ups, drop sets and sets without reps never count, a failed set does.
        fun withFirst(setType: String, reps: Int = 2) = done.copy(sets = listOf(recorded(1, reps, 150.0, setNumber = 0, setType = setType)) + done.sets)
        listOf("WARMUP", "DROP_SET", "BACKOFF").forEach {
            assertEquals(4, TrainingMaxSuggestions.controllingSet(withFirst(it))?.reps, it)
        }
        assertEquals(4, TrainingMaxSuggestions.controllingSet(withFirst("NORMAL", reps = 0))?.reps)
        assertEquals(2, TrainingMaxSuggestions.controllingSet(withFirst("FAILURE"))?.reps)
        // The second AMRAP set at 65 % is not the controlling one.
        assertEquals(95.0, TrainingMaxSuggestions.controllingTarget(done.setTargets)?.percent)
    }

    /** "Change week" jumped over a week that was trained later in the same cycle. */
    @Test
    fun aWeekMadeUpForLaterIsNotLeftOut() {
        // 0 stands for a week that was only skipped.
        fun leavesOut(vararg weeks: Int, since: Long = 0) = ProgramWeeks.leavesOutAWeek(
            weeks = weeks.mapIndexed { index, week -> listOf(ProgramEvent(planId = week.toLong(), at = index + 1L, isSkip = false)) },
            planIds = emptyList(),
            weekCount = 4,
            since = since,
            weekNumber = { event -> event.planId.toInt().takeIf { it > 0 } },
        )
        assertEquals(false, leavesOut(1, 3, 2, 3, 4))
        assertEquals(false, leavesOut(1, 3, 1, 2, 3, 4))
        assertEquals(false, leavesOut(1, 3, 2, 4))
        assertEquals(true, leavesOut(1, 3, 4))
        assertEquals(true, leavesOut(1, 4))
        // Trained only in the cycle before or after.
        assertEquals(true, leavesOut(1, 3, 2, 4, 1, 3, 4))
        assertEquals(true, leavesOut(1, 3, 4, 1, 2, 3, 4))
        assertEquals(false, leavesOut(1, 3, 4, 1, 2, 3, 4, since = 4))
        // The cycle before ended with a skipped week.
        assertEquals(true, leavesOut(1, 2, 3, 0, 1, 3, 4))
        assertEquals(false, leavesOut(1, 2, 3, 0, 1, 2, 3, 4))
    }

    @Test
    fun equalWeightsAfterRoundingDoNotHideTheTopSet() {
        listOf(30.0, 35.0).forEach { trainingMaxKg ->
            val targets = TrainingMaxTargets.forWorkout(SQUAT, nsunsSquat, 1, 1, mapOf(SQUAT to trainingMaxKg), METRIC)
            assertEquals(targets[2].weightKg, targets[3].weightKg) // 95 % and 90 %
            val done = card(1, 200, SQUAT, nsunsSquat, trainingMaxKg, amrapRule, reps = mapOf(2 to 5, 3 to 3))
            assertEquals(5, TrainingMaxSuggestions.controllingSet(done)?.reps)
        }
    }

    @Test
    fun equalWeightsAfterRoundingDoNotReplaceAMissingTopSet() {
        listOf(27.5, 30.0, 32.5, 35.0, 37.5).forEach { trainingMaxKg ->
            fun suggestion(top: Int?) = TrainingMaxSuggestions.afterWorkout(
                SQUAT,
                listOf(max(SQUAT, trainingMaxKg, 100)),
                listOf(card(1, 200, SQUAT, nsunsSquat, trainingMaxKg, amrapRule, reps = mapOf(2 to top))),
                METRIC,
            )
            // A failed 1+ set cannot be recorded; the 3 × 90 % after it has the same weight.
            assertNull(suggestion(null), "$trainingMaxKg")
            assertEquals(trainingMaxKg + 2.5, suggestion(3)?.suggestedKg)
        }
    }

    @Test
    fun equalWeightsBeforeTheTopSetDoNotReplaceIt() {
        // 75 % and 85 % of 22 kg are both 17.5 kg.
        fun week(week: Int, reps: Map<Int, Int?> = emptyMap()) =
            card(week.toLong(), 200L * week, SQUAT, wave, 22.0, cycleRule, week, weekCount = 3, reps = reps)
        fun reason(reps: Map<Int, Int?>) = afterCycle(
            week(1, reps), week(2), week(3),
            trainingMaxes = listOf(max(SQUAT, 22.0, 100)),
        ).single().reason

        assertEquals(TrainingMaxReason.CYCLE_COMPLETED, reason(emptyMap()))
        assertEquals(TrainingMaxReason.WEEK_MISSED, reason(mapOf(topSet to 4)))
        assertEquals(TrainingMaxReason.TOP_SET_MISSING, reason(mapOf(topSet to null)))
    }

    @Test
    fun aWorkoutWithoutTopSetIsNotJudged() {
        assertNull(afterWorkout(nsuns(200, null)))
        // The workout before it still counts.
        assertEquals(200L, afterWorkout(nsuns(200, 3), nsuns(300, null))?.sourceSessionId)
        assertEquals(200L, afterWorkout(nsuns(200, 3), nsuns(300, 1, isDeload = true))?.sourceSessionId)
        // The last judged one decides, not the best.
        assertNull(afterWorkout(nsuns(200, 6), nsuns(300, 1)))
    }

    @Test
    fun aChangeDuringTheWorkoutLeavesNoSuggestion() {
        val changed = listOf(squat127, max(SQUAT, 120.0, 250))
        assertNull(afterWorkout(nsuns(200, 8), trainingMaxes = changed))
        // The next workout counts again, also when it starts in the moment of the entry.
        assertEquals(125.0, afterWorkout(nsuns(200, 8), nsuns(250, 6), trainingMaxes = changed)?.suggestedKg)
    }

    @Test
    fun everyDecisionClosesTheSuggestion() {
        val open = assertNotNull(afterWorkout(nsuns(200, 3)))
        listOf(400L, 150L).forEach { now ->
            val entry = max(SQUAT, open.currentKg, TrainingMaxWeights.entryTime(now, squat127, open.decisionNotBefore))
            assertNull(afterWorkout(nsuns(200, 3), trainingMaxes = listOf(squat127, entry)))
        }
    }

    @Test
    fun threeTimesWithoutAnIncreaseOffersLess() {
        assertNull(afterWorkout(nsuns(200, 1), nsuns(300, 1)))
        assertNull(afterWorkout(nsuns(200, 1), nsuns(300, 2), nsuns(400, 1), nsuns(500, 1)))

        // A workout without top set neither counts nor breaks the row.
        val stalled = assertNotNull(afterWorkout(nsuns(200, 1), nsuns(300, 1), nsuns(350, null), nsuns(400, 1)))
        assertEquals(TrainingMaxReason.STALLED to TrainingMaxChange.REDUCE, stalled.reason to stalled.suggested)
        assertEquals(112.5, stalled.suggestedKg) // 114.75
        assertEquals(130.0, stalled.increasedKg)
        assertTrue(!stalled.isSafeIncrease)

        // An entry in between starts the count again.
        val kept = listOf(squat127, max(SQUAT, 127.5, 250))
        assertNull(afterWorkout(nsuns(200, 1), nsuns(300, 1), nsuns(400, 1), trainingMaxes = kept))
    }

    @Test
    fun pressWithoutAmrapSetNeedsAllEightSets() {
        val pressMax = listOf(max(PRESS, 55.0, 100))
        fun press(reps: Map<Int, Int?> = emptyMap()) = card(1, 200, PRESS, nsunsPress, 55.0, amrapRule, reps = reps)
        fun suggested(card: TrainingMaxCard) = TrainingMaxSuggestions.afterWorkout(PRESS, pressMax, listOf(card), METRIC)?.suggestedKg

        assertEquals(57.5, suggested(press()))
        assertEquals(57.5, suggested(press().let { it.copy(sets = it.sets.reversed().mapIndexed { i, set -> set.copy(setNumber = i + 1) }) }))
        assertEquals(57.5, suggested(press(mapOf(2 to 12)))) // more reps are still one step
        assertNull(suggested(press(mapOf(7 to 7))))
        assertNull(suggested(press(mapOf(7 to null))))
        // The order does not matter, but a lighter set never stands in for a heavier one.
        assertEquals(57.5, suggested(press(mapOf(2 to 8, 7 to 3))))
        assertNull(suggested(press(mapOf(0 to 20, 7 to 7))))
    }

    @Test
    fun theManualBenchDayDoesNotControlTheTrainingMax() {
        val volume = card(1, 300, BENCH, nsunsBenchVolume, 90.0, manual, reps = mapOf(8 to 20))
        val heavy = card(2, 200, BENCH, nsunsBench, 90.0, amrapRule, reps = mapOf(topSet to 2))
        val result = TrainingMaxSuggestions.afterWorkout(BENCH, listOf(max(BENCH, 90.0, 100)), listOf(volume, heavy), METRIC)
        assertEquals(2L to 92.5, result?.sourceSessionId to result?.suggestedKg)
    }

    @Test
    fun theUnitMayChangeBetweenTwoWorkouts() {
        // Trained in kg, then in lb: both are judged by the weights frozen at their start.
        val first = nsuns(200, 1)
        val second = nsuns(300, 3, unit = IMPERIAL)
        assertEquals(3, TrainingMaxSuggestions.controllingSet(second)?.reps)

        val result = assertNotNull(afterWorkout(first, second, unit = IMPERIAL))
        // 281.1 + 5 = 286.1 would round to 285, less than one step more.
        assertEquals(lb(290.0), result.suggestedKg, 1e-6)
        assertEquals(130.0, afterWorkout(first, second, unit = METRIC)?.suggestedKg)
    }

    @Test
    fun withoutATrainingMaxThereIsNoSuggestion() {
        assertNull(afterWorkout(nsuns(200, 6), trainingMaxes = emptyList()))
        assertNull(afterWorkout())
    }
}
