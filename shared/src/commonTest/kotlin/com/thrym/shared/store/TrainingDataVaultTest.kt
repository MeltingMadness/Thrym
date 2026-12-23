package com.thrym.shared.store

import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.IronLogBackupFixtures
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.backup.SafetyCopyKind.BEFORE_CHANGE
import com.thrym.shared.backup.SafetyCopyKind.BEFORE_UPGRADE
import com.thrym.shared.backup.SafetyCopyKind.DAILY
import com.thrym.shared.backup.SafetyCopyPolicy
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.store.FaultyTrainingFiles.Fault
import com.thrym.shared.store.TrainingDataVault.Companion.STATE_FILE
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Safety copies and the way out of training data that cannot be opened. */
class TrainingDataVaultTest {
    private var now = 1_790_000_000_000L
    private val files = FaultyTrainingFiles()
    private val catalogVersion = MemoryCatalogVersion()

    private fun open() = TrainingDataVault(files, "", catalogVersion, timeZone = { TimeZone.UTC }) { ++now }

    private val TrainingDataVault.data get() = requireNotNull(store).snapshot()

    private suspend fun TrainingDataVault.train(times: Int = 1) = repeat(times) {
        val store = requireNotNull(store)
        val session = store.startWorkout("Training")
        store.addSet(BackupWorkoutSet(0L, session, 1L, 1, 8, 60.0, NORMAL_SET_TYPE, ++now))
        store.finishWorkout(session)
    }

    private fun copyFiles() = files.content.keys.filter { it.startsWith("safety-copy-") }.toSet()

    private fun damagedFiles() = files.content.filterKeys { it.startsWith("training-state.damaged-") }

    // Copies

    @Test
    fun resetSavesACopyThatBringsEverythingBack() = runTest {
        val vault = open().apply { train(2) }
        val before = vault.data

        vault.resetUserData()

        assertTrue(vault.data.workoutSessions.isEmpty())
        val copy = vault.copies().single()
        assertEquals(BEFORE_CHANGE to 2, copy.kind to copy.workoutCount)
        vault.restore(copy.fileName)
        assertEquals(before, vault.data)
        assertEquals(before, open().data)
        // The state the restore replaced is safe as well.
        assertEquals(listOf(0, 2), vault.copies().map { it.workoutCount })
    }

    @Test
    fun withoutACompleteCopyNothingIsReplaced() = runTest {
        val backup = requireNotNull(open().store).exportJson()
        val vault = open().apply { train() }
        vault.resetUserData()
        vault.train(3)
        val before = vault.data
        val content = files.content.toMap()
        val old = vault.copies().single().fileName

        for (fault in Fault.entries) {
            files.writeFault = { if (it.startsWith("safety-copy-")) fault else null }
            for (replace in listOf<suspend () -> Unit>(
                { vault.resetUserData() },
                { vault.importBackup(backup, before) },
                { vault.restore(old) },
                { vault.saveDailyCopy() },
            )) {
                assertEquals(COPY_NOT_SAVED_MESSAGE, assertFailsWith<TrainingFileException> { replace() }.message)
                assertEquals(before, vault.data)
                assertEquals(content, files.content.filterKeys { !it.startsWith(".dat") }, "$fault")
            }
        }
    }

    @Test
    fun aDamagedCopyDoesNotAffectTheOthersAndIsNotReadForTheList() = runTest {
        val vault = open().apply { train() }
        vault.resetUserData()
        vault.train(2)
        vault.resetUserData()
        val (newest, older) = vault.copies()
        files.content[newest.fileName] = files.content.getValue(newest.fileName).dropLast(100)
        files.reads.clear()

        assertEquals(listOf(newest, older), vault.copies())
        assertTrue(files.reads.isEmpty())
        val before = vault.data
        assertEquals(COPY_DAMAGED_MESSAGE, assertFailsWith<IllegalArgumentException> { vault.restore(newest.fileName) }.message)
        assertEquals(before, vault.data)
        assertEquals(older, vault.newestGoodCopy())
        vault.restore(older.fileName)
        assertEquals(1, vault.data.workoutSessions.size)
    }

    @Test
    fun theOfferedCopyHasWorkoutsIfAnyHas() = runTest {
        val vault = open().apply { train() }
        vault.resetUserData()
        vault.resetUserData()

        assertEquals(listOf(0, 1), vault.copies().map { it.workoutCount })
        assertEquals(1, vault.newestGoodCopy()?.workoutCount)
    }

