package com.thrym.shared.progression

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressionAutoApplyTest {

    @Test
    fun proposedIncreasesAreSafe() {
        listOf(
            ProgressionReasonCode.REP_TARGET_ADVANCED,
            ProgressionReasonCode.LOAD_ADVANCED,
            ProgressionReasonCode.TOTAL_REPS_COMPLETED,
            ProgressionReasonCode.RPE_WITHIN_TARGET,
        ).forEach { reason ->
            assertTrue(ProgressionAutoApply.isSafeIncrease(ProgressionOutcomeType.PROPOSE_CHANGE.name, reason.name), reason.name)
        }
    }

    @Test
    fun backoffsAndRepeatsWaitForReview() {
        listOf(
            ProgressionReasonCode.STALL_BACKOFF,
            ProgressionReasonCode.REPEAT_TARGET,
            ProgressionReasonCode.MANUAL_WEIGHT_DEVIATION,
            ProgressionReasonCode.BACKOFF_FLOOR_REACHED,
        ).forEach { reason ->
            assertFalse(ProgressionAutoApply.isSafeIncrease(ProgressionOutcomeType.PROPOSE_CHANGE.name, reason.name), reason.name)
        }
    }

    @Test
    fun onlyProposedChangesAreApplied() {
        ProgressionOutcomeType.entries.filter { it != ProgressionOutcomeType.PROPOSE_CHANGE }.forEach { type ->
            assertFalse(ProgressionAutoApply.isSafeIncrease(type.name, ProgressionReasonCode.LOAD_ADVANCED.name), type.name)
        }
    }

    @Test
    fun aStepAboveThePlanTargetAppliesWithoutReview() {
        assertTrue(applies(source = target(8, 100.0), proposed = target(8, 102.5)))
        assertTrue(applies(source = target(8, 100.0), proposed = target(9, 100.0)))
        // Double progression starts again at the lower repetitions with the higher load.
        assertTrue(applies(source = target(12, 100.0), proposed = target(8, 102.5)))
        assertTrue(applies(source = target(8, -20.0), proposed = target(8, -17.5)))
    }

    @Test
    fun aStepBelowThePlanTargetWaitsForReview() {
        assertFalse(applies(source = target(8, 100.0), proposed = target(8, 82.5)))
        assertFalse(applies(source = target(8, 100.0), proposed = target(10, 80.0)))
        assertFalse(applies(source = target(8, 100.0), proposed = target(8, 100.0)))
        assertFalse(applies(source = target(8, -20.0), proposed = target(9, -30.0)))
        assertFalse(applies(source = target(8, 100.0), proposed = null))
    }

    @Test
    fun aLoadRoundedInPoundsIsNotBelowThePlanTarget() {
        assertTrue(applies(source = target(8, 82.5), proposed = target(9, 82.49938)))
    }

    @Test
    fun theFirstSupportLoadAppliesToATargetWithoutWeight() {
        assertTrue(applies(source = target(8, 0.0), proposed = target(8, -17.5)))
    }

    private fun applies(source: ProgressionTargetInput, proposed: ProgressionTargetInput?) =
        ProgressionAutoApply.appliesWithoutReview(
            ProgressionOutcomeType.PROPOSE_CHANGE.name,
            ProgressionReasonCode.LOAD_ADVANCED.name,
            source,
            proposed,
        )

    private fun target(reps: Int, weightKg: Double) = ProgressionTargetInput(sets = 3, reps = reps, weightKg = weightKg)
}
