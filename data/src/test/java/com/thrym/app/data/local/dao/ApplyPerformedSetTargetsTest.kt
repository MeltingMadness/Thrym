package com.thrym.app.data.local.dao

import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionSuggestionEntity
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.domain.error.PlanApplyException
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * "Satzwerte übernehmen" after a workout with two exercises: exercise 1 progresses with the coach
 * (1 x 8 at 100 kg), exercise 2 is manual (1 x 10 at 20 kg) and was trained with 22.5 kg.
 */
class ApplyPerformedSetTargetsTest {
    private val linear = ProgressionConfigColumns(
        scheme = "LINEAR", incrementValue = 2.5, incrementUnit = "METRIC", incrementKg = 2.5, ruleRevision = 2
    )
    private val written = mutableListOf<PlanExerciseEntity>()

    @Test
    fun `coach increase of one exercise does not block the others`() = runTest {
        dao(repsOfFirst = 8, planWeightOfFirst = 102.5, acceptedWeight = 102.5).applyPerformedSetTargets(SESSION)

        assertEquals(listOf(2L to 22.5), written.map { it.exerciseId to it.targetWeightKg })
    }

    @Test
    fun `coach increase stays when more repetitions were done`() = runTest {
        dao(repsOfFirst = 9, planWeightOfFirst = 102.5, acceptedWeight = 102.5).applyPerformedSetTargets(SESSION)

        assertEquals(listOf(2L), written.map { it.exerciseId })
    }

    @Test
    fun `an edit of an exercise trained as planned does not block the others`() = runTest {
        dao(repsOfFirst = 8, planWeightOfFirst = 90.0, acceptedWeight = null).applyPerformedSetTargets(SESSION)

        assertEquals(listOf(2L), written.map { it.exerciseId })
    }

    @Test
    fun `an edit of an exercise trained differently is still refused`() {
        val dao = dao(repsOfFirst = 9, planWeightOfFirst = 90.0, acceptedWeight = 102.5)

        val error = assertThrows(PlanApplyException::class.java) { runTest { dao.applyPerformedSetTargets(SESSION) } }

        assertEquals(PlanApplyException.Reason.PLAN_CHANGED, error.reason)
        assertEquals(emptyList<PlanExerciseEntity>(), written)
    }

    @Test
    fun `values no plan may hold are refused and nothing is written`() {
        val dao = dao(repsOfFirst = 1_212, planWeightOfFirst = 100.0, acceptedWeight = null)

        val error = assertThrows(PlanApplyException::class.java) { runTest { dao.applyPerformedSetTargets(SESSION) } }

        assertEquals("VALUES_OUT_OF_RANGE", error.reason.name)
        assertEquals(emptyList<PlanExerciseEntity>(), written)
    }

    private fun dao(repsOfFirst: Int, planWeightOfFirst: Double, acceptedWeight: Double?): TrainingPlanDao = mockk {
        coEvery { applyPerformedSetTargets(any()) } answers { callOriginal() }
        coEvery { sessionForApply(SESSION) } returns WorkoutSessionEntity(id = SESSION, startTime = 1_000, endTime = 2_000, planId = PLAN)
        coEvery { targetsForApply(SESSION) } returns listOf(
            target(id = 1L, exerciseId = 1L, reps = 8, weightKg = 100.0, progression = linear),
            target(id = 2L, exerciseId = 2L, reps = 10, weightKg = 20.0, progression = ProgressionConfigColumns())
        )
        coEvery { setsForApply(SESSION) } returns listOf(
            set(targetId = 1L, reps = repsOfFirst, weightKg = 100.0),
            set(targetId = 2L, reps = 10, weightKg = 22.5)
        )
        coEvery { getPlanExerciseAt(PLAN, 1L, 0) } returns PlanExerciseEntity(
            id = 1L, planId = PLAN, exerciseId = 1L, orderIndex = 0, targetSets = 1, targetReps = 8,
            targetWeightKg = planWeightOfFirst, progression = linear
        )
        coEvery { getPlanExerciseAt(PLAN, 2L, 1) } returns PlanExerciseEntity(
            id = 2L, planId = PLAN, exerciseId = 2L, orderIndex = 1, targetSets = 1, targetReps = 10, targetWeightKg = 20.0
        )
        coEvery { acceptedSuggestionsForApply(SESSION) } returns listOfNotNull(acceptedWeight?.let(::accepted))
        coEvery { updateExercise(any()) } answers { written += firstArg<PlanExerciseEntity>() }
    }

    private fun target(id: Long, exerciseId: Long, reps: Int, weightKg: Double, progression: ProgressionConfigColumns) =
        WorkoutPlanTargetEntity(
            id = id, sessionId = SESSION, planId = PLAN, exerciseId = exerciseId, orderIndex = id.toInt() - 1,
            supersetGroupId = null, target = ProgressionTargetColumns(1, reps, weightKg), progression = progression
        )

    private fun set(targetId: Long, reps: Int, weightKg: Double) = WorkoutSetEntity(
        id = targetId, sessionId = SESSION, exerciseId = targetId, setNumber = 1, reps = reps, weightKg = weightKg,
        setType = "NORMAL", completedAt = 1_500, planTargetSnapshotId = targetId
    )

    private fun accepted(weightKg: Double) = ProgressionSuggestionEntity(
        id = 1L, sourceSessionId = SESSION, sourceTargetSnapshotId = 1L, planId = PLAN, exerciseId = 1L, orderIndex = 0,
        supersetGroupId = null, sourceTarget = ProgressionTargetColumns(1, 8, 100.0), sourceProgression = linear,
        outcomeType = "PROPOSE_CHANGE", reasonCode = "LOAD_ADVANCED", reasonArgumentsJson = "{}", countedSetIdsJson = "[1]",
        streakEffect = "RESET", suggestedTarget = ProgressionTargetColumns(1, 8, weightKg), status = "ACCEPTED",
        wasEdited = false, finalTarget = ProgressionTargetColumns(1, 8, weightKg),
        createdAtEpochMillis = 2_000, decidedAtEpochMillis = 2_000
    )

    private companion object {
        const val SESSION = 9L
        const val PLAN = 7L
    }
}
