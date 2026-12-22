package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The next set outside the plan starts from work sets only, as iOS `IOSWorkoutExerciseRow.defaultWeightKg`. */
class SetDraftsTest {

    @Test
    fun `after a warm-up a free exercise starts from the last workout`() {
        val row = row(listOf(set(1, SetType.WARMUP, 40.0, 10)))
        assertEquals("100.0 x 5", row.freeSetDraft(UnitSystem.METRIC).summary())
    }

    @Test
    fun `after a drop set or a backoff set a free exercise starts from the last work set`() {
        listOf(SetType.DROP_SET, SetType.BACKOFF).forEach { type ->
            val row = row(listOf(set(1, SetType.NORMAL, 105.0, 4), set(2, type, 60.0, 12)))
            assertEquals("105.0 x 4", row.freeSetDraft(UnitSystem.METRIC).summary())
        }
    }

    @Test
    fun `an extra set after the plan starts from the last work set`() {
        val planned = listOf(set(1, SetType.NORMAL, 105.0, 4), set(2, SetType.DROP_SET, 60.0, 12))
        assertEquals("105.0 x 4", row(planned, plan()).extraSetDraft(UnitSystem.METRIC).summary())
        // Only a warm-up so far: the plan target, not the warm-up.
        val warmUp = listOf(set(1, SetType.WARMUP, 40.0, 10))
        assertEquals("102.5 x 6", row(warmUp, plan()).extraSetDraft(UnitSystem.METRIC).summary())
    }

    private fun SetDraft.summary() = "$prefillKg x $reps"

    private fun row(logged: List<WorkoutSet>, plan: WorkoutPlanTarget? = null) = ExerciseWithSets(
        key = if (plan == null) WorkoutExerciseKey.AdHoc(7) else WorkoutExerciseKey.Planned(plan.id),
        exercise = Exercise(id = 7, name = "Bankdrücken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL),
        sets = logged,
        planTarget = plan,
        previousSession = PreviousExerciseSessionUi(
            sessionId = 9L,
            sessionStart = LocalDateTime.of(2026, 12, 6, 10, 0),
            sets = listOf(set(1, SetType.NORMAL, 100.0, 5)),
            lastWorkSetWeightKg = 100.0
        )
    )

    private fun plan() = WorkoutPlanTarget(
        id = 3L,
        sessionId = 1L,
        planId = 1L,
        exerciseId = 7L,
        orderIndex = 0,
        supersetGroupId = null,
        target = ProgressionTarget(sets = 1, reps = 6, weightKg = 102.5),
        config = ProgressionConfig.Manual()
    )

    private fun set(id: Long, type: SetType, weightKg: Double, reps: Int) = WorkoutSet(
        id = id,
        sessionId = 1L,
        exerciseId = 7L,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = type,
        completedAt = LocalDateTime.of(2026, 12, 13, 10, id.toInt())
    )
}