    @Test
    fun aPlanWithAnOlderProgressionRuleDoesNotPreventACopy() = runTest {
        val vault = open()
        vault.store!!.saveTrainingPlan(
            BackupTrainingPlan(0L, "Push", 0L),
            listOf(
                BackupPlanExercise(
                    id = 0L, planId = 0L, exerciseId = 1L, orderIndex = 0,
                    targetSets = 3, targetReps = 8, targetWeightKg = 60.0,
                    progression = BackupProgressionConfig("LINEAR", 2.5, "METRIC", 2.5, ruleRevision = 1),
                ),
            ),
        )
        vault.train()

        vault.saveDailyCopy()
        vault.resetUserData()

        vault.restore(vault.newestGoodCopy()!!.fileName)
        assertEquals("Push", vault.data.trainingPlans.single().name)
    }

    @Test
    fun ofOneDayOnlyTheNewestDailyCopyStays() = runTest {
        val vault = open()
        repeat(SafetyCopyPolicy.KEEP_DAYS + 2) {
            repeat(2) {
                vault.train()
                vault.saveDailyCopy()
            }
            now += 24 * 60 * 60 * 1000L
        }

        assertEquals(List(SafetyCopyPolicy.KEEP_DAYS) { DAILY }, vault.copies().map { it.kind })
        assertEquals(listOf(14, 12, 10, 8, 6), vault.copies().map { it.workoutCount })
    }

    @Test
    fun dataFromBeforeThereWereCopiesGetOneOnce() = runTest {
        open().saveFirstCopy()
        assertEquals(emptySet(), copyFiles())

        open().train()
        repeat(2) { open().saveFirstCopy() }

        assertEquals(listOf(DAILY to 1), open().copies().map { it.kind to it.workoutCount })
    }

    @Test
    fun aClockSetBackDoesNotExpireTheNewCopy() = runTest {
        val vault = open().apply { train() }
        repeat(SafetyCopyPolicy.KEEP_BEFORE_CHANGE) { vault.importBackup(requireNotNull(vault.store).exportJson(), null) }
        now -= 365L * 24 * 60 * 60 * 1000
        vault.train()

        vault.resetUserData()

        // The next launch deletes old copies as well, and the new one is the first to be offered.
        assertEquals(2, open().newestGoodCopy()?.workoutCount)
    }

    @Test
    fun aClockSetBackDoesNotEndTheDailyCopies() = runTest {
        val vault = open()
        repeat(SafetyCopyPolicy.KEEP_DAYS) {
            now += 24 * 60 * 60 * 1000L
            vault.train()
            vault.saveDailyCopy()
        }
        now -= 365L * 24 * 60 * 60 * 1000

        repeat(2) {
            open().run {
                train()
                saveDailyCopy()
            }
        }

        assertEquals(SafetyCopyPolicy.KEEP_DAYS + 2, open().newestGoodCopy()?.workoutCount)
    }

    @Test
    fun replacementsThatFailDoNotPushOutOlderCopies() = runTest {
        val vault = open().apply { train(5) }
        vault.resetUserData()
        vault.train()
        files.writeFault = { if (it == STATE_FILE) Fault.THROW else null }

        repeat(5) { assertTrue(runCatching { vault.resetUserData() }.isFailure) }

        assertTrue(vault.copies().any { it.workoutCount == 5 })
        assertEquals(1, vault.data.workoutSessions.size)
    }

    // Upgrade of the file

