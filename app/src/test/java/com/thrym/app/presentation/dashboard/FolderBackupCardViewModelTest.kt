package com.thrym.app.presentation.dashboard

import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.repository.FolderBackupFailure
import com.thrym.app.domain.repository.FolderBackupState
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.fakes.FakeFolderBackup
import io.mockk.every
import io.mockk.mockk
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class FolderBackupCardViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val folderBackup = FakeFolderBackup()
    private val finished = MutableStateFlow(workouts(3))
    private val running = MutableStateFlow<WorkoutSession?>(null)
    private val workoutRepository = mockk<WorkoutRepository> {
        every { getAllCompletedSessions() } returns finished
        every { observeActiveSession() } returns running
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `hint comes with the third finished workout and never again after an answer`() = runTest(dispatcher) {
        finished.value = workouts(2)
        val viewModel = observedViewModel()
        assertNull(viewModel.notice.value)

        finished.value = workouts(3)
        assertEquals(FolderBackupNotice.HINT, viewModel.notice.value)

        viewModel.dismissHint()
        assertNull(viewModel.notice.value)
        finished.value = workouts(4)
        assertNull(viewModel.notice.value)
    }

    @Test
    fun `hint waits while a workout is running`() = runTest(dispatcher) {
        running.value = workouts(1).single()
        val viewModel = observedViewModel()
        assertNull(viewModel.notice.value)

        running.value = null
        assertEquals(FolderBackupNotice.HINT, viewModel.notice.value)
    }

    @Test
    fun `failure takes the place of the hint and goes with the next success`() = runTest(dispatcher) {
        val viewModel = observedViewModel()
        folderBackup.state.value = FolderBackupState(folderChosen = true, failure = FolderBackupFailure.NO_SPACE)
        assertEquals(FolderBackupNotice.FAILED, viewModel.notice.value)

        folderBackup.state.value = FolderBackupState(folderChosen = true, lastSuccessMillis = 1L)
        assertNull(viewModel.notice.value)
    }

    private fun TestScope.observedViewModel() = FolderBackupCardViewModel(folderBackup, workoutRepository).also {
        backgroundScope.launch { it.notice.collect {} }
    }

    private fun workouts(count: Int) = List(count) {
        WorkoutSession(id = it + 1L, startTime = LocalDateTime.of(2026, 1, it + 1, 18, 0), name = "Push")
    }
}
