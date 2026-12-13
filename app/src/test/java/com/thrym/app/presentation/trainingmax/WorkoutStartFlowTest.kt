package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingMaxRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.app.fakes.testWorkoutStartFlowFactory
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.trainingmax.ProgramException
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutStartFlowTest {
    private val workouts = FakeWorkoutRepository()
    private val trainingMaxes = FakeTrainingMaxRepository()
    private val exercises = FakeExerciseRepository().apply {
        addExercise(barbell(DEADLIFT, "Kreuzheben"))
        addExercise(barbell(SUMO, "Sumo Kreuzheben"))
    }
    private val metaPlans = FakeMetaTrainingPlanRepository()
    private val started = mutableListOf<Long>()
    private val errors = mutableListOf<Exception>()
    private val plan = TrainingPlan(
        id = 5L,
        name = "Zug",
        exercises = listOf(
            PlanExercise(exerciseId = DEADLIFT, orderIndex = 0, setTargets = listOf(PlannedSet(reps = 5, percent = 65.0))),
            PlanExercise(
                exerciseId = SUMO, orderIndex = 1,
                setTargets = listOf(PlannedSet(reps = 5, percent = 50.0, percentOfExerciseId = DEADLIFT))
            )
        )
    )

    private fun TestScope.flow() =
        testWorkoutStartFlowFactory(workouts, trainingMaxes, exercises, metaPlans).create(this)

    private suspend fun WorkoutStartFlow.begin(metaPlanId: Long? = null) =
        begin(plan, metaPlanId, onError = { errors += it }) { sessionId, _ -> started += sessionId }

    @Test
    fun `Plan ohne offene Fragen startet sofort`() = runTest {
        val flow = flow()
        flow.begin()

        assertNull(flow.state.value)
        assertEquals(1, started.size)
        assertEquals(plan.id, workouts.getActiveSession()?.planId)
    }

    @Test
    fun `fehlendes Trainingsmaximum wird erst gefragt, dann gespeichert und das Training gestartet`() = runTest {
        missingDeadlift()
        trainingMaxes.firstTrainingMaxKg = { _, share -> if (share == 90.0) 107.5 else 100.0 }
        val flow = flow()
        flow.begin()

        val step = flow.state.value?.step as WorkoutStartStep.EnterTrainingMaxes
        val request = step.requests.single()
        assertEquals(DEADLIFT, request.exerciseId)
        assertEquals(107.5, request.prefillKg(90.0))
        assertEquals(100.0, request.prefillKg(85.0))
        assertEquals(listOf(ExerciseName("Sumo Kreuzheben", false)), request.usedBy)
        assertTrue("Vor der Antwort darf nichts starten", started.isEmpty())

        flow.enterTrainingMaxes(mapOf(DEADLIFT to 110.0)) { sessionId, _ -> started += sessionId }
        // Ein zweiter Tipp, solange der erste noch läuft.
        flow.enterTrainingMaxes(mapOf(DEADLIFT to 120.0)) { sessionId, _ -> started += sessionId }
        advanceUntilIdle()

        assertEquals(listOf(mapOf(DEADLIFT to 110.0)), trainingMaxes.savedTrainingMaxes)
        assertEquals(1, started.size)
        assertNull(flow.state.value)
    }

    @Test
    fun `Abbrechen speichert und startet nichts, danach geht es wieder von vorn`() = runTest {
        missingDeadlift()
        val flow = flow()
        flow.begin()
        flow.cancel()

        assertNull(flow.state.value)
        assertTrue(trainingMaxes.savedTrainingMaxes.isEmpty())
        assertNull(workouts.getActiveSession())

        flow.begin()
        assertTrue(flow.state.value?.step is WorkoutStartStep.EnterTrainingMaxes)
    }

    @Test
    fun `Programm- und Wochenwahl gehen in den Start ein`() = runTest {
        val first = metaPlans.saveMetaPlan(MetaTrainingPlan(name = "Alpha"))
        val second = metaPlans.saveMetaPlan(MetaTrainingPlan(name = "Beta"))
        trainingMaxes.programs.value = listOf(ProgramStatus(second, cycle = 1, week = 2, weekCount = 3, donePlanIds = emptyList()))
        trainingMaxes.preparation = { planId, metaPlanId, _ ->
            WorkoutStartPreparation(planId, metaPlanId, programIds = if (metaPlanId == null) listOf(first, second) else emptyList())
        }
        val flow = flow()
        flow.begin()
        assertEquals(
            WorkoutStartStep.ChooseProgram(listOf(ProgramChoice(first, "Alpha", null), ProgramChoice(second, "Beta", 2))),
            flow.state.value?.step
        )
        flow.chooseProgram(second) { sessionId, _ -> started += sessionId }
        advanceUntilIdle()
        assertEquals(second, workouts.getActiveSession()?.metaPlanId)
        workouts.finishWorkout(started.single())

        trainingMaxes.preparation = { planId, _, week ->
            WorkoutStartPreparation(planId, null, chooseWeek = week == null, week = week ?: 3, weekCount = 3)
        }
        flow.begin()
        assertEquals(WorkoutStartStep.ChooseWeek(weekCount = 3, preselected = 3), flow.state.value?.step)
        flow.chooseWeek(2) { sessionId, _ -> started += sessionId }
        advanceUntilIdle()
        assertEquals(listOf(null, 2), workouts.startedWeeks)
    }

    @Test
    fun `Prozentsätze ohne äußere Last werden gemeldet, bevor etwas gefragt wird`() = runTest {
        trainingMaxes.preparation = { planId, _, _ ->
            WorkoutStartPreparation(planId, null, missingExerciseIds = listOf(DEADLIFT), unsupportedExerciseIds = listOf(SUMO))
        }
        val flow = flow()
        flow.begin()

        assertNull(flow.state.value)
        assertEquals(ProgramException.Reason.NO_EXTERNAL_LOAD, (errors.single() as ProgramException).reason)
    }

    @Test
    fun `scheitert das Speichern, bleibt das Blatt offen`() = runTest {
        mockkObject(AppLogger)
        every { AppLogger.e(any(), any(), any()) } returns Unit
        missingDeadlift()
        trainingMaxes.failSave = true
        val flow = flow()
        flow.begin()
        flow.enterTrainingMaxes(mapOf(DEADLIFT to 110.0)) { sessionId, _ -> started += sessionId }
        advanceUntilIdle()

        assertEquals(true, flow.state.value?.saveFailed)
        assertEquals(false, flow.state.value?.isBusy)
        assertTrue(started.isEmpty())
        unmockkObject(AppLogger)
    }

    /** As in the repository: once a value is stored, nothing is missing any more. */
    private fun missingDeadlift() {
        trainingMaxes.preparation = { planId, metaPlanId, _ ->
            val missing = if (trainingMaxes.savedTrainingMaxes.isEmpty()) listOf(DEADLIFT) else emptyList()
            WorkoutStartPreparation(planId, metaPlanId, requiredExerciseIds = listOf(DEADLIFT), missingExerciseIds = missing)
        }
    }

    private companion object {
        const val DEADLIFT = 3L
        const val SUMO = 4L

        fun barbell(id: Long, name: String) = Exercise(
            id = id, name = name, primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.LANGHANTEL
        )
    }
}
