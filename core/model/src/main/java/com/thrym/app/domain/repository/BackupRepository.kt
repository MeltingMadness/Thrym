package com.thrym.app.domain.repository

import android.net.Uri
import com.thrym.shared.backup.BackupPayloadV1

data class BackupContentCounts(
    val exercises: Int,
    val workoutSessions: Int,
    val workoutSets: Int,
    val trainingPlans: Int,
    val planExercises: Int,
    val personalRecords: Int,
    val metaTrainingPlans: Int,
    val metaPlanItems: Int,
    val metaPlanSkips: Int,
    val workoutPlanTargets: Int = 0,
    val progressionSuggestions: Int = 0
)

data class BackupImportPreview(
    val sha256: String,
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtEpochMillis: Long,
    val counts: BackupContentCounts,
    val validationErrors: List<String> = emptyList()
) {
    val isValid: Boolean get() = validationErrors.isEmpty()
}

data class RecoveryBackup(
    val timestampMillis: Long,
    val sha256: String,
    val sizeBytes: Long
)

/**
 * Two-phase backup contract:
 *
 * 1. [previewImport] reads and validates the document and returns the SHA-256
 *    of the exact bytes it read.
 * 2. [importBackup] re-reads the document, rejects it when the hash changed,
 *    saves a verified recovery snapshot of the current state, and only then
 *    replaces all eleven workout-domain tables in one transaction.
 */
interface BackupRepository {
    /**
     * Current canonical payload of the whole training graph (schema 13): the same
     * document [exportBackup] would write, without the export-only metadata
     * (`appVersion`/`exportedAtEpochMillis` stay empty/zero).
     *
     * Read-only consumers such as the readiness projection build their input from
     * this snapshot instead of re-mapping the storage entities themselves.
     */
    suspend fun currentPayload(): BackupPayloadV1

    suspend fun exportBackup(uri: Uri)

    suspend fun previewImport(uri: Uri): BackupImportPreview

    suspend fun importBackup(uri: Uri, expectedSha256: String)

    /**
     * Reads the raw bytes of a document picked for the import from other apps, with the same
     * size limit as a backup. Recognising the format is up to `ForeignImport` in :shared.
     */
    suspend fun readImportDocument(uri: Uri): ByteArray

    /**
     * Saves [merged], built on top of [expectedCurrent] by the import from other apps. Like
     * [importBackup] it first saves a verified recovery snapshot of the current state and then
     * replaces all tables in one transaction with [merged]. Throws
     * `BackupConcurrentModificationException` and changes nothing when the stored data is no
     * longer [expectedCurrent].
     */
    suspend fun importMerged(expectedCurrent: BackupPayloadV1, merged: BackupPayloadV1): RecoveryBackup

    suspend fun latestRecovery(): RecoveryBackup?

    suspend fun restoreLatestRecovery(): RecoveryBackup?

    suspend fun resetUserData()

    /**
     * Compatibility bridge for callers that have not migrated to the two-phase
     * flow yet. It previews first and passes the previewed hash to the real
     * import, so the re-read/hash guard still applies.
     */
    @Deprecated("Use previewImport(uri) followed by importBackup(uri, preview.sha256)")
    suspend fun importBackup(uri: Uri) {
        val preview = previewImport(uri)
        importBackup(uri, preview.sha256)
    }
}
