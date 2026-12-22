package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals

class SupersetGroupsTest {
    @Test
    fun aGroupOfOneExerciseIsNoSuperset() {
        assertEquals(listOf(null, null), SupersetGroups.normalized(listOf(1, null)))
        assertEquals(listOf(null, null, null), SupersetGroups.normalized(listOf(1, null, 1)))
    }

    @Test
    fun separatedPartsOfAGroupBecomeOwnSupersets() {
        assertEquals(
            listOf(1, 1, null, 2, 2),
            SupersetGroups.normalized(listOf(4, 4, null, 4, 4)),
        )
    }

    @Test
    fun remainingSupersetsAreNumberedInPlanOrder() {
        assertEquals(listOf(1, 1, null, 2, 2, 2), SupersetGroups.normalized(listOf(7, 7, 3, 2, 2, 2)))
        assertEquals(emptyList(), SupersetGroups.normalized(emptyList()))
    }
}
