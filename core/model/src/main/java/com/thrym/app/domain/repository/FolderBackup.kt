package com.thrym.app.domain.repository

import kotlinx.coroutines.flow.Flow

/** Why the last automatic backup did not work, as far as it can be told apart. */
enum class FolderBackupFailure {
    /** The permission is gone, for example because the app moved to a new device. */
    NO_PERMISSION,
    FOLDER_UNAVAILABLE,
    NO_SPACE,
    /** The storage app of the folder has not answered so far. */
    NO_RESPONSE,
    OTHER
}

data class FolderBackupState(
    val folderChosen: Boolean = false,
    /** Null until the folder was read for the first time or if it has no name. */
    val folderName: String? = null,
    /** State of the data in the newest file that was read back and found correct. */
    val lastSuccessMillis: Long? = null,
    /** Set while the last backup is one that failed. */
    val failure: FolderBackupFailure? = null,
    /** The hint on the home screen was answered or a folder was chosen before. */
    val hintAnswered: Boolean = false
)

/**
 * Automatic backups into a folder the user picked. All of it is a setting of this device and not
 * part of a backup. The functions return at once and work in the background.
 */
interface FolderBackup {
    val state: Flow<FolderBackupState>

    /** [folderUri] is the tree URI from the system's folder picker. Writes the first backup. */
    fun chooseFolder(folderUri: String)

    /** Forgets the folder. The files in it stay. */
    fun turnOff()

    fun dismissHint()
}
