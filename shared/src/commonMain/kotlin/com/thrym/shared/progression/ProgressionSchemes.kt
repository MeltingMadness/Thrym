package com.thrym.shared.progression

import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets

/**
 * Stored codes of the schemes that the normal progression leaves alone. `MANUAL` changes nothing,
 * the two training max schemes (schema 18+) raise the training max instead of the plan target:
 * [TM_CYCLE] after a program cycle, [TM_AMRAP] after the result of the AMRAP set.
 */
object ProgressionSchemes {
    const val MANUAL = "MANUAL"
    const val TM_CYCLE = "TM_CYCLE"
    const val TM_AMRAP = "TM_AMRAP"

    fun isTrainingMax(scheme: String): Boolean = scheme == TM_CYCLE || scheme == TM_AMRAP

    /** No suggestion for the plan target: the lifecycle skips these schemes. */
    fun hasNoTargetSuggestion(scheme: String): Boolean = scheme == MANUAL || isTrainingMax(scheme)

    /**
     * Whether individual set targets of a plan fit to [scheme]: only schemes that leave the target
     * alone have them, and a training max scheme needs a percentage of the own training max.
     */
    fun allowsPlanTargets(scheme: String, targetSets: Int, sets: List<PlannedSet>): Boolean =
        if (sets.isEmpty()) {
            !isTrainingMax(scheme)
        } else {
            hasNoTargetSuggestion(scheme) && targetSets == PlannedSets.planSetCount(sets) &&
                (!isTrainingMax(scheme) || PlannedSets.usesOwnTrainingMax(sets))
        }

    /**
     * The same for a started workout. Its week may have no percentage of the own training max, so
     * a training max scheme only needs targets at all.
     */
    fun allowsWorkoutTargets(scheme: String, targetSets: Int, sets: List<PlannedSet>): Boolean =
        if (sets.isEmpty()) {
            !isTrainingMax(scheme)
        } else {
            hasNoTargetSuggestion(scheme) && targetSets == PlannedSets.workoutSetCount(sets)
        }
}
