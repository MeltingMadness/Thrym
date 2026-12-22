package com.thrym.app.data.backup

import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.backup.SafetyCopyKind.BEFORE_CHANGE
import com.thrym.shared.backup.SafetyCopyKind.DAILY
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileRecoveryBackupStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dir: File get() = tempFolder.root
    private val snapshotBytes = "snapshot-content".encodeToByteArray()
    private val snapshotHash = snapshotBytes.sha256Hex()

    @Test
    fun `same wall clock millisecond gets a unique monotonic timestamp`() = runBlocking {
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { 1000L })
        val first = store.save("first", BEFORE_CHANGE, 1)

        val saved = store.save(snapshotBytes, DAILY, workoutCount = 7)

        assertEquals(1001L, saved.timestampMillis)
        assertTrue(File(dir, "recovery-1001-$snapshotHash-DAILY-7.json").exists())
        assertEquals(listOf(saved, first), store.list())
    }

    @Test
    fun `backward clock never overwrites or prunes the newest snapshot`() = runBlocking {
        var clock = 5000L
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { clock })
        val existing = store.save("existing", BEFORE_CHANGE, 1)
        clock = 100L

        val saved = store.save(snapshotBytes, BEFORE_CHANGE, 1)

        assertEquals(5001L, saved.timestampMillis)
        assertEquals(listOf(saved, existing), store.list())
    }

    @Test
    fun `retention follows the shared policy`() = runBlocking {
        var clock = 0L
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { clock })
        clock += DAY
        val changes = List(5) { clock += 1; store.save("change $it", BEFORE_CHANGE, 10) }
        val days = List(6) { clock += DAY; store.save("day $it", DAILY, 10) }
        // Resetting several times in a row must not push out copies that hold workouts.
        val empty = List(4) { clock += DAY; store.save("empty $it", BEFORE_CHANGE, 0) }

        assertEquals((changes - changes[1] + days.drop(1) + empty.last()).toSet(), store.list().toSet())
    }

    @Test
    fun `copies of the previous app version stay readable with their number of workouts`() = runBlocking {
        val content = """{"formatVersion":1,"unknown":{},"workoutSessions":[{"id":1},{"id":2}]}"""
        val hash = content.encodeToByteArray().sha256Hex()
        seed("recovery-1000-$hash.json", content)
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { 2000L })

        val legacy = store.list().single()

        assertEquals(RecoveryBackup(1000L, hash, content.length.toLong(), BEFORE_CHANGE, workoutCount = 2), legacy)
        assertEquals(content, store.load(legacy).decodeToString())
        // It counts as a copy with workouts, so copies without any do not push it out.
        repeat(3) { store.save("empty $it", BEFORE_CHANGE, 0) }
        assertTrue(legacy in store.list())
    }

    @Test
    fun `a damaged copy hides no other copy and pushes none out`() = runBlocking {
        var clock = 0L
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { ++clock })
        val good = store.save("good", BEFORE_CHANGE, 5)
        val damaged = List(2) { store.save("damaged $it", BEFORE_CHANGE, 5) }.onEach { it.file().writeText("dam") }

        assertEquals(listOf(good), store.list())
        assertEquals("good", store.load(good).decodeToString())
        damaged.forEach { copy ->
            assertThrows(SafetyCopyUnavailableException::class.java) { runBlocking { store.load(copy) } }
        }

        val next = store.save(snapshotBytes, BEFORE_CHANGE, 5)

        assertEquals(listOf(next, good), store.list())
        assertTrue("an unreadable file is left alone", damaged.all { it.file().exists() })
    }

    @Test
    fun `full storage fails the save and leaves every other copy and no remains`() = runBlocking {
        var full = false
        var clock = 0L
        val store = FileRecoveryBackupStore(
            backupDir = dir,
            nowMillis = { ++clock },
            writeDurably = { file, bytes ->
                file.writeBytes(if (full) bytes.copyOf(3) else bytes)
                if (full) throw IOException("write failed: ENOSPC (No space left on device)")
            }
        )
        val existing = List(3) { store.save("existing $it", BEFORE_CHANGE, 1) }
        full = true

        assertThrows(IOException::class.java) {
            runBlocking { store.save(snapshotBytes, BEFORE_CHANGE, 1) }
        }

        assertEquals(existing.reversed(), store.list())
        assertEquals(3, dir.listFiles()!!.size)
    }

    @Test
    fun `a write that ends early without an error is not taken for a copy`() = runBlocking {
        val store = FileRecoveryBackupStore(
            backupDir = dir,
            writeDurably = { file, bytes -> file.writeBytes(bytes.copyOf(3)) }
        )

        assertThrows(IOException::class.java) {
            runBlocking { store.save(snapshotBytes, BEFORE_CHANGE, 1) }
        }

        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun `an interrupted save leaves nothing behind after the next access`() = runBlocking {
        val current = "recovery-1000-${"c".repeat(64)}-DAILY-3.tmp"
        val legacy = "recovery-1000-${"c".repeat(64)}.tmp"
        seed(current, "partial-write")
        seed(legacy, "partial-write")
        val store = FileRecoveryBackupStore(backupDir = dir)

        assertTrue(store.list().isEmpty())

        assertFalse(File(dir, current).exists())
        assertFalse(File(dir, legacy).exists())
    }

    @Test
    fun `the copy being restored survives the save that comes before`() = runBlocking {
        var clock = 0L
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { ++clock })
        val oldest = List(3) { store.save("existing $it", BEFORE_CHANGE, 1) }.first()

        store.save(snapshotBytes, BEFORE_CHANGE, 1, keep = oldest)

        assertTrue(oldest in store.list())
    }

    @Test
    fun `a daily copy filed as before a change outlives new days`() = runBlocking {
        var clock = 0L
        val store = FileRecoveryBackupStore(backupDir = dir, nowMillis = { clock })
        val daily = store.save(snapshotBytes, DAILY, 9)

        store.keepAsBeforeChange(daily)
        repeat(6) { clock += DAY; store.save("day $it", DAILY, it + 1) }

        val kept = store.list().last()
        assertEquals(daily.copy(kind = BEFORE_CHANGE), kept)
        assertArrayEquals(snapshotBytes, store.load(kept))
    }

    private suspend fun FileRecoveryBackupStore.save(text: String, kind: SafetyCopyKind, workouts: Int) =
        save(text.encodeToByteArray(), kind, workouts)

    private fun RecoveryBackup.file() = File(dir, "recovery-$timestampMillis-$sha256-$kind-$workoutCount.json")

    private fun seed(name: String, content: String) {
        File(dir, name).writeBytes(content.encodeToByteArray())
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
