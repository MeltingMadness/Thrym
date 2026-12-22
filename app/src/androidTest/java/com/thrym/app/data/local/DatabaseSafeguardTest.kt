package com.thrym.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.repository.DatabaseCondition
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** Damage and upgrades with real files, on a database file of its own next to the one of the app. */
@RunWith(AndroidJUnit4::class)
class DatabaseSafeguardTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), ThrymDatabase::class.java
    )

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "safeguard-${UUID.randomUUID()}.db"
    private val file: File = context.getDatabasePath(name)
    private val copies = File(context.cacheDir, "safeguard-${UUID.randomUUID()}")
    private var database: ThrymDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(name)
        copies.deleteRecursively()
    }

    @Test
    fun unreadableFile_isSetAsideAndTheFreshDatabaseIsComplete() = runBlocking {
        open().workoutSessionDao().insert(finishedSession())
        close()
        val garbage = ByteArray(8192) { 7 }
        file.writeBytes(garbage)

        val safeguard = safeguard()
        val fresh = open(safeguard)

        // Seed and triggers ran on the new file.
        assertEquals(ExerciseSeedData.getAll().map { it.name }, fresh.exerciseDao().getAllExercisesList().map { it.name })
        assertTrue(fresh.workoutSessionDao().getAllSessionsList().isEmpty())
        fresh.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1L, name = "Active"))
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { fresh.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 2L, name = "Second active")) }
        }
        val damaged = folders("damaged-").single()
        assertArrayEquals(garbage, File(damaged, name).readBytes())

        // The user learns about it until it is acknowledged, also after another start.
        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, safeguard.condition.value)
        close()
        val second = safeguard()
        assertEquals("Active", open(second).workoutSessionDao().getAllSessionsList().single().name)
        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, second.condition.value)
        second.acknowledge()
        assertEquals(DatabaseCondition.OK, second.condition.value)
        close()
        val third = safeguard()
        open(third).workoutSessionDao().getAllSessionsList()
        assertEquals(DatabaseCondition.OK, third.condition.value)
        assertEquals(1, folders("damaged-").size)
    }

    @Test
    fun damageFoundWhileRunning_leavesTheFileInPlaceUntilTheNextStart() = runBlocking {
        val db = open()
        val exercise = db.exerciseDao().getAllExercisesList().first().id
        val session = db.workoutSessionDao().insert(finishedSession())
        db.workoutSetDao().insert(
            WorkoutSetEntity(sessionId = session, exerciseId = exercise, setNumber = 1, reps = 5, weightKg = 80.0, setType = "NORMAL", completedAt = 1500L)
        )
        close()
        overwriteRootPage("workout_sets")

        val safeguard = safeguard()
        val running = open(safeguard)
        assertEquals("the rest still works", 1, running.workoutSessionDao().getAllSessionsList().size)
        assertEquals(DatabaseCondition.OK, safeguard.condition.value)
        val damagedBytes = file.readBytes()

        assertThrows(SQLiteDatabaseCorruptException::class.java) {
            runBlocking { running.workoutSetDao().getAllSetsList() }
        }

        assertEquals(DatabaseCondition.RESTART_NEEDED, safeguard.condition.value)
        assertArrayEquals(damagedBytes, file.readBytes())
        assertTrue(folders("damaged-").isEmpty())
        // Nothing gets written any more, neither to the damaged file nor to a fresh one.
        assertThrows(SQLiteDatabaseCorruptException::class.java) {
            runBlocking { running.workoutSessionDao().insert(finishedSession()) }
        }

        close()
        val next = safeguard()
        assertTrue(open(next).workoutSessionDao().getAllSessionsList().isEmpty())
        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, next.condition.value)
        assertArrayEquals(damagedBytes, File(folders("damaged-").single(), name).readBytes())
    }

    @Test
    fun emptyFileNextToAFilledWalFile_isSetAsideTogetherWithIt() = runBlocking {
        val db = open()
        db.workoutSessionDao().insert(finishedSession())
        val walFile = File(file.path + "-wal")
        // As the process leaves it behind when it is killed: the data is only in the -wal file.
        val wal = walFile.readBytes()
        close()
        file.writeBytes(ByteArray(0))
        walFile.writeBytes(wal)

        val safeguard = safeguard()
        assertTrue(open(safeguard).workoutSessionDao().getAllSessionsList().isEmpty())

        assertEquals(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, safeguard.condition.value)
        assertArrayEquals(wal, File(folders("damaged-").single(), "$name-wal").readBytes())
    }

    @Test
    fun interruptedSettingAside_isFinishedAtTheNextStart() = runBlocking {
        // As after a crash that moved the -wal file, but not yet the database itself.
        open().workoutSessionDao().insert(finishedSession())
        close()
        val bytes = file.readBytes()
        val begun = File(copies, "damaged-1000").apply { mkdirs() }
        File(begun, "$name-wal").writeText("moved before the crash")
        File(file.path + "-journal").writeText("still in place")
        File(copies, "damage-found").createNewFile()

        assertTrue(open().workoutSessionDao().getAllSessionsList().isEmpty())

        assertEquals(listOf(begun), folders("damaged-"))
        assertArrayEquals(bytes, File(begun, name).readBytes())
        assertEquals("moved before the crash", File(begun, "$name-wal").readText())
        assertEquals("still in place", File(begun, "$name-journal").readText())
    }

    @Test
    fun olderDatabase_isCopiedOnceBeforeTheMigration() = runBlocking {
        migrationHelper.createDatabase(name, 18).use { it.execSQL(INSERT_SESSION) }
        val unfinished = File(copies, "before-upgrade-1.tmp").apply { mkdirs() }
        val outdated = File(copies, "before-upgrade-2").apply { mkdirs() }

        val safeguard = safeguard()
        assertEquals("Before", open(safeguard).workoutSessionDao().getAllSessionsList().single().name)

        assertTrue(safeguard.upgraded.value)
        assertFalse(unfinished.exists())
        assertFalse(outdated.exists())
        assertUpgradeCopy(folders("before-upgrade-").single())

        // The current version needs no copy, and the existing one stays.
        val kept = folders("before-upgrade-")
        close()
        val next = safeguard()
        open(next).workoutSessionDao().getAllSessionsList()
        assertFalse(next.upgraded.value)
        assertEquals(kept, folders("before-upgrade-"))
    }

    @Test
    fun workoutThatIsOnlyInTheWalFile_isPartOfTheUpgradeCopy() = runBlocking {
        // The state after the process was killed: the last workout never reached the main file.
        val source = "source-$name"
        migrationHelper.createDatabase(source, 18).close()
        val sourceFile = context.getDatabasePath(source)
        SQLiteDatabase.openDatabase(
            sourceFile.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        ).use { db ->
            db.execSQL(INSERT_SESSION)
            val wal = File(sourceFile.path + "-wal")
            assertTrue("the test needs a filled -wal file", wal.length() > 0)
            sourceFile.copyTo(file)
            wal.copyTo(File(file.path + "-wal"))
        }
        context.deleteDatabase(source)

        assertEquals("Before", open().workoutSessionDao().getAllSessionsList().single().name)

        assertUpgradeCopy(folders("before-upgrade-").single())
    }

    @Test
    fun withoutSpaceForTheCopy_theAppStartsAndTheOldCopyStays() = runBlocking {
        migrationHelper.createDatabase(name, 18).use { it.execSQL(INSERT_SESSION) }
        val old = File(copies, "before-upgrade-2").apply { mkdirs() }

        val db = open(DatabaseSafeguard(file, copies, usableSpace = { 1024L }))

        assertEquals("Before", db.workoutSessionDao().getAllSessionsList().single().name)
        assertEquals(listOf(old), folders("before-upgrade-"))
    }

    private fun assertUpgradeCopy(folder: File) {
        SQLiteDatabase.openDatabase(File(folder, name).path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
            assertEquals(18, copy.version)
            copy.rawQuery("SELECT name FROM workout_sessions", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Before", cursor.getString(0))
            }
        }
    }

    private fun overwriteRootPage(table: String) {
        val (page, size) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val page = db.rawQuery("SELECT rootpage FROM sqlite_master WHERE name = ?", arrayOf(table)).use {
                it.moveToFirst()
                it.getLong(0)
            }
            page to db.pageSize
        }
        RandomAccessFile(file, "rw").use {
            it.seek((page - 1) * size)
            it.write(ByteArray(size.toInt()) { 7 })
        }
    }

    private fun safeguard() = DatabaseSafeguard(file, copies)

    private fun open(safeguard: DatabaseSafeguard = safeguard()): ThrymDatabase =
        ThrymDatabase.create(context, safeguard).also { database = it }

    private fun close() {
        database?.close()
        database = null
    }

    private fun folders(prefix: String): List<File> =
        copies.listFiles { file -> file.isDirectory && file.name.startsWith(prefix) }.orEmpty().toList()

    private fun finishedSession() =
        WorkoutSessionEntity(startTime = 1000L, endTime = 2000L, durationSeconds = 1L, name = "Push")

    private companion object {
        const val INSERT_SESSION =
            "INSERT INTO workout_sessions (id, startTime, endTime, durationSeconds, name, notes) VALUES (1, 1000, 2000, 1, 'Before', '')"
    }
}
