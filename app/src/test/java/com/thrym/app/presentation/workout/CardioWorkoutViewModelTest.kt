package com.thrym.app.presentation.workout

import androidx.lifecycle.SavedStateHandle
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeGamificationRepository
import com.thrym.app.fakes.FakeStatisticsRepository
import com.thrym.app.fakes.FakeTrainingMaxRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.app.fakes.TestUiStrings
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.app.domain.model.DeloadMode
import com.thrym.shared.workout.CardioBlock
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/** Logging, correcting and deleting the blocks of a cardio exercise in the running workout. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardioWorkoutViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val workoutRepo = FakeWorkoutRepository()
    private val exerciseRepo = FakeExerciseRepository()
    private val prefsRepo = FakeAppPreferencesRepository()
    private val targets = MutableStateFlow<List<WorkoutPlanTarget>>(emptyList())

    private val jogging = Exercise(id = 5L, name = "Joggen", primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.CARDIO)
    private val run = CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0)
    private val rounds = CardioBlock(rounds = 8, workSeconds = 60, restSeconds = 60)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        exerciseRepo.addExercise(jogging)
        workoutRepo.addSession(WorkoutSession(id = 1L, startTime = LocalDateTime.now()), isActive = true)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.createViewModel(): ActiveWorkoutViewModel {
        val progression = mockk<ProgressionRepository>(relaxed = true)
        every { progression.observeTargetsForSession(any()) } returns targets
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to 1L)), workoutRepo, exerciseRepo, FakeStatisticsRepository(), progression, prefsRepo,
            FakeGamificationRepository(), trainingMaxRepository = FakeTrainingMaxRepository(), strings = TestUiStrings
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.uiState.collect { } }
        return vm
    }

    private suspend fun sets() = workoutRepo.getSetsForSessionList(1L)

    @Test
    fun `a block is stored without weight and reps and starts no rest`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RIR)
        prefsRepo.updateAutoRestTimerEnabled(true)
        val vm = createViewModel()

        vm.logCardio(exerciseId = 5L, block = run, rpe = "7", submissionId = 9L)

        val set = sets().single()
        assertEquals(run, set.cardio)
        assertEquals(0, set.reps)
        assertEquals(0.0, set.weightKg, 0.0)
        // The effort of cardio is always on the RPE scale, also for those who rate sets by RIR.
        assertEquals(7.0, set.rpe!!, 0.0)
        assertTrue(vm.uiState.value.restTimers.isEmpty())
        assertTrue(9L in vm.uiState.value.logSuccessSubmissions)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `retry and undo keep all values of the block`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        workoutRepo.failAddSet = true
        val vm = createViewModel()
        vm.logCardio(exerciseId = 5L, block = rounds, rpe = "8")
        assertNotNull(vm.uiState.value.error)
        workoutRepo.failAddSet = false
        vm.retryLastError()
        val stored = sets().single()
        assertEquals(rounds, stored.cardio)
        assertEquals(8.0, stored.rpe!!, 0.0)

        vm.deleteSet(stored.id)
        assertTrue(sets().isEmpty())
        vm.undoDeleteSet(stored.id)
        assertEquals(stored.copy(id = sets().single().id), sets().single())
    }

    @Test
    fun `a deleted block is named by its place on the card`() = runTest {
        val vm = createViewModel()
        val events = mutableListOf<WorkoutEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { events += it } }
        repeat(3) { vm.logCardio(exerciseId = 5L, block = run) }

        vm.deleteSet(sets()[0].id)
        vm.deleteSet(sets()[1].id)
        testDispatcher.scheduler.advanceUntilIdle()

        // The second one deletes what was block 3 and is block 2 now.
        assertEquals(listOf(1, 2), events.filterIsInstance<WorkoutEvent.SetDeleted>().map { it.cardioBlock })
    }

    @Test
    fun `a correction replaces the block and a failed one can be repeated`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        vm.logCardio(exerciseId = 5L, block = run, rpe = "7")
        val id = sets().single().id

        workoutRepo.failUpdateSet = true
        vm.updateCardio(id, rounds)
        assertEquals(run, sets().single().cardio)
        workoutRepo.failUpdateSet = false
        vm.retryLastError()

        assertEquals(rounds, sets().single().cardio)
        assertNull(sets().single().rpe)
    }

    @Test
    fun `a deload leaves the cardio target alone`() = runTest {
        targets.value = listOf(
            WorkoutPlanTarget(
                id = 1L, sessionId = 1L, planId = 3L, exerciseId = 5L, orderIndex = 0, supersetGroupId = null,
                target = ProgressionTarget(sets = 3, reps = 1, weightKg = 0.0), config = ProgressionConfig.Manual(),
                setTargets = CardioPlan.setTargets(CardioPlanTarget(3, rounds))
            )
        )
        prefsRepo.updateDeloadMode(DeloadMode.HALVE_SET_VOLUME)
        val vm = createViewModel()

        val row = vm.uiState.value.exercisesWithSets.single()
        assertEquals(3, row.planTarget?.target?.sets)
        assertEquals(List(3) { rounds }, row.planTarget?.setTargets?.map { it.cardio })
    }
}
