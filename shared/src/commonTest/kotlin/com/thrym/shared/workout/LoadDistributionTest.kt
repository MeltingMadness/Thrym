package com.thrym.shared.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoadDistributionTest {

    private val parts = LoadParts(topKg = 20.0, midKg = 20.0, bottomKg = 10.0)

    @Test
    fun totalIsTheSumOfTheParts() {
        assertEquals(50.0, parts.totalKg)
        assertEquals(0.3, LoadParts(0.1, 0.2, 0.0).totalKg)
        assertEquals(listOf(20.0, 20.0, 10.0), parts.asList())
        assertEquals(10.0, parts[LoadPosition.BOTTOM])
        assertEquals(LoadParts(25.0, 20.0, 10.0), parts.with(LoadPosition.TOP, 25.0))
        assertEquals(LoadParts(0.0, 42.5, 0.0), LoadParts.allInMid(42.5))
    }

    @Test
    fun displayOrderIsTopMidBottom() {
        assertEquals(listOf(LoadPosition.TOP, LoadPosition.MID, LoadPosition.BOTTOM), LoadPosition.entries)
    }

    @Test
    fun consistencyNeedsAllThreePartsAddingUpToTheWeight() {
        assertTrue(LoadDistribution.isConsistent(50.0, null, null, null))
        assertTrue(LoadDistribution.isConsistent(50.0, 20.0, 20.0, 10.0))
        assertTrue(LoadDistribution.isConsistent(50.005, 20.0, 20.0, 10.0), "rounding tolerance")
        assertFalse(LoadDistribution.isConsistent(51.0, 20.0, 20.0, 10.0))
        assertFalse(LoadDistribution.isConsistent(50.0, 20.0, 30.0, null), "partial distribution")
        assertFalse(LoadDistribution.isConsistent(50.0, -10.0, 50.0, 10.0))
        assertFalse(LoadDistribution.isConsistent(50.0, Double.NaN, 40.0, 10.0))
    }

    @Test
    fun sanitizingKeepsGoodPartsAndDropsContradictions() {
        assertEquals(parts, LoadDistribution.sanitizedParts(50.0, 20.0, 20.0, 10.0))
        // A missing part is an empty field, i.e. 0, as long as the rest adds up.
        assertEquals(LoadParts(20.0, 30.0, 0.0), LoadDistribution.sanitizedParts(50.0, 20.0, 30.0, null))
        assertNull(LoadDistribution.sanitizedParts(60.0, 20.0, 20.0, 10.0))
        assertNull(LoadDistribution.sanitizedParts(50.0, -5.0, 45.0, 10.0))
        assertNull(LoadDistribution.sanitizedParts(50.0, null, null, null))
    }

    @Test
    fun editWithoutPartsKeepsStoredPartsWhileTheTotalStillMatches() {
        assertEquals(LoadEditResult.Accepted(parts), LoadDistribution.reconcileEdit(parts, 50.0, null))
        assertEquals(LoadEditResult.Accepted(null), LoadDistribution.reconcileEdit(parts, 55.0, null))
        assertEquals(LoadEditResult.Accepted(null), LoadDistribution.reconcileEdit(null, 55.0, null))
    }

    @Test
    fun editWithPartsTakesMatchingPartsDropsStaleOnesAndRejectsWrongOnes() {
        val newParts = LoadParts(25.0, 20.0, 10.0)
        assertEquals(LoadEditResult.Accepted(newParts), LoadDistribution.reconcileEdit(parts, 55.0, newParts))
        // The client changed only the total and sent the old parts along.
        assertEquals(LoadEditResult.Accepted(null), LoadDistribution.reconcileEdit(parts, 55.0, parts))
        assertIs<LoadEditResult.Rejected>(LoadDistribution.reconcileEdit(parts, 60.0, newParts))
        assertIs<LoadEditResult.Rejected>(LoadDistribution.reconcileEdit(null, 40.0, LoadParts(-10.0, 50.0, 0.0)))
    }

    @Test
    fun prefillTakesTheSameWorkSetOfTheLastWorkout() {
        val first = LoadParts(20.0, 20.0, 10.0)
        val second = LoadParts(15.0, 20.0, 10.0)
        val previous = listOf(
            sample("WARMUP", 10.0, null),
            sample("NORMAL", 50.0, first),
            sample("FAILURE", 45.0, second),
        )

        assertEquals(
            LoadPrefill(first, LoadPrefillSource.PREVIOUS_SAME_SET),
            LoadDistribution.prefill(emptyList(), previous, fallbackTotalKg = 0.0),
        )
        // A warm-up today does not count: still the first work set.
        assertEquals(
            LoadPrefill(first, LoadPrefillSource.PREVIOUS_SAME_SET),
            LoadDistribution.prefill(listOf(sample("WARMUP", 20.0, null)), previous, fallbackTotalKg = 0.0),
        )
        // One work set today (changed to 25/20/10): the second set follows the second set of the
        // last workout, not today's first.
        assertEquals(
            LoadPrefill(second, LoadPrefillSource.PREVIOUS_SAME_SET),
            LoadDistribution.prefill(
                listOf(sample("NORMAL", 55.0, LoadParts(25.0, 20.0, 10.0))),
                previous,
                fallbackTotalKg = 60.0,
            ),
        )
    }

    @Test
    fun prefillFallsBackToTheLastWorkSetWhenTheLastWorkoutHadFewerSets() {
        val today = listOf(
            sample("NORMAL", 50.0, parts),
            sample("DROP_SET", 30.0, LoadParts(10.0, 10.0, 10.0)),
            sample("NORMAL", 55.0, LoadParts(25.0, 20.0, 10.0)),
        )
        val previous = listOf(sample("NORMAL", 40.0, LoadParts(10.0, 20.0, 10.0)), sample("DROP_SET", 20.0, null))

        assertEquals(
            LoadPrefill(LoadParts(10.0, 20.0, 10.0), LoadPrefillSource.PREVIOUS_LAST_SET),
            LoadDistribution.prefill(today, previous, fallbackTotalKg = 60.0),
        )
    }

    @Test
    fun withoutAPreviousWorkoutTheRunningWorkoutsLastWorkSetIsTheModel() {
        val today = listOf(
            sample("NORMAL", 50.0, parts),
            sample("NORMAL", 55.0, LoadParts(25.0, 20.0, 10.0)),
            sample("DROP_SET", 30.0, LoadParts(10.0, 10.0, 10.0)),
        )

        assertEquals(
            LoadPrefill(LoadParts(25.0, 20.0, 10.0), LoadPrefillSource.THIS_WORKOUT),
            LoadDistribution.prefill(today, listOf(sample("WARMUP", 20.0, null)), fallbackTotalKg = 60.0),
        )
    }

    @Test
    fun aModelSetWithoutDistributionPutsItsTotalIntoMid() {
        val prefill = LoadDistribution.prefill(
            currentSets = emptyList(),
            previousSets = listOf(sample("NORMAL", 70.0, null)),
            fallbackTotalKg = 80.0,
        )

        assertEquals(LoadPrefill(LoadParts(0.0, 70.0, 0.0), LoadPrefillSource.PREVIOUS_SAME_SET), prefill)
    }

    @Test
    fun aWarmUpOrBackoffSlotNeverStartsWithAWorkSetsWeight() {
        val previous = listOf(sample("WARMUP", 20.0, LoadParts(5.0, 10.0, 5.0)), sample("NORMAL", 100.0, LoadParts(40.0, 30.0, 30.0)))

        // The first warm-up follows the first warm-up of the last workout.
        assertEquals(
            LoadPrefill(LoadParts(5.0, 10.0, 5.0), LoadPrefillSource.PREVIOUS_SAME_SET),
            LoadDistribution.prefill(emptyList(), previous, fallbackTotalKg = 25.0, slotKind = "WARMUP"),
        )
        // A second one, and a backoff set, had none: their own weight.
        val today = listOf(sample("WARMUP", 20.0, null), sample("NORMAL", 100.0, LoadParts(40.0, 30.0, 30.0)))
        assertEquals(
            LoadPrefill(LoadParts(0.0, 60.0, 0.0), LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(today, previous, fallbackTotalKg = 60.0, slotKind = "WARMUP"),
        )
        assertEquals(
            LoadPrefill(LoadParts(0.0, 70.0, 0.0), LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(today, previous, fallbackTotalKg = 70.0, slotKind = "BACKOFF"),
        )
        // The next backoff set of the same weight keeps the distribution just entered.
        val backoff = LoadParts(30.0, 20.0, 20.0)
        assertEquals(
            LoadPrefill(backoff, LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(today + sample("BACKOFF", 70.0, backoff), previous, fallbackTotalKg = 70.0, slotKind = "BACKOFF"),
        )
    }

    @Test
    fun withPercentagesNoEarlierSetIsAModel() {
        val lastWeek = List(3) { sample("NORMAL", 65.0, LoadParts(25.0, 20.0, 20.0)) }
        assertEquals(
            LoadPrefill(LoadParts(0.0, 85.0, 0.0), LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(lastWeek.take(1), lastWeek, fallbackTotalKg = 85.0, usesPercent = true),
        )
    }

    @Test
    fun withoutAnyEarlierSetTheFallbackTotalGoesIntoMid() {
        assertEquals(
            LoadPrefill(LoadParts(0.0, 80.0, 0.0), LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(emptyList(), emptyList(), fallbackTotalKg = 80.0),
        )
        assertEquals(
            LoadPrefill(LoadParts.ZERO, LoadPrefillSource.FALLBACK),
            LoadDistribution.prefill(emptyList(), emptyList(), fallbackTotalKg = Double.NaN),
        )
    }

    @Test
    fun formatterKeepsTheOrderAndLeavesNumbersToThePlatform() {
        val format: (Double) -> String = { value -> value.toString().removeSuffix(".0").replace('.', ',') }

        assertEquals("20 · 20 · 10", LoadDistributionFormatter.compactParts(parts, format))
        assertEquals("50 kg (20 · 20 · 10)", LoadDistributionFormatter.display("50 kg", parts, format))
        assertEquals(
            "52,5 kg (22,5 · 20 · 10)",
            LoadDistributionFormatter.display("52,5 kg", LoadParts(22.5, 20.0, 10.0), format),
        )
        assertEquals(
            listOf("50 kg", "20", "20", "10"),
            LoadDistributionFormatter.accessibilityArguments("50 kg", parts, format),
        )
    }

    @Test
    fun aCorrectionOfASetWithoutDistributionDoesNotInventOne() {
        val entered = LoadParts.allInMid(100.0)
        // Only the reps were corrected: the fields still show the prefill "0 · 100 · 0".
        assertNull(LoadDistribution.partsToSave(stored = null, entered = entered, fieldsUnchanged = true))
        // The user typed a distribution: it is sent.
        val typed = LoadParts(40.0, 40.0, 20.0)
        assertEquals(typed, LoadDistribution.partsToSave(stored = null, entered = typed, fieldsUnchanged = false))
        // A set with a distribution always sends its fields, changed or not.
        assertEquals(typed, LoadDistribution.partsToSave(stored = typed, entered = typed, fieldsUnchanged = true))
    }

    @Test
    fun unchangedFieldsKeepTheExactStoredKilograms() {
        val original = LoadParts(40.0, 40.0, 20.0)
        // "88,18" / "88,18" / "44,09" lb read back as kg.
        val entered = LoadParts(39.99778, 39.99778, 19.99889)
        assertEquals(original, LoadDistribution.keepUnchangedParts(entered, original) { true })
        val midTyped = LoadDistribution.keepUnchangedParts(entered.with(LoadPosition.MID, 45.0), original) {
            it != LoadPosition.MID
        }
        assertEquals(LoadParts(40.0, 45.0, 20.0), midTyped)
    }

    @Test
    fun aDistributionOfZeroIsNotShown() {
        assertNull(LoadDistributionFormatter.shownParts(null))
        assertNull(LoadDistributionFormatter.shownParts(LoadParts.ZERO))
        assertEquals(parts, LoadDistributionFormatter.shownParts(parts))
    }

    private fun sample(type: String, weightKg: Double, parts: LoadParts?) = LoadSample(type, weightKg, parts)
}
