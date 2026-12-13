package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PlanCategoriesTest {
    private val categories = listOf("Reha", null, "Kraft", "reha", "Kraft", "  ")

    @Test
    fun anExistingCategoryKeepsItsSpelling() {
        assertEquals("Kraft", PlanCategories.resolve("  kRAFT ", categories))
        assertEquals("Ausdauer", PlanCategories.resolve(" Ausdauer ", categories))
        assertNull(PlanCategories.resolve("   ", categories))
        assertNull(PlanCategories.resolve(null, categories))
        assertEquals(40, PlanCategories.resolve("x".repeat(40), emptyList())?.length)
        assertFailsWith<IllegalArgumentException> { PlanCategories.resolve("x".repeat(41), emptyList()) }
    }

    @Test
    fun groupsFollowTheGivenOrderWithTheRestLast() {
        assertEquals(listOf("Reha", "Kraft"), PlanCategories.names(categories))
        assertEquals(
            listOf(
                PlanCategoryGroup("Kraft", listOf(2, 4)),
                PlanCategoryGroup("Reha", listOf(0, 3)),
                PlanCategoryGroup(null, listOf(1, 5)),
            ),
            PlanCategories.groups(categories, listOf("Kraft", "Reha")),
        )
    }

    @Test
    fun withoutCategoriesThereIsOneGroupWithoutAName() {
        assertEquals(listOf(PlanCategoryGroup(null, listOf(0, 1))), PlanCategories.groups(listOf(null, null), emptyList()))
        assertEquals(listOf(PlanCategoryGroup("A", listOf(0))), PlanCategories.groups(listOf("A"), listOf("A")))
        assertEquals(emptyList(), PlanCategories.groups(emptyList(), emptyList()))
    }

    @Test
    fun renamingChangesEveryEntryAndMergesWithAnExistingCategory() {
        assertEquals(listOf("Rücken", null, "Kraft", "Rücken", "Kraft", "  "), PlanCategories.renamed(categories, "Reha", " Rücken "))
        assertEquals(listOf("Kraft", null, "Kraft", "Kraft", "Kraft", "  "), PlanCategories.renamed(categories, "Reha", "kraft"))
        assertEquals(listOf("REHA", null, "Kraft", "REHA", "Kraft", "  "), PlanCategories.renamed(categories, "Reha", "REHA"))
        assertFailsWith<IllegalArgumentException> { PlanCategories.renamed(categories, "Reha", " ") }
        assertFailsWith<IllegalArgumentException> { PlanCategories.renamed(categories, "Reha", "x".repeat(41)) }
    }
}
