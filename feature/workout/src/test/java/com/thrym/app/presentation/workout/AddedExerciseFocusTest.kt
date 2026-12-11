package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.WorkoutPlanTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/** The exercise added from the picker becomes the active one, see `WorkoutEvent.ExerciseFocus`. */
class AddedExerciseFocusTest {

    private val groups = arrangeExerciseGroups(
        listOf(planned(1), planned(2, group = 1), planned(3, group = 1), planned(4), adHoc(7), adHoc(8)),
        emptyList()
    )

    // The screen's default: ad-hoc cards open, planned ones only in the plan's focus block.
    private fun defaultExpanded(planFocusIndex: Int, overrides: Map<String, Boolean>) =
        { row: ExerciseWithSets, index: Int ->
            overrides[row.key.stableListKey()] ?: (row.planTarget == null || index == planFocusIndex)
        }

    @Test
    fun `the added exercise opens and every other open card closes`() {
        // Plan focus: the superset (block 1). One card was opened by hand (planned-4).
        val overrides = mapOf("planned-4" to true)

        val result = groups.expansionForAddedFocus("adhoc-8", overrides, defaultExpanded(1, overrides))

        assertEquals(
            mapOf(
                "planned-2" to false,
                "planned-3" to false,
                "planned-4" to false,
                "adhoc-7" to false,
                "adhoc-8" to true
            ),
            result
        )
        // Closed cards that were closed get no entry, so a later plan focus still opens.
        val expanded = defaultExpanded(1, result)
        assertEquals(
            listOf(false, false, false, false, false, true),
            groups.flatMapIndexed { index, group -> group.exercises.map { expanded(it, index) } }
        )
    }

    @Test
    fun `an added exercise that was closed by hand opens again`() {
        val overrides = mapOf("adhoc-7" to false)

        val result = groups.expansionForAddedFocus("adhoc-7", overrides, defaultExpanded(1, overrides))

        assertEquals(true, result["adhoc-7"])
        assertEquals(false, result["adhoc-8"])
    }

    @Test
    fun `an unknown key changes nothing`() {
        val overrides = mapOf("planned-4" to true)

        assertEquals(overrides, groups.expansionForAddedFocus("adhoc-99", overrides, defaultExpanded(1, overrides)))
    }

    @Test
    fun `head and rail mark the added exercise, else the plan focus`() {
        assertEquals(4, groups.currentGroupIndex(planFocusIndex = 1, addedFocusKey = "adhoc-8"))
        assertEquals(1, groups.currentGroupIndex(planFocusIndex = 1, addedFocusKey = null))
        // Gone from the list (e.g. another workout): back to the plan focus.
        assertEquals(1, groups.currentGroupIndex(planFocusIndex = 1, addedFocusKey = "adhoc-99"))
        // A free workout has no plan focus; the added exercise is the current one.
        assertEquals(-1, groups.currentGroupIndex(planFocusIndex = -1, addedFocusKey = null))
        assertEquals(3, groups.currentGroupIndex(planFocusIndex = -1, addedFocusKey = "adhoc-7"))
        // A superset member finds its whole block.
        assertEquals(1, groups.indexOfExercise("planned-3"))
    }

    private fun planned(id: Long, group: Int? = null) = ExerciseWithSets(
        key = WorkoutExerciseKey.Planned(id),
        exercise = exercise(100 + id),
        sets = emptyList(),
        planTarget = WorkoutPlanTarget(
            id = id,
            sessionId = 1L,
            planId = 1L,
            exerciseId = 100 + id,
            orderIndex = id.toInt(),
            supersetGroupId = group,
            target = ProgressionTarget(sets = 3, reps = 8, weightKg = 60.0),
            config = ProgressionConfig.Manual()
        )
    )

    private fun adHoc(exerciseId: Long) = ExerciseWithSets(
        key = WorkoutExerciseKey.AdHoc(exerciseId),
        exercise = exercise(exerciseId),
        sets = emptyList()
    )

    private fun exercise(id: Long) = Exercise(
        id = id,
        name = "Uebung $id",
        primaryMuscleGroup = MuscleGroup.BRUST,
        category = ExerciseCategory.LANGHANTEL
    )
}
