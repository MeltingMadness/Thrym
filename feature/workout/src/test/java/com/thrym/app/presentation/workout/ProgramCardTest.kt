package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.plans.PlannedSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sets of a program: percentages, as many reps as possible, deload and several cards. */
class ProgramCardTest {
    /** 5-3-1 in week 2 with a training max of 90 kg, then one of the 5 × 5. */
    private val weekTwo = listOf(
        PlannedSet(reps = 3, weightKg = 62.5, percent = 70.0, week = 2, trainingMaxKg = 90.0),
        PlannedSet(reps = 3, weightKg = 72.5, percent = 80.0, week = 2, trainingMaxKg = 90.0),
        PlannedSet(reps = 3, weightKg = 80.0, percent = 90.0, week = 2, trainingMaxKg = 90.0, amrap = true),
        PlannedSet(reps = 5, weightKg = 62.5, percent = 70.0, week = 2, trainingMaxKg = 90.0)
    )

    @Test
    fun `the minimum of an AMRAP set is a goal and never the prefilled result`() {
        val draft = row(target(weekTwo)).planSlotDraft(weekTwo[2], UnitSystem.METRIC)

        assertEquals(80.0, draft.prefillKg!!, 0.0)
        assertEquals("", draft.reps)
        assertNull(draft.repsPlaceholder)
        assertEquals(3, draft.amrapMinimum)
        assertEquals(SetGoal(reps = 3, weightKg = 80.0, amrap = true, percent = 90.0, trainingMaxKg = 90.0), draft.goal)
    }

    @Test
    fun `a set with a fixed number keeps its reps and shows its percentage`() {
        val draft = row(target(weekTwo)).planSlotDraft(weekTwo[0], UnitSystem.METRIC)

        assertEquals("3", draft.reps)
        assertNull(draft.amrapMinimum)
        assertEquals(70.0, draft.goal!!.percent!!, 0.0)
        assertNull("An ordinary set has no goal line", PlannedSet(reps = 8, weightKg = 60.0).goal())
    }

    @Test
    fun `the check of an empty AMRAP set asks for the reps`() {
        val active = simpleSetRows(row(target(weekTwo), logged = listOf(set(1), set(2))), null, UnitSystem.METRIC)
            .firstNotNullOf { it as? SimpleSetRow.Active }

        assertEquals(3, active.number)
        assertEquals(
            SimpleLogStep.ENTER_REPS,
            simpleLogStep(80.0, active.draft.reps.toIntOrNull(), weightTouched = false, untouchedZeroNeedsWeight = true)
        )
    }

    @Test
    fun `a deload lowers percentages by their own rule in both modes`() {
        DeloadMode.entries.forEach { mode ->
            val deload = applyDeloadToTarget(target(weekTwo), mode, UnitSystem.METRIC)

            assertEquals(listOf(40.0, 50.0, 60.0), deload.setTargets.map { it.percent })
            assertEquals(listOf(35.0, 45.0, 55.0), deload.setTargets.map { it.weightKg })
            assertTrue(deload.setTargets.none { it.amrap || it.reps < 5 })
            assertEquals(3, deload.target.sets)
            assertTrue(row(target(weekTwo)).copy(planTarget = deload).isPercentDeload)
        }
        assertFalse(row(target(weekTwo)).isPercentDeload)
    }

    @Test
    fun `in a deload the third set completes the exercise`() {
        assertTrue(isPlannedExerciseComplete(target(weekTwo), DeloadMode.HALVE_SET_VOLUME, listOf(set(1), set(2)), SetType.NORMAL))
        assertFalse(isPlannedExerciseComplete(target(weekTwo), null, listOf(set(1), set(2)), SetType.NORMAL))
    }

    @Test
    fun `only several cards of an exercise with percentages are numbered`() {
        val fixed = listOf(PlannedSet(reps = 10, weightKg = 45.0))
        val parts = cardParts(
            listOf(
                target(weekTwo, id = 1, orderIndex = 0),
                target(fixed, id = 2, orderIndex = 1),
                target(fixed, id = 3, orderIndex = 2, exerciseId = 8),
                target(fixed, id = 4, orderIndex = 3, exerciseId = 8)
            )
        )

        assertEquals(mapOf(1L to CardPart(1, 2), 2L to CardPart(2, 2)), parts)
    }

    @Test
    fun `earlier sets come from the same place of the plan only`() {
        val current = target(weekTwo, id = 10, orderIndex = 2)
        val earlier = listOf(
            target(weekTwo, id = 5, orderIndex = 0),
            target(weekTwo, id = 6, orderIndex = 2),
            target(weekTwo, id = 7, orderIndex = 2, exerciseId = 8)
        )
        val sets = listOf(set(1, snapshotId = 5), set(2, snapshotId = 6), set(3, snapshotId = 7), set(4, snapshotId = null))

        assertEquals(listOf(2L), setsAtPlanPosition(current, earlier, sets).map { it.id })
    }

    private fun target(sets: List<PlannedSet>, id: Long = 1, orderIndex: Int = 0, exerciseId: Long = 7) = WorkoutPlanTarget(
        id = id,
        sessionId = 1L,
        planId = 1L,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = null,
        target = ProgressionTarget(sets = sets.size, reps = sets.first().reps, weightKg = sets.first().weightKg),
        config = ProgressionConfig.Manual(),
        setTargets = sets
    )

    private fun row(target: WorkoutPlanTarget, logged: List<WorkoutSet> = emptyList()) = ExerciseWithSets(
        key = WorkoutExerciseKey.Planned(target.id),
        exercise = Exercise(
            id = target.exerciseId,
            name = "Kniebeuge",
            primaryMuscleGroup = MuscleGroup.QUADRIZEPS,
            category = ExerciseCategory.LANGHANTEL
        ),
        sets = logged,
        planTarget = target,
        originalPlanTarget = target
    )

    private fun set(id: Long, snapshotId: Long? = 1) = WorkoutSet(
        id = id, sessionId = 1L, exerciseId = 7L, setNumber = id.toInt(), reps = 3, weightKg = 62.5, planTargetSnapshotId = snapshotId
    )
}
