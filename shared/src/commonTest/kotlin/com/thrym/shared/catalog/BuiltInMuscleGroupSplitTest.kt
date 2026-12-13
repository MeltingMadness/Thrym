package com.thrym.shared.catalog

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.IronLogBackupFixtures
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.model.MuscleGroupOrder
import com.thrym.shared.store.DefaultExerciseCatalog
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Catalog version 3: BEINE split into QUADRIZEPS and BEINBIZEPS for the built-in exercises. */
class BuiltInMuscleGroupSplitTest {

    private val catalog = DefaultExerciseCatalog.exercises()
    private val catalogByName = catalog.associateBy { it.name }

    /** Data at catalog version 2: all 81 built-ins, the leg exercises still on BEINE. */
    private val versionTwo = catalog.take(81).map { it.withGroups(LEGS_BEFORE_SPLIT[it.name]) }

    @Test
    fun theCurrentCatalogOffersOnlySelectableGroups() {
        val validCodes = MuscleGroup.entries.map { it.name }.toSet()
        catalog.forEach { exercise ->
            val secondary = exercise.secondaryMuscleGroups.split(',').filter { it.isNotEmpty() }
            assertTrue(MuscleGroupOrder.isSelectableCode(exercise.primaryMuscleGroup), exercise.name)
            assertTrue(secondary.all { it in validCodes && MuscleGroupOrder.isSelectableCode(it) }, exercise.name)
            assertTrue(secondary.size <= 3, exercise.name)
            assertFalse(exercise.primaryMuscleGroup in secondary, exercise.name)
        }
    }

    @Test
    fun theStepMovesTheLegExercisesAsDecided() {
        fun groups(name: String) = catalogByName.getValue(name).let { it.primaryMuscleGroup to it.secondaryMuscleGroups }

        assertEquals("QUADRIZEPS" to "GESAESS,CORE", groups("Kniebeuge (Langhantel)"))
        assertEquals("QUADRIZEPS" to "", groups("Beinstrecker"))
        assertEquals("BEINBIZEPS" to "GESAESS,RUECKEN", groups("Rumänisches Kreuzheben"))
        assertEquals("BEINBIZEPS" to "", groups("Beinbeuger liegend"))
        assertEquals("GESAESS" to "QUADRIZEPS,BEINBIZEPS,RUECKEN", groups("Sumo Kreuzheben"))
        assertEquals("RUECKEN" to "BEINBIZEPS,GESAESS,CORE", groups("Kreuzheben"))
        assertEquals("GESAESS" to "BEINBIZEPS", groups("Hip Thrust (Langhantel)"))
        assertEquals("GESAESS" to "BEINBIZEPS", groups("Hip Thrust (Maschine)"))
        // Untouched: no BEINE before.
        assertEquals("RUECKEN" to "GESAESS", groups("Hyperextension"))
        assertEquals(17, LEGS_BEFORE_SPLIT.size)
    }

