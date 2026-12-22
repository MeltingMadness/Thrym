package com.thrym.shared.progression

/**
 * Which coach results may land in the plan without a confirmation when the setting "Steigerungen
 * automatisch übernehmen" is on: only a proposed step up in load or reps after a success. Backoffs,
 * repeated targets and hints still wait for the athlete in the review. So does a step built on a
 * lighter workout, which would end below the plan target.
 */
object ProgressionAutoApply {
    private val INCREASE_REASONS = setOf(
        ProgressionReasonCode.REP_TARGET_ADVANCED,
        ProgressionReasonCode.LOAD_ADVANCED,
        ProgressionReasonCode.TOTAL_REPS_COMPLETED,
        ProgressionReasonCode.RPE_WITHIN_TARGET
    ).map { it.name }.toSet()

    /**
     * Whether the coach proposes a step up; an accepted one earns XP. [outcomeType] and [reasonCode]
     * are the stored enum names, as both platforms keep them.
     */
    fun isSafeIncrease(outcomeType: String, reasonCode: String): Boolean =
        outcomeType == ProgressionOutcomeType.PROPOSE_CHANGE.name && reasonCode in INCREASE_REASONS

    /**
     * Whether that step may land in the plan without a confirmation: only if [proposed] is above
     * [source], the plan target the workout started with.
     */
    fun appliesWithoutReview(
        outcomeType: String,
        reasonCode: String,
        source: ProgressionTargetInput,
        proposed: ProgressionTargetInput?,
    ): Boolean = isSafeIncrease(outcomeType, reasonCode) && proposed != null && proposed.isAbove(source)

    private fun ProgressionTargetInput.isAbove(source: ProgressionTargetInput): Boolean {
        // A target of 0 kg sets no weight, so the first support load is no step down.
        if (source.weightKg == 0.0 && weightKg < 0.0) return true
        // A load entered in lb misses the planned kg by a rounding error; that is not a lower load.
        if (weightKg < source.weightKg - PROGRESSION_WEIGHT_TOLERANCE_KG) return false
        return weightKg > source.weightKg || reps > source.reps
    }
}
