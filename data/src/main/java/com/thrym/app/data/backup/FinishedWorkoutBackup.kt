package com.thrym.app.data.backup

import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.backup.SafetyCopyKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The one place that saves the data after a finished workout. `WorkoutRepositoryImpl` calls it
 * once the workout is stored; everything here runs in the background and never fails the workout.
 */
class FinishedWorkoutBackup(
    private val backupRepository: BackupRepository,
    private val scope: CoroutineScope,
    /** Starts the backup into the chosen folder. It runs on its own, whatever happens here. */
    private val backUpToFolder: () -> Unit
) {
    fun onWorkoutFinished() {
        backUpToFolder()
        scope.launch {
            try {
                backupRepository.saveSafetyCopy(SafetyCopyKind.DAILY)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Safety copy after the workout failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "FinishedWorkoutBackup"
    }
}
