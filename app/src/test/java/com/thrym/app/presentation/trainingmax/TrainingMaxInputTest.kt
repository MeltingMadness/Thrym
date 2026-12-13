package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TrainingMaxInputTest {
    @Test
    fun `unveränderter Vorschlag bleibt genau erhalten, auch in Pfund`() {
        val suggestionKg = 225 / 2.2046226218
        val input = TrainingMaxInput()
        assertEquals("225", input.shownDirectText(suggestionKg, UnitSystem.IMPERIAL, Locale.US))
        assertEquals(suggestionKg, input.valueKg(suggestionKg, 90.0, UnitSystem.IMPERIAL)!!, 0.0)
    }

    @Test
    fun `Komma und Punkt zählen beide als Dezimaltrenner`() {
        assertEquals(92.5, TrainingMaxInput(directText = "92,5").valueKg(null, 90.0, UnitSystem.METRIC)!!, 0.0)
        assertEquals(92.5, TrainingMaxInput(directText = "92.5").valueKg(null, 90.0, UnitSystem.METRIC)!!, 0.0)
        assertEquals("92,5", TrainingMaxInput().shownDirectText(92.5, UnitSystem.METRIC, Locale.GERMANY))
    }

    @Test
    fun `leer fehlt, außerhalb der Grenzen ist ungültig`() {
        val empty = TrainingMaxInput(directText = "")
        assertNull(empty.valueKg(100.0, 90.0, UnitSystem.METRIC))
        assertFalse(empty.isInvalid(100.0, 90.0, UnitSystem.METRIC))
        assertTrue(TrainingMaxInput(directText = "0").isInvalid(null, 90.0, UnitSystem.METRIC))
        assertTrue(TrainingMaxInput(directText = "1001").isInvalid(null, 90.0, UnitSystem.METRIC))
    }

    @Test
    fun `ein Satz wird mit dem gewählten Anteil umgerechnet`() {
        val input = TrainingMaxInput(fromSet = true, setWeightText = "100", setRepsText = "5")
        // Epley: 116,7 kg; davon 90 und 85 Prozent auf 2,5 kg.
        assertEquals(105.0, input.valueKg(null, 90.0, UnitSystem.METRIC)!!, 0.0)
        assertEquals(100.0, input.valueKg(null, 85.0, UnitSystem.METRIC)!!, 0.0)
        assertNull(input.copy(setRepsText = "0").valueKg(null, 90.0, UnitSystem.METRIC))
        assertNull(input.copy(setRepsText = "").valueKg(50.0, 90.0, UnitSystem.METRIC))
    }
}
