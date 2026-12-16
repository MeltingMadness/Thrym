package com.thrym.shared.backup

import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Schema 19: Übung im Training ersetzen und Alternativen im Plan. */
class ExerciseSwapBackupTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    @Test
    fun exerciseSwapCameWithSchemaNineteen() {
        assertEquals(19, EXERCISE_SWAP_BACKUP_SCHEMA_VERSION)
        assertEquals(EXERCISE_SWAP_BACKUP_SCHEMA_VERSION, CURRENT_BACKUP_SCHEMA_VERSION)
    }

    @Test
    fun unusedFieldsStayOutOfTheJson() {
        val plain = json.encodeToString(base())
        NEW_KEYS.forEach { assertFalse("\"$it\"" in plain, it) }

        val used = json.encodeToString(swapped())
        NEW_KEYS.forEach { assertTrue("\"$it\"" in used, it) }
        assertFalse("\"excludedFromExerciseHistory\":false" in used)
    }

    @Test
    fun allNewFieldsRoundTripThroughImportAndExport() = runTest {
        val source = swapped()
        assertEquals(emptyList(), errors(source))
        val store = store()

        store.importJson(json.encodeToString(source))
        val exported = json.decodeFromString<BackupPayloadV1>(store.exportJson())

        assertEquals(source.planExercises, exported.planExercises)
        assertEquals(source.workoutPlanTargets, exported.workoutPlanTargets)
        assertEquals(source.workoutSets, exported.workoutSets)
    }

    @Test
    fun olderSchemasRejectEveryNewField() {
        val cases = listOf(
            "exercise history exclusions" to base().copy(
                workoutSessions = listOf(session()),
                workoutPlanTargets = listOf(target()),
                workoutSets = listOf(benchSet()),
            ),
            "exercise replacements" to base().copy(
                workoutSessions = listOf(session()),
                workoutPlanTargets = listOf(target(replacementExerciseId = BENCH, replacementCountsForHistory = true)),
            ),
            "exercise alternatives" to base().copy(
                planExercises = base().planExercises.map { it.copy(alternativeExerciseIds = listOf(BENCH)) },
            ),
            "exercise alternatives" to base().copy(
                workoutSessions = listOf(session()),
                workoutPlanTargets = listOf(target(alternativeExerciseIds = listOf(CURL))),
            ),
        )
        cases.forEach { (text, payload) ->
            assertEquals(emptyList(), errors(payload), text)
            assertTrue(errors(payload.copy(schemaVersion = 18)).any { text in it }, text)
        }
        assertEquals(emptyList(), errors(base().copy(schemaVersion = 18)))
    }

    @Test
    fun schemaEighteenStateIsLiftedToNineteenWithoutNewKeys() {
        val old = json.encodeToString(
            base().copy(
                schemaVersion = 18,
                workoutSessions = listOf(session()),
                workoutPlanTargets = listOf(target()),
                workoutSets = listOf(squatSet()),
            ),
        )
        val persistence = MemoryPersistence(old)

        val store = SharedStateStore(persistence, seedExercises = base().exercises, nowEpochMillis = { 5_000L })

        val written = requireNotNull(persistence.value)
        assertTrue("\"schemaVersion\":19" in written)
        NEW_KEYS.forEach { assertFalse("\"$it\"" in written, it) }
        assertEquals(store.snapshot(), SharedStateStore.decodeAndUpgradeForPreview(written))
    }

    @Test
    fun schemaEighteenFileWithANewFieldIsRefused() {
        val smuggled = json.encodeToString(
            base().copy(
                schemaVersion = 18,
                planExercises = base().planExercises.map { it.copy(alternativeExerciseIds = listOf(BENCH)) },
            ),
        )

        val error = assertFailsWith<IllegalArgumentException> { SharedStateStore.decodeAndUpgradeForPreview(smuggled) }
        assertTrue("exercise alternatives" in error.message.orEmpty(), error.message)
    }

    private fun errors(payload: BackupPayloadV1) =
        BackupPayloadValidator.validate(payload, CURRENT_BACKUP_SCHEMA_VERSION).errors

    private fun store(): SharedStateStore =
        SharedStateStore(MemoryPersistence(), seedExercises = base().exercises, nowEpochMillis = { 5_000L })

    private fun exercise(id: Long, name: String, category: String = "LANGHANTEL") =
        BackupExercise(id, name, "QUADRIZEPS", "GLUTEUS", category, isCustom = true)

    private fun session(id: Long = 1L) = BackupWorkoutSession(id, 1_000L, 2_000L, 1L, "Tag 1", "", planId = 1L)

    private fun target(
        id: Long = 1L,
        sessionId: Long = 1L,
        replacementExerciseId: Long? = null,
        replacementCountsForHistory: Boolean? = null,
        alternativeExerciseIds: List<Long> = emptyList(),
    ) = BackupWorkoutPlanTarget(
        id, sessionId, 1L, SQUAT, 0, null, BackupProgressionTarget(3, 5, 100.0), BackupProgressionConfig(),
        replacementExerciseId = replacementExerciseId,
        replacementCountsForHistory = replacementCountsForHistory,
        alternativeExerciseIds = alternativeExerciseIds,
    )

    /** A's set before the swap, linked to the target snapshot. */
    private fun squatSet() = BackupWorkoutSet(
        1L, 1L, SQUAT, 1, 5, 100.0, NORMAL_SET_TYPE, 1_500L, planTargetSnapshotId = 1L,
    )

    /** B's free set after the swap, kept apart from B's history. */
    private fun benchSet() = BackupWorkoutSet(
        2L, 1L, BENCH, 1, 8, 80.0, NORMAL_SET_TYPE, 1_600L, excludedFromExerciseHistory = true,
    )

    private fun base() = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0L,
        exercises = listOf(
            exercise(SQUAT, "Testbeuge"),
            exercise(BENCH, "Testbank"),
            exercise(ROW, "Testrudern", category = "CARDIO"),
            exercise(CURL, "Testcurl"),
        ),
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = listOf(BackupTrainingPlan(1L, "Tag 1", 1_000L)),
        planExercises = listOf(BackupPlanExercise(1L, 1L, SQUAT, 0, null, 3, 5, 100.0)),
        personalRecords = emptyList(),
    )

    /** Every schema 19 field in use: squat was swapped for bench, which does not count for its history. */
    private fun swapped(): BackupPayloadV1 {
        val base = base()
        return base.copy(
            planExercises = base.planExercises.map { it.copy(alternativeExerciseIds = listOf(BENCH, CURL)) },
            workoutSessions = listOf(session()),
            workoutPlanTargets = listOf(
                target(
                    replacementExerciseId = BENCH,
                    replacementCountsForHistory = false,
                    alternativeExerciseIds = listOf(BENCH, CURL),
                ),
            ),
            workoutSets = listOf(squatSet(), benchSet()),
        )
    }

    private class MemoryPersistence(var value: String? = null) : SharedStatePersistence {
        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            value = serialized
        }
    }

    private companion object {
        const val SQUAT = 1L
        const val BENCH = 2L
        const val ROW = 3L
        const val CURL = 4L
        val NEW_KEYS = listOf(
            "excludedFromExerciseHistory", "replacementExerciseId", "replacementCountsForHistory", "alternativeExerciseIds",
        )
    }
}
