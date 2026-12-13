package com.thrym.shared.trainingmax

import com.thrym.shared.model.UnitSystem.IMPERIAL
import com.thrym.shared.model.UnitSystem.METRIC
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrainingMaxWeightsTest {
    // --- Reference values of 5/3/1 ---

    private class Lift(val id: Long, val trainingMaxKg: Double, val weeks: List<List<Double>>, val fiveByFive: List<Double>, val fiveByTen: Double)

    private val fiveThreeOne = listOf(
        Lift(SQUAT, 90.0, listOf(listOf(57.5, 67.5, 77.5), listOf(62.5, 72.5, 80.0), listOf(67.5, 77.5, 85.0)), listOf(57.5, 62.5, 67.5), 45.0),
        Lift(BENCH, 55.0, listOf(listOf(35.0, 42.5, 47.5), listOf(37.5, 45.0, 50.0), listOf(42.5, 47.5, 52.5)), listOf(35.0, 37.5, 42.5), 27.5),
        Lift(DEADLIFT, 107.5, listOf(listOf(70.0, 80.0, 92.5), listOf(75.0, 85.0, 97.5), listOf(80.0, 92.5, 102.5)), listOf(70.0, 75.0, 80.0), 55.0),
        Lift(PRESS, 45.0, listOf(listOf(30.0, 35.0, 37.5), listOf(32.5, 35.0, 40.0), listOf(35.0, 37.5, 42.5)), listOf(30.0, 32.5, 35.0), 22.5),
    )

    @Test
    fun fiveThreeOneReferenceWeights() {
        fiveThreeOne.forEach { lift ->
            (1..3).forEach { week ->
                assertEquals(lift.weeks[week - 1], weights(lift.id, wave, lift.trainingMaxKg, week), "top sets ${lift.id} week $week")
                assertEquals(List(5) { lift.fiveByFive[week - 1] }, weights(lift.id, firstSetLast, lift.trainingMaxKg, week), "5x5 ${lift.id} week $week")
                assertEquals(List(5) { lift.fiveByTen }, weights(lift.id, boringButBig, lift.trainingMaxKg, week), "5x10 ${lift.id} week $week")
            }
        }
    }

    // --- Reference values of nSuns ---

    @Test
    fun nsunsReferenceWeights() {
        assertEquals(listOf(95.0, 107.5, 120.0, 115.0, 107.5, 102.5, 95.0, 90.0, 82.5), weights(SQUAT, nsunsSquat, 127.5))
        assertEquals(listOf(122.5, 137.5, 155.0, 147.5, 137.5, 130.0, 122.5, 115.0, 105.0), weights(DEADLIFT, nsunsDeadlift, 162.5))
        assertEquals(listOf(67.5, 77.5, 85.0, 80.0, 77.5, 72.5, 67.5, 62.5, 57.5), weights(BENCH, nsunsBench, 90.0))
        assertEquals(listOf(57.5, 67.5, 77.5, 77.5, 77.5, 72.5, 67.5, 62.5, 57.5), weights(BENCH, nsunsBenchVolume, 90.0))
    }

    @Test
    fun nsunsSecondExercisesUseTheMaxOfAnother() {
        fun second(own: Long, first: Pair<Int, Int>, next: Pair<Int, Int>, top: Int, source: Long, trainingMaxKg: Double) =
            TrainingMaxTargets.forWorkout(
                own, nsunsSecond(first, next, top, of = source.takeIf { it != own }), 1, 1, mapOf(source to trainingMaxKg), METRIC,
            ).map { it.weightKg }

        val sumo = 20L
        val closeGrip = 21L
        assertEquals(listOf(82.5, 97.5) + List(6) { 115.0 }, second(sumo, 5 to 50, 5 to 60, 70, DEADLIFT, 162.5))
        assertEquals(listOf(45.0, 57.5) + List(6) { 70.0 }, second(FRONT_SQUAT, 5 to 35, 5 to 45, 55, SQUAT, 127.5))
        assertEquals(listOf(35.0, 45.0) + List(6) { 55.0 }, second(closeGrip, 6 to 40, 5 to 50, 60, BENCH, 90.0))
        assertEquals(listOf(27.5, 32.5) + List(6) { 37.5 }, second(PRESS, 6 to 50, 5 to 60, 70, PRESS, 55.0))
    }

    // --- Rounding ---

    @Test
    fun halfAStepGoesUpAndAtLeastOneStepStays() {
        assertEquals(42.5, TrainingMaxWeights.setWeightKg(55.0, 75.0, METRIC)) // exactly 41.25
        assertEquals(2.5, TrainingMaxWeights.setWeightKg(10.0, 5.0, METRIC))
        assertLb(5.0, TrainingMaxWeights.setWeightKg(lb(10.0), 5.0, IMPERIAL))
        // The training max itself may lie between the grid lines.
        assertEquals(77.5, TrainingMaxWeights.setWeightKg(91.25, 85.0, METRIC))
    }

    @Test
    fun poundsAreRoundedInPounds() {
        assertLb(170.0, TrainingMaxWeights.setWeightKg(lb(200.0), 85.0, IMPERIAL))
        // 190 x 75 % = 142.5 lb lies exactly between two grid lines, also after kg and back.
        assertLb(145.0, TrainingMaxWeights.setWeightKg(lb(190.0), 75.0, IMPERIAL))
        // Every whole percentage of every max on the grid gives the same as whole numbers do.
        for (max in 5..600 step 5) for (percent in 5..150) {
            val halfSteps = max * percent * 2 + 500
            val expected = maxOf(1, halfSteps / 1000) * 5.0
            assertLb(expected, TrainingMaxWeights.setWeightKg(lb(max.toDouble()), percent.toDouble(), IMPERIAL))
        }
    }

    // --- First training max ---

    private val day = 24L * 60 * 60 * 1_000
    private val now = 1_000 * day

    @Test
    fun firstMaxIsRoundedToTheNearestStep() {
        val single = listOf(source(140.0, 1, now - day))
        assertEquals(125.0, TrainingMaxWeights.firstTrainingMaxKg(single, null, 90.0, now, METRIC)) // 126, not 127.5
        assertEquals(120.0, TrainingMaxWeights.firstTrainingMaxKg(single, null, 85.0, now, METRIC)) // 119
    }

    @Test
    fun firstMaxLooksAtTwelveWeeksAndUpToEightReps() {
        val first = { sets: List<TrainingMaxSourceSet>, record: Double? ->
            TrainingMaxWeights.firstTrainingMaxKg(sets, record, 90.0, now, METRIC)
        }
        val inside = source(90.0, 8, now - 84 * day)
        assertEquals(102.5, first(listOf(inside), 200.0)) // 90 x 8 = 114, the older record does not matter
        assertEquals(180.0, first(listOf(inside.copy(completedAt = now - 84 * day - 1)), 200.0))
        assertEquals(180.0, first(listOf(inside.copy(reps = 9)), 200.0))
        assertEquals(180.0, first(listOf(inside.copy(setType = "WARMUP")), 200.0))
        assertEquals(180.0, first(listOf(inside.copy(weightKg = -20.0)), 200.0))
        assertNull(first(emptyList(), null))
        assertNull(first(emptyList(), 0.0))
        assertNull(first(emptyList(), 1_500.0)) // more than may be stored
    }

    @Test
    fun firstMaxFromAnEnteredSet() {
        assertEquals(105.0, TrainingMaxWeights.firstTrainingMaxKg(100.0, 5, 90.0, METRIC)) // 116.7
        assertEquals(90.0, TrainingMaxWeights.firstTrainingMaxKg(100.0, 1, 90.0, METRIC))
        assertLb(210.0, TrainingMaxWeights.firstTrainingMaxKg(lb(200.0), 5, 90.0, IMPERIAL)!!)
        assertNull(TrainingMaxWeights.firstTrainingMaxKg(100.0, 0, 90.0, METRIC))
        assertNull(TrainingMaxWeights.firstTrainingMaxKg(0.0, 5, 90.0, METRIC))
    }

    // --- Increase and reduction ---

    @Test
    fun increaseInTheSameUnitKeepsFineValues() {
        assertEquals(93.5, TrainingMaxWeights.increasedKg(91.0, tmRule("TM_CYCLE", 2.5), 1, METRIC))
        assertEquals(96.25, TrainingMaxWeights.increasedKg(91.25, tmRule("TM_CYCLE", 2.5), 2, METRIC))
        assertEquals(91.25, TrainingMaxWeights.increasedKg(90.0, tmRule("TM_CYCLE", 1.25), 1, METRIC))
        assertEquals(1_000.0, TrainingMaxWeights.increasedKg(999.0, tmRule("TM_CYCLE", 5.0), 1, METRIC))
    }

    @Test
    fun theOtherUnitHasItsOwnStep() {
        listOf(2.5 to 5.0, 5.0 to 10.0).forEach { (kg, pounds) ->
            assertEquals(pounds, TrainingMaxWeights.stepIn(tmRule("TM_CYCLE", kg), IMPERIAL), 1e-9)
            assertEquals(kg, TrainingMaxWeights.stepIn(tmRule("TM_CYCLE", pounds, IMPERIAL), METRIC), 1e-9)
        }
        assertEquals(5.0, TrainingMaxWeights.stepIn(tmRule("TM_CYCLE", 1.0), IMPERIAL), 1e-9)
    }

    @Test
    fun afterAUnitChangeTheResultIsOnTheGridAndAtLeastOneStepHigher() {
        // 90 kg = 198.4 lb, plus 10 lb = 208.4
        assertLb(210.0, TrainingMaxWeights.increasedKg(90.0, cycleRule, 1, IMPERIAL))
        // 202.4 + 5 = 207.4 would round to 205, only 2.6 lb more
        assertLb(210.0, TrainingMaxWeights.increasedKg(lb(202.4), tmRule("TM_CYCLE", 2.5), 1, IMPERIAL))
        // 200 lb = 90.7 kg, plus 2.5 = 93.2 would round to 92.5
        assertEquals(95.0, TrainingMaxWeights.increasedKg(lb(200.0), tmRule("TM_CYCLE", 5.0, IMPERIAL), 1, METRIC))
        // Already on the new grid: exactly one step.
        assertLb(205.0, TrainingMaxWeights.increasedKg(lb(200.0), tmRule("TM_CYCLE", 2.5), 1, IMPERIAL))
        for (tenth in 100..3_000) {
            val current = tenth / 10.0
            val gain = TrainingMaxWeights.increasedKg(current, cycleRule, 1, IMPERIAL) - current
            assertTrue(gain >= lb(7.5) - 1e-6 && gain <= lb(12.5) + 1e-6, "$current kg: $gain")
            val small = TrainingMaxWeights.increasedKg(current, tmRule("TM_CYCLE", 2.5), 1, IMPERIAL) - current
            assertTrue(small >= lb(5.0) - 1e-6 && small < lb(10.0), "$current kg: $small")
        }
    }

    @Test
    fun aValueFromTheOtherUnitReturnsToTheGridOfTheStep() {
        // Plan in kg, training max raised in lb, unit back to kg: 95.25 + 5 = 100.25 -> 100
        assertEquals(100.0, TrainingMaxWeights.increasedKg(lb(210.0), cycleRule, 1, METRIC))
    }

    @Test
    fun reductionGoesDownToTheGrid() {
        assertEquals(80.0, TrainingMaxWeights.reducedKg(90.0, 10.0, METRIC)) // 81
        assertEquals(90.0, TrainingMaxWeights.reducedKg(100.0, 10.0, METRIC)) // exactly on the grid
        assertEquals(45.0, TrainingMaxWeights.reducedKg(52.5, 10.0, METRIC)) // 47.25
        assertLb(180.0, TrainingMaxWeights.reducedKg(lb(200.0), 10.0, IMPERIAL))
        assertEquals(2.5, TrainingMaxWeights.reducedKg(2.5, 10.0, METRIC))
        assertEquals(1.0, TrainingMaxWeights.reducedKg(1.0, 10.0, METRIC))
    }

    @Test
    fun anEntryIsAlwaysNewerThanTheLastAndNotBeforeTheCycle() {
        assertEquals(500L, TrainingMaxWeights.entryTime(now = 500, latest = null, notBefore = null))
        assertEquals(500L, TrainingMaxWeights.entryTime(500, max(SQUAT, 90.0, 100), 300))
        assertEquals(601L, TrainingMaxWeights.entryTime(500, max(SQUAT, 90.0, 600), 300))
        assertEquals(700L, TrainingMaxWeights.entryTime(500, max(SQUAT, 90.0, 600), 700))
    }

    private fun source(weightKg: Double, reps: Int, completedAt: Long) = TrainingMaxSourceSet(weightKg, reps, "NORMAL", completedAt)

    private fun weights(exerciseId: Long, targets: List<PlannedSet>, trainingMaxKg: Double, week: Int = 1): List<Double> {
        assertTrue(PlannedSets.valid(targets))
        return TrainingMaxTargets.forWorkout(exerciseId, targets, week, 3, mapOf(exerciseId to trainingMaxKg), METRIC)
            .also { assertTrue(PlannedSets.validInWorkout(it)) }
            .map { it.weightKg }
    }

    private fun assertLb(expected: Double, actualKg: Double) = assertEquals(lb(expected), actualKg, 1e-6)
}
