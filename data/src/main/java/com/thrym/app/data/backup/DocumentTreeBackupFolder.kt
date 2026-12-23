package com.thrym.app.data.backup

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * [BackupFolder] on the storage access framework.
 *
 * Every access goes through an unstable connection, see [storage]. The usual calls of
 * [ContentResolver] hold a stable one, and with that Android ends this app too when the storage
 * app crashes, again with every backup and so with every start of the app.
 */
class DocumentTreeBackupFolder(private val contentResolver: ContentResolver) : BackupFolder {

    override suspend fun keepPermission(folder: String) = io {
        contentResolver.takePersistableUriPermission(Uri.parse(folder), READ_AND_WRITE)
    }

    override suspend fun hasPermission(folder: String): Boolean = io {
        contentResolver.persistedUriPermissions.any {
            it.uri == Uri.parse(folder) && it.isReadPermission && it.isWritePermission
        }
    }

    override suspend fun releasePermissionsExcept(folder: String?) = io {
        contentResolver.persistedUriPermissions
            .filter { it.uri.toString() != folder }
            .forEach { permission ->
                try {
                    contentResolver.releasePersistableUriPermission(permission.uri, READ_AND_WRITE)
                } catch (e: RuntimeException) {
                    AppLogger.w(TAG, "Unused folder permission not released", e)
                }
            }
    }

    override suspend fun find(folder: String): FolderDocument? = storage(folder) { tree ->
        documents(document(tree, DocumentsContract.getTreeDocumentId(tree))).firstOrNull()?.document
    }

    override suspend fun create(folder: String, name: String): FolderDocument = storage(folder) { tree ->
        val created = DocumentsContract.createDocument(
            unstableResolver(), document(tree, DocumentsContract.getTreeDocumentId(tree)), MIME_TYPE, name
        ) ?: throw IOException("Backup file could not be created")
        val actual = try {
            documents(created).firstOrNull()?.document
        } catch (e: Exception) {
            AppLogger.w(TAG, "Name of the new backup file unknown", e)
            null
        }
        FolderDocument(DocumentsContract.getDocumentId(created), actual?.name?.ifEmpty { null } ?: name)
    }

    override suspend fun write(folder: String, file: FolderDocument, bytes: ByteArray) = storage(folder) { tree ->
        val descriptor = openFile(document(tree, file.id), "w")
            ?: throw IOException("Backup file could not be opened")
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { stream ->
            stream.write(bytes)
            stream.flush()
            try {
                Os.fsync(stream.fd)
            } catch (e: ErrnoException) {
                // Storage apps that hand out a pipe or their own implementation have no fsync.
                if (e.errno !in WITHOUT_FSYNC) throw IOException(e.message, e)
            }
        }
    }

    override suspend fun read(folder: String, file: FolderDocument, limitBytes: Int): ByteArray = storage(folder) { tree ->
        val descriptor = openFile(document(tree, file.id), "r")
            ?: throw IOException("Backup file could not be opened")
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readAtMost(limitBytes) }
    }

    override suspend fun files(folder: String): List<FolderDocument> = storage(folder) { tree ->
        documents(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
            .filter { it.mimeType != Document.MIME_TYPE_DIR }
            .map { it.document }
    }

    override suspend fun delete(folder: String, file: FolderDocument) = storage(folder) { tree ->
        if (!DocumentsContract.deleteDocument(unstableResolver(), document(tree, file.id))) {
            throw IOException("Backup file could not be deleted")
        }
    }

    private fun document(tree: Uri, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private class Row(val document: FolderDocument, val mimeType: String?)

    private fun ContentProviderClient.documents(uri: Uri): List<Row> =
        query(uri, COLUMNS, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.text(Document.COLUMN_DOCUMENT_ID) ?: continue
                    add(Row(FolderDocument(id, cursor.text(Document.COLUMN_DISPLAY_NAME).orEmpty()), cursor.text(Document.COLUMN_MIME_TYPE)))
                }
            }
        }.orEmpty()

    private fun Cursor.text(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

    /** Runs [block] with an unstable connection to the storage app of [folder] and its tree URI. */
    private suspend fun <T> storage(folder: String, block: ContentProviderClient.(Uri) -> T): T = io {
        val tree = Uri.parse(folder)
        val client = contentResolver.acquireUnstableContentProviderClient(tree)
            ?: throw IOException("Storage app of the folder not found")
        client.use { it.block(tree) }
    }

    /** For [DocumentsContract], which up to Android 9 takes an unstable connection by itself. */
    private fun ContentProviderClient.unstableResolver(): ContentResolver =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ContentResolver.wrap(this) else contentResolver

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val TAG = "BackupFolder"
        const val MIME_TYPE = "application/json"
        const val READ_AND_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val WITHOUT_FSYNC = setOf(OsConstants.EINVAL, OsConstants.ENOSYS, OsConstants.EOPNOTSUPP, OsConstants.EROFS)
    }
}
