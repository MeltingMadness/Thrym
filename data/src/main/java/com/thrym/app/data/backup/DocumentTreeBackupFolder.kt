package com.thrym.app.data.backup

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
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

/** [BackupFolder] on the storage access framework. */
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

    override suspend fun find(folder: String): FolderDocument? = io {
        val tree = Uri.parse(folder)
        documents(document(tree, DocumentsContract.getTreeDocumentId(tree))).firstOrNull()?.document
    }

    override suspend fun create(folder: String, name: String): FolderDocument = io {
        val tree = Uri.parse(folder)
        val created = DocumentsContract.createDocument(
            contentResolver, document(tree, DocumentsContract.getTreeDocumentId(tree)), MIME_TYPE, name
        ) ?: throw IOException("Backup file could not be created")
        val actual = try {
            documents(created).firstOrNull()?.document
        } catch (e: RuntimeException) {
            AppLogger.w(TAG, "Name of the new backup file unknown", e)
            null
        }
        FolderDocument(DocumentsContract.getDocumentId(created), actual?.name?.ifEmpty { null } ?: name)
    }

    override suspend fun write(folder: String, file: FolderDocument, bytes: ByteArray) = io {
        val descriptor = contentResolver.openFileDescriptor(document(Uri.parse(folder), file.id), "w")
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

    override suspend fun read(folder: String, file: FolderDocument, limitBytes: Int): ByteArray = io {
        contentResolver.openInputStream(document(Uri.parse(folder), file.id))?.use { it.readAtMost(limitBytes) }
            ?: throw IOException("Backup file could not be opened")
    }

    override suspend fun files(folder: String): List<FolderDocument> = io {
        val tree = Uri.parse(folder)
        documents(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
            .filter { it.mimeType != Document.MIME_TYPE_DIR }
            .map { it.document }
    }

    override suspend fun delete(folder: String, file: FolderDocument) = io {
        if (!DocumentsContract.deleteDocument(contentResolver, document(Uri.parse(folder), file.id))) {
            throw IOException("Backup file could not be deleted")
        }
    }

    private fun document(tree: Uri, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private class Row(val document: FolderDocument, val mimeType: String?)

    private fun documents(uri: Uri): List<Row> =
        contentResolver.query(uri, COLUMNS, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.text(Document.COLUMN_DOCUMENT_ID) ?: continue
                    add(Row(FolderDocument(id, cursor.text(Document.COLUMN_DISPLAY_NAME).orEmpty()), cursor.text(Document.COLUMN_MIME_TYPE)))
                }
            }
        }.orEmpty()

    private fun Cursor.text(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val TAG = "BackupFolder"
        const val MIME_TYPE = "application/json"
        const val READ_AND_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val WITHOUT_FSYNC = setOf(OsConstants.EINVAL, OsConstants.ENOSYS, OsConstants.EOPNOTSUPP, OsConstants.EROFS)
    }
}
