package com.thrym.app.presentation.common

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
}
