package com.thrym.shared.catalog

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.IronLogBackupFixtures
import com.thrym.shared.store.DefaultExerciseCatalog
import com.thrym.shared.store.RecoverySnapshot
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class BuiltInCatalogUpgradesTest {

    private val catalog = DefaultExerciseCatalog.exercises()

    /**
     * The catalog an installation from before version 2 has: IronLog's 79 built-ins, with the
     * leg exercises still on BEINE.
     */
    private val legacyCatalog = ironLogCatalog()

    /** IronLog's 79 built-ins as the current catalog groups them (after version 3). */
    private val currentLegacyRows = catalog.take(LEGACY_BUILT_IN_COUNT)

    private val antiRotation = catalog.single { it.name == "Antirotations-Kabelzug (einarmig)" }
    private val pallof = catalog.single { it.name == "Pallof Press" }

    /** The assisted and the negative exercises of version 4. */
    private val assistedAndNegative = catalog.subList(VERSION_TWO_BUILT_IN_COUNT, VERSION_FOUR_BUILT_IN_COUNT)

    /** The exercises from common programs of version 5. */
    private val fromPrograms = catalog.subList(VERSION_FOUR_BUILT_IN_COUNT, VERSION_FIVE_BUILT_IN_COUNT)

    /** The cardio exercises of version 6. */
    private val cardio = catalog.drop(VERSION_FIVE_BUILT_IN_COUNT)

    @Test
    fun versionTwoAddsBothCoreExercisesAsTheDefaultCatalogDefinesThem() {
        val added = BuiltInCatalogUpgrades.upgrade(
            legacyCatalog,
            BuiltInCatalogUpgrades.BASELINE_VERSION,
            BuiltInCatalogUpgrades.steps.filter { it.version == 2 },
        ).added
        assertEquals(listOf(antiRotation, pallof), added)
        assertEquals(listOf(80L, 81L), listOf(antiRotation.id, pallof.id))
        assertEquals(
            BackupExercise(80L, "Antirotations-Kabelzug (einarmig)", "CORE", "RUECKEN", "KABEL", isCustom = false),
            antiRotation,
        )
        assertEquals(BackupExercise(81L, "Pallof Press", "CORE", "", "KABEL", isCustom = false), pallof)
    }

    @Test
    fun versionFourAddsTheAssistedAndNegativeExercises() {
        fun row(id: Long, name: String, primary: String, secondary: String, category: String) =
            BackupExercise(id, name, primary, secondary, category, isCustom = false)
        val expected = listOf(
            row(82, "Klimmzug (assistiert)", "RUECKEN", "BIZEPS", "ASSISTIERT"),
            row(83, "Klimmzug (Untergriff, assistiert)", "RUECKEN", "BIZEPS", "ASSISTIERT"),
            row(84, "Dips (Brust, assistiert)", "BRUST", "TRIZEPS,SCHULTERN", "ASSISTIERT"),
            row(85, "Dips (Trizeps, assistiert)", "TRIZEPS", "BRUST,SCHULTERN", "ASSISTIERT"),
            row(86, "Klimmzug (negativ)", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
            row(87, "Klimmzug (Untergriff, negativ)", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
            row(88, "Dips (Brust, negativ)", "BRUST", "TRIZEPS,SCHULTERN", "EIGENGEWICHT"),
            row(89, "Dips (Trizeps, negativ)", "TRIZEPS", "BRUST,SCHULTERN", "EIGENGEWICHT"),
            row(90, "Liegestütze (negativ)", "BRUST", "TRIZEPS,SCHULTERN,CORE", "EIGENGEWICHT"),
        )

        val result = BuiltInCatalogUpgrades.upgrade(
            catalog.take(VERSION_TWO_BUILT_IN_COUNT),
            fromVersion = 3,
            steps = BuiltInCatalogUpgrades.steps.filter { it.version <= 4 },
        )

        assertEquals(expected, result.added)
        assertTrue(result.updated.isEmpty())
        assertEquals(catalog.take(VERSION_FOUR_BUILT_IN_COUNT), result.exercises)
        assertEquals(4, result.version)
    }

    @Test
    fun versionFiveAddsTheExercisesFromCommonPrograms() {
        fun row(id: Long, name: String, primary: String, secondary: String, category: String) =
            BackupExercise(id, name, primary, secondary, category, isCustom = false)
        val expected = listOf(
            row(91, "Schrägbankpresse (Maschine)", "BRUST", "TRIZEPS,SCHULTERN", "MASCHINE"),
            row(92, "Überzüge (Kurzhantel)", "BRUST", "RUECKEN,TRIZEPS", "KURZHANTEL"),
            row(93, "Pendlay-Rudern", "RUECKEN", "BIZEPS", "LANGHANTEL"),
            row(94, "Latdrücken am Kabel", "RUECKEN", "", "KABEL"),
            row(95, "Rudern im Hang", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
            row(96, "Umsetzen", "RUECKEN", "QUADRIZEPS,BEINBIZEPS,GESAESS", "LANGHANTEL"),
            row(97, "Good Morning", "BEINBIZEPS", "GESAESS,RUECKEN", "LANGHANTEL"),
            row(98, "Shrugs (Langhantel)", "RUECKEN", "", "LANGHANTEL"),
            row(99, "Shrugs (Kurzhantel)", "RUECKEN", "", "KURZHANTEL"),
            row(100, "Push Press", "SCHULTERN", "TRIZEPS,QUADRIZEPS", "LANGHANTEL"),
            row(101, "Seitheben (Maschine)", "SCHULTERN", "", "MASCHINE"),
            row(102, "Trizepsstrecken über Kopf (Kurzhantel)", "TRIZEPS", "", "KURZHANTEL"),
            row(103, "Trizepsstrecken über Kopf (Kabel)", "TRIZEPS", "", "KABEL"),
            row(104, "Preacher Curls (SZ-Stange)", "BIZEPS", "UNTERARME", "LANGHANTEL"),
            row(105, "Preacher Curls (Maschine)", "BIZEPS", "UNTERARME", "MASCHINE"),
            row(106, "Glute Bridge (Langhantel)", "GESAESS", "BEINBIZEPS", "LANGHANTEL"),
            row(107, "Cable Pull-Through", "GESAESS", "BEINBIZEPS", "KABEL"),
            row(108, "Adduktion (Maschine)", "GESAESS", "", "MASCHINE"),
            row(109, "Rumänisches Kreuzheben einbeinig (Kurzhantel)", "BEINBIZEPS", "GESAESS,RUECKEN", "KURZHANTEL"),
            row(110, "Step-ups (Kurzhantel)", "QUADRIZEPS", "GESAESS", "KURZHANTEL"),
            row(111, "Kniebeuge (Körpergewicht)", "QUADRIZEPS", "GESAESS,CORE", "EIGENGEWICHT"),
            row(112, "Nordic Curl", "BEINBIZEPS", "", "EIGENGEWICHT"),
            row(113, "Wadenheben stehend (Kurzhantel)", "WADEN", "", "KURZHANTEL"),
            row(114, "Crunch", "CORE", "", "EIGENGEWICHT"),
        )

        val result = BuiltInCatalogUpgrades.upgrade(
            catalog.take(VERSION_FOUR_BUILT_IN_COUNT),
            fromVersion = 4,
            steps = BuiltInCatalogUpgrades.steps.filter { it.version <= 5 },
        )

        assertEquals(expected, result.added)
        assertTrue(result.updated.isEmpty())
        assertEquals(catalog.take(VERSION_FIVE_BUILT_IN_COUNT), result.exercises)
        assertEquals(5, result.version)
    }

    @Test
    fun versionSixAddsTheCardioExercises() {
        assertEquals(6, BuiltInCatalogUpgrades.currentVersion)
        assertEquals(128, catalog.size)
        fun row(id: Long, name: String, primary: String, secondary: String) =
            BackupExercise(id, name, primary, secondary, "CARDIO", isCustom = false)
        val expected = listOf(
            row(115, "Gehen", "QUADRIZEPS", "WADEN,GESAESS"),
            row(116, "Steigungsgehen", "GESAESS", "QUADRIZEPS,WADEN,BEINBIZEPS"),
            row(117, "Joggen", "QUADRIZEPS", "WADEN,BEINBIZEPS,GESAESS"),
            row(118, "Laufband", "QUADRIZEPS", "WADEN,BEINBIZEPS,GESAESS"),
            row(119, "Sprintintervalle", "QUADRIZEPS", "BEINBIZEPS,GESAESS,WADEN"),
            row(120, "Fahrrad", "QUADRIZEPS", "WADEN,GESAESS"),
            row(121, "Ergometer", "QUADRIZEPS", "WADEN,GESAESS"),
            row(122, "Air Bike", "QUADRIZEPS", "SCHULTERN,GESAESS,CORE"),
            row(123, "Rudergerät", "RUECKEN", "QUADRIZEPS,GESAESS,BIZEPS"),
            row(124, "Ski-Ergometer", "RUECKEN", "TRIZEPS,CORE,SCHULTERN"),
            row(125, "Crosstrainer", "QUADRIZEPS", "GESAESS,BEINBIZEPS"),
            row(126, "Treppensteiger", "QUADRIZEPS", "GESAESS,WADEN"),
            row(127, "Seilspringen", "WADEN", "QUADRIZEPS,SCHULTERN"),
            row(128, "Schwimmen", "RUECKEN", "SCHULTERN,CORE,TRIZEPS"),
        )

        val result = BuiltInCatalogUpgrades.upgradeInstalled(catalog.take(VERSION_FIVE_BUILT_IN_COUNT), recordedVersion = 5)

        assertEquals(expected, result.added)
        assertTrue(result.updated.isEmpty())
        assertEquals(catalog, result.exercises)
        assertEquals(6, result.version)
    }

    @Test
    fun anOwnStrengthExerciseNamedLikeACardioOneStaysStrength() {
        val ownRower = BackupExercise(115L, "Rudergerät", "RUECKEN", "BIZEPS", "MASCHINE", isCustom = true, notes = "Gewicht")
        val ownBike = BackupExercise(116L, "air bike", "QUADRIZEPS", "", "MASCHINE", isCustom = true)

        val result = BuiltInCatalogUpgrades.upgradeInstalled(
            catalog.take(VERSION_FIVE_BUILT_IN_COUNT) + ownRower + ownBike,
            recordedVersion = 5,
        )

        assertEquals(listOf(ownRower, ownBike), result.exercises.filter { it.isCustom })
        assertEquals(cardio.map { it.name } - setOf("Rudergerät", "Air Bike"), result.added.map { it.name })
        assertTrue(result.updated.isEmpty())
        // The strength machine with the similar name is another exercise and stays what it is.
        assertEquals("MASCHINE", result.exercises.single { it.name == "Rudermaschine" }.category)
    }

    @Test
    fun anOwnExerciseIsNotDoubledByVersionFive() {
        // Under the German and under the English name of a new built-in.
        val ownCurl = BackupExercise(91L, "Nordic curl", "BEINBIZEPS", "", "EIGENGEWICHT", isCustom = true)
        val ownShrug = BackupExercise(92L, "Shrug (Dumbbell)", "SCHULTERN", "", "KURZHANTEL", isCustom = true)

        val result = BuiltInCatalogUpgrades.upgradeInstalled(
            catalog.take(VERSION_FOUR_BUILT_IN_COUNT) + ownCurl + ownShrug,
            recordedVersion = 4,
        )

        assertEquals(
            (fromPrograms + cardio).map { it.name } - setOf("Nordic Curl", "Shrugs (Kurzhantel)"),
            result.added.map { it.name },
        )
        assertEquals(listOf(ownCurl, ownShrug), result.exercises.filter { it.isCustom })
    }

    @Test
    fun anOwnAssistedExerciseIsNotDoubledByVersionFour() {
        // An own exercise from before version 4, under the English name of a new built-in.
        val ownPullUp = BackupExercise(82L, "Pull-Up (Assisted)", "RUECKEN", "", "MASCHINE", isCustom = true)

        val result = BuiltInCatalogUpgrades.upgradeInstalled(
            catalog.take(VERSION_TWO_BUILT_IN_COUNT) + ownPullUp,
            recordedVersion = 3,
        )

        assertEquals((assistedAndNegative.drop(1) + fromPrograms + cardio).map { it.name }, result.added.map { it.name })
        assertEquals((83L..128L).toList(), result.added.map { it.id })
        assertEquals(ownPullUp, result.exercises.single { it.id == 82L })
    }

    @Test
    fun freshInstallationNeedsNoStep() {
        val result = BuiltInCatalogUpgrades.upgradeInstalled(catalog, recordedVersion = null)

        assertFalse(result.changed)
        assertEquals(catalog, result.exercises)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, result.version)
    }

    @Test
    fun installationWithTheLegacyCatalogGetsEveryNewExerciseWithItsFreshInstallId() {
        val result = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog, recordedVersion = null)

        assertEquals(listOf(antiRotation, pallof) + assistedAndNegative + fromPrograms + cardio, result.added)
        // Version 3 moves the leg exercises to QUADRIZEPS and BEINBIZEPS.
        assertEquals(LEGS_BEFORE_SPLIT.keys, result.updated.map { it.name }.toSet())
        assertEquals(catalog, result.exercises)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, result.version)
    }

    @Test
    fun newExercisesTakeTheNextIdsAfterCustomExercises() {
        val landmine = custom(80L, "Landmine Press (einarmig)")

        val result = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog + landmine, recordedVersion = null)

        assertEquals((81L..129L).toList(), result.added.map { it.id })
        assertEquals(catalog.drop(LEGACY_BUILT_IN_COUNT).map { it.name }, result.added.map { it.name })
        assertEquals(currentLegacyRows + landmine, result.exercises.take(LEGACY_BUILT_IN_COUNT + 1))
    }

    @Test
    fun customExerciseWithTheSameNameBlocksOnlyThatExercise() {
        // Case, surrounding and repeated whitespace do not matter; archived rows count too.
        val ownPallof = custom(95L, "  pallof   PRESS ").copy(notes = "mit Band", isArchived = true)

        val result = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog + ownPallof, recordedVersion = null)

        assertEquals((listOf(antiRotation) + assistedAndNegative + fromPrograms + cardio).map { it.name }, result.added.map { it.name })
        assertEquals(96L, result.added.first().id)
        assertEquals(ownPallof, result.exercises.single { it.id == 95L })
    }

    @Test
    fun theEnglishDisplayNameAlsoCountsAsTaken() {
        val ownPull = custom(80L, "Single-Arm Anti-Rotation Cable Pull")

        val result = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog + ownPull, recordedVersion = null)

        assertEquals((listOf(pallof) + assistedAndNegative + fromPrograms + cardio).map { it.name }, result.added.map { it.name })
    }

    @Test
    fun aSecondRunChangesNothing() {
        val first = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog, recordedVersion = null)

        val second = BuiltInCatalogUpgrades.upgrade(first.exercises, BuiltInCatalogUpgrades.BASELINE_VERSION)

        assertFalse(second.changed)
        assertEquals(first.exercises, second.exercises)
    }

    @Test
    fun aRecordedVersionKeepsARenamedBuiltInFromComingBack() {
        // iOS lets users rename built-in exercises; the recorded version stops the step.
        val renamed = catalog.map { if (it.id == pallof.id) it.copy(name = "Pallof (Kabelturm)") else it }

        val result = BuiltInCatalogUpgrades.upgradeInstalled(renamed, recordedVersion = 2)

        assertFalse(result.changed)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, result.version)
    }

    @Test
    fun aRecordedNewerVersionIsKept() {
        val result = BuiltInCatalogUpgrades.upgradeInstalled(legacyCatalog, recordedVersion = 7)

        assertFalse(result.changed)
        assertEquals(7, result.version)
    }

    @Test
    fun aStepMustNotDropRows() {
        val dropping = object : BuiltInCatalogStep {
            override val version = 3

            override fun apply(exercises: List<BackupExercise>) = exercises.drop(1)
        }

        assertFailsWith<IllegalArgumentException> {
            BuiltInCatalogUpgrades.upgrade(catalog, 2, listOf(dropping))
        }
    }

    // region SharedStateStore (iOS)

    @Test
    fun freshStoreSeedsTheCurrentCatalogAndRecordsItsVersion() {
        val versions = MemoryVersionStore()

        val store = SharedStateStore(MemoryPersistence(), catalogVersionStore = versions)

        assertEquals(catalog, store.snapshot().exercises)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun storeUpgradesAPersistedLegacyStateOnceOnLaunch() = runTest {
        val persistence = legacyPersistence()
        val versions = MemoryVersionStore()

        val upgraded = SharedStateStore(persistence, catalogVersionStore = versions)

        assertEquals(catalog, upgraded.snapshot().exercises)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
        assertEquals(upgraded.snapshot(), SharedStateStore.decodeAndUpgradeForPreview(requireNotNull(persistence.value)))

        // A renamed new built-in stays renamed on the next launch instead of coming back.
        upgraded.saveExercise(pallof.copy(name = "Pallof (Kabelturm)"))
        val writesBefore = persistence.writeCount
        val relaunched = SharedStateStore(persistence, catalogVersionStore = versions)

        assertEquals(catalog.size, relaunched.snapshot().exercises.size)
        assertEquals("Pallof (Kabelturm)", relaunched.snapshot().exercises.single { it.id == pallof.id }.name)
        assertEquals(writesBefore, persistence.writeCount)
        assertEquals(1, versions.writeCount)
    }

    @Test
    fun storeWithoutVersionStoreLoadsAPersistedStateUnchanged() {
        val store = SharedStateStore(legacyPersistence())

        assertEquals(legacyCatalog, store.snapshot().exercises)
    }

    @Test
    fun importOfAnOldBackupAddsTheMissingExercisesAndKeepsEveryBackupRow() = runTest {
        val versions = MemoryVersionStore()
        val store = SharedStateStore(MemoryPersistence(), catalogVersionStore = versions)
        val backup = SharedStateStore.decodeAndUpgradeForPreview(IronLogBackupFixtures.IOS_EXPORT_JSON)

        val imported = store.importJson(IronLogBackupFixtures.IOS_EXPORT_JSON)

        // Backup rows keep id and order; only the built-in leg exercises get their new groups.
        assertEquals(
            backup.exercises.map { row -> if (row.isCustom) row else catalog.single { it.id == row.id } },
            imported.exercises.take(backup.exercises.size),
        )
        assertEquals(
            catalog.drop(LEGACY_BUILT_IN_COUNT).mapIndexed { index, row -> row.copy(id = 83L + index) },
            imported.exercises.drop(backup.exercises.size),
        )
        assertEquals(backup.copy(exercises = imported.exercises), imported)
        // The local version describes the installation and stays current.
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun importOfABackupThatHasTheExercisesAddsNothing() = runTest {
        val source = SharedStateStore(MemoryPersistence())
        val exported = source.exportJson()
        val target = SharedStateStore(MemoryPersistence(), catalogVersionStore = MemoryVersionStore())

        val imported = target.importJson(exported)

        assertEquals(catalog, imported.exercises)
    }

    @Test
    fun importDoesNotAddABuiltInWhoseNameTheBackupUses() = runTest {
        val source = SharedStateStore(MemoryPersistence(), seedExercises = legacyCatalog)
        source.saveExercise(custom(0L, "Pallof Press"))
        val target = SharedStateStore(MemoryPersistence())

        val imported = target.importJson(source.exportJson())

        assertEquals(1, imported.exercises.count { it.name == "Pallof Press" })
        assertTrue(imported.exercises.single { it.name == "Pallof Press" }.isCustom)
        assertEquals(
            (listOf(antiRotation) + assistedAndNegative + fromPrograms + cardio).mapIndexed { index, row -> row.copy(id = 81L + index) },
            imported.exercises.drop(LEGACY_BUILT_IN_COUNT + 1),
        )
    }

    @Test
    fun restoringALegacyRecoveryPointAddsTheMissingExercises() = runTest {
        val legacy = requireNotNull(legacyPersistence().value)
        val candidate = RecoverySnapshot(SharedStateStore.decodeAndUpgradeForPreview(legacy), legacy)
        val store = SharedStateStore(MemoryPersistence(), catalogVersionStore = MemoryVersionStore())

        val restored = store.restoreWithRecovery(candidate, store.snapshot()) { }

        assertEquals(catalog, restored.exercises)
    }

    @Test
    fun undoingAnImportRestoresARenamedBuiltInWithoutAddingItAgain() = runTest {
        val versions = MemoryVersionStore()
        val store = SharedStateStore(MemoryPersistence(), catalogVersionStore = versions)
        store.saveExercise(pallof.copy(name = "Pallof (Kabelturm)"))
        val beforeImport = store.snapshot()
        var recovery: RecoverySnapshot? = null
        store.importJsonIfUnchangedWithRecovery(
            serialized = IronLogBackupFixtures.IOS_EXPORT_JSON,
            expectedSnapshot = beforeImport,
            saveRecovery = { recovery = it },
        )
        val saved = requireNotNull(recovery)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, saved.catalogVersion)

        val restored = store.restoreWithRecovery(saved, store.snapshot()) { }

        assertEquals(beforeImport, restored)
        assertEquals(0, restored.exercises.count { it.name == "Pallof Press" })
    }

    @Test
    fun resetAfterASkippedCollisionBringsTheBuiltInBack() = runTest {
        val persistence = MemoryPersistence().also { legacy ->
            SharedStateStore(legacy, seedExercises = legacyCatalog).saveExercise(custom(0L, "Pallof Press"))
        }
        val store = SharedStateStore(persistence, catalogVersionStore = MemoryVersionStore())
        assertTrue(store.snapshot().exercises.single { it.name == "Pallof Press" }.isCustom)

        val reset = store.resetUserData {}

        assertEquals(catalog, reset.exercises)
        assertFalse(reset.exercises.single { it.name == "Pallof Press" }.isCustom)
    }

    // endregion

    /** IronLog's catalog: the first 79 built-ins with the groups they had before version 3. */
    private fun ironLogCatalog(): List<BackupExercise> = catalog.take(LEGACY_BUILT_IN_COUNT).map { row ->
        LEGS_BEFORE_SPLIT[row.name]
            ?.let { row.copy(primaryMuscleGroup = it.primary, secondaryMuscleGroups = it.secondary) }
            ?: row
    }

    private fun custom(id: Long, name: String) =
        BackupExercise(id, name, "CORE", "", "KABEL", isCustom = true)

    /** Local iOS state as a build before catalog version 2 persisted it. */
    private fun legacyPersistence(): MemoryPersistence =
        MemoryPersistence().also { SharedStateStore(it, seedExercises = legacyCatalog) }

    private class MemoryPersistence(var value: String? = null) : SharedStatePersistence {
        var writeCount = 0
            private set

        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
            writeCount += 1
        }
    }

    private class MemoryVersionStore(var version: Int? = null) : BuiltInCatalogVersionStore {
        var writeCount = 0
            private set

        override fun readVersion(): Int? = version

        override fun writeVersion(version: Int) {
            this.version = version
            writeCount += 1
        }
    }

    private companion object {
        const val LEGACY_BUILT_IN_COUNT = 79

        /** Version 3 only regroups, so it has as many built-ins as version 2. */
        const val VERSION_TWO_BUILT_IN_COUNT = 81

        const val VERSION_FOUR_BUILT_IN_COUNT = 90
        const val VERSION_FIVE_BUILT_IN_COUNT = 114
    }
}
