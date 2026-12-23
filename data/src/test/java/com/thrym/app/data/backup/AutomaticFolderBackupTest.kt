package com.thrym.app.data.backup

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.thrym.app.domain.repository.FolderBackupFailure
import com.thrym.app.domain.repository.FolderBackupState
import com.thrym.shared.backup.FolderBackupPolicy
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val FOLDER = "content://storage/tree/backups"
private const val OTHER_FOLDER = "content://cloud/tree/backups"
private const val START = 1_766_427_300_000L // 22 December 2025, 18:15 UTC
private const val DAY = 24 * 60 * 60 * 1000L

class AutomaticFolderBackupTest {
    private val directory: File = Files.createTempDirectory("folder-backup").toFile()
    private val folder = FakeFolder()
    private var time = START
    private var document: ByteArray? = "first".encodeToByteArray()
    private var newestWorkoutEnd: Long? = null

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        directory.deleteRecursively()
    }

    @Test
    fun `choosing a folder writes the first backup at once`() = test { app ->
        app.backup.chooseFolder(FOLDER)
        advanceUntilIdle()

        val file = folder.files.values.single()
        assertArrayEquals(document, file.bytes)
        assertTrue(file.name, Regex("thrym-auto-[0-9a-z]{6}-20251222T181500Z\\.json").matches(file.name))
        assertEquals(
            FolderBackupState(folderChosen = true, folderName = "Backups", lastSuccessMillis = START, hintAnswered = true),
            app.state()
        )
    }

    @Test
    fun `without any workout nothing is written`() = test { app ->
        document = null
        app.backup.chooseFolder(FOLDER)
        app.backup.backUp()
        advanceUntilIdle()

        assertTrue(folder.files.isEmpty())
        assertNull(app.state().lastSuccessMillis)
        assertNull(app.state().failure)
    }

    @Test
    fun `a file that reads back differently is removed and nothing else`() = test { app ->
        app.chooseAndFill(files = 12)
        val before = folder.names()

        folder.onWrite = { file, bytes -> file.bytes = bytes.copyOf(bytes.size - 1) }
        app.backUpLater()

        assertEquals(before, folder.names())
        assertEquals(FolderBackupFailure.OTHER, app.state().failure)
        assertEquals("only a verified success counts", START, app.state().lastSuccessMillis)

        folder.onWrite = { file, bytes -> file.bytes = bytes }
        app.backUpLater()
        assertNull(app.state().failure)
        assertEquals(time, app.state().lastSuccessMillis)
    }

    @Test
    fun `old files go only after the new one was read back`() = test { app ->
        app.chooseAndFill(files = 12)
        folder.calls.clear()

        app.backUpLater()

        assertEquals(listOf("create", "write", "read", "delete"), folder.calls.distinct())
        // Ten newest of this installation, all of the same month, and the file of the user.
        assertEquals(FolderBackupPolicy.KEEP_NEWEST + 1, folder.files.size)
        assertTrue("holiday.jpg" in folder.names())
    }

    @Test
    fun `a storage app that takes in the last bytes late still counts`() = test { app ->
        folder.onRead = { file -> if (folder.calls.count { it == "read" } < 3) ByteArray(0) else file.bytes }
        app.backup.chooseFolder(FOLDER)
        advanceUntilIdle()

        assertEquals(START, app.state().lastSuccessMillis)
    }

    @Test
    fun `a full device is named and the backup of before stays`() = test { app ->
        app.chooseAndFill(files = 0)
        folder.onWrite = { _, _ -> throw IOException("write failed: ENOSPC (No space left on device)") }

        app.backUpLater()

        assertEquals(FolderBackupFailure.NO_SPACE, app.state().failure)
        assertEquals(2, folder.files.size)
    }

    @Test
    fun `a missing folder and a missing permission are told apart`() = test { app ->
        app.chooseAndFill(files = 0)

        folder.exists = false
        app.backUpLater()
        assertEquals(FolderBackupFailure.FOLDER_UNAVAILABLE, app.state().failure)

        folder.permissions.clear()
        app.backUpLater()
        assertEquals(FolderBackupFailure.NO_PERMISSION, app.state().failure)
    }

    @Test
    fun `exceptions of every kind end in a visible failure`() = test { app ->
        app.chooseAndFill(files = 0)
        listOf(
            SecurityException(), IllegalArgumentException(), UnsupportedOperationException(), java.io.FileNotFoundException()
        ).forEach { exception ->
            folder.onWrite = { _, _ -> throw exception }
            app.backUpLater()
            assertEquals(FolderBackupFailure.OTHER, app.state().failure)
        }
        assertEquals(2, folder.files.size)
    }

    @Test
    fun `failing deletion and listing do not spoil the backup`() = test { app ->
        app.chooseAndFill(files = 12)
        val before = folder.files.size
        folder.canDelete = false
        app.backUpLater()
        assertEquals(before + 1, folder.files.size)
        assertEquals(time, app.state().lastSuccessMillis)

        folder.canList = false
        app.backUpLater()
        assertNull(app.state().failure)
        assertEquals(time, app.state().lastSuccessMillis)
    }

    @Test
    fun `a new name given by the storage app costs no good file`() = test { app ->
        app.chooseAndFill(files = 9)
        val before = folder.names()
        folder.rename = { "$it.txt" }

        app.backUpLater()

        assertTrue(folder.names().containsAll(before))
        assertEquals(before.size + 1, folder.files.size)
        assertEquals(time, app.state().lastSuccessMillis)
    }

    @Test
    fun `a storage app that does not answer is reported and gets no second run`() = test { app ->
        app.chooseAndFill(files = 0)
        val answer = CompletableDeferred<Unit>()
        folder.onWrite = { file, bytes ->
            withContext(NonCancellable) { answer.await() }
            file.bytes = bytes
        }
        time += DAY
        val hanging = time
        app.backup.backUp()
        advanceUntilIdle()
        assertEquals(FolderBackupFailure.NO_RESPONSE, app.state().failure)
        assertEquals(START, app.state().lastSuccessMillis)

        folder.calls.clear()
        app.backup.backUp()
        app.backup.backUp()
        advanceUntilIdle()
        assertTrue(folder.calls.isEmpty())

        // It does answer in the end: that backup counts, and the requests become one more run.
        answer.complete(Unit)
        time += 1000
        advanceUntilIdle()
        assertNull(app.state().failure)
        assertEquals(hanging + 1000, app.state().lastSuccessMillis)
        assertEquals(1, folder.calls.count { it == "create" })
    }

    @Test
    fun `another folder need not wait for one that does not answer`() = test { app ->
        app.chooseAndFill(files = 0)
        val answer = CompletableDeferred<Unit>()
        folder.onWrite = { file, bytes ->
            if (file.folder == FOLDER) withContext(NonCancellable) { answer.await() }
            // As the real calls, it notices only after the return that nobody waits any more.
            currentCoroutineContext().ensureActive()
            file.bytes = bytes
        }
        app.backUpLater()
        val old = folder.names()

        app.backup.chooseFolder(OTHER_FOLDER)
        advanceUntilIdle()
        assertNull(app.state().failure)
        assertEquals(time, app.state().lastSuccessMillis)
        assertTrue("the old run still has to clean up", FOLDER in folder.permissions)

        // The late end of the old run removes its own unfinished file and reports nothing.
        time += 1000
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(START + DAY, app.state().lastSuccessMillis)
        assertEquals(old.size - 1, folder.files.values.count { it.folder == FOLDER })
        assertEquals(setOf(OTHER_FOLDER), folder.permissions)
    }

    @Test
    fun `an unfinished file of a killed app is removed after the next success and pushes nothing out`() = test { app ->
        app.chooseAndFill(files = 9)
        val good = folder.names()
        folder.onWrite = { file, bytes ->
            file.bytes = bytes.copyOf(1)
            awaitCancellation()
        }
        folder.canDelete = false // as the process is gone, nobody cleans up
        time += DAY
        app.backup.backUp()
        advanceTimeBy(1000)
        app.kill()
        advanceUntilIdle()
        assertEquals(good.size + 1, folder.files.size)

        folder.canDelete = true
        folder.onWrite = { file, bytes -> file.bytes = bytes }
        time += DAY
        newestWorkoutEnd = time - 1
        val next = App(this)
        next.backup.onAppStart()
        advanceUntilIdle()

        assertEquals(time, next.state().lastSuccessMillis)
        assertTrue(folder.files.values.none { it.folder == FOLDER && it.bytes.size == 1 })
        // Ten own files were good before, the oldest of them made room for the new one.
        assertEquals(good.size, folder.files.size)
        assertEquals(good.size - 1, folder.names().intersect(good).size)
        next.kill()
    }

    @Test
    fun `a file of the user that got the ID of an unfinished one stays`() = test { app ->
        app.chooseAndFill(files = 0)
        folder.onWrite = { _, _ -> throw IOException("broken off") }
        folder.canDelete = false
        app.backUpLater()
        val unfinished = folder.files.entries.last().key
        folder.canDelete = true
        folder.onWrite = { file, bytes -> file.bytes = bytes }

        // The user removes the broken file, and the storage app uses its ID again.
        folder.files[unfinished] = FakeFile(FOLDER, "notes.txt", byteArrayOf(5))
        app.backUpLater()

        assertNull(app.state().failure)
        assertTrue("notes.txt" in folder.names())
    }

    @Test
    fun `an import whose backup the end of the app cut off is caught up on`() = test { app ->
        app.chooseAndFill(files = 0)
        newestWorkoutEnd = START - 1 // the imported workouts are old
        document = "imported".encodeToByteArray()
        folder.onWrite = { _, _ -> awaitCancellation() }
        time += DAY
        app.backup.backUp()
        advanceTimeBy(1000)
        app.kill()

        folder.onWrite = { file, bytes -> file.bytes = bytes }
        time += DAY
        val next = App(this)
        next.backup.onAppStart()
        advanceUntilIdle()
        assertEquals(time, next.state().lastSuccessMillis)

        // Once is enough.
        time += DAY
        next.backup.onAppStart()
        advanceUntilIdle()
        assertEquals(time - DAY, next.state().lastSuccessMillis)
        next.kill()
    }

    @Test
    fun `too little memory for the document is a visible failure and not the end of the app`() = test { app ->
        app.chooseAndFill(files = 0)
        folder.onWrite = { _, _ -> throw OutOfMemoryError() }

        app.backUpLater()

        assertEquals(FolderBackupFailure.OTHER, app.state().failure)
        folder.onWrite = { file, bytes -> file.bytes = bytes }
        app.backUpLater()
        assertNull(app.state().failure)
    }

    @Test
    fun `the start of the app catches up only if something is missing`() = test { app ->
        app.chooseAndFill(files = 0)
        newestWorkoutEnd = START - 1
        time += DAY

        app.backup.onAppStart()
        advanceUntilIdle()
        assertEquals(START, app.state().lastSuccessMillis)

        newestWorkoutEnd = START + 1
        app.backup.onAppStart()
        advanceUntilIdle()
        assertEquals(time, app.state().lastSuccessMillis)
    }

    @Test
    fun `on a new device the missing permission shows at the first start`() = test { app ->
        app.chooseAndFill(files = 0)
        folder.permissions.clear()

        app.backup.onAppStart()
        advanceUntilIdle()

        assertEquals(FolderBackupFailure.NO_PERMISSION, app.state().failure)
        assertEquals(START, app.state().lastSuccessMillis)
    }

    @Test
    fun `turning off keeps the files and gives the permission back`() = test { app ->
        app.chooseAndFill(files = 3)
        val before = folder.names()

        app.backup.turnOff()
        app.backup.backUp()
        advanceUntilIdle()

        assertEquals(before, folder.names())
        assertTrue(folder.permissions.isEmpty())
        // The hint must not come back for someone who knows the feature.
        assertEquals(FolderBackupState(hintAnswered = true), app.state())
    }

    @Test
    fun `every choice gets a new device tag, so files of the choice before are foreign`() = test { app ->
        app.backup.chooseFolder(FOLDER)
        advanceUntilIdle()
        val first = folder.files.values.single().name

        time += 1000
        app.backup.chooseFolder(FOLDER)
        advanceUntilIdle()

        val second = folder.files.values.last().name
        assertNotEquals(first.substring(11, 17), second.substring(11, 17))
        assertEquals(setOf(FOLDER), folder.permissions)
        assertEquals(2, folder.files.size)
    }

    private fun test(block: suspend TestScope.(App) -> Unit) = runTest {
        val app = App(this)
        block(app)
        app.kill()
        storeScope?.cancel()
    }

    private var store: DataStore<Preferences>? = null
    private var storeScope: CoroutineScope? = null

    /** One process of the app; the settings survive it. */
    private inner class App(private val test: TestScope) {
        private val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + SupervisorJob())
        private val settings = store ?: PreferenceDataStoreFactory.create(
            scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + SupervisorJob()).also { storeScope = it }
        ) { File(directory, "folder.preferences_pb") }.also { store = it }
        val backup = AutomaticFolderBackup(
            folder = folder,
            settings = settings,
            exportDocument = { document },
            newestWorkoutEndMillis = { newestWorkoutEnd },
            scope = scope,
            now = { time }
        )

        suspend fun state(): FolderBackupState = backup.state.first()

        fun kill() = scope.cancel()

        fun backUpLater() {
            time += DAY
            backup.backUp()
            test.advanceUntilIdle()
        }

        /** Chooses the folder and adds [files] older ones of this device and one of the user. */
        fun chooseAndFill(files: Int) {
            backup.chooseFolder(FOLDER)
            test.advanceUntilIdle()
            val tag = folder.files.values.single().name.substring(11, 17)
            repeat(files) { index ->
                folder.add(FOLDER, FolderBackupPolicy.fileName(tag, START - (index + 1) * 60_000), byteArrayOf(1, 2, 3))
            }
            folder.add(FOLDER, "holiday.jpg", byteArrayOf(9, 9))
        }
    }
}

