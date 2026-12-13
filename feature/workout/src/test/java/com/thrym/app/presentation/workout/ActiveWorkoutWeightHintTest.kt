package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Unit tests for the weight field of the next set in ActiveWorkoutScreen:
 * the current plan target weight must take priority over the previous
 * session's last work-set weight; the previous weight is only the fallback
 * when the plan carries no weight target. Assistance is stored as a negative
 * weight and entered without a sign.
 */
class ActiveWorkoutWeightHintTest {

    private fun planTarget(weightKg: Double): WorkoutPlanTarget = WorkoutPlanTarget(
        id = 1L,
        sessionId = 1L,
        planId = 1L,
        exerciseId = 1L,
        orderIndex = 0,
        supersetGroupId = null,
        target = ProgressionTarget(sets = 3, reps = 8, weightKg = weightKg),
        config = ProgressionConfig.Manual()
    )

    private fun entry(category: String, prefillKg: Double?, hintKg: Double? = null, unitSystem: UnitSystem = UnitSystem.METRIC, locale: Locale = Locale.US) =
        weightEntry(category, prefillKg, hintKg, unitSystem, locale)

    @Test
    fun `plan target weight wins over previous session weight`() {
        assertEquals(102.5, targetWeightHintKg(planTarget(weightKg = 102.5), previousWeightKg = 100.0)!!, 0.0)
        assertEquals(60.0, targetWeightHintKg(planTarget(weightKg = 60.0), previousWeightKg = null)!!, 0.0)
        assertEquals(-20.0, targetWeightHintKg(planTarget(weightKg = -20.0), previousWeightKg = -25.0)!!, 0.0)
    }

    @Test
    fun `without a plan weight the previous session weight is the hint`() {
        assertEquals(100.0, targetWeightHintKg(planTarget(weightKg = 0.0), previousWeightKg = 100.0)!!, 0.0)
        assertEquals(100.0, targetWeightHintKg(null, previousWeightKg = 100.0)!!, 0.0)
        assertNull(targetWeightHintKg(planTarget(weightKg = 0.0), previousWeightKg = null))
    }

    @Test
    fun `field and hint follow the display unit and the locale`() {
        assertEquals(WeightEntry(false, "80", "102,5"), entry("LANGHANTEL", 80.0, 102.5, locale = Locale.GERMANY))
        assertEquals("110.2", entry("LANGHANTEL", null, 50.0, UnitSystem.IMPERIAL).placeholder)
        assertEquals("", entry("LANGHANTEL", null).text)
    }

    @Test
    fun `assistance is shown without a sign in a field of its own kind`() {
        assertEquals(WeightEntry(true, "20", "25"), entry("ASSISTIERT", -20.0, -25.0))
        // A bodyweight exercise keeps the kind of the set it continues.
        assertEquals(WeightEntry(true, "20", null), entry("EIGENGEWICHT", -20.0))
        assertEquals(WeightEntry(false, "10", null), entry("EIGENGEWICHT", 10.0))
        assertEquals("44.1", entry("ASSISTIERT", -20.0, unitSystem = UnitSystem.IMPERIAL).text)
    }

    @Test
    fun `an assisted exercise asks for the assistance even without history`() {
        assertTrue(entry("ASSISTIERT", null).assistance)
        assertTrue(entry("ASSISTIERT", 0.0).assistance)
        assertFalse(entry("EIGENGEWICHT", null).assistance)
        assertFalse(entry("LANGHANTEL", null).assistance)
    }

    @Test
    fun `a hint of the other kind is left out`() {
        assertNull(entry("EIGENGEWICHT", 10.0, -20.0).placeholder)
        assertNull(entry("ASSISTIERT", -20.0, 10.0).placeholder)
    }

    @Test
    fun `an exercise with equipment takes over no assistance from its history`() {
        assertEquals(WeightEntry(false, "", null), entry("LANGHANTEL", -20.0, -25.0))
    }
}
