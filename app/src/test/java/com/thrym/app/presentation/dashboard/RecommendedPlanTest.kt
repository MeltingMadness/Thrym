package com.thrym.app.presentation.dashboard

import com.thrym.app.domain.model.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecommendedPlanTest {

    private val upper = TrainingPlan(id = 1L, name = "Oberkörper")
    private val lower = TrainingPlan(id = 2L, name = "Unterkörper")
    private val full = TrainingPlan(id = 3L, name = "Ganzkörper")

    @Test
    fun `ohne Plaene gibt es keine Empfehlung`() {
        assertNull(recommendedPlan(emptyList(), emptyList()))
    }

    @Test
    fun `nie trainierter Plan kommt zuerst`() {
        val result = recommendedPlan(
            emptyList(),
            listOf(DashboardPlanStatus(upper, 1L), DashboardPlanStatus(lower, null), DashboardPlanStatus(full, 9L))
        )
        assertEquals(lower, result?.plan)
        assertNull(result?.lastDoneDaysAgo)
    }

    @Test
    fun `sonst der am laengsten nicht trainierte Plan`() {
        val result = recommendedPlan(
            emptyList(),
            listOf(DashboardPlanStatus(upper, 4L), DashboardPlanStatus(lower, 6L), DashboardPlanStatus(full, 6L))
        )
        // Gleichstand: Reihenfolge der Liste entscheidet.
        assertEquals(lower, result?.plan)
        assertEquals(6L, result?.lastDoneDaysAgo)
    }

    @Test
    fun `naechster Teilplan eines Meta-Plans hat Vorrang`() {
        val meta = DashboardMetaPlanOption(
            metaPlanId = 7L,
            metaPlanName = "Ober/Unter",
            nextPlan = upper,
            rotationPlans = listOf(DashboardMetaSubPlanStatus(upper, 3L), DashboardMetaSubPlanStatus(lower, 1L)),
            canSkip = true,
            isSuggested = true
        )
        val result = recommendedPlan(listOf(meta), listOf(DashboardPlanStatus(lower, null)))
        assertEquals(upper, result?.plan)
        assertEquals(meta, result?.metaPlan)
        assertEquals(3L, result?.lastDoneDaysAgo)
    }

    @Test
    fun `vorgeschlagener Meta-Plan hat Vorrang vor dem ersten der Liste`() {
        val first = metaOption(id = 7L, plan = upper)
        val suggested = metaOption(id = 8L, plan = full).copy(isSuggested = true)
        assertEquals(suggested, recommendedPlan(listOf(first, suggested), emptyList())?.metaPlan)
    }

    @Test
    fun `freie Plaene sind nur die ausserhalb aller Meta-Plaene`() {
        val result = freePlans(
            listOf(metaOption(id = 7L, plan = upper), metaOption(id = 8L, plan = full)),
            listOf(upper, lower, full).map { DashboardPlanStatus(it, null) }
        )
        assertEquals(listOf(lower), result.map { it.plan })
    }

    private fun metaOption(id: Long, plan: TrainingPlan) = DashboardMetaPlanOption(
        metaPlanId = id,
        metaPlanName = "Meta $id",
        nextPlan = plan,
        rotationPlans = listOf(DashboardMetaSubPlanStatus(plan, null)),
        canSkip = false
    )
}