    @Test
    fun theFileIsCopiedByteForByteBeforeItIsUpgraded() {
        files.content[STATE_FILE] = IronLogBackupFixtures.IOS_EXPORT_JSON

        val vault = open()

        val copy = vault.copies().single()
        assertEquals(BEFORE_UPGRADE, copy.kind)
        assertEquals(vault.data.workoutSessions.size, copy.workoutCount)
        assertEquals(IronLogBackupFixtures.IOS_EXPORT_JSON, files.content[copy.fileName])
        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, SharedStateStore.decodeAndUpgradeForPreview(files.state!!).schemaVersion)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, catalogVersion.version)
        // The next launch finds nothing to upgrade.
        assertEquals(vault.copies(), open().copies())
    }

    @Test
    fun aNewCatalogAloneIsAnUpgradeToo() = runTest {
        SharedStateStore(
            object : SharedStatePersistence {
                override fun read(): String? = null
                override fun writeAtomically(serialized: String) {
                    files.content[STATE_FILE] = serialized
                }
            },
            seedExercises = DefaultExerciseCatalog.exercises().take(79),
        )
        val original = files.state
        catalogVersion.version = 1

        val vault = open()

        assertTrue(vault.data.exercises.size > 79)
        assertEquals(original, files.content[vault.copies().single { it.kind == BEFORE_UPGRADE }.fileName])
        assertEquals(1, vault.copies().single().catalogVersion)
    }

    @Test
    fun withoutACopyTheOldFileStaysUntilTheCopyWorks() = runTest {
        val original = IronLogBackupFixtures.IOS_EXPORT_JSON
        for (fault in Fault.entries) {
            files.content.clear()
            files.content[STATE_FILE] = original
            catalogVersion.version = null
            files.writeFault = { if (it.startsWith("safety-copy-")) fault else null }

            val vault = open()

            // The history can be read, and nothing can be written over the only original.
            assertNull(vault.problem)
            val loaded = vault.data
            assertTrue(loaded.workoutSessions.isNotEmpty())
            assertEquals(original, files.state)
            assertNull(catalogVersion.version)
            assertTrue(runCatching { vault.train() }.isFailure)
            assertEquals(original, files.state)
            assertEquals(loaded, vault.data)

            files.failAllWrites(null)
            vault.train()
            assertEquals(original, files.content[vault.copies().single().fileName])
            assertEquals(vault.data, open().data)
            assertEquals(BuiltInCatalogUpgrades.currentVersion, catalogVersion.version)
        }
    }

    // Training data that cannot be opened

    @Test
    fun damagedDataStayUntouchedAndTheOfferedCopyBringsTheWorkoutsBack() = runTest {
        val expected = open().run {
            train(3)
            saveDailyCopy()
            data
        }
        val damaged = files.state!!.dropLast(500)
        files.content[STATE_FILE] = damaged
        val content = files.content.toMap()

        val vault = open()

        assertEquals(TrainingDataProblem.DAMAGED to null, vault.problem to vault.store)
        assertEquals(content, files.content)
        val offered = assertNotNull(vault.newestGoodCopy())
        assertEquals(3, offered.workoutCount)

        vault.restore(offered.fileName)

        assertNull(vault.problem)
        assertEquals(expected, vault.data)
        assertEquals(listOf(damaged), damagedFiles().values.toList())
        assertEquals(expected, open().data)
    }

    @Test
    fun importAndResetAlsoPutTheDamagedFileAside() = runTest {
        val backup = open().apply { train(2) }.store!!.exportJson()
        for (damaged in listOf("", "{not-json", backup.dropLast(1))) {
            files.content[STATE_FILE] = damaged
            open().importBackup(backup, null)
            assertEquals(2, open().data.workoutSessions.size)
            files.content[STATE_FILE] = damaged
            open().resetUserData()
            assertTrue(open().data.workoutSessions.isEmpty())
            assertEquals(2, damagedFiles().values.count { it == damaged })
        }
    }

    @Test
    fun bytesThatAreNoTextAreDamagedToo() = runTest {
        open().apply { train() }.saveDailyCopy()
        files.content -= STATE_FILE
        files.binary += STATE_FILE

        val vault = open()

        assertEquals(TrainingDataProblem.DAMAGED, vault.problem)
        vault.restore(vault.newestGoodCopy()!!.fileName)
        assertEquals(1, vault.data.workoutSessions.size)
        assertEquals(1, files.binary.count { it.startsWith("training-state.damaged-") })
    }

    @Test
    fun aFailedRescueLeavesTheDamagedFile() = runTest {
        open().apply { train() }.saveDailyCopy()
        files.content[STATE_FILE] = "{"
        val vault = open()
        val offered = vault.newestGoodCopy()!!.fileName

        files.copyFails = true
        assertEquals(NOT_SET_ASIDE_MESSAGE, assertFailsWith<TrainingFileException> { vault.restore(offered) }.message)
        assertEquals("{", files.state)

        files.copyFails = false
        for (fault in listOf(Fault.THROW, Fault.HALF)) {
            files.failAllWrites(fault)
            assertFailsWith<TrainingFileException> { vault.restore(offered) }
            assertEquals("{", files.state)
            assertNull(vault.store)
        }

        files.failAllWrites(null)
        vault.restore(offered)
        assertEquals(1, open().data.workoutSessions.size)
    }

    @Test
    fun dataOfANewerAppAreNeverTouched() = runTest {
        open().apply { train() }.saveDailyCopy()
        val backup = open().store!!.exportJson()
        files.content[STATE_FILE] = files.state!!
            .replace("\"schemaVersion\":$CURRENT_BACKUP_SCHEMA_VERSION", "\"schemaVersion\":${CURRENT_BACKUP_SCHEMA_VERSION + 1}")
        val content = files.content.toMap()

        val vault = open()

        assertEquals(TrainingDataProblem.NEWER_APP to null, vault.problem to vault.store)
        val copy = vault.copies().single().fileName
        for (replace in listOf<suspend () -> Unit>(
            { vault.restore(copy) },
            { vault.importBackup(backup, null) },
            { vault.resetUserData() },
        )) {
            assertEquals(NEWER_SCHEMA_MESSAGE, assertFailsWith<NewerSchemaException> { replace() }.message)
        }
        assertEquals(content, files.content)
    }

    @Test
    fun aMissingFileIsNoFirstLaunchOnceThereWereWorkouts() = runTest {
        open().apply { train(2) }.saveDailyCopy()
        files.content -= STATE_FILE

        val vault = open()

        assertEquals(TrainingDataProblem.MISSING, vault.problem)
        assertNull(files.state)
        vault.restore(vault.newestGoodCopy()!!.fileName)
        assertEquals(2, vault.data.workoutSessions.size)
    }

    @Test
    fun dataThatCannotBeOpenedYetAreReadLater() = runTest {
        open().apply { train(2) }.saveDailyCopy()
        files.locked += STATE_FILE
        val content = files.content.toMap()
        val vault = open()
        val copy = vault.copies().single().fileName
        assertEquals(TrainingDataProblem.UNAVAILABLE, vault.problem)
        assertFailsWith<TrainingFileException> { vault.restore(copy) }
        assertEquals(content, files.content)

        // Readable again: a restore that was meant for lost data replaces nothing.
        files.locked.clear()
        assertEquals(
            DATA_READABLE_AGAIN_MESSAGE,
            assertFailsWith<IllegalStateException> { vault.restore(copy) }.message,
        )
        assertEquals(2, vault.data.workoutSessions.size)
        assertEquals(content, files.content)
        vault.reopen()
        assertNull(vault.problem)
    }

    // The common file of earlier versions

    private fun legacyPoint(timestamp: Long, payload: String) = buildJsonObject {
        put("timestampMillis", timestamp)
        put("sizeBytes", payload.length)
        put("workoutSessionCount", 2)
        put("serializedPayload", payload)
        put("catalogVersion", 5)
    }

    private fun legacyFile(vararg points: kotlinx.serialization.json.JsonElement) =
        buildJsonObject { put("backups", JsonArray(points.toList())) }.toString()

    @Test
    fun oldRestorePointsGetTheirOwnFiles() = runTest {
        val payload = open().apply { train(2) }.store!!.recoverySnapshot().serialized
        files.content["recovery-backups.json"] = legacyFile(legacyPoint(1_000L, payload), legacyPoint(2_000L, payload))

        val vault = open()

        assertEquals(
            listOf(2_000L, 1_000L).map { SafetyCopy("safety-copy-$it-BEFORE_CHANGE-2-5.json", BEFORE_CHANGE, it, 2, 5) },
            vault.copies(),
        )
        assertTrue(files.content.keys.none { it.startsWith("recovery-backups") })
        vault.resetUserData()
        vault.restore("safety-copy-1000-BEFORE_CHANGE-2-5.json")
        assertEquals(2, vault.data.workoutSessions.size)
    }

    @Test
    fun theOldFileStaysUntilEveryPointIsCopied() = runTest {
        val payload = open().apply { train(2) }.store!!.recoverySnapshot().serialized
        val legacy = legacyFile(legacyPoint(1_000L, payload), legacyPoint(2_000L, payload))
        files.content["recovery-backups.json"] = legacy

        for (fault in Fault.entries) {
            files.writeFault = { if ("-2000-" in it) fault else null }
            open()
            assertEquals(legacy, files.content["recovery-backups.json"], "$fault")
        }
        files.locked += "recovery-backups.json"
        open()
        assertTrue("recovery-backups.json" in files.content)

        files.locked.clear()
        files.failAllWrites(null)
        assertEquals(2, open().copies().size)
        assertTrue("recovery-backups.json" !in files.content)
    }

    @Test
    fun oneDamagedOldPointDoesNotHideTheOthers() = runTest {
        val payload = open().apply { train(2) }.store!!.recoverySnapshot().serialized
        val halfDamaged = legacyFile(
            legacyPoint(1_000L, payload),
            legacyPoint(2_000L, payload.dropLast(5)),
            JsonPrimitive("?"),
        )
        for (legacy in listOf(halfDamaged, "{", "[]")) {
            files.content["recovery-backups.json"] = legacy
            assertEquals(listOf(1_000L), open().copies().map { it.timestampMillis })
            assertTrue("recovery-backups.json" !in files.content)
            assertTrue(files.content.any { (name, content) -> name.startsWith("recovery-backups.damaged-") && content == legacy })
        }
    }
}
