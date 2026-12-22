package com.thrym.app.presentation.history

import androidx.paging.PagingData
import androidx.paging.map
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutHistoryViewModelDeletionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var workoutRepo: FakeWorkoutRepository
    private lateinit var planRepo: FakeTrainingPlanRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        workoutRepo = FakeWorkoutRepository()
        planRepo = FakeTrainingPlanRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `deleteSession removes session from repository`() = runTest {
        val now = LocalDateTime.now()
        workoutRepo.addSession(
            WorkoutSession(id = 1L, startTime = now.minusDays(2), endTime = now.minusDays(2).plusHours(1), durationSeconds = 3600),
            isActive = false
        )
        
        val vm = WorkoutHistoryViewModel(workoutRepo, planRepo, strings = com.thrym.app.fakes.TestUiStrings)
        
        // delete the session
        vm.deleteSession(1L)
        advanceUntilIdle()

        // verify repository is empty
        val sessions = workoutRepo.getAllCompletedSessionsList()
        assertTrue(sessions.isEmpty())
        
        // error state should be null
        assertTrue(vm.uiState.value.error == null)
    }

    @Test
    fun `deleteSession failure sets an error and keeps the session`() = runTest {
        val now = LocalDateTime.now()
        workoutRepo.addSession(
            WorkoutSession(id = 2L, startTime = now.minusDays(1), endTime = now.minusDays(1).plusHours(1), durationSeconds = 3600),
            isActive = false
        )

        val vm = WorkoutHistoryViewModel(workoutRepo, planRepo, strings = com.thrym.app.fakes.TestUiStrings)

        workoutRepo.failDeleteSession = true
        vm.deleteSession(2L)
        advanceUntilIdle()

        // session must survive a failed delete
        val sessions = workoutRepo.getAllCompletedSessionsList()
        assertEquals(1, sessions.size)
        assertEquals(2L, sessions.single().id)

        // error state must be set (toAppError: IllegalStateException -> Conflict)
        assertTrue(
            "delete failure must surface an error",
            vm.uiState.value.error?.contains(com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.history.R.string.history_action_delete_workout)) == true
        )
    }

    @Test
    fun `history filter requests plan and time predicates from the full dataset query`() = runTest {
        val planId = planRepo.savePlan(TrainingPlan(name = "Push Tag"))
        val vm = WorkoutHistoryViewModel(workoutRepo, planRepo, strings = com.thrym.app.fakes.TestUiStrings)

        vm.setPlanFilter(planId)
        vm.setTimeRange(HistoryTimeRange.LAST_30_DAYS)
        vm.pagedWorkouts.first()

        val call = workoutRepo.lastPagedCompletedWorkoutSummariesFilter
        assertTrue("the filtered repository query must be invoked", call != null)
        assertEquals(planId, call!!.first)
        assertTrue("a bounded time range must provide a lower bound", call.second != null)
        assertEquals(null, call.third)
    }

    @Test
    fun `deleting the filtered plan shows all trainings again`() = runTest {
        val planId = planRepo.savePlan(TrainingPlan(name = "Push Tag"))
        val otherId = planRepo.savePlan(TrainingPlan(name = "Beine"))
        val vm = WorkoutHistoryViewModel(workoutRepo, planRepo, strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { vm.pagedWorkouts.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.setPlanFilter(planId)
        testDispatcher.scheduler.advanceUntilIdle()

        planRepo.deletePlan(otherId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(planId, vm.uiState.value.filter.planId)

        planRepo.deletePlan(planId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(null, vm.uiState.value.filter.planId)
        assertEquals(null, workoutRepo.lastPagedCompletedWorkoutSummariesFilter?.first)
    }

    @Test
    fun `a new day moves the lower bound of the time filter`() = runTest {
        val newYearsEve = LocalDate.of(2026, 12, 31)
        val vm = WorkoutHistoryViewModel(workoutRepo, planRepo, strings = com.thrym.app.fakes.TestUiStrings)
        vm.currentDay.clock = { newYearsEve }
        vm.currentDay.refresh()
        vm.setTimeRange(HistoryTimeRange.THIS_YEAR)
        backgroundScope.launch { vm.pagedWorkouts.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(startOfDay(LocalDate.of(2026, 1, 1)), workoutRepo.lastPagedCompletedWorkoutSummariesFilter?.second)

        vm.currentDay.clock = { newYearsEve.plusDays(1) }
        vm.currentDay.refresh()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(startOfDay(LocalDate.of(2027, 1, 1)), workoutRepo.lastPagedCompletedWorkoutSummariesFilter?.second)

        // The same bound keeps the list and with it the scroll position.
        val calls = workoutRepo.getPagedCompletedWorkoutSummariesFilteredCallCount
        vm.currentDay.clock = { newYearsEve.plusDays(2) }
        vm.currentDay.refresh()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(calls, workoutRepo.getPagedCompletedWorkoutSummariesFilteredCallCount)
    }

    private fun startOfDay(day: LocalDate): Long =
        day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `history time range converts to start of local calendar day`() {
        val anchor = LocalDate.of(2026, 4, 15)
        val expected = startOfDay(LocalDate.of(2026, 3, 16))

        assertEquals(expected, HistoryTimeRange.LAST_30_DAYS.fromEpochMillis(anchor))
        assertEquals(null, HistoryTimeRange.ALL_TIME.fromEpochMillis(anchor))
    }
}
