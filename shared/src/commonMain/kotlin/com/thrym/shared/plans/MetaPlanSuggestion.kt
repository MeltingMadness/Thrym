package com.thrym.shared.plans

/**
 * A meta-plan as input of [MetaPlanSuggestion].
 *
 * [lastEventAt] is the start of the latest completed training or the latest skip in this
 * meta-plan, `null` if there is none. [hasWorkouts] is false if no workout of it exists any more.
 */
data class MetaPlanCandidate(
    val metaPlanId: Long,
    val createdAt: Long,
    val hasWorkouts: Boolean,
    val lastEventAt: Long?,
)

/** Which meta-plan the home screen suggests; the same rule on both platforms. */
object MetaPlanSuggestion {
    /**
     * The meta-plan with the most recent rotation event. Events after [nowEpochMillis] are
     * ignored. Without any event, or with equal ones, the most recently created meta-plan wins,
     * then the higher id. Meta-plans without workouts are never suggested.
     */
    fun suggestedMetaPlanId(
        candidates: List<MetaPlanCandidate>,
        nowEpochMillis: Long,
    ): Long? = candidates
        .filter { it.hasWorkouts }
        .maxWithOrNull(
            compareBy<MetaPlanCandidate, Long?>(nullsFirst()) { candidate ->
                candidate.lastEventAt?.takeIf { it <= nowEpochMillis }
            }
                .thenBy { it.createdAt }
                .thenBy { it.metaPlanId },
        )
        ?.metaPlanId
}
