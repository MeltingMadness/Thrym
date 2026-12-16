package com.thrym.shared.workout

import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.ReplacementDecision.KEEP_PLAN
import com.thrym.shared.workout.ReplacementDecision.REMEMBER_AS_ALTERNATIVE
import com.thrym.shared.workout.ReplacementDecision.REPLACE_IN_PLAN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExerciseSwapRulesTest {

    @Test
    fun aNewFreeSetTakesTheFlagOfEarlierFreeSetsThenTheRestoredOneThenTheReplacement() {
        val r = ExerciseSwapRules
        assertTrue(r.historyExclusionForNewFreeSet(listOf(true), activeReplacementCountsForHistory = true, restoredFlag = false))
        assertFalse(r.historyExclusionForNewFreeSet(listOf(false), false, true))
        assertTrue(r.historyExclusionForNewFreeSet(emptyList(), true, true))
        assertFalse(r.historyExclusionForNewFreeSet(emptyList(), false, false))
        assertTrue(r.historyExclusionForNewFreeSet(emptyList(), false, null))
        assertFalse(r.historyExclusionForNewFreeSet(emptyList(), true, null))
        assertFalse(r.historyExclusionForNewFreeSet(emptyList(), null, null))
    }

    @Test
    fun swappingToAnExerciseWithFreeSetsKeepsTheirAnswer() {
        assertFalse(ExerciseSwapRules.countsForHistoryOnSwap(listOf(true, true), answer = true))
        assertTrue(ExerciseSwapRules.countsForHistoryOnSwap(listOf(false), answer = false))
        assertFalse(ExerciseSwapRules.countsForHistoryOnSwap(emptyList(), answer = false))
        assertTrue(ExerciseSwapRules.countsForHistoryOnSwap(emptyList(), answer = true))
    }

    @Test
    fun theHistoryQuestionOnlyComesForAPickedExerciseWithCountedHistoryAndNoFreeSets() {
        assertTrue(ExerciseSwapRules.asksHistoryQuestion(false, false, true))
        assertFalse(ExerciseSwapRules.asksHistoryQuestion(true, false, true))
        assertFalse(ExerciseSwapRules.asksHistoryQuestion(false, true, true))
        assertFalse(ExerciseSwapRules.asksHistoryQuestion(false, false, false))
    }

    @Test
    fun finishOptionsDependOnTheCurrentPlanAndTheSlot() {
        assertEquals(listOf(REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN), ExerciseSwapRules.decisionOptions(false, false))
        assertEquals(listOf(REMEMBER_AS_ALTERNATIVE, KEEP_PLAN), ExerciseSwapRules.decisionOptions(false, true))
        assertEquals(listOf(KEEP_PLAN, REPLACE_IN_PLAN), ExerciseSwapRules.decisionOptions(true, false))
        assertEquals(listOf(KEEP_PLAN), ExerciseSwapRules.decisionOptions(true, true))
    }

    @Test
    fun rememberingAppendsWithoutADuplicate() {
        assertEquals(listOf(5L, 7L, 9L), ExerciseSwapRules.alternativesAfterRemember(listOf(5L, 7L), 9L))
        assertEquals(listOf(5L, 9L), ExerciseSwapRules.alternativesAfterRemember(listOf(5L, 9L), 9L))
        assertEquals(listOf(9L), ExerciseSwapRules.alternativesAfterRemember(emptyList(), 9L))
    }

    @Test
    fun replacingMakesTheOriginalTheFirstAlternativeAndDropsTheReplacement() {
        assertEquals(listOf(3L, 5L, 7L), ExerciseSwapRules.alternativesAfterReplace(listOf(5L, 9L, 7L), original = 3L, replacement = 9L))
        assertEquals(listOf(3L), ExerciseSwapRules.alternativesAfterReplace(emptyList(), 3L, 9L))
        assertEquals(listOf(3L, 5L), ExerciseSwapRules.alternativesAfterReplace(listOf(5L, 3L, 5L), 3L, 9L))
    }

    @Test
    fun trainingMaxAndPercentSlotsAreRecognised() {
        fun target(scheme: String, sets: List<PlannedSet>) = BackupWorkoutPlanTarget(
            1L, 1L, 1L, 1L, 0, null, BackupProgressionTarget(3, 5, 0.0), BackupProgressionConfig(scheme = scheme), sets,
        )
        assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("TM_CYCLE", emptyList())))
        assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("TM_AMRAP", emptyList())))
        assertTrue(
            ExerciseSwapRules.isTrainingMaxOrPercentSlot(
                target("MANUAL", listOf(PlannedSet(reps = 5, weightKg = 56.0, percent = 70.0, trainingMaxKg = 80.0))),
            ),
        )
        assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot("MANUAL", listOf(PlannedSet(percent = 50.0, percentOfExerciseId = 2L))))
        assertFalse(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("LINEAR", emptyList())))
        assertFalse(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("MANUAL", listOf(PlannedSet(reps = 8, weightKg = 60.0)))))
        assertFalse(
            ExerciseSwapRules.isTrainingMaxOrPercentSlot(
                target("MANUAL", listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 600)))),
            ),
        )
    }
}
