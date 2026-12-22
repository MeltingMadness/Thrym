package com.thrym.shared.backup

import com.thrym.shared.analytics.SharedReadinessProjection
import com.thrym.shared.analytics.SharedTrainingAnalytics
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.store.NEWER_SCHEMA_MESSAGE
import com.thrym.shared.store.CARDIO_CATEGORY_LOCKED_MESSAGE
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.isLogged
import com.thrym.shared.workout.isStrengthSet
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schema 18: training maxes, program weeks, plan categories and cardio. */
class TrainingMaxSchemaTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    private val wave = listOf(
        PlannedSet(reps = 5, percent = 85.0, amrap = true, week = 1),
        PlannedSet(reps = 3, percent = 90.0, amrap = true, week = 2),
        PlannedSet(reps = 5, percent = 65.0, percentOfExerciseId = BENCH),
    )
    private val cycle = BackupProgressionConfig(
        scheme = "TM_CYCLE", incrementValue = 5.0, incrementUnit = "METRIC", incrementKg = 5.0,
    )

    @Test
    fun trainingMaxCameWithSchemaEighteen() {
        assertEquals(18, TRAINING_MAX_BACKUP_SCHEMA_VERSION)
        assertTrue(CURRENT_BACKUP_SCHEMA_VERSION >= TRAINING_MAX_BACKUP_SCHEMA_VERSION)
    }

    @Test
    fun allNewFieldsRoundTripThroughImportAndExport() = runTest {
        val source = full()
        assertEquals(emptyList(), errors(source))
        val store = store()

        store.importJson(json.encodeToString(source))
        val exported = json.decodeFromString<BackupPayloadV1>(store.exportJson())

        assertEquals(source.trainingMaxes, exported.trainingMaxes)
        assertEquals(source.metaTrainingPlans, exported.metaTrainingPlans)
        assertEquals(source.trainingPlans, exported.trainingPlans)
        assertEquals(source.planExercises, exported.planExercises)
        assertEquals(source.workoutPlanTargets, exported.workoutPlanTargets)
        assertEquals(source.workoutSets, exported.workoutSets)
        assertEquals("CARDIO", exported.exercises.single { it.id == ROW }.category)
    }

    @Test
    fun unusedFieldsStayOutOfTheJson() {
        val encoded = json.encodeToString(base())

        NEW_KEYS.forEach { key -> assertFalse("\"$key\"" in encoded, key) }
        assertEquals("""[{"kind":"NORMAL","reps":10,"weightKg":0.0}]""", PlannedSets.encode(listOf(PlannedSet())))
    }

    @Test
    fun olderSchemasRejectEveryNewField() {
        val base = base()
        val cases = mapOf(
            "training maxes" to base.copy(trainingMaxes = full().trainingMaxes),
            "percentages" to base.withTargets(listOf(PlannedSet(reps = 5, percent = 85.0)), BackupProgressionConfig()),
            "training max progressions" to base.withTargets(wave, cycle),
            "program weeks" to base.copy(metaTrainingPlans = base.metaTrainingPlans.map { it.copy(programWeek = 2) }),
            "plan categories" to base.copy(trainingPlans = base.trainingPlans.map { it.copy(category = "Kraft") }),
            "cardio" to base.copy(exercises = base.exercises.map { if (it.id == ROW) it.copy(category = "CARDIO") else it }),
        )
        cases.forEach { (text, payload) ->
            assertEquals(emptyList(), errors(payload), text)
            assertTrue(errors(payload.copy(schemaVersion = 17)).any { text in it }, text)
        }
        assertEquals(emptyList(), errors(base.copy(schemaVersion = 17)))
    }

    @Test
    fun planTargetsFollowTheRules() {
        fun ok(sets: List<PlannedSet>) = PlannedSets.valid(sets)
        val percent = PlannedSet(reps = 5, percent = 85.0)

        assertTrue(ok(listOf(percent)))
        listOf(5.0, 62.5, 150.0).forEach { assertTrue(ok(listOf(percent.copy(percent = it))), "$it") }
        listOf(4.5, 62.3, 150.5, Double.NaN).forEach { assertFalse(ok(listOf(percent.copy(percent = it))), "$it") }
        assertFalse(ok(listOf(percent.copy(weightKg = 80.0))))
        assertFalse(ok(listOf(percent.copy(trainingMaxKg = 100.0))))
        assertFalse(ok(listOf(PlannedSet(percentOfExerciseId = BENCH))))
        assertFalse(ok(listOf(PlannedSet(), PlannedSet(kind = "WARMUP", amrap = true))))
        assertTrue(ok(listOf(PlannedSet(amrap = true, weightKg = 20.0))))
        // Weeks: from 1 without a gap, at most 12, a work set in each.
        assertTrue(ok((1..12).map { percent.copy(week = it) }))
        assertFalse(ok((1..13).map { percent.copy(week = it) }))
        assertFalse(ok(listOf(percent.copy(week = 1), percent.copy(week = 3))))
        assertFalse(ok(listOf(percent.copy(week = 2))))
        assertFalse(ok(listOf(percent.copy(week = 1), PlannedSet(kind = "WARMUP", week = 2))))
        assertTrue(ok(listOf(percent, PlannedSet(kind = "WARMUP", week = 1))))
        // Cardio.
        assertTrue(ok(listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 1_200)))))
        assertFalse(ok(listOf(PlannedSet(reps = 5, cardio = CardioBlock(durationSeconds = 1_200)))))
        assertFalse(ok(listOf(PlannedSet(reps = 1, amrap = true, cardio = CardioBlock(durationSeconds = 1_200)))))
        assertFalse(ok(listOf(PlannedSet(reps = 1, cardio = CardioBlock()))))
    }

    @Test
    fun workoutTargetsCarryOneWeekWithWeightAndTrainingMax() {
        val started = PlannedSet(reps = 5, weightKg = 77.5, percent = 85.0, week = 2, trainingMaxKg = 90.0)

        assertTrue(PlannedSets.validInWorkout(listOf(started, started.copy(week = null))))
        assertFalse(PlannedSets.validInWorkout(listOf(started.copy(trainingMaxKg = null))))
        assertFalse(PlannedSets.validInWorkout(listOf(started.copy(weightKg = 0.0))))
        assertFalse(PlannedSets.validInWorkout(listOf(started.copy(trainingMaxKg = 1_000.5))))
        assertFalse(PlannedSets.validInWorkout(listOf(started, started.copy(week = 1))))
        assertFalse(PlannedSets.validInWorkout(listOf(PlannedSet(weightKg = 50.0, trainingMaxKg = 90.0))))
        // Plans and workouts keep their own form.
        assertFalse(PlannedSets.valid(listOf(started)))
    }

    @Test
    fun cardioNeedsDurationDistanceOrACompleteInterval() {
        assertTrue(CardioBlock(durationSeconds = 86_400).isValid)
        assertTrue(CardioBlock(distanceMeters = 5_000.0).isValid)
        assertTrue(CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 0).isValid)
        assertFalse(CardioBlock().isValid)
        assertFalse(CardioBlock(durationSeconds = 0).isValid)
        assertFalse(CardioBlock(durationSeconds = 86_401).isValid)
        assertFalse(CardioBlock(distanceMeters = 0.0).isValid)
        assertFalse(CardioBlock(durationSeconds = 600, rounds = 8).isValid)
        assertFalse(CardioBlock(rounds = 8, workSeconds = 30).isValid)
    }

    @Test
    fun validatorRejectsBrokenSchemaEighteenData() {
        val full = full()
        fun broken(text: String, change: (BackupPayloadV1) -> BackupPayloadV1) =
            assertTrue(errors(change(full)).any { text in it }, "$text: ${errors(change(full))}")

        broken("out of range") { p -> p.copy(trainingMaxes = p.trainingMaxes.map { it.copy(valueKg = 1_000.5) }) }
        broken("missing exercise 99") { p -> p.copy(trainingMaxes = p.trainingMaxes.map { it.copy(exerciseId = 99L) }) }
        broken("duplicate training max") { p -> p.copy(trainingMaxes = p.trainingMaxes.map { it.copy(id = 1L) }) }
        broken("invalid category") { p -> p.copy(trainingPlans = p.trainingPlans.map { it.copy(category = " ") }) }
        broken("invalid category") { p -> p.copy(metaTrainingPlans = p.metaTrainingPlans.map { it.copy(category = "x".repeat(41)) }) }
        broken("invalid program position") { p -> p.copy(metaTrainingPlans = p.metaTrainingPlans.map { it.copy(programWeek = 0) }) }
        broken("missing exercise 99") { p -> p.withTargets(listOf(PlannedSet(percent = 50.0), PlannedSet(percent = 50.0, percentOfExerciseId = 99L)), cycle) }
        broken("its own exercise") { p -> p.withTargets(listOf(PlannedSet(percent = 50.0), PlannedSet(percent = 50.0, percentOfExerciseId = SQUAT)), cycle) }
        // A training max scheme needs a percentage of the own training max, other schemes have no set targets.
        broken("Invalid individual set targets") { p -> p.withTargets(listOf(PlannedSet(percent = 50.0, percentOfExerciseId = BENCH)), cycle) }
        broken("Invalid individual set targets") { p -> p.withTargets(emptyList(), cycle) }
        broken("Invalid individual set targets") { p -> p.withTargets(wave, cycle.copy(scheme = "LINEAR")) }
        // The stored number of sets is the one of the first week.
        broken("Invalid individual set targets") { p -> p.withTargets(wave, cycle).let { q -> q.copy(planExercises = q.planExercises.map { it.copy(targetSets = 3) }) } }
        broken("another scheme") { p -> p.withTargets(wave, cycle.copy(minReps = 3, maxReps = 5)) }
        broken("lacks a complete increment") { p -> p.withTargets(wave, BackupProgressionConfig(scheme = "TM_AMRAP")) }
        broken("invalid cardio") { p -> p.copy(workoutSets = p.workoutSets.map { if (it.cardio != null) it.copy(reps = 1) else it }) }
        // A week beyond the program and cardio in a strength exercise are no errors.
        assertEquals(emptyList(), errors(full.copy(metaTrainingPlans = full.metaTrainingPlans.map { it.copy(programWeek = 40) })))
        assertEquals(emptyList(), errors(full.copy(workoutSets = full.workoutSets.map { it.copy(exerciseId = SQUAT, planTargetSnapshotId = null) })))
    }

    @Test
    fun newerBackupGetsAnUnderstandableMessageAndChangesNothing() = runTest {
        val store = store()
        val before = store.snapshot()
        val newer = json.encodeToString(base().copy(schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION + 1)).replaceFirst("{", """{"unknownField":1,""")

        assertEquals(NEWER_SCHEMA_MESSAGE, assertFailsWith<IllegalArgumentException> { store.importJson(newer) }.message)
        assertEquals(
            NEWER_SCHEMA_MESSAGE,
            assertFailsWith<IllegalArgumentException> { SharedStateStore.decodeAndUpgradeForPreview(newer) }.message,
        )
        assertEquals(before, store.snapshot())
        // An unknown field of the own version is still broken data.
        val broken = newer.replace("\"schemaVersion\":${CURRENT_BACKUP_SCHEMA_VERSION + 1}", "\"schemaVersion\":$CURRENT_BACKUP_SCHEMA_VERSION")
        assertEquals("Malformed workout state", assertFailsWith<IllegalArgumentException> { store.importJson(broken) }.message)
    }

    @Test
    fun currentTrainingMaxIsTheLatestThenTheHighestId() {
        val maxes = listOf(max(3L, 100.0, 10L), max(1L, 110.0, 20L), max(2L, 120.0, 20L))

        assertEquals(120.0, maxes.currentTrainingMax(SQUAT)?.valueKg)
        assertNull(maxes.currentTrainingMax(BENCH))
    }

    @Test
    fun savingPlansKeepsCategoryAndProgramPosition() = runTest {
        val store = store()
        store.importJson(json.encodeToString(full()))
        val plan = store.snapshot().trainingPlans.single()
        val meta = store.snapshot().metaTrainingPlans.single()

        store.saveTrainingPlan(plan.copy(name = "Neu"), store.snapshot().planExercises)
        assertEquals(plan.copy(name = "Neu"), store.snapshot().trainingPlans.single())
        assertEquals(full().planExercises, store.snapshot().planExercises)

        // A form that was opened before the last workout must not turn the program back.
        store.saveMetaTrainingPlan(
            BackupMetaTrainingPlan(meta.id, "Umbenannt", createdAt = 0L, category = " Kraft "),
            store.snapshot().metaPlanItems,
        )
        assertEquals(meta.copy(name = "Umbenannt", category = "Kraft"), store.snapshot().metaTrainingPlans.single())

        // After an exercise swap a reference to the own exercise becomes the own training max.
        val swapped = store.snapshot().planExercises.map { if (it.exerciseId == SQUAT) it.copy(exerciseId = BENCH) else it }
        store.saveTrainingPlan(plan, swapped)
        val targets = store.snapshot().planExercises.first { it.orderIndex == 0 }.setTargets
        assertTrue(targets.all { it.percent != null && it.percentOfExerciseId == null })
    }

    @Test
    fun aReferencedExerciseCannotBeDeletedButATrainingMaxAloneDoesNotLockIt() = runTest {
        val store = store()
        store.importJson(json.encodeToString(full().copy(trainingMaxes = listOf(max(1L, 100.0, 5L), max(2L, 60.0, 5L, CURL)))))

        assertFailsWith<IllegalArgumentException> { store.deleteExercise(BENCH) }
        store.deleteExercise(CURL)

        assertEquals(listOf(1L), store.snapshot().trainingMaxes.map { it.id })
        assertTrue(store.snapshot().exercises.none { it.id == CURL })
        store.resetUserData {}
        assertEquals(emptyList(), store.snapshot().trainingMaxes)
    }

    @Test
    fun categoryCannotSwitchBetweenStrengthAndCardioWhileInUse() = runTest {
        val store = store()
        store.importJson(json.encodeToString(full()))
        fun exercise(id: Long) = store.snapshot().exercises.single { it.id == id }

        listOf(ROW to "MASCHINE", SQUAT to "CARDIO", BENCH to "CARDIO").forEach { (id, category) ->
            val error = assertFailsWith<IllegalArgumentException> { store.saveExercise(exercise(id).copy(category = category)) }
            assertEquals(CARDIO_CATEGORY_LOCKED_MESSAGE, error.message)
        }
        store.saveExercise(exercise(SQUAT).copy(category = "MASCHINE"))
        store.saveExercise(exercise(CURL).copy(category = "CARDIO"))
        assertEquals("CARDIO", exercise(CURL).category)
    }

    @Test
    fun cardioSetsAreStoredAndStayCardio() = runTest {
        val store = store()
        store.importJson(json.encodeToString(base()))
        val session = store.startWorkout("Ausdauer")
        val run = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = ROW, setNumber = 1, reps = 0, weightKg = 0.0,
            setType = NORMAL_SET_TYPE, completedAt = 1_000L, cardio = CardioBlock(durationSeconds = 600),
        )

        assertFailsWith<IllegalArgumentException> { store.addSet(run.copy(cardio = CardioBlock())) }
        assertFailsWith<IllegalArgumentException> { store.addSet(run.copy(reps = 5)) }
        assertFailsWith<IllegalArgumentException> { store.addSet(run.copy(setType = WARMUP_SET_TYPE)) }
        val id = store.addSet(run)
        val stored = store.snapshot().workoutSets.single { it.id == id }
        assertFailsWith<IllegalArgumentException> { store.updateSet(stored.copy(cardio = null, reps = 5)) }
        store.updateSet(stored.copy(cardio = CardioBlock(distanceMeters = 2_000.0)))

        assertEquals(CardioBlock(distanceMeters = 2_000.0), store.snapshot().workoutSets.single { it.id == id }.cardio)
        assertTrue(store.snapshot().personalRecords.none { it.exerciseId == ROW })
        assertTrue(stored.isLogged)
        assertFalse(stored.isStrengthSet)
    }

    @Test
    fun cardioCountsNeitherAsMuscleVolumeNorAsMuscleLoadNorInTheFailureRate() {
        val day = 86_400_000L
        val now = 100 * day
        fun sets(session: Int, cardio: Boolean) = BackupWorkoutSet(
            id = session * 10L + if (cardio) 2 else 1, sessionId = session.toLong(), exerciseId = if (cardio) ROW else SQUAT,
            setNumber = 1, reps = if (cardio) 0 else 5, weightKg = if (cardio) 0.0 else 100.0,
            setType = if (cardio) NORMAL_SET_TYPE else FAILURE_SET_TYPE, completedAt = now - session * day,
            cardio = if (cardio) CardioBlock(durationSeconds = 600) else null,
        )
        val strength = base().copy(
            workoutSessions = (1..9).map {
                BackupWorkoutSession(it.toLong(), now - it * day, now - it * day + 1, 1L, "", "")
            },
            workoutSets = (1..9).map { sets(it, cardio = false) },
        )
        val mixed = strength.copy(workoutSets = strength.workoutSets + (1..9).map { sets(it, cardio = true) })
        assertEquals(emptyList(), errors(mixed))

        val expected = SharedTrainingAnalytics.summarize(strength, now, "UTC")
        val actual = SharedTrainingAnalytics.summarize(mixed, now, "UTC")
        assertEquals(1.0, actual.readiness.failureRate)
        assertEquals(expected, actual)
        assertEquals(
            SharedReadinessProjection.assess(strength, now, "UTC"),
            SharedReadinessProjection.assess(mixed, now, "UTC"),
        )
        val affected = setOf(SQUAT, ROW)
        assertEquals(
            PersonalRecordRebuilder.rebuild(strength, affected).personalRecords,
            PersonalRecordRebuilder.rebuild(mixed, affected).personalRecords,
        )
    }

    private fun errors(payload: BackupPayloadV1) =
        BackupPayloadValidator.validate(payload, CURRENT_BACKUP_SCHEMA_VERSION).errors

    private fun store(): SharedStateStore {
        var written: String? = null
        return SharedStateStore(
            object : SharedStatePersistence {
                override fun read(): String? = written
                override fun writeAtomically(serialized: String) { written = serialized }
            },
            seedExercises = base().exercises,
            nowEpochMillis = { 5_000L },
        )
    }

    private fun max(id: Long, valueKg: Double, recordedAt: Long, exerciseId: Long = SQUAT) =
        BackupTrainingMax(id, exerciseId, valueKg, recordedAt)

    private fun exercise(id: Long, name: String) =
        BackupExercise(id, name, "QUADRIZEPS", "GLUTEUS", "LANGHANTEL", isCustom = true)

    private fun BackupPayloadV1.withTargets(sets: List<PlannedSet>, config: BackupProgressionConfig) = copy(
        planExercises = planExercises.map {
            if (it.exerciseId != SQUAT) it else it.copy(
                setTargets = sets, progression = config, targetSets = PlannedSets.planSetCount(sets).coerceAtLeast(1),
            )
        },
    )

    private fun base() = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0L,
        exercises = listOf(
            exercise(SQUAT, "Testbeuge"), exercise(BENCH, "Testbank"), exercise(ROW, "Testrudern"), exercise(CURL, "Testcurl"),
        ),
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = listOf(BackupTrainingPlan(1L, "Tag 1", 1_000L)),
        planExercises = listOf(BackupPlanExercise(1L, 1L, SQUAT, 0, null, 3, 5, 0.0)),
        personalRecords = emptyList(),
        metaTrainingPlans = listOf(BackupMetaTrainingPlan(1L, "Programm", 1_000L)),
        metaPlanItems = listOf(BackupMetaPlanItem(1L, 1L, 1L, 0)),
    )

    /** Every schema 18 field in use. */
    private fun full(): BackupPayloadV1 {
        val base = base().withTargets(wave, cycle)
        val started = listOf(
            PlannedSet(reps = 3, weightKg = 80.0, percent = 90.0, amrap = true, week = 2, trainingMaxKg = 90.0),
            PlannedSet(reps = 5, weightKg = 35.0, percent = 65.0, percentOfExerciseId = BENCH, trainingMaxKg = 55.0),
        )
        return base.copy(
            exercises = base.exercises.map { if (it.id == ROW) it.copy(category = "CARDIO") else it },
            trainingPlans = base.trainingPlans.map { it.copy(category = "Kraft") },
            metaTrainingPlans = listOf(BackupMetaTrainingPlan(1L, "Programm", 1_000L, 4, 2, 3_000L, 2_000L, "Wettkampf")),
            planExercises = base.planExercises + BackupPlanExercise(
                2L, 1L, ROW, 1, null, 1, 1, 0.0,
                setTargets = listOf(PlannedSet(reps = 1, cardio = CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 0))),
            ),
            workoutSessions = listOf(BackupWorkoutSession(1L, 1_000L, 2_000L, 1L, "Tag 1", "", planId = 1L, metaPlanId = 1L)),
            workoutPlanTargets = listOf(
                BackupWorkoutPlanTarget(1L, 1L, 1L, SQUAT, 0, null, BackupProgressionTarget(2, 5, 0.0), cycle, started),
            ),
            workoutSets = listOf(
                BackupWorkoutSet(
                    1L, 1L, ROW, 1, 0, 0.0, NORMAL_SET_TYPE, 1_500L,
                    cardio = CardioBlock(durationSeconds = 1_200, distanceMeters = 4_000.0, rounds = 8, workSeconds = 30, restSeconds = 15),
                ),
            ),
            trainingMaxes = listOf(max(1L, 90.0, 500L), max(2L, 55.0, 500L, BENCH)),
        )
    }

    private companion object {
        const val SQUAT = 1L
        const val BENCH = 2L
        const val ROW = 3L
        const val CURL = 4L
        val NEW_KEYS = listOf(
            "trainingMaxes", "percent", "percentOfExerciseId", "amrap", "week", "trainingMaxKg", "cardio",
            "programCycle", "programWeek", "programWeekStartedAt", "programCycleStartedAt",
        )
    }
}
