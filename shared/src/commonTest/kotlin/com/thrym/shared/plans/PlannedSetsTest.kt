package com.thrym.shared.plans
import kotlin.test.*
class PlannedSetsTest {
    @Test fun invalidValuesAndWarmupOnlyAreRejected() {
        assertFalse(PlannedSets.valid(listOf(PlannedSet(weightKg = Double.NaN))))
        assertFalse(PlannedSets.valid(listOf(PlannedSet(reps = 0))))
        assertFalse(PlannedSets.valid(listOf(PlannedSet(kind = "WARMUP"))))
        assertFalse(PlannedSets.valid(listOf(PlannedSet(weightKg = -1_000.5))))
        assertTrue(PlannedSets.valid(emptyList()))
    }
    @Test fun supportIsAValidTargetAndSurvivesTheCodec() {
        val targets = listOf(PlannedSet(reps = 8, weightKg = -20.0), PlannedSet("BACKOFF", 10, -25.0))
        assertTrue(PlannedSets.valid(targets))
        assertEquals(targets, PlannedSets.decode(PlannedSets.encode(targets)))
    }
    @Test fun warmupsAndExtrasCannotFillWorkingSlots() {
        val targets = List(3) { PlannedSet(reps = 10, weightKg = 60.0) }
        val recorded = listOf(PlannedSet("WARMUP", 5, 20.0), PlannedSet("NORMAL", 10, 60.0), PlannedSet("DROP_SET", 12, 40.0), PlannedSet("NORMAL", 9, 60.0))
        assertEquals(listOf(1, 3, null), PlannedSets.matchedIndices(targets, recorded.map { it.kind }))
        assertEquals(listOf(targets[0], targets[1].copy(reps = 9), targets[2]), PlannedSets.mergePerformed(targets, recorded))
    }
    @Test fun failureFillsAWorkSlotAndExplicitBackoffKeepsItsOwnSlot() {
        val targets = listOf(PlannedSet(), PlannedSet(kind = "BACKOFF"))
        assertEquals(listOf(0, 1), PlannedSets.matchedIndices(targets, listOf("FAILURE", "BACKOFF")))
        assertEquals(listOf(null), PlannedSets.matchedIndices(listOf(PlannedSet()), listOf("BACKOFF")))
        // Previous app versions recorded planned backoffs as NORMAL.
        assertEquals(listOf(0), PlannedSets.matchedIndices(listOf(PlannedSet(kind = "BACKOFF")), listOf("NORMAL")))
    }
}
