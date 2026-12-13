package com.thrym.shared.backup

import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Support is stored as a negative weight; backups, validation and records must carry it. */
class AssistedSetBackupTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    // region Round trip and validation

    @Test
    fun supportInSetsAndPlansSurvivesExportAndImport() = runTest {
        val source = payload(
            sets = listOf(set(1L, 1L, -20.0, 8), set(2L, 1L, -17.5, 6)),
            planTargetKg = -15.0,
        )
        val validation = BackupPayloadValidator.validate(source, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(validation.isValid, validation.errors.joinToString())
        assertEquals(source, json.decodeFromString<BackupPayloadV1>(json.encodeToString(source)))

        val first = SharedStateStore(MemoryPersistence())
        first.importJson(json.encodeToString(source))
        val second = SharedStateStore(MemoryPersistence())
        val imported = second.importJson(first.exportJson())

        assertEquals("ASSISTIERT", imported.exercises.single { it.id == PULL_UP }.category)
        assertEquals(source.workoutSets, imported.workoutSets)
        assertEquals(source.planExercises, imported.planExercises)
        assertEquals(source.workoutPlanTargets, imported.workoutPlanTargets)
    }

    @Test
    fun aPlanTargetOutOfRangeIsRejected() {
        listOf(-1_000.5, Double.NaN, Double.NEGATIVE_INFINITY).forEach { weightKg ->
            val result = BackupPayloadValidator.validate(payload(planTargetKg = weightKg), CURRENT_BACKUP_SCHEMA_VERSION)
            assertFalse(result.isValid, "$weightKg")
            assertTrue(result.errors.any { "target weight is out of range" in it }, result.errors.joinToString())
        }
    }

    @Test
    fun theStoreTakesSupportButNoBrokenWeight() = runTest {
        val store = SharedStateStore(MemoryPersistence())
        store.importJson(json.encodeToString(payload(sets = listOf(set(1L, 1L, -20.0, 8)))))
        val logged = store.snapshot().workoutSets.single()

        store.updateSet(logged.copy(weightKg = -10.0))

        assertEquals(-10.0, store.snapshot().workoutSets.single().weightKg)
        assertEquals(
            mapOf("MAX_WEIGHT" to -10.0, "MAX_REPS" to 8.0),
            store.snapshot().personalRecords.associate { it.type to it.value },
        )
        assertFailsWith<IllegalArgumentException> { store.updateSet(logged.copy(weightKg = -1_000.5)) }
        assertEquals(-10.0, store.snapshot().workoutSets.single().weightKg)
    }

    // endregion

    // region PersonalRecordRebuilder

    @Test
    fun theLeastSupportIsTheWeightRecord() {
        val records = recordsOf(set(1L, 1L, -20.0, 8), set(2L, 1L, -10.0, 4), set(3L, 2L, -15.0, 6))

        // No e1RM and no volume: support is no load.
        assertEquals(mapOf("MAX_WEIGHT" to -10.0, "MAX_REPS" to 8.0), records.mapValues { it.value.value })
        assertEquals(2L, records.getValue("MAX_WEIGHT").achievedAt)
    }

    @Test
    fun noSupportBeatsSupportAndIsStoredAsZero() {
        val records = recordsOf(set(1L, 1L, -20.0, 8), set(2L, 2L, 0.0, 3))

        assertEquals(0.0, records.getValue("MAX_WEIGHT").value)
        assertEquals(setOf("MAX_WEIGHT", "MAX_REPS"), records.keys)
    }

    @Test
    fun plainBodyweightStillHasNoWeightRecord() {
        assertEquals(setOf("MAX_REPS"), recordsOf(set(1L, 1L, 0.0, 8)).keys)
        // A warm-up with support does not make the exercise an assisted one either.
        val warmup = set(1L, 1L, -20.0, 8).copy(setType = WARMUP_SET_TYPE)
        assertEquals(setOf("MAX_REPS"), recordsOf(warmup, set(2L, 1L, 0.0, 5)).keys)
    }

    @Test
    fun supportTakesNothingFromTheVolumeOfLoadedSets() {
        val records = recordsOf(set(1L, 1L, 10.0, 5), set(2L, 1L, -20.0, 10))

        assertEquals(10.0, records.getValue("MAX_WEIGHT").value)
        assertEquals(50.0, records.getValue("MAX_VOLUME").value)
        assertEquals(10.0 * (1.0 + 5 / 30.0), records.getValue("MAX_E1RM").value, 1e-9)
    }

    private fun recordsOf(vararg sets: BackupWorkoutSet): Map<String, BackupPersonalRecord> =
        PersonalRecordRebuilder.rebuild(payload(sets = sets.toList()), setOf(PULL_UP))
            .personalRecords.associateBy { it.type }

    // endregion

    private fun set(id: Long, sessionId: Long, weightKg: Double, reps: Int) = BackupWorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = PULL_UP,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = NORMAL_SET_TYPE,
        completedAt = id,
    )

    private fun payload(sets: List<BackupWorkoutSet> = emptyList(), planTargetKg: Double = -20.0) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "1.0",
        exportedAtEpochMillis = 0L,
        exercises = listOf(
            BackupExercise(PULL_UP, "Klimmzug (assistiert)", "RUECKEN", "BIZEPS", "ASSISTIERT", isCustom = false),
        ),
        workoutSessions = listOf(1L, 2L).map { id ->
            BackupWorkoutSession(id, startTime = 0L, endTime = 100L, durationSeconds = 1L, name = "Zug", notes = "", planId = 5L)
        },
        workoutSets = sets,
        trainingPlans = listOf(BackupTrainingPlan(id = 5L, name = "Zug", createdAt = 0L)),
        planExercises = listOf(
            BackupPlanExercise(
                id = 15L,
                planId = 5L,
                exerciseId = PULL_UP,
                orderIndex = 0,
                targetSets = 2,
                targetReps = 8,
                targetWeightKg = planTargetKg,
                setTargets = listOf(PlannedSet(reps = 8, weightKg = planTargetKg), PlannedSet(reps = 6, weightKg = planTargetKg)),
            ),
        ),
        personalRecords = emptyList(),
        workoutPlanTargets = listOf(
            BackupWorkoutPlanTarget(
                id = 30L,
                sessionId = 1L,
                planId = 5L,
                exerciseId = PULL_UP,
                orderIndex = 0,
                target = BackupProgressionTarget(sets = 2, reps = 8, weightKg = planTargetKg),
                progression = BackupProgressionConfig(),
            ),
        ),
    )

    private class MemoryPersistence(var value: String? = null) : SharedStatePersistence {
        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
        }
    }

    private companion object {
        const val PULL_UP = 82L
    }
}
