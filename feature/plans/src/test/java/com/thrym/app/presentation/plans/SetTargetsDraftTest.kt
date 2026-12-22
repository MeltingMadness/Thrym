package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form of the individual sets: percentages, weeks and "as many as possible". */
class SetTargetsDraftTest {
    private val twoWeeks = listOf(
        PlannedSet("WARMUP", reps = 5, weightKg = 20.0),
        PlannedSet(reps = 5, percent = 82.5, week = 1),
        PlannedSet(reps = 5, percent = 85.0, week = 1, amrap = true),
        PlannedSet(reps = 3, percent = 90.0, percentOfExerciseId = OTHER, week = 2, amrap = true)
    )

    private fun draft(sets: List<PlannedSet>, unit: UnitSystem = UnitSystem.METRIC) =
        SetTargetsDraft.of(sets, "LANGHANTEL", unit, Locale.GERMANY)

    private fun SetTargetsDraft.targets(unit: UnitSystem = UnitSystem.METRIC) = toTargets(OWN, unit)

    @Test
    fun `an untouched form gives back the same sets`() {
        val form = draft(twoWeeks)

        assertEquals("82,5", form.rows[1].percent)
        assertEquals(2, form.weekCount)
        assertEquals("The sets of every week are part of each week", listOf(0, 1, 2), form.visibleRows)
        assertEquals(listOf(0, 3), form.copy(selectedWeek = 2).visibleRows)
        assertEquals(SetTargetsResult.Valid(twoWeeks), form.targets())
    }

    @Test
    fun `the first week added keeps the sets there are as week 1`() {
        val form = draft(listOf(PlannedSet(reps = 5, percent = 65.0), PlannedSet(reps = 5, percent = 75.0))).addWeek()

        assertEquals(2, form.weekCount)
        assertEquals(2, form.selectedWeek)
        val sets = (form.update(3) { it.copy(percent = "80") }.targets() as SetTargetsResult.Valid).sets
        assertEquals(listOf(1 to 65.0, 1 to 75.0, 2 to 65.0, 2 to 80.0), sets.map { it.week to it.percent })
    }

    @Test
    fun `removing a week moves the later ones up and the last one left counts every week`() {
        val threeWeeks = draft((1..3).map { PlannedSet(reps = it, weightKg = 50.0, week = it) }).copy(selectedWeek = 3)

        val two = threeWeeks.removeWeek(2)
        assertEquals(listOf(1 to 1, 2 to 3), (two.targets() as SetTargetsResult.Valid).sets.map { it.week to it.reps })
        assertEquals(2, two.selectedWeek)

        val one = two.removeWeek(1)
        assertEquals(0, one.weekCount)
        assertEquals(SetTargetsResult.Valid(listOf(PlannedSet(reps = 3, weightKg = 50.0))), one.targets())
    }

    @Test
    fun `weeks without a set or without a work set are named`() {
        val form = draft(twoWeeks)
        assertEquals(SetTargetsResult.Invalid(SetTargetsProblem.WEEK_EMPTY, 2), form.remove(3).targets())

        // A work set of every week fills the gap for training, but week 2 would not exist.
        val everyWeek = draft(twoWeeks.map { if (it.week == null) it.copy(kind = "NORMAL") else it })
        assertEquals(SetTargetsResult.Invalid(SetTargetsProblem.WEEK_GAP, 2), everyWeek.remove(3).targets())
    }

    @Test
    fun `a percentage has to be given in half steps from 5 to 150`() {
        val form = draft(listOf(PlannedSet(reps = 5, weightKg = 60.0))).usePercent(true)
        listOf("", "4,5", "150,5", "72,3", "abc").forEach { text ->
            assertEquals(text, SetTargetsResult.Invalid(SetTargetsProblem.PERCENT, 1), form.update(0) { it.copy(percent = text) }.targets())
        }
        assertEquals(
            SetTargetsResult.Valid(listOf(PlannedSet(reps = 5, percent = 72.5))),
            form.update(0) { it.copy(percent = "72,5") }.targets()
        )
        assertEquals("The weight is still there", SetTargetsResult.Valid(listOf(PlannedSet(reps = 5, weightKg = 60.0))), form.usePercent(false).targets())
    }

    @Test
    fun `the own exercise is no reference, and a fixed weight has none`() {
        val form = draft(listOf(PlannedSet(reps = 5, percent = 70.0)))
        assertEquals(null, (form.useReference(OWN).targets() as SetTargetsResult.Valid).sets.single().percentOfExerciseId)

        val other = form.useReference(OTHER)
        assertEquals(listOf(OTHER), other.referenceIds)
        assertEquals(OTHER, (other.targets() as SetTargetsResult.Valid).sets.single().percentOfExerciseId)
        assertEquals(null, (other.usePercent(false).targets() as SetTargetsResult.Valid).sets.single().percentOfExerciseId)
    }

    @Test
    fun `a warm-up is never as many as possible`() {
        val form = draft(twoWeeks).setKind(2, "WARMUP")
        assertFalse(form.rows[2].amrap)
        assertTrue(form.targets() is SetTargetsResult.Valid)
    }

    @Test
    fun `new sets belong to the selected week`() {
        val form = draft(twoWeeks).copy(selectedWeek = 2).addWorkSet("LANGHANTEL")
        assertEquals(listOf(0, 3, 4), form.visibleRows)
        assertEquals(2, form.rows[4].week)
        assertFalse("A copy of the top set is an ordinary set", form.rows[4].amrap)
    }

    @Test
    fun `pounds are stored as kilograms`() {
        val sets = (draft(listOf(PlannedSet(reps = 5)), UnitSystem.IMPERIAL).update(0) { it.copy(weight = "45") }
            .targets(UnitSystem.IMPERIAL) as SetTargetsResult.Valid).sets
        assertEquals(20.41, sets.single().weightKg, 0.01)
    }

    @Test
    fun `an untouched weight is given back exactly as stored`() {
        val sets = listOf(PlannedSet(reps = 5, weightKg = 100.0), PlannedSet(reps = 5, weightKg = 61.2345))
        val form = draft(sets, UnitSystem.IMPERIAL)

        assertEquals(SetTargetsResult.Valid(sets), form.targets(UnitSystem.IMPERIAL))
        assertEquals("A copied set too", 100.0, (form.addWarmUp("LANGHANTEL").remove(0).remove(1).addWorkSet("LANGHANTEL")
            .targets(UnitSystem.IMPERIAL) as SetTargetsResult.Valid).sets.last().weightKg, 0.0)

        val typed = (form.update(0) { it.copy(weight = "225") }.targets(UnitSystem.IMPERIAL) as SetTargetsResult.Valid).sets
        assertEquals(102.06, typed[0].weightKg, 0.01)
        assertEquals(61.2345, typed[1].weightKg, 0.0)
    }

    private companion object {
        const val OWN = 1L
        const val OTHER = 2L
    }
}
