package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals

class MetaPlanMembershipTest {

    private val members = listOf(
        MetaPlanMember(metaPlanId = 1L, trainingPlanId = 12L),
        MetaPlanMember(metaPlanId = 1L, trainingPlanId = 10L),
        MetaPlanMember(metaPlanId = 1L, trainingPlanId = 12L),
        MetaPlanMember(metaPlanId = 1L, trainingPlanId = 11L),
        MetaPlanMember(metaPlanId = 2L, trainingPlanId = 10L),
        MetaPlanMember(metaPlanId = 2L, trainingPlanId = 20L),
    )

    @Test
    fun collectsTheMembersOfAllMetaPlans() {
        assertEquals(setOf(10L, 11L, 12L, 20L), MetaPlanMembership.memberPlanIds(members))
        assertEquals(emptySet(), MetaPlanMembership.memberPlanIds(emptyList()))
    }

    @Test
    fun listsWorkoutsInMetaPlanOrderWithoutRepeats() {
        assertEquals(listOf(12L, 10L, 11L), MetaPlanMembership.planIdsOf(1L, members))
        assertEquals(emptyList(), MetaPlanMembership.planIdsOf(3L, members))
    }

    @Test
    fun exclusivePlansLeaveOutWorkoutsOfOtherMetaPlans() {
        assertEquals(listOf(12L, 11L), MetaPlanMembership.exclusivePlanIds(1L, members))
        assertEquals(listOf(20L), MetaPlanMembership.exclusivePlanIds(2L, members))
        assertEquals(emptyList(), MetaPlanMembership.exclusivePlanIds(3L, members))
    }
}
