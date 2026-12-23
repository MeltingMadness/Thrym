package com.thrym.app.presentation.settings

import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.DatabaseCare
import com.thrym.app.domain.repository.DatabaseCondition
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.shared.backup.SafetyCopyKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DamagedDataViewModelTest {
    private val care = object : DatabaseCare {
        override val condition = MutableStateFlow(DatabaseCondition.OK)
        override suspend fun acknowledge() {
            condition.value = DatabaseCondition.OK
        }
    }
    private val backups = mockk<BackupRepository>(relaxed = true)
    private val progression = mockk<ProgressionRepository>(relaxed = true)
    private val empty = RecoveryBackup(3L, "empty", 1L, SafetyCopyKind.BEFORE_CHANGE, workoutCount = 0)
    private val newest = RecoveryBackup(2L, "newest", 1L, SafetyCopyKind.DAILY, workoutCount = 12)
    private val older = RecoveryBackup(1L, "older", 1L, SafetyCopyKind.DAILY, workoutCount = 11)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { backups.safetyCopies() } returns listOf(empty, newest, older)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() =
        DamagedDataViewModel(care, backups, mockk<AppPreferencesRepository>(relaxed = true), progression)

    @Test
    fun `offers the newest copy with workouts and restores it`() {
        val viewModel = viewModel()
        assertNull(viewModel.uiState.value.copy)

        care.condition.value = DatabaseCondition.DAMAGED_FILE_SET_ASIDE
        assertEquals(newest, viewModel.uiState.value.copy)
        viewModel.restore()

        coVerifyOrder {
            backups.restoreSafetyCopy(newest)
            progression.generateMissingOutcomes()
        }
        assertEquals(DatabaseCondition.OK, viewModel.uiState.value.condition)
    }

    @Test
    fun `a failed restore keeps the question open`() {
        care.condition.value = DatabaseCondition.DAMAGED_FILE_SET_ASIDE
        coEvery { backups.restoreSafetyCopy(any()) } throws IOException("No space left on device")
        val viewModel = viewModel()

        viewModel.restore()

        assertTrue(viewModel.uiState.value.restoreFailed)
        assertFalse(viewModel.uiState.value.isBusy)
        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, care.condition.value)
        assertEquals(newest, viewModel.uiState.value.copy)
    }

    @Test
    fun `going on without data keeps the copy for later`() {
        care.condition.value = DatabaseCondition.DAMAGED_FILE_SET_ASIDE
        val viewModel = viewModel()

        viewModel.continueWithoutData()

        coVerify(exactly = 1) { backups.keepSafetyCopy(newest) }
        coVerify(exactly = 0) { backups.restoreSafetyCopy(any()) }
        assertEquals(DatabaseCondition.OK, care.condition.value)
    }
}
