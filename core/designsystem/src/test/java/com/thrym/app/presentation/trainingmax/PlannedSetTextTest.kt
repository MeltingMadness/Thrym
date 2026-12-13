package com.thrym.app.presentation.trainingmax

import com.thrym.shared.plans.PlannedSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlannedSetTextTest {
    private val sets = (1..3).flatMap { week ->
        listOf(
            PlannedSet(kind = "WARMUP", reps = 5, percent = 95.0, week = week),
            PlannedSet(reps = 5, percent = 65.0, week = week),
            PlannedSet(reps = 5 - week, percent = 80.0 + 5 * week, amrap = true, week = week),
            PlannedSet(reps = 5, percent = 65.0, week = week)
        )
    }

    @Test
    fun `genannt wird der schwerste Arbeitssatz der Woche`() {
        assertEquals(ProgramTopSet(3, sets[6]), programTopSet(sets, week = 2))
        assertEquals(90.0, sets[6].percent)
    }

    @Test
    fun `eine Uebung mit weniger Wochen als ihr Programm beginnt wieder vorn`() {
        assertEquals(programTopSet(sets, week = 1), programTopSet(sets, week = 4))
    }

    @Test
    fun `ohne Prozente entscheidet das Gewicht`() {
        val fixed = listOf(PlannedSet(reps = 8, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 70.0, amrap = true))
        assertEquals(ProgramTopSet(2, fixed[1]), programTopSet(fixed, week = 1))
    }

    @Test
    fun `gewoehnliche Satzvorgaben und keine Arbeitssaetze bleiben bei der alten Zeile`() {
        assertNull(programTopSet(emptyList(), week = 1))
        assertNull(programTopSet(listOf(PlannedSet(reps = 8, weightKg = 60.0)), week = 1))
        assertNull(programTopSet(listOf(PlannedSet(kind = "WARMUP", reps = 5, percent = 50.0)), week = 1))
    }
}
