package com.thrym.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.thrym.app.domain.repository.DatabaseCare
import com.thrym.app.domain.repository.DatabaseCondition
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Looks after the files of the database around Room, see [SafeguardedOpenHelperFactory]:
 *
 * - Before Room migrates an older file, a raw copy of it goes to `before-upgrade-<timestamp>`.
 *   Only the newest one is kept.
 * - A damaged file is never deleted. It moves to `damaged-<timestamp>` before the database is
 *   opened, together with the files SQLite keeps next to it, and Room creates a fresh one.
 *
 * If the damage shows while the database is open, moving the files right away would be unsafe:
 * a connection that closes later deletes the `-wal` file by its path, which would then be the one
 * of the fresh database. So the damage is only noted, the database stays closed to further
 * use, and the files move at the next start.
 */
class DatabaseSafeguard(
    internal val databaseFile: File,
    private val directory: File,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val usableSpace: () -> Long = { databaseFile.usableSpace }
) : DatabaseCare {

    constructor(context: Context) : this(
        databaseFile = context.getDatabasePath(ThrymDatabase.FILE_NAME),
        directory = File(context.filesDir, DIRECTORY_NAME)
    )

    private val damageMarker = File(directory, "damage-found")
    private val setAsideNotice = File(directory, "damaged-file-set-aside")

    private val _condition = MutableStateFlow(DatabaseCondition.OK)
    override val condition: StateFlow<DatabaseCondition> = _condition

    private val _upgraded = MutableStateFlow(false)

    /** True once this start brought an older database to the current version. */
    val upgraded: StateFlow<Boolean> = _upgraded

    @Volatile
    internal var damageFound = false
        private set

    @Volatile
    private var open = false

    @Volatile
    private var upgradeRan = false

    override suspend fun acknowledge() {
        withContext(Dispatchers.IO) {
            if (setAsideNotice.exists() && !setAsideNotice.delete()) {
                AppLogger.w(TAG, "The notice about the damaged database could not be removed")
            }
        }
        _condition.compareAndSet(DatabaseCondition.DAMAGED_FILE_SET_ASIDE, DatabaseCondition.OK)
    }

    /** SQLite reported damage. Only takes a note, also for the next start; touches no database file. */
    internal fun onDamageFound() {
        damageFound = true
        if (open) _condition.value = DatabaseCondition.RESTART_NEEDED
        AppLogger.e(TAG, "SQLite reported a damaged database")
        try {
            directory.mkdirs()
            damageMarker.createNewFile()
        } catch (e: IOException) {
            // Without the note the next start opens the file again and finds the damage again.
            AppLogger.w(TAG, "The damage could not be noted: ${e.message}", e)
        }
    }

    /** Runs before the first use of the database in this process; no connection is open. */
    internal fun beforeOpen(currentVersion: Int) {
        open = false
        upgradeRan = false
        if (damageMarker.exists() || lostItsContent()) setDamagedFileAside()
        copyBeforeUpgrade(currentVersion)
    }

    /**
     * An empty database next to a filled `-wal` file. SQLite does not report this as damage: it
     * deletes the `-wal` file and starts over. A new database never looks like this, because
     * its first page is written before the `-wal` file.
     */
    private fun lostItsContent(): Boolean =
        databaseFile.exists() && databaseFile.length() == 0L && File(databaseFile.path + "-wal").length() > 0L

    internal fun onMigrated() {
        upgradeRan = true
    }

    internal fun onOpened() {
        open = true
        _upgraded.value = upgradeRan
        _condition.value = when {
            damageFound -> DatabaseCondition.RESTART_NEEDED
            setAsideNotice.exists() -> DatabaseCondition.DAMAGED_FILE_SET_ASIDE
            else -> DatabaseCondition.OK
        }
    }

    /**
     * Moves the database out of the way. No connection may be open. Throws if that is not
     * possible: then the database does not open, but nothing is lost either.
     */
    internal fun setDamagedFileAside() {
        if (databaseFile.exists()) {
            // A folder without the main file is a move that was interrupted; it goes on there.
            val target = directory.listFiles { file -> file.isDirectory && file.name.startsWith(DAMAGED_PREFIX) }
                .orEmpty()
                .firstOrNull { !File(it, databaseFile.name).exists() }
                ?: File(directory, DAMAGED_PREFIX + uniqueTimestamp(DAMAGED_PREFIX))
            if (!target.isDirectory && !target.mkdirs()) throw IOException("Could not create ${target.name}")
            // First, so an interrupted move cannot lose it. The main file last: as long as it is
            // in place, the move is not finished.
            setAsideNotice.createNewFile()
            (companionFiles() + databaseFile).filter { it.exists() }.forEach { file ->
                if (!file.renameTo(File(target, file.name))) throw IOException("Could not set ${file.name} aside")
            }
            AppLogger.w(TAG, "The damaged database is now in ${target.name}")
        }
        // Must be gone before a fresh database exists, or the next start would set that aside.
        if (damageMarker.exists() && !damageMarker.delete()) throw IOException("Could not remove the damage note")
        damageFound = false
    }

    /**
     * A copy that fails, for example because the storage is full, does not stop the start:
     * Room migrates in one transaction, so the old state survives a failed migration anyway.
     */
    private fun copyBeforeUpgrade(currentVersion: Int) {
        try {
            directory.listFiles { file -> file.name.endsWith(UNFINISHED_SUFFIX) }.orEmpty().forEach { it.deleteRecursively() }
            // The header is enough on every normal start. It can lag behind the -wal file, so
            // SQLite has the last word before anything is copied.
            if (versionInHeader() !in 1 until currentVersion || storedVersion() !in 1 until currentVersion) return

            val files = (companionFiles() + databaseFile).filter { it.exists() }
            val size = files.sumOf { it.length() }
            if (usableSpace() < size * 2 + SPACE_RESERVE_BYTES) {
                AppLogger.w(TAG, "Not enough space for a copy before the database upgrade")
                return
            }
            val older = directory.listFiles { file -> file.name.startsWith(UPGRADE_PREFIX) }.orEmpty()
            val target = File(directory, UPGRADE_PREFIX + uniqueTimestamp(UPGRADE_PREFIX))
            val unfinished = File(directory, target.name + UNFINISHED_SUFFIX)
            try {
                if (!unfinished.mkdirs()) throw IOException("Could not create ${unfinished.name}")
                files.forEach { copyDurably(it, File(unfinished, it.name)) }
                if (!unfinished.renameTo(target)) throw IOException("Could not finish ${target.name}")
            } catch (e: IOException) {
                unfinished.deleteRecursively()
                throw e
            }
            older.forEach { it.deleteRecursively() }
        } catch (e: IOException) {
            AppLogger.w(TAG, "No copy before the database upgrade: ${e.message}", e)
        } catch (e: SQLiteException) {
            // Damaged. Opening the database finds that out as well and deals with it.
            AppLogger.w(TAG, "No copy before the database upgrade: ${e.message}", e)
        }
    }

    /** `user_version` from the file header, or 0 if there is no usable file. */
    private fun versionInHeader(): Int {
        if (databaseFile.length() < HEADER_BYTES) return 0
        return RandomAccessFile(databaseFile, "r").use { file ->
            file.seek(USER_VERSION_OFFSET)
            file.readInt()
        }
    }

    /**
     * Opens and closes the file once. Closing the only connection also writes the `-wal` file
     * back, so the copy is one complete file. The empty error handler keeps Android from
     * deleting a damaged file.
     */
    private fun storedVersion(): Int = SQLiteDatabase.openDatabase(
        databaseFile.path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    ) { }.use { it.version }

    private fun companionFiles(): List<File> =
        COMPANION_SUFFIXES.map { File(databaseFile.path + it) }

    private fun uniqueTimestamp(prefix: String): Long =
        generateSequence(nowMillis()) { it + 1 }.first { !File(directory, prefix + it).exists() }

    private fun copyDurably(from: File, to: File) {
        FileOutputStream(to).use { output ->
            from.inputStream().use { it.copyTo(output) }
            output.fd.sync()
        }
    }

    private companion object {
        const val TAG = "DatabaseSafeguard"
        const val DIRECTORY_NAME = "database_copies"
        const val DAMAGED_PREFIX = "damaged-"
        const val UPGRADE_PREFIX = "before-upgrade-"
        const val UNFINISHED_SUFFIX = ".tmp"
        const val SPACE_RESERVE_BYTES = 8L * 1024 * 1024
        const val HEADER_BYTES = 100L
        const val USER_VERSION_OFFSET = 60L
        val COMPANION_SUFFIXES = listOf("-wal", "-shm", "-journal")
    }
}
