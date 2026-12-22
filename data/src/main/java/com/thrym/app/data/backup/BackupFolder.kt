package com.thrym.app.data.backup

/** A file in the folder, or the folder itself. [id] is only meaningful within that folder. */
data class FolderDocument(val id: String, val name: String)

/**
 * The folder for the automatic backups, always given as its tree URI. It belongs to another app,
 * so every call may take very long, throw any exception or return something outdated.
 */
interface BackupFolder {
    /** Keeps the permission from the folder picker beyond the next restart of the device. */
    suspend fun keepPermission(folder: String)

    suspend fun hasPermission(folder: String): Boolean

    suspend fun releasePermissionsExcept(folder: String?)

    /** The folder itself, or null if there is none any more. */
    suspend fun find(folder: String): FolderDocument?

    /** Creates an empty file. The storage app may give it another name than [name]. */
    suspend fun create(folder: String, name: String): FolderDocument

    suspend fun write(folder: String, file: FolderDocument, bytes: ByteArray)

    /** Fails if the file has more than [limitBytes]. */
    suspend fun read(folder: String, file: FolderDocument, limitBytes: Int): ByteArray

    suspend fun files(folder: String): List<FolderDocument>

    suspend fun delete(folder: String, file: FolderDocument)
}
