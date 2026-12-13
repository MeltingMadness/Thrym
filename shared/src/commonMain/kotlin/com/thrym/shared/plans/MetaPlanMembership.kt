package com.thrym.shared.plans

/** One item of a meta-plan: [trainingPlanId] is a workout of [metaPlanId]. */
data class MetaPlanMember(
    val metaPlanId: Long,
    val trainingPlanId: Long,
)

/**
 * Which training plans belong to which meta-plans, derived from the meta-plan items.
 *
 * Nothing of this is stored. The plan list hides every member of a meta-plan, and deleting a
 * meta-plan with its plans only takes the plans no other meta-plan uses. Both platforms and
 * [com.thrym.shared.store.SharedStateStore] go through these functions. Callers pass only items
 * whose training plan still exists, in the order of the meta-plan.
 */
object MetaPlanMembership {
    /** The training plans that are in at least one meta-plan. */
    fun memberPlanIds(members: List<MetaPlanMember>): Set<Long> =
        members.mapTo(mutableSetOf()) { it.trainingPlanId }

    /** The workouts of [metaPlanId] in the given order; a repeated workout appears once. */
    fun planIdsOf(metaPlanId: Long, members: List<MetaPlanMember>): List<Long> =
        members.filter { it.metaPlanId == metaPlanId }.map { it.trainingPlanId }.distinct()

    /** The workouts of [metaPlanId] that no other meta-plan uses, in the given order. */
    fun exclusivePlanIds(metaPlanId: Long, members: List<MetaPlanMember>): List<Long> {
        val usedElsewhere = memberPlanIds(members.filter { it.metaPlanId != metaPlanId })
        return planIdsOf(metaPlanId, members).filterNot { it in usedElsewhere }
    }
}
