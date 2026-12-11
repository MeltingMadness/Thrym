package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals

class MetaPlanNamesTest {

    @Test
    fun dropsTheMetaPlanNameInFrontOfTheDay() {
        assertEquals("Tag 1: Beine", MetaPlanNames.subPlanTitle("Herbstblock · Tag 1: Beine", "Herbstblock"))
        assertEquals("Tag 2: B (2)", MetaPlanNames.subPlanTitle("Sanft A/B · Tag 2: B (2)", "Sanft A/B"))
    }

    @Test
    fun keepsNamesThatDoNotStartWithTheMetaPlan() {
        assertEquals("Push", MetaPlanNames.subPlanTitle("Push", "Push Pull Legs"))
        assertEquals("Herbstblock · Tag 1", MetaPlanNames.subPlanTitle("Herbstblock · Tag 1", "Herbst"))
        assertEquals("Herbstblock · Tag 1", MetaPlanNames.subPlanTitle("Herbstblock · Tag 1", null))
        assertEquals("Herbstblock · ", MetaPlanNames.subPlanTitle("Herbstblock · ", "Herbstblock"))
        assertEquals("Herbstblock", MetaPlanNames.subPlanTitle("Herbstblock", "Herbstblock"))
    }
}
