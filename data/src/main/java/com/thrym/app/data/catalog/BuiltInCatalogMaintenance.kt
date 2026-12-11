package com.thrym.app.data.catalog

import android.content.Context
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInCatalogUpgradeResult
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.catalog.BuiltInCatalogVersionStore

/**
 * Brings the built-in exercises of an existing Android installation up to the current catalog.
 *
 * Runs once per catalog version at app start (see `ThrymApplication`); the logic is the shared
 * [BuiltInCatalogUpgrades], which iOS runs as well. A fresh install seeds the current catalog in
 * `ThrymDatabase`, so the run there only records the version. Imports and recovery restores
 * upgrade their payload themselves (`BackupRepositoryImpl`) and leave the recorded version alone.
 */
class BuiltInCatalogMaintenance(
    private val transactionRunner: TransactionRunner,
    private val exerciseDao: ExerciseDao,
    private val versionStore: BuiltInCatalogVersionStore,
) {
    /** Returns the applied changes, or null if the recorded version was already current. */
    suspend fun upgradeInstalledCatalog(): BuiltInCatalogUpgradeResult? {
        val recorded = versionStore.readVersion()
        if (recorded != null && recorded >= BuiltInCatalogUpgrades.currentVersion) return null

        val result = transactionRunner.runInTransaction {
            val exercises = exerciseDao.getAllExercisesList().map { it.toBackupExercise() }
            BuiltInCatalogUpgrades.upgradeInstalled(exercises, recorded).also { result ->
                result.updated.forEach { exerciseDao.updateExercise(it.toEntity()) }
                // Room assigns the ids; nothing refers to a new row yet.
                result.added.sortedBy { it.id }.forEach { exerciseDao.insert(it.toEntity().copy(id = 0L)) }
            }
        }
        // Recorded only after the commit. A crash in between repeats the upgrade on the next
        // start, which finds the added exercises by name and adds nothing.
        versionStore.writeVersion(result.version)
        return result
    }

    private fun ExerciseEntity.toBackupExercise() = BackupExercise(
        id = id,
        name = name,
        primaryMuscleGroup = primaryMuscleGroup,
        secondaryMuscleGroups = secondaryMuscleGroups,
        category = category,
        isCustom = isCustom,
        notes = notes,
        isArchived = isArchived,
        loadDistribution = loadDistribution,
    )

    private fun BackupExercise.toEntity() = ExerciseEntity(
        id = id,
        name = name,
        primaryMuscleGroup = primaryMuscleGroup,
        secondaryMuscleGroups = secondaryMuscleGroups,
        category = category,
        isCustom = isCustom,
        notes = notes,
        isArchived = isArchived,
        loadDistribution = loadDistribution,
    )
}

/**
 * Catalog version of this installation in its own SharedPreferences file. Not part of the app
 * settings and not part of backups.
 */
class SharedPreferencesCatalogVersionStore(context: Context) : BuiltInCatalogVersionStore {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun readVersion(): Int? =
        if (preferences.contains(KEY_VERSION)) preferences.getInt(KEY_VERSION, 0) else null

    override fun writeVersion(version: Int) {
        preferences.edit().putInt(KEY_VERSION, version).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "built_in_catalog"
        const val KEY_VERSION = "version"
    }
}
