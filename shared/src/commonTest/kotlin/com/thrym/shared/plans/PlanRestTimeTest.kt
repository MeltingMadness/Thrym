package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlanRestTimeTest {

    @Test
    fun optionsRunFromFifteenSecondsToTenMinutesInFifteenSecondSteps() {
        assertEquals(15, PlanRestTime.OPTIONS.first())
        assertEquals(600, PlanRestTime.OPTIONS.last())
        assertEquals(40, PlanRestTime.OPTIONS.size)
        assertTrue(PlanRestTime.OPTIONS.zipWithNext().all { (a, b) -> b - a == 15 })
        assertTrue(PlanRestTime.OPTIONS.all(PlanRestTime::isValid))
    }

    @Test
    fun zeroAndOffGridValuesAreNotValid() {
        listOf(0, -15, 10, 20, 601, 615).forEach { assertFalse(PlanRestTime.isValid(it), "$it") }
        assertTrue(PlanRestTime.isValidOrDefault(null))
        assertFalse(PlanRestTime.isValidOrDefault(0))
    }

    @Test
    fun planValueAlwaysCountsDownEvenWithTheGlobalSwitchOff() {
        assertEquals(150, PlanRestTime.resolve(planRestSeconds = 150, autoRestTimerEnabled = false, defaultRestSeconds = 120))
        assertEquals(45, PlanRestTime.resolve(planRestSeconds = 45, autoRestTimerEnabled = true, defaultRestSeconds = 120))
    }

    @Test
    fun withoutPlanValueTheGlobalSettingDecides() {
        assertEquals(120, PlanRestTime.resolve(planRestSeconds = null, autoRestTimerEnabled = true, defaultRestSeconds = 120))
        assertEquals(0, PlanRestTime.resolve(planRestSeconds = null, autoRestTimerEnabled = false, defaultRestSeconds = 120))
    }

    @Test
    fun anInvalidStoredValueFallsBackToTheGlobalSetting() {
        assertEquals(90, PlanRestTime.resolve(planRestSeconds = 0, autoRestTimerEnabled = true, defaultRestSeconds = 90))
        assertEquals(0, PlanRestTime.resolve(planRestSeconds = 7, autoRestTimerEnabled = false, defaultRestSeconds = 90))
    }
}