    @Test
    fun freshInstallationIsAlreadySplit() {
        val result = BuiltInCatalogUpgrades.upgradeInstalled(catalog, recordedVersion = 2)

        assertFalse(result.changed)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, result.version)
    }

    @Test
    fun installationAtVersionTwoGetsTheNewGroups() {
        val result = BuiltInCatalogUpgrades.upgradeInstalled(versionTwo, recordedVersion = 2)

        assertEquals(catalog, result.exercises)
        // The regrouping itself adds nothing; the new rows come from version 4.
        assertEquals(catalog.drop(versionTwo.size), result.added)
        assertEquals(LEGS_BEFORE_SPLIT.keys, result.updated.map { it.name }.toSet())
        assertEquals(BuiltInCatalogUpgrades.currentVersion, result.version)
    }

    @Test
    fun theLoadDistributionSwitchDoesNotMakeABuiltInChanged() {
        // The switch is a setting of the exercise, not an edit: a built-in with it switched on is
        // still the unchanged built-in, gets the new groups and keeps the switch.
        val switchedOn = setOf("Kniebeuge (Langhantel)", "Hyperextension", "Beinpresse")
        val data = versionTwo.map { if (it.name in switchedOn) it.copy(loadDistribution = true) else it }

        val result = BuiltInCatalogUpgrades.upgradeInstalled(data, recordedVersion = 2)

        assertEquals(catalog.map { if (it.name in switchedOn) it.copy(loadDistribution = true) else it }, result.exercises)
        assertEquals(LEGS_BEFORE_SPLIT.keys, result.updated.map { it.name }.toSet())
        assertTrue(result.exercises.filter { it.name in switchedOn }.all { it.loadDistribution })
        assertFalse(BuiltInCatalogUpgrades.upgrade(result.exercises, BuiltInCatalogUpgrades.BASELINE_VERSION).changed)
    }

    @Test
    fun aSecondRunChangesNothing() {
        val first = BuiltInCatalogUpgrades.upgradeInstalled(versionTwo, recordedVersion = 2)

        val second = BuiltInCatalogUpgrades.upgrade(first.exercises, BuiltInCatalogUpgrades.BASELINE_VERSION)

        assertFalse(second.changed)
        assertEquals(first.exercises, second.exercises)
    }

    @Test
    fun aBuiltInTheUserChangedKeepsItsGroups() {
        // iOS lets users edit built-ins: other groups, or another name with the old groups.
        val regrouped = byName("Kniebeuge (Langhantel)").copy(secondaryMuscleGroups = "GESAESS")
        val renamed = byName("Beinpresse").copy(name = "Beinpresse (Studio)")
        val archived = byName("Beinstrecker").copy(isArchived = true)
        val data = versionTwo.map { row ->
            when (row.id) {
                regrouped.id -> regrouped
                renamed.id -> renamed
                archived.id -> archived
                else -> row
            }
        }

        val result = BuiltInCatalogUpgrades.upgradeInstalled(data, recordedVersion = 2)

        assertEquals(regrouped, result.exercises.single { it.id == regrouped.id })
        assertEquals(renamed, result.exercises.single { it.id == renamed.id })
        // Archiving changes no groups; the row is still the untouched built-in.
        assertEquals("QUADRIZEPS", result.exercises.single { it.id == archived.id }.primaryMuscleGroup)
        assertEquals(LEGS_BEFORE_SPLIT.size - 2, result.updated.size)
    }

    @Test
    fun customExercisesWithBeineStayAsTheyAre() {
        // A custom row is never touched, even under a built-in's name and with its old groups.
        val ownPress = BackupExercise(90L, "Beinpresse 45°", "BEINE", "GESAESS", "MASCHINE", isCustom = true)
        val sameName = BackupExercise(91L, "Beinstrecker", "BEINE", "", "MASCHINE", isCustom = true)

        val result = BuiltInCatalogUpgrades.upgradeInstalled(versionTwo + ownPress + sameName, recordedVersion = 2)

        assertEquals(listOf(ownPress, sameName), result.exercises.filter { it.isCustom })
        assertTrue(result.updated.none { it.isCustom })
    }

    @Test
    fun secondaryGroupsAreComparedWithoutOrderCaseAndBlanks() {
        val untidy = byName("Kniebeuge (Langhantel)").copy(primaryMuscleGroup = " beine", secondaryMuscleGroups = "gesaess, CORE")
        // The iOS editor re-sorts secondary groups on save (old order CORE,GESAESS / GESAESS,RUECKEN).
        val reorderedFrontSquat = byName("Frontkniebeuge").copy(secondaryMuscleGroups = "GESAESS,CORE")
        val reorderedRdl = byName("Rumänisches Kreuzheben").copy(secondaryMuscleGroups = "RUECKEN,GESAESS")
        val otherGroups = byName("Sumo Kreuzheben").copy(secondaryMuscleGroups = "RUECKEN,GESAESS,CORE")
        val changed = listOf(untidy, reorderedFrontSquat, reorderedRdl, otherGroups).associateBy { it.id }
        val data = versionTwo.map { row -> changed[row.id] ?: row }

        val result = BuiltInCatalogUpgrades.upgradeInstalled(data, recordedVersion = 2)

        fun groupsOf(row: BackupExercise): Pair<String, String> =
            result.exercises.single { it.id == row.id }.let { it.primaryMuscleGroup to it.secondaryMuscleGroups }
        fun catalogGroups(name: String): Pair<String, String> =
            catalogByName.getValue(name).let { it.primaryMuscleGroup to it.secondaryMuscleGroups }
        assertEquals(catalogGroups("Kniebeuge (Langhantel)"), groupsOf(untidy))
        assertEquals(catalogGroups("Frontkniebeuge"), groupsOf(reorderedFrontSquat))
        assertEquals(catalogGroups("Rumänisches Kreuzheben"), groupsOf(reorderedRdl))
        assertEquals("BEINBIZEPS", groupsOf(reorderedRdl).first)
        // Another set of groups is a user change and stays.
        assertEquals(otherGroups, result.exercises.single { it.id == otherGroups.id })
    }

    @Test
    fun importOfTheGoldenBackupMovesItsBuiltInsAndKeepsEverythingElse() = runTest {
        val store = SharedStateStore(MemoryPersistence())
        val backup = SharedStateStore.decodeAndUpgradeForPreview(IronLogBackupFixtures.IOS_EXPORT_JSON)
        assertEquals("BEINE", backup.exercises.single { it.id == 26L }.primaryMuscleGroup)

        val imported = store.importJson(IronLogBackupFixtures.IOS_EXPORT_JSON)

        val builtIns = imported.exercises.filterNot { it.isCustom }
        assertEquals(catalog.map { it.name }.toSet(), builtIns.map { it.name }.toSet())
        builtIns.forEach { row ->
            val expected = catalogByName.getValue(row.name)
            assertEquals(expected.primaryMuscleGroup to expected.secondaryMuscleGroups, row.primaryMuscleGroup to row.secondaryMuscleGroups)
        }
        val customLegPress = imported.exercises.single { it.id == 82L }
        assertEquals("Beinpresse 45° (Studio Süd)", customLegPress.name)
        assertEquals("BEINE", customLegPress.primaryMuscleGroup)
        // Old check-ins keep their BEINE soreness.
        val sorenessKeys = imported.readinessData.checkIns.flatMap { it.muscleSoreness.keys }
        assertTrue(MuscleGroup.BEINE in sorenessKeys)
    }

    private fun byName(name: String): BackupExercise = versionTwo.single { it.name == name }

    private fun BackupExercise.withGroups(groups: ReassignBuiltInMuscleGroups.MuscleGroups?): BackupExercise =
        groups?.let { copy(primaryMuscleGroup = it.primary, secondaryMuscleGroups = it.secondary) } ?: this

    private class MemoryPersistence(var value: String? = null) : SharedStatePersistence {
        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
        }
    }
}
