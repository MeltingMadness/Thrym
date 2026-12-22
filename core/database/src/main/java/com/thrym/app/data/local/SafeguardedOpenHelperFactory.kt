package com.thrym.app.data.local

import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Room's standard open helper, with [safeguard] told before the first opening and about damage.
 * Without it, androidx.sqlite deletes a damaged database (`Callback.onCorruption`).
 */
internal class SafeguardedOpenHelperFactory(
    private val safeguard: DatabaseSafeguard
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val guarded = SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name)
            .callback(GuardedCallback(configuration.callback, safeguard))
            .noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(false)
            .build()
        return GuardedOpenHelper(
            delegate = FrameworkSQLiteOpenHelperFactory().create(guarded),
            version = configuration.callback.version,
            safeguard = safeguard
        )
    }

    private class GuardedCallback(
        private val room: SupportSQLiteOpenHelper.Callback,
        private val safeguard: DatabaseSafeguard
    ) : SupportSQLiteOpenHelper.Callback(room.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)
        override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
            room.onUpgrade(db, oldVersion, newVersion)
            safeguard.onMigrated()
        }
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            room.onDowngrade(db, oldVersion, newVersion)
        override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)
        // Deliberately not room.onCorruption, which deletes the file.
        override fun onCorruption(db: SupportSQLiteDatabase) = safeguard.onDamageFound()
    }

    private class GuardedOpenHelper(
        private val delegate: SupportSQLiteOpenHelper,
        private val version: Int,
        private val safeguard: DatabaseSafeguard
    ) : SupportSQLiteOpenHelper by delegate {
        @Volatile
        private var opened = false

        override val writableDatabase: SupportSQLiteDatabase
            get() = guarded { delegate.writableDatabase }

        override val readableDatabase: SupportSQLiteDatabase
            get() = guarded { delegate.readableDatabase }

        private fun guarded(database: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
            if (!opened) {
                synchronized(this) {
                    if (!opened) return openFirst(database).also { opened = true }
                }
            }
            if (safeguard.damageFound) {
                throw SQLiteDatabaseCorruptException("The database is damaged; it is set aside at the next start")
            }
            return database()
        }

        private fun openFirst(database: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
            safeguard.beforeOpen(version)
            val db = try {
                database()
            } catch (error: Exception) {
                // The failed opening has closed its connection again.
                if (!safeguard.damageFound) throw error
                safeguard.setDamagedFileAside()
                database()
            }
            safeguard.onOpened()
            return db
        }
    }
}
