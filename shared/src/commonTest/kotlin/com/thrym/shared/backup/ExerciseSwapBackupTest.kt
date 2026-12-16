package com.thrym.shared.backup

import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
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

    @Test
    fun validatorAcceptsValidSwapData() {
        assertEquals(emptyList(), errors(swapped()))
        // After "back to A": B's excluded free sets stay without an active replacement.
        assertEquals(
            emptyList(),
            errors(swapped().withTarget { it.copy(replacementExerciseId = null, replacementCountsForHistory = null) }),
        )
        // The same replacement in a second session is allowed.
        val twoSessions = swapped().let { p ->
            p.copy(
                workoutSessions = p.workoutSessions + session(2L).copy(startTime = 3_000L, endTime = 4_000L),
                workoutPlanTargets = p.workoutPlanTargets + target(
                    id = 2L, sessionId = 2L, replacementExerciseId = BENCH, replacementCountsForHistory = true,
                ),
            )
        }
        assertEquals(emptyList(), errors(twoSessions))
        // An archived alternative is allowed.
        assertEquals(
            emptyList(),
            errors(swapped().copy(exercises = swapped().exercises.map { if (it.id == CURL) it.copy(isArchived = true) else it })),
        )
        // No upper limit: 30 alternatives.
        val many = (10L..39L).toList()
        val thirty = swapped().let { p ->
            p.copy(
                exercises = p.exercises + many.map { exercise(it, "Test $it") },
                planExercises = p.planExercises.map { it.copy(alternativeExerciseIds = many) },
                workoutPlanTargets = p.workoutPlanTargets.map { it.copy(alternativeExerciseIds = many) },
            )
        }
        assertEquals(emptyList(), errors(thirty))
    }

    @Test
    fun validatorRejectsBrokenSwapData() {
        val swapped = swapped()
        fun broken(text: String, change: (BackupPayloadV1) -> BackupPayloadV1) =
            assertTrue(errors(change(swapped)).any { text in it }, "$text: ${errors(change(swapped))}")

        broken("cannot be excluded from exercise history") { p ->
            p.copy(workoutSets = p.workoutSets.map { if (it.id == 1L) it.copy(excludedFromExerciseHistory = true) else it })
        }
        broken("incomplete replacement") { it.withTarget { t -> t.copy(replacementCountsForHistory = null) } }
        broken("incomplete replacement") { it.withTarget { t -> t.copy(replacementExerciseId = null) } }
        broken("replaced by its own exercise") { it.withTarget { t -> t.copy(replacementExerciseId = SQUAT) } }
        broken("missing replacement exercise 99") { it.withTarget { t -> t.copy(replacementExerciseId = 99L) } }
        broken("replaced by exercise 3 of another kind") { it.withTarget { t -> t.copy(replacementExerciseId = ROW) } }
        broken("duplicate workout plan target session/replacement") { p ->
            p.copy(
                workoutPlanTargets = p.workoutPlanTargets + p.workoutPlanTargets.single().copy(
                    id = 2L, exerciseId = CURL, orderIndex = 1, alternativeExerciseIds = emptyList(),
                    replacementCountsForHistory = true,
                ),
            )
        }
        // The same rules for plan exercises and workout targets.
        listOf<(BackupPayloadV1, List<Long>) -> BackupPayloadV1>(
            { p, ids -> p.copy(planExercises = p.planExercises.map { it.copy(alternativeExerciseIds = ids) }) },
            { p, ids -> p.withTarget { it.copy(alternativeExerciseIds = ids) } },
        ).forEach { withAlternatives ->
            broken("twice as an alternative") { withAlternatives(it, listOf(BENCH, BENCH)) }
            broken("its own exercise as an alternative") { withAlternatives(it, listOf(SQUAT)) }
            broken("missing alternative exercise 99") { withAlternatives(it, listOf(99L)) }
            broken("alternative exercise 3 of another kind") { withAlternatives(it, listOf(ROW)) }
        }
        // The other way round: a strength exercise is of another kind for a cardio exercise.
        broken("alternative exercise 1 of another kind") { p ->
            p.copy(
                planExercises = p.planExercises + BackupPlanExercise(
                    2L, 1L, ROW, 1, null, 1, 1, 0.0,
                    setTargets = listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 600))),
                    alternativeExerciseIds = listOf(SQUAT),
                ),
            )
        }
    }

    @Test
    fun excludedSetsCountNeitherForExerciseHistoryNorForRecords() {
        val excluded = swapped().workoutSets.single { it.id == 2L }
        assertFalse(excluded.countsForExerciseHistory())
        assertFalse(excluded.countsForPersonalRecords())
        assertTrue(excluded.copy(excludedFromExerciseHistory = false).countsForPersonalRecords())

        val rebuilt = PersonalRecordRebuilder.rebuild(swapped(), setOf(SQUAT, BENCH)).personalRecords
        assertTrue(rebuilt.none { it.exerciseId == BENCH })
        assertEquals(100.0, rebuilt.single { it.exerciseId == SQUAT && it.type == "MAX_WEIGHT" }.value)

        val counted = swapped().let { p -> p.copy(workoutSets = p.workoutSets.map { it.copy(excludedFromExerciseHistory = false) }) }
        assertEquals(
            80.0,
            PersonalRecordRebuilder.rebuild(counted, setOf(BENCH)).personalRecords
                .single { it.exerciseId == BENCH && it.type == "MAX_WEIGHT" }.value,
        )
    }

    @Test
    fun onlyExcludedSetsLeaveNoRecord() {
        val onlyExcluded = swapped().let { p -> p.copy(workoutSets = p.workoutSets.filter { it.id == 2L }) }

        assertTrue(PersonalRecordRebuilder.rebuild(onlyExcluded, setOf(BENCH)).personalRecords.none { it.exerciseId == BENCH })
    }

    @Test
    fun legacyRepairLooksOnlyAtCountedSets() {
        val single = benchSet().copy(reps = 1, weightKg = 100.0)
        val legacy = BackupPersonalRecord(7L, BENCH, "MAX_E1RM", 100.0 * (1 + 1 / 30.0), 1_000L)
        val p = swapped().copy(workoutSets = listOf(single), personalRecords = listOf(legacy))

        assertSame(p, p.repairLegacySingleRepE1rm())
        // The same set counted would be repaired to the weight of the single.
        val counted = p.copy(workoutSets = listOf(single.copy(excludedFromExerciseHistory = false)))
        assertEquals(100.0, counted.repairLegacySingleRepE1rm().personalRecords.single().value)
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

    private fun BackupPayloadV1.withTarget(change: (BackupWorkoutPlanTarget) -> BackupWorkoutPlanTarget) =
        copy(workoutPlanTargets = workoutPlanTargets.map { if (it.id == 1L) change(it) else it })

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