private class FakeFile(val folder: String, val name: String, var bytes: ByteArray)

private class FakeFolder : BackupFolder {
    val permissions = mutableSetOf<String>()
    val files = linkedMapOf<String, FakeFile>()
    val calls = mutableListOf<String>()
    var exists = true
    var canDelete = true
    var canList = true
    var rename: (String) -> String = { it }
    var onWrite: suspend (FakeFile, ByteArray) -> Unit = { file, bytes -> file.bytes = bytes }
    var onRead: (FakeFile) -> ByteArray = { it.bytes }

    fun names(): Set<String> = files.values.mapTo(mutableSetOf()) { it.name }

    fun add(folder: String, name: String, bytes: ByteArray): FolderDocument {
        val id = "id-${files.size}-$name"
        files[id] = FakeFile(folder, name, bytes)
        return FolderDocument(id, name)
    }

    override suspend fun keepPermission(folder: String) {
        permissions += folder
    }

    override suspend fun hasPermission(folder: String): Boolean = folder in permissions

    override suspend fun releasePermissionsExcept(folder: String?) {
        permissions.retainAll { it == folder }
    }

    override suspend fun find(folder: String): FolderDocument? = FolderDocument("root", "Backups").takeIf { exists }

    override suspend fun create(folder: String, name: String): FolderDocument {
        calls += "create"
        return add(folder, rename(name), ByteArray(0))
    }

    override suspend fun write(folder: String, file: FolderDocument, bytes: ByteArray) {
        calls += "write"
        onWrite(files.getValue(file.id), bytes)
    }

    override suspend fun read(folder: String, file: FolderDocument, limitBytes: Int): ByteArray {
        calls += "read"
        return onRead(files.getValue(file.id))
    }

    override suspend fun files(folder: String): List<FolderDocument> {
        if (!canList) throw SecurityException("no listing")
        return files.filterValues { it.folder == folder }.map { (id, file) -> FolderDocument(id, file.name) }
    }

    override suspend fun delete(folder: String, file: FolderDocument) {
        calls += "delete"
        if (!canDelete) throw UnsupportedOperationException("no deletion")
        files.remove(file.id)
    }
}
