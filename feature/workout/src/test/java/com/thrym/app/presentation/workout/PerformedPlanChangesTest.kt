package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.plans.PlannedSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Planänderungen prüfen" lists after a workout: only what "Satzwerte übernehmen" would change. */
class PerformedPlanChangesTest {
    private val bench = Exercise(id = 1, name = "Bankdruecken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)

    @Test
    fun `a weight rounded in pounds is no change`() {
        val changes = row(target(), set(1, reps = 8, weightKg = 82.49938), set(2, reps = 9, weightKg = 82.49938)).performedPlanChanges()

        assertEquals(listOf(1), changes.map { it.index })
        assertEquals(8, changes.single().planned.reps)
        assertEquals(9, changes.single().performed.reps)
    }

    @Test
    fun `another weight is a change and an open set is none`() {
        val changes = row(target(), set(1, reps = 8, weightKg = 85.0)).performedPlanChanges()

        assertEquals(listOf(0), changes.map { it.index })
    }

    @Test
    fun `more reps of an open-ended set stay out, because the plan keeps its minimum`() {
        val open = listOf(PlannedSet(reps = 5, weightKg = 80.0, amrap = true))

        assertTrue(row(target(setTargets = open), set(1, reps = 9, weightKg = 80.0)).performedPlanChanges().isEmpty())
    }

    @Test
    fun `a target trained with the weight rounded in pounds counts as reached`() {
        assertTrue(lastWorkSetReachedTarget(target(), listOf(set(1, reps = 8, weightKg = 82.49938))))
        assertFalse(lastWorkSetReachedTarget(target(), listOf(set(1, reps = 8, weightKg = 80.0))))
    }

    private fun row(target: WorkoutPlanTarget, vararg sets: WorkoutSet) =
        ExerciseWithSets(key = WorkoutExerciseKey.Planned(target.id), exercise = bench, sets = sets.toList(), planTarget = target)

    private fun target(setTargets: List<PlannedSet> = emptyList()) = WorkoutPlanTarget(
        id = 41, sessionId = 1, planId = 3, exerciseId = bench.id, orderIndex = 0, supersetGroupId = null,
        target = ProgressionTarget(sets = 3, reps = 8, weightKg = 82.5), config = ProgressionConfig.Manual(), setTargets = setTargets
    )

    private fun set(number: Int, reps: Int, weightKg: Double) = WorkoutSet(
        id = number.toLong(), sessionId = 1, exerciseId = bench.id, setNumber = number, reps = reps, weightKg = weightKg
    )
}
