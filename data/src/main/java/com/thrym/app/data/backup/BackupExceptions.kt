package com.thrym.app.data.backup

import java.io.IOException

class BackupHashMismatchException(
    val expectedSha256: String,
    val actualSha256: String
) : IOException(
    "Backup source hash changed while importing: expected $expectedSha256, got $actualSha256"
)

class BackupConcurrentModificationException : IllegalStateException(
    "Database changed while preparing import; no rows were deleted"
)

class BackupSchemaTooNewException(
    val backupSchemaVersion: Int,
    val appSchemaVersion: Int
) : IOException(
    "Backup schema version $backupSchemaVersion is newer than this app's " +
        "schema version $appSchemaVersion; update the app to import this backup"
)

/** The copy that has to exist before data is replaced or deleted could not be saved. */
class SafetyCopyFailedException(cause: IOException) : IOException(
    "The internal safety copy could not be saved; nothing was changed", cause
)

class SafetyCopyUnavailableException : IOException(
    "The internal safety copy is damaged or gone; nothing was changed"
)
