package com.thrym.shared.backup

import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.withConsistentLoadDistributions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Schema 17: the load distribution switch per exercise and the three load parts per set. */
class LoadDistributionBackupTest {

    /** The same settings the iOS store and the Android export use. */
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    @Test
    fun currentSchemaIsSeventeen() {
        assertEquals(17, CURRENT_BACKUP_SCHEMA_VERSION)
        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, LOAD_DISTRIBUTION_BACKUP_SCHEMA_VERSION)
    }

    @Test
    fun distributionRoundTripsAndValidates() {
        val source = payload(switchOn = true, parts = LoadParts(20.0, 20.0, 10.0))

        val encoded = json.encodeToString(source)
        val decoded = json.decodeFromString<BackupPayloadV1>(encoded)

        assertEquals(source, decoded)
        assertTrue(encoded.contains("\"loadDistribution\": true") || encoded.contains("\"loadDistribution\":true"))
        assertTrue(encoded.contains("\"loadTopKg\""))
        assertEquals(LoadParts(20.0, 20.0, 10.0), decoded.workoutSets.single().loadParts())
        assertTrue(BackupPayloadValidator.validate(decoded, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
    }

    @Test
    fun unsetFieldsAreOmittedSoOldDataExportsAsBefore() {
        val encoded = json.encodeToString(payload(switchOn = false, parts = null))

        assertFalse(encoded.contains("loadDistribution"))
        assertFalse(encoded.contains("loadTopKg"))
        assertFalse(encoded.contains("loadMidKg"))
        assertFalse(encoded.contains("loadBottomKg"))
    }

    @Test
    fun missingFieldsDecodeAsNoDistribution() {
        val legacy = json.encodeToString(payload(switchOn = false, parts = null).copy(schemaVersion = 16))

        val decoded = json.decodeFromString<BackupPayloadV1>(legacy)

        assertFalse(decoded.exercises.single().loadDistribution)
        assertNull(decoded.workoutSets.single().loadParts())
        assertTrue(BackupPayloadValidator.validate(decoded, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
    }

    @Test
    fun olderSchemasMustNotCarryTheDistribution() {
        val withSwitch = payload(switchOn = true, parts = null).copy(schemaVersion = 16)
        val withParts = payload(switchOn = false, parts = LoadParts(20.0, 20.0, 10.0)).copy(schemaVersion = 16)

        listOf(withSwitch, withParts).forEach { legacy ->
            val result = BackupPayloadValidator.validate(legacy, CURRENT_BACKUP_SCHEMA_VERSION)
            assertFalse(result.isValid)
            assertTrue(result.errors.any { "load distributions" in it }, result.errors.joinToString())
        }
    }

    @Test
    fun validatorRejectsContradictingParts() {
        val contradicting = payload(switchOn = true, parts = LoadParts(20.0, 20.0, 20.0))
        val partial = payload(switchOn = true, parts = null).let { base ->
            base.copy(workoutSets = base.workoutSets.map { it.copy(loadTopKg = 20.0, loadMidKg = 30.0) })
        }
        val negative = payload(switchOn = true, parts = LoadParts(-10.0, 50.0, 10.0))

        listOf(contradicting, partial, negative).forEach { candidate ->
            val result = BackupPayloadValidator.validate(candidate, CURRENT_BACKUP_SCHEMA_VERSION)
            assertFalse(result.isValid)
            assertTrue(result.errors.any { "does not add up" in it }, result.errors.joinToString())
        }
    }

    @Test
    fun sanitizingDropsContradictingPartsButKeepsTheSetAndItsTotal() {
        val contradicting = payload(switchOn = true, parts = LoadParts(20.0, 20.0, 20.0))

        val cleaned = contradicting.withConsistentLoadDistributions()

        val set = cleaned.workoutSets.single()
        assertEquals(50.0, set.weightKg)
        assertEquals(contradicting.workoutSets.single().copy(loadTopKg = null, loadMidKg = null, loadBottomKg = null), set)
        assertTrue(cleaned.exercises.single().loadDistribution)
        assertTrue(BackupPayloadValidator.validate(cleaned, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
        // A consistent payload comes back as the same instance.
        val consistent = payload(switchOn = true, parts = LoadParts(20.0, 20.0, 10.0))
        assertSame(consistent, consistent.withConsistentLoadDistributions())
    }

    @Test
    fun importOfContradictingPartsSucceedsWithoutThem() = runTest {
        val store = SharedStateStore(MemoryPersistence(), seedExercises = listOf(exercise(false)))
        val good = LoadParts(20.0, 20.0, 10.0)
        val payload = payload(switchOn = true, parts = good).let { base ->
            base.copy(
                workoutSets = base.workoutSets + base.workoutSets.single().copy(
                    id = 101L,
                    setNumber = 2,
                    weightKg = 60.0,
                    completedAt = 1_600L,
                ),
            )
        }

        val imported = store.importJson(json.encodeToString(payload))

        assertEquals(good, imported.workoutSets.single { it.id == 100L }.loadParts())
        assertNull(imported.workoutSets.single { it.id == 101L }.loadParts())
        assertEquals(60.0, imported.workoutSets.single { it.id == 101L }.weightKg)
        assertTrue(imported.exercises.single { it.id == 1L }.loadDistribution)
        // The preview decoder of iOS agrees with the import.
        assertEquals(imported.workoutSets, SharedStateStore.decodeAndUpgradeForPreview(json.encodeToString(payload)).workoutSets)
    }

    @Test
    fun storeKeepsSwitchAndPartsAcrossReload() = runTest {
        val persistence = MemoryPersistence()
        val store = SharedStateStore(persistence, seedExercises = listOf(exercise(false)))
        store.saveExercise(exercise(true))
        val sessionId = store.startWorkout(name = "Prime")
        val parts = LoadParts(20.0, 20.0, 10.0)
        val setId = store.addSet(newSet(sessionId, weightKg = 50.0).withLoadParts(parts))

        val reloaded = SharedStateStore(MemoryPersistence(persistence.value), seedExercises = listOf(exercise(false)))

        assertTrue(reloaded.snapshot().exercises.single().loadDistribution)
        assertEquals(parts, reloaded.snapshot().workoutSets.single { it.id == setId }.loadParts())
        assertEquals(store.snapshot(), reloaded.snapshot())
    }

    @Test
    fun switchingOffKeepsStoredDistributionsAndWorksForBuiltIns() = runTest {
        val builtIn = exercise(false).copy(isCustom = false, name = "Brustpresse (Maschine)")
        val store = SharedStateStore(MemoryPersistence(), seedExercises = listOf(builtIn))
        store.setExerciseLoadDistribution(1L, enabled = true)
        assertEquals(builtIn.copy(loadDistribution = true), store.snapshot().exercises.single())
        val sessionId = store.startWorkout(name = "Prime")
        val parts = LoadParts(20.0, 20.0, 10.0)
        store.addSet(newSet(sessionId, weightKg = 50.0).withLoadParts(parts))

        store.setExerciseLoadDistribution(1L, enabled = false)

        assertEquals(builtIn, store.snapshot().exercises.single())
        assertEquals(parts, store.snapshot().workoutSets.single().loadParts())
        assertFailsWith<IllegalArgumentException> { store.setExerciseLoadDistribution(99L, enabled = true) }
    }

    @Test
    fun storeRejectsNewSetsWithPartsThatDoNotAddUp() = runTest {
        val store = SharedStateStore(MemoryPersistence(), seedExercises = listOf(exercise(true)))
        val sessionId = store.startWorkout(name = "Prime")
        val before = store.snapshot()

        assertFailsWith<IllegalArgumentException> {
            store.addSet(newSet(sessionId, weightKg = 55.0).withLoadParts(LoadParts(20.0, 20.0, 10.0)))
        }
        assertFailsWith<IllegalArgumentException> {
            store.addSet(newSet(sessionId, weightKg = 50.0).copy(loadTopKg = 20.0, loadMidKg = 30.0))
        }
        assertEquals(before, store.snapshot())
    }

    @Test
    fun historyCorrectionSetsKeepsOrDropsTheParts() = runTest {
        var now = 1_000L
        val store = SharedStateStore(MemoryPersistence(), seedExercises = listOf(exercise(true)), nowEpochMillis = { now })
        val sessionId = store.startWorkout(name = "Prime")
        val parts = LoadParts(20.0, 20.0, 10.0)
        store.addSet(newSet(sessionId, weightKg = 50.0).withLoadParts(parts))
        now = 2_000L
        store.finishWorkout(sessionId)
        val stored = store.snapshot().workoutSets.single()

        // New parts: taken, the total follows.
        val corrected = LoadParts(25.0, 20.0, 10.0)
        store.updateSet(stored.copy(weightKg = corrected.totalKg).withLoadParts(corrected))
        assertEquals(corrected, store.snapshot().workoutSets.single().loadParts())
        assertEquals(55.0, store.personalRecordValue("MAX_WEIGHT"))

        // A client that edits only the reps and sends no parts keeps them.
        store.updateSet(store.snapshot().workoutSets.single().withLoadParts(null).copy(reps = 12))
        assertEquals(corrected, store.snapshot().workoutSets.single().loadParts())
        assertEquals(12, store.snapshot().workoutSets.single().reps)

        // A changed total from a single weight field (old parts sent along) drops them.
        store.updateSet(store.snapshot().workoutSets.single().copy(weightKg = 60.0))
        assertNull(store.snapshot().workoutSets.single().loadParts())
        assertEquals(60.0, store.snapshot().workoutSets.single().weightKg)

        // New parts that do not add up are rejected and change nothing.
        val before = store.snapshot()
        assertFailsWith<IllegalArgumentException> {
            store.updateSet(before.workoutSets.single().copy(weightKg = 60.0).withLoadParts(LoadParts(10.0, 10.0, 10.0)))
        }
        assertEquals(before, store.snapshot())
    }

    private fun SharedStateStore.personalRecordValue(type: String): Double =
        snapshot().personalRecords.single { it.type == type }.value

    private fun exercise(switchOn: Boolean) = BackupExercise(
        id = 1L,
        name = "Prime Chest Press",
        primaryMuscleGroup = "BRUST",
        secondaryMuscleGroups = "",
        category = "MASCHINE",
        isCustom = true,
        loadDistribution = switchOn,
    )

    private fun newSet(sessionId: Long, weightKg: Double) = BackupWorkoutSet(
        id = 0L,
        sessionId = sessionId,
        exerciseId = 1L,
        setNumber = 1,
        reps = 10,
        weightKg = weightKg,
        setType = NORMAL_SET_TYPE,
        completedAt = 1_000L,
    )

    private fun payload(switchOn: Boolean, parts: LoadParts?) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "1.0",
        exportedAtEpochMillis = 1_000L,
        exercises = listOf(exercise(switchOn)),
        workoutSessions = listOf(
            BackupWorkoutSession(
                id = 10L,
                startTime = 1_000L,
                endTime = 2_000L,
                durationSeconds = 1L,
                name = "Prime",
                notes = "",
            ),
        ),
        workoutSets = listOf(
            BackupWorkoutSet(
                id = 100L,
                sessionId = 10L,
                exerciseId = 1L,
                setNumber = 1,
                reps = 10,
                weightKg = 50.0,
                setType = NORMAL_SET_TYPE,
                completedAt = 1_500L,
            ).withLoadParts(parts),
        ),
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = emptyList(),
    )

    private class MemoryPersistence(var value: String? = null) : SharedStatePersistence {
        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
        }
    }
}
