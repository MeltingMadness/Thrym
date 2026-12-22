package com.thrym.app.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.DatabaseCare
import com.thrym.app.domain.repository.DatabaseCondition
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DamagedDataUiState(
    val condition: DatabaseCondition = DatabaseCondition.OK,
    /** The newest intact copy, preferably with workouts. */
    val copy: RecoveryBackup? = null,
    val isBusy: Boolean = false,
    val restoreFailed: Boolean = false
)

/** Tells the user that the database was damaged and brings the newest intact copy back. */
class DamagedDataViewModel(
    private val databaseCare: DatabaseCare,
    private val backupRepository: BackupRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    private val progressionRepository: ProgressionRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(DamagedDataUiState())
    val uiState: StateFlow<DamagedDataUiState> = _uiState

    init {
        viewModelScope.launch {
            databaseCare.condition.collect { condition ->
                val copy = if (condition == DatabaseCondition.DAMAGED_FILE_SET_ASIDE) newestCopy() else null
                _uiState.update { it.copy(condition = condition, copy = copy) }
            }
        }
    }

    fun restore() {
        val copy = _uiState.value.copy ?: return
        runBusy {
            backupRepository.restoreSafetyCopy(copy)
            catchUpAfterImport(appPreferencesRepository, progressionRepository)
            databaseCare.acknowledge()
        }
    }

    /** Goes on with the empty data. The copy stays available in the settings. */
    fun continueWithoutData() = runBusy {
        // If that does not work, the copy is still there as what it was.
        _uiState.value.copy?.let { copy -> failed { backupRepository.keepSafetyCopy(copy) } }
        databaseCare.acknowledge()
    }

    private fun runBusy(action: suspend () -> Unit) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true, restoreFailed = false) }
        viewModelScope.launch {
            val failed = failed(action)
            _uiState.update { it.copy(isBusy = false, restoreFailed = failed) }
        }
    }

    private suspend fun failed(action: suspend () -> Unit): Boolean = try {
        action()
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Logging is best-effort (android.util.Log is unavailable in JVM unit tests).
        runCatching { AppLogger.e(TAG, "Dealing with the damaged data failed", e) }
        true
    }

    private suspend fun newestCopy(): RecoveryBackup? = try {
        val copies = backupRepository.safetyCopies()
        copies.firstOrNull { it.workoutCount > 0 } ?: copies.firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        runCatching { AppLogger.e(TAG, "The safety copies are not readable", e) }
        null
    }

    private companion object {
        const val TAG = "DamagedDataViewModel"
    }
}
