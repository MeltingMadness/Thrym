package com.thrym.shared.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetLoadTest {

    @Test
    fun onlyBodyweightAndAssistedCountFromTheBody() {
        listOf("EIGENGEWICHT", "ASSISTIERT", " assistiert ").forEach { assertTrue(SetLoad.isRelativeToBody(it), it) }
        listOf("LANGHANTEL", "KURZHANTEL", "MASCHINE", "KABEL", "").forEach { assertFalse(SetLoad.isRelativeToBody(it), it) }
        assertTrue(SetLoad.isAssisted("ASSISTIERT"))
        assertFalse(SetLoad.isAssisted("EIGENGEWICHT"))
    }

    @Test
    fun supportIsValidUpToTheLimit() {
        listOf(0.0, 250.0, -20.0, -1_000.0).forEach { assertTrue(SetLoad.isValidWeightKg(it), "$it") }
        listOf(-1_000.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            .forEach { assertFalse(SetLoad.isValidWeightKg(it), "$it") }
    }

    @Test
    fun supportMovesNoVolume() {
        assertEquals(800.0, SetLoad.volumeKg(100.0, 8))
        assertEquals(0.0, SetLoad.volumeKg(0.0, 8))
        assertEquals(0.0, SetLoad.volumeKg(-20.0, 8))
    }

    @Test
    fun theStoredSignDecidesWhatTheFieldAsksFor() {
        // A stored sign wins in any category; only 0 kg asks the category.
        listOf("ASSISTIERT", "EIGENGEWICHT", "MASCHINE").forEach { category ->
            assertTrue(SetLoad.entersAssistance(category, -20.0), category)
            assertFalse(SetLoad.entersAssistance(category, 10.0), category)
        }
        assertTrue(SetLoad.entersAssistance("ASSISTIERT", 0.0))
        assertFalse(SetLoad.entersAssistance("EIGENGEWICHT", 0.0))
    }

    @Test
    fun anAssistedExerciseNeverStartsWithAnAddedLoad() {
        assertEquals(0.0, SetLoad.prefillKg("ASSISTIERT", 10.0))
        assertEquals(-20.0, SetLoad.prefillKg("ASSISTIERT", -20.0))
        assertEquals(10.0, SetLoad.prefillKg("EIGENGEWICHT", 10.0))
        assertEquals(-20.0, SetLoad.prefillKg("EIGENGEWICHT", -20.0))
    }

    @Test
    fun theFieldShowsNoSignAndStoresItAgain() {
        listOf(-20.0, 0.0, 12.5).forEach { stored ->
            val entered = SetLoad.enteredKg(stored)
            assertTrue(entered >= 0.0)
            assertEquals(stored, SetLoad.signedWeightKg(entered, SetLoad.entersAssistance("EIGENGEWICHT", stored)))
        }
        // 0 kg of support is 0.0, never -0.0 (assertEquals on boxed doubles tells them apart).
        assertEquals<Any>(0.0, SetLoad.signedWeightKg(0.0, assistance = true))
    }

    @Test
    fun easierMeansLessLoadOrMoreSupport() {
        assertEquals(85.0, SetLoad.reducedKg(100.0, 0.15), 1e-9)
        assertEquals(-23.0, SetLoad.reducedKg(-20.0, 0.15), 1e-9)
        assertEquals<Any>(0.0, SetLoad.reducedKg(0.0, 0.15))
    }

    @Test
    fun aTargetOfZeroIsTheOwnBodyWeightOnceTheProgressionLedThere() {
        assertTrue(SetLoad.isBodyweightTarget(0.0, -2.5, 2.5))
        assertTrue(SetLoad.isBodyweightTarget(0.0, -1.0, 2.5))
        // 5 lb of support and a step of 5 lb, both stored in kg.
        assertTrue(SetLoad.isBodyweightTarget(0.0, -2.27, 2.26796))
        assertFalse(SetLoad.isBodyweightTarget(0.0, -20.0, 2.5))
        assertFalse(SetLoad.isBodyweightTarget(0.0, -2.5, null))
        assertFalse(SetLoad.isBodyweightTarget(0.0, 10.0, 2.5))
        assertFalse(SetLoad.isBodyweightTarget(0.0, null, 2.5))
        assertFalse(SetLoad.isBodyweightTarget(-2.5, -5.0, 2.5))
    }

    @Test
    fun theTakenStepIsTheRestOfSupportWhenLessIsLeft() {
        assertEquals(1.0, SetLoad.takenStep(2.5, 2.5, -1.0))
        assertEquals(2.5, SetLoad.takenStep(2.5, 2.5, -2.5))
        assertEquals(2.5, SetLoad.takenStep(2.5, 2.5, -20.0))
        assertEquals(2.5, SetLoad.takenStep(2.5, 2.5, 60.0))
        assertEquals(2.5, SetLoad.takenStep(2.5, 2.5, 0.0))
    }

    @Test
    fun supportOfAnEarlierCategoryIsNoPrefillWithEquipment() {
        assertEquals(null, SetLoad.usableKg("MASCHINE", -20.0))
        assertEquals(40.0, SetLoad.usableKg("MASCHINE", 40.0))
        listOf("ASSISTIERT", "EIGENGEWICHT").forEach { assertEquals(-20.0, SetLoad.usableKg(it, -20.0), it) }
    }

    @Test
    fun aWarmUpSetOfAnAssistedExerciseAsksForSupport() {
        listOf(true, false).forEach { assertTrue(SetLoad.warmUpEntersAssistance("ASSISTIERT", it)) }
        assertTrue(SetLoad.warmUpEntersAssistance("EIGENGEWICHT", firstSetAssistance = true))
        assertFalse(SetLoad.warmUpEntersAssistance("EIGENGEWICHT", firstSetAssistance = false))
    }

    @Test
    fun aRestOfSupportFromRoundingCountsAsNone() {
        assertEquals<Any>(0.0, SetLoad.afterStepKg(-2.54, -0.04, 2.5))
        assertEquals<Any>(0.0, SetLoad.afterStepKg(-1.0, 1.5, 2.5))
        assertEquals(-2.5, SetLoad.afterStepKg(-5.0, -2.5, 2.5))
        // A small step keeps its small rest.
        assertEquals(-0.1, SetLoad.afterStepKg(-0.2, -0.1, 0.1))
        assertEquals(62.5, SetLoad.afterStepKg(60.0, 62.5, 2.5))
        // The step counts as a whole one, and 0 kg as the target it led to.
        assertEquals(2.5, SetLoad.takenStep(2.5, 2.5, -2.54))
        assertTrue(SetLoad.isBodyweightTarget(0.0, -2.54, 2.5))
    }

    @Test
    fun aProposalWithSupportIsComparedWithTheSupportReallyUsed() {
        assertEquals(-20.0, SetLoad.comparisonKg(0.0, -17.5, -20.0))
        assertEquals(-20.0, SetLoad.comparisonKg(-20.0, -17.5, -22.5))
        assertEquals(0.0, SetLoad.comparisonKg(0.0, -17.5, null))
        assertEquals(0.0, SetLoad.comparisonKg(0.0, 2.5, 0.0))
        assertEquals(0.0, SetLoad.comparisonKg(0.0, 102.5, 100.0))
    }
}
