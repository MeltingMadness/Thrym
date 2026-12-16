package com.thrym.shared.workout

import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.progression.ProgressionSchemes

/** What happens to the plan when a workout with a replaced exercise is finished. */
enum class ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }

/** The decision for one replaced slot, identified by its workout plan target. */
data class ReplacementDecisionInput(val targetId: Long, val decision: ReplacementDecision)

/**
 * Pure rules of the exercise swap in a running plan workout, shared by the iOS store and the
 * Android repository so both platforms decide the same way.
 */
object ExerciseSwapRules {
    /**
     * The flag of a new free set (`planTargetSnapshotId == null`) of exercise X in a session.
     * [existingFreeSetFlags]: the flags of the free sets of X already in this session.
     * [activeReplacementCountsForHistory]: `replacementCountsForHistory` of the slot X currently
     * replaces, otherwise null. [restoredFlag]: the flag of a set restored by undo, otherwise null.
     *
     * Earlier free sets win, then the restored flag, then the active replacement; otherwise the
     * set counts.
     */
    fun historyExclusionForNewFreeSet(
        existingFreeSetFlags: List<Boolean>,
        activeReplacementCountsForHistory: Boolean?,
        restoredFlag: Boolean?,
    ): Boolean = existingFreeSetFlags.firstOrNull()
        ?: restoredFlag
        ?: (activeReplacementCountsForHistory?.not() ?: false)

    /**
     * The `countsForHistory` stored when swapping to X: with free sets of X in the session the
     * opposite of their flag, otherwise the [answer].
     */
    fun countsForHistoryOnSwap(existingFreeSetFlags: List<Boolean>, answer: Boolean): Boolean =
        existingFreeSetFlags.firstOrNull()?.not() ?: answer

    /** Whether the question "use the history of X?" is asked. */
    fun asksHistoryQuestion(viaAlternativeChip: Boolean, existingFreeSetsInSession: Boolean, hasCountedHistory: Boolean): Boolean =
        !viaAlternativeChip && !existingFreeSetsInSession && hasCountedHistory

    /**
     * The options of the finish sheet in display order; the first is preselected.
     * [ReplacementDecision.REPLACE_IN_PLAN] is left out for training max and percentage slots.
     */
    fun decisionOptions(alreadyAlternativeInPlan: Boolean, isTrainingMaxOrPercentSlot: Boolean): List<ReplacementDecision> {
        val replace = if (isTrainingMaxOrPercentSlot) emptyList() else listOf(ReplacementDecision.REPLACE_IN_PLAN)
        return if (alreadyAlternativeInPlan) {
            listOf(ReplacementDecision.KEEP_PLAN) + replace
        } else {
            listOf(ReplacementDecision.REMEMBER_AS_ALTERNATIVE) + replace + ReplacementDecision.KEEP_PLAN
        }
    }

    /** The alternatives with [replacement] appended, without a duplicate. */
    fun alternativesAfterRemember(current: List<Long>, replacement: Long): List<Long> =
        if (replacement in current) current else current + replacement

    /**
     * The new alternatives of a plan row whose exercise changes from [original] to [replacement]:
     * the original first, then the others without the replacement and without duplicates.
     */
    fun alternativesAfterReplace(current: List<Long>, original: Long, replacement: Long): List<Long> =
        (listOf(original) + current.filter { it != replacement && it != original }).distinct()

    /** Slots with a training max or percentages: no REPLACE_IN_PLAN, no weights for the replacement. */
    fun isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget): Boolean =
        isTrainingMaxOrPercentSlot(target.progression.scheme, target.setTargets)

    /** Like the variant with a target, for callers that have the scheme and the set targets only. */
    fun isTrainingMaxOrPercentSlot(scheme: String, setTargets: List<PlannedSet>): Boolean =
        ProgressionSchemes.isTrainingMax(scheme) || setTargets.any { it.percent != null || it.percentOfExerciseId != null }
}
