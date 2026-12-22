package com.thrym.app.presentation.common

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseFormTest {

    @Test
    fun `new trims a prefilled name`() {
        assertEquals("Antirotation Pull", ExerciseForm.new("  Antirotation Pull ").name)
        assertFalse(ExerciseForm.new("   ").canSave)
    }

    @Test
    fun `a new primary group leaves the secondary groups`() {
        val form = ExerciseForm()
            .toggleSecondary(MuscleGroup.TRIZEPS)
            .toggleSecondary(MuscleGroup.SCHULTERN)
            .withPrimary(MuscleGroup.TRIZEPS)

        assertEquals(MuscleGroup.TRIZEPS, form.primaryMuscleGroup)
        assertEquals(setOf(MuscleGroup.SCHULTERN), form.secondaryMuscleGroups)
    }

    @Test
    fun `at most three secondary groups and never the primary one`() {
        val form = ExerciseForm(primaryMuscleGroup = MuscleGroup.BRUST)
            .toggleSecondary(MuscleGroup.BRUST)
            .toggleSecondary(MuscleGroup.TRIZEPS)
            .toggleSecondary(MuscleGroup.SCHULTERN)
            .toggleSecondary(MuscleGroup.CORE)
            .toggleSecondary(MuscleGroup.BIZEPS)

        assertEquals(
            setOf(MuscleGroup.TRIZEPS, MuscleGroup.SCHULTERN, MuscleGroup.CORE),
            form.secondaryMuscleGroups
        )
        assertEquals(
            setOf(MuscleGroup.SCHULTERN, MuscleGroup.CORE),
            form.toggleSecondary(MuscleGroup.TRIZEPS).secondaryMuscleGroups
        )
    }

    @Test
    fun `toCustomExercise trims name and notes and marks the exercise as custom`() {
        val exercise = ExerciseForm(
            name = " Pallof Press ",
            primaryMuscleGroup = MuscleGroup.CORE,
            secondaryMuscleGroups = setOf(MuscleGroup.SCHULTERN),
            category = ExerciseCategory.KABEL,
            notes = " langsam "
        ).toCustomExercise()

        assertEquals("Pallof Press", exercise.name)
        assertEquals("langsam", exercise.notes)
        assertEquals(listOf(MuscleGroup.SCHULTERN), exercise.secondaryMuscleGroups)
        assertTrue(exercise.isCustom)
        assertEquals(0L, exercise.id)
    }

    @Test
    fun `fromExercise drops a primary group stored as secondary`() {
        val form = ExerciseForm.fromExercise(
            Exercise(
                id = 4L,
                name = "Dips",
                primaryMuscleGroup = MuscleGroup.TRIZEPS,
                secondaryMuscleGroups = listOf(MuscleGroup.TRIZEPS, MuscleGroup.BRUST),
                category = ExerciseCategory.EIGENGEWICHT,
                isCustom = true,
                notes = "tief"
            )
        )

        assertEquals("Dips", form.name)
        assertEquals(setOf(MuscleGroup.BRUST), form.secondaryMuscleGroups)
        assertEquals("tief", form.notes)
    }

    @Test
    fun `a new exercise offers only the selectable groups`() {
        val form = ExerciseForm.new("Hack Squat")

        assertEquals(MuscleGroup.selectable, form.offeredGroups)
        assertFalse(MuscleGroup.BEINE in form.offeredGroups)
        assertTrue(MuscleGroup.QUADRIZEPS in form.offeredGroups)
        assertTrue(MuscleGroup.BEINBIZEPS in form.offeredGroups)
        assertFalse(form.usesLegacyGroup)
    }

    @Test
    fun `an exercise with the legacy BEINE keeps it until another group is picked`() {
        val legPress = Exercise(
            id = 82L,
            name = "Beinpresse 45°",
            primaryMuscleGroup = MuscleGroup.BEINE,
            secondaryMuscleGroups = listOf(MuscleGroup.GESAESS),
            category = ExerciseCategory.MASCHINE,
            isCustom = true
        )
        val form = ExerciseForm.fromExercise(legPress)

        assertEquals(MuscleGroup.BEINE, form.primaryMuscleGroup)
        assertTrue(MuscleGroup.BEINE in form.offeredGroups)
        assertTrue(form.usesLegacyGroup)
        // Saving without a change keeps the stored groups.
        assertEquals(legPress.copy(notes = ""), form.toCustomExercise(id = 82L))

        val moved = form.withPrimary(MuscleGroup.QUADRIZEPS)
        assertEquals(MuscleGroup.QUADRIZEPS, moved.toCustomExercise(id = 82L).primaryMuscleGroup)
        assertFalse(moved.usesLegacyGroup)
        // Still offered while this exercise is open, so the change can be undone.
        assertTrue(MuscleGroup.BEINE in moved.offeredGroups)
    }

    @Test
    fun `an assisted exercise has no load distribution`() {
        val assisted = Exercise(
            id = 91L,
            name = "Klimmzug mit Band",
            primaryMuscleGroup = MuscleGroup.RUECKEN,
            category = ExerciseCategory.ASSISTIERT,
            isCustom = true,
            loadDistribution = true
        )
        val form = ExerciseForm.fromExercise(assisted)

        assertFalse(form.offersLoadDistribution)
        assertFalse(form.toCustomExercise(id = 91L).loadDistribution)
        assertTrue(form.copy(category = ExerciseCategory.KABEL).offersLoadDistribution)
    }

    @Test
    fun `a cardio exercise has no load distribution`() {
        val form = ExerciseForm(name = "Rudern", category = ExerciseCategory.CARDIO, loadDistribution = true)

        assertFalse(form.offersLoadDistribution)
        assertFalse(form.toCustomExercise().loadDistribution)
        assertEquals(ExerciseCategory.CARDIO, form.toCustomExercise().category)
    }

    @Test
    fun `a saved form comes back with every value`() {
        val form = ExerciseForm(
            name = "Antirotation Pull ",
            primaryMuscleGroup = MuscleGroup.CORE,
            secondaryMuscleGroups = setOf(MuscleGroup.SCHULTERN, MuscleGroup.BEINE),
            category = ExerciseCategory.KABEL,
            notes = "Griff eng",
            legacyGroups = setOf(MuscleGroup.BEINE),
            loadDistribution = true
        )

        assertEquals(form, restored(form))
        assertEquals(ExerciseForm(), restored(ExerciseForm()))
    }

    private fun restored(form: ExerciseForm): ExerciseForm? =
        ExerciseForm.Saver.restore(with(ExerciseForm.Saver) { SaverScope { true }.save(form) }!!)
}
