package com.thrym.app.presentation.common

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.fakes.TestUiStrings
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

class LoadDistributionTextTest {

    private val parts = LoadParts(20.0, 20.0, 10.0)

    @Test
    fun `display shows the total and the parts in the order top mid bottom`() {
        assertEquals("50 kg (20 · 20 · 10)", TestUiStrings.loadDistributionText(parts, UnitSystem.METRIC))
        assertEquals(
            "52,5 kg (22,5 · 20 · 10)",
            TestUiStrings.german.loadDistributionText(LoadParts(22.5, 20.0, 10.0), UnitSystem.METRIC)
        )
    }

    @Test
    fun `screen reader text names every position with its unit in both languages`() {
        assertEquals(
            "50 kg: top load 20 kg, middle load 20 kg, bottom load 10 kg",
            TestUiStrings.loadDistributionContentDescription(parts, UnitSystem.METRIC)
        )
        assertEquals(
            "50 kg: Ladung oben 20 kg, Ladung Mitte 20 kg, Ladung unten 10 kg",
            TestUiStrings.german.loadDistributionContentDescription(parts, UnitSystem.METRIC)
        )
    }

    @Test
    fun `logged set shows its distribution and falls back to the plain load without one`() {
        val set = WorkoutSet(
            sessionId = 1, exerciseId = 1, setNumber = 1, reps = 10, weightKg = 80.0,
            completedAt = LocalDateTime.of(2026, 12, 1, 18, 0)
        )
        assertEquals("80 kg", TestUiStrings.setLoadTextWithDistribution(set, UnitSystem.METRIC, addedLoad = false))
        assertNull(TestUiStrings.setLoadContentDescription(set, UnitSystem.METRIC))
        val distributed = set.withLoadPartsAndTotal(parts)
        assertEquals("50 kg (20 · 20 · 10)", TestUiStrings.setLoadTextWithDistribution(distributed, UnitSystem.METRIC, addedLoad = false))
    }

    @Test
    fun `bodyweight prefix stays and a distribution of zero is left out like on iOS`() {
        val set = WorkoutSet(
            sessionId = 1, exerciseId = 1, setNumber = 1, reps = 10, weightKg = 0.0,
            completedAt = LocalDateTime.of(2026, 12, 1, 18, 0)
        )
        val withAddedLoad = set.withLoadPartsAndTotal(parts)
        assertEquals(
            "Bodyweight + 50 kg (20 · 20 · 10)",
            TestUiStrings.setLoadTextWithDistribution(withAddedLoad, UnitSystem.METRIC, addedLoad = true)
        )
        assertEquals(
            "Bodyweight + 50 kg: top load 20 kg, middle load 20 kg, bottom load 10 kg",
            TestUiStrings.setLoadContentDescription(withAddedLoad, UnitSystem.METRIC, addedLoad = true)
        )
        val zero = set.withLoadPartsAndTotal(LoadParts.ZERO)
        assertEquals("Bodyweight", TestUiStrings.setLoadTextWithDistribution(zero, UnitSystem.METRIC, addedLoad = false))
        assertNull(TestUiStrings.setLoadContentDescription(zero, UnitSystem.METRIC))
    }

    @Test
    fun `unchanged prefilled fields in pounds keep the exact kilograms`() {
        val original = LoadParts(40.0, 40.0, 20.0)
        val prefill = LoadPartsInput.fromParts(original, UnitSystem.IMPERIAL, Locale.US)
        // Rounded to two decimals in lb, the plain conversion drifts.
        assertTrue(prefill.toLoadPartsKg(UnitSystem.IMPERIAL)!!.totalKg != 100.0)
        assertEquals(original, prefill.toLoadPartsKg(UnitSystem.IMPERIAL, unchangedFrom = prefill, original = original))
        val midTyped = prefill.with(LoadPosition.MID, "100")
        val parts = midTyped.toLoadPartsKg(UnitSystem.IMPERIAL, unchangedFrom = prefill, original = original)!!
        assertEquals(40.0, parts.topKg, 0.0)
        assertEquals(45.36, parts.midKg, 0.01)
        assertEquals(20.0, parts.bottomKg, 0.0)
    }

    @Test
    fun `input treats empty fields as zero, rejects bad ones and converts pounds per part`() {
        val input = LoadPartsInput().with(LoadPosition.TOP, "20").with(LoadPosition.BOTTOM, "10,5")
        assertEquals(LoadParts(20.0, 0.0, 10.5), input.toLoadPartsKg(UnitSystem.METRIC))
        assertEquals(30.5, input.totalKg(UnitSystem.METRIC)!!, 1e-9)

        val invalid = input.with(LoadPosition.MID, "-5")
        assertTrue(invalid.isInvalid(LoadPosition.MID))
        assertFalse(invalid.isInvalid(LoadPosition.TOP))
        assertNull(invalid.toLoadPartsKg(UnitSystem.METRIC))

        val pounds = LoadPartsInput("45", "", "").toLoadPartsKg(UnitSystem.IMPERIAL)!!
        assertEquals(20.41, pounds.topKg, 0.01)
    }

    @Test
    fun `prefilled input round trips in the locale's decimal format`() {
        val input = LoadPartsInput.fromParts(LoadParts(22.5, 20.0, 0.0), UnitSystem.METRIC, Locale.GERMANY)
        // A zero part stays empty (placeholder "0"), so typing replaces nothing.
        assertEquals(LoadPartsInput("22,5", "20", ""), input)
        assertEquals(LoadParts(22.5, 20.0, 0.0), input.toLoadPartsKg(UnitSystem.METRIC))
    }

    @Test
    fun `typed load parts survive being saved and restored`() {
        val typed = LoadPartsInput(top = "22,5", mid = "", bottom = "abc")
        val saved = with(LoadPartsInputSaver) { SaverScope { true }.save(typed) }

        assertEquals(typed, LoadPartsInputSaver.restore(saved!!))
    }
}
