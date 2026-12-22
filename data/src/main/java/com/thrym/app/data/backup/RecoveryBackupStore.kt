package com.thrym.app.data.backup

import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.shared.backup.SafetyCopyKind

/**
 * App-private store for verified copies of the training data. Implementations
 * must persist bytes durably and verify them by readback/hash before exposing
 * them as available, and must retain only what `SafetyCopyPolicy` keeps.
 */
interface RecoveryBackupStore {
    /** The intact copies, newest first. A damaged copy never hides the others. */
    suspend fun list(): List<RecoveryBackup>

    /** Saves [bytes] and drops the copies that are no longer needed, except [keep]. */
    suspend fun save(
        bytes: ByteArray,
        kind: SafetyCopyKind,
        workoutCount: Int,
        keep: RecoveryBackup? = null
    ): RecoveryBackup

    /** The content of [backup]; throws [SafetyCopyUnavailableException] if it is damaged or gone. */
    suspend fun load(backup: RecoveryBackup): ByteArray

    /** Files [backup] under [SafetyCopyKind.BEFORE_CHANGE]; content and date stay. */
    suspend fun keepAsBeforeChange(backup: RecoveryBackup)

    suspend fun delete(backup: RecoveryBackup)
}
