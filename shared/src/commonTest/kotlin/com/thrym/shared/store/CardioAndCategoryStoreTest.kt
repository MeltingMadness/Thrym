package com.thrym.shared.store

import com.thrym.shared.analytics.SharedReadinessProjection
import com.thrym.shared.analytics.SharedRollingVolume
import com.thrym.shared.analytics.SharedTrainingAnalytics
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.cardio.CardioSetRecord
import com.thrym.shared.deload.DeloadTargetAdjustment
import com.thrym.shared.model.DeloadMode
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Categories and cardio in the store that iOS uses. */
class CardioAndCategoryStoreTest {
    private val steady = CardioBlock(durationSeconds = 1_200, distanceMeters = 3_000.0)
    private val intervals = CardioBlock(distanceMeters = 2_000.0, rounds = 8, workSeconds = 30, restSeconds = 90)
    private val linear = BackupProgressionConfig(scheme = "LINEAR", incrementValue = 2.5, incrementUnit = "METRIC", incrementKg = 2.5)

    @Test
    fun assigningACategoryChangesOnlyTheCategory() = runTest {
        val store = store()
        val first = store.plan("A", category = "Kraft")
        val second = store.plan("B")
        val before = store.snapshot()

        store.setTrainingPlanCategory(second, "  kraft ")

        assertEquals(
            before.copy(trainingPlans = before.trainingPlans.map { if (it.id == second) it.copy(category = "Kraft") else it }),
            store.snapshot(),
        )
        store.setTrainingPlanCategory(second, null)
        assertEquals(before, store.snapshot())
        // The only plan of a category may change its spelling.
        store.setTrainingPlanCategory(first, "KRAFT")
        assertEquals("KRAFT", store.category(first))
        assertFailsWith<IllegalArgumentException> { store.setTrainingPlanCategory(first, "x".repeat(41)) }
        assertFailsWith<IllegalArgumentException> { store.setTrainingPlanCategory(99L, "Kraft") }
    }

    @Test
    fun renamingMergesAndKeepsPlansAndMetaPlansApart() = runTest {
        val store = store()
        val plans = listOf("Reha", "Reha", "Kraft", null).mapIndexed { index, category -> store.plan("P$index", category) }
        val meta = store.saveMetaTrainingPlan(
            BackupMetaTrainingPlan(0L, "M", 0L, category = "Reha"),
            listOf(BackupMetaPlanItem(0L, 0L, plans.first(), 0)),
        )

        store.renameTrainingPlanCategory("Reha", "kraft")
        assertEquals(listOf("Kraft", "Kraft", "Kraft", null), plans.map { store.category(it) })
        assertEquals("Reha", store.snapshot().metaTrainingPlans.single().category)

        val before = store.snapshot().metaTrainingPlans.single()
        store.renameMetaTrainingPlanCategory("reha", "Aufbau")
        store.setMetaTrainingPlanCategory(meta, "Aufbau")
        assertEquals(before.copy(category = "Aufbau"), store.snapshot().metaTrainingPlans.single())
        assertEquals(1, store.snapshot().metaPlanItems.size)
    }

    @Test
    fun aCardioExerciseInAPlanHasNeitherWeightNorProgression() = runTest {
        val store = store()
        val targets = CardioPlan.setTargets(CardioPlanTarget(2, intervals))
        store.plan("Mix", rows = listOf(
            BackupPlanExercise(0L, 0L, BENCH, 0, null, 3, 8, 60.0, progression = linear),
            BackupPlanExercise(0L, 0L, RUN, 1, null, 5, 12, 40.0, progression = linear, setTargets = targets),
            BackupPlanExercise(0L, 0L, ROW, 2, null, 3, 12, 40.0),
            // Swapped in the editor: the targets still belong to the other kind.
            BackupPlanExercise(0L, 0L, RUN, 3, null, 1, 8, 60.0, setTargets = listOf(PlannedSet(reps = 8, weightKg = 60.0))),
            BackupPlanExercise(0L, 0L, BENCH, 4, null, 2, 8, 60.0, setTargets = targets),
        ))

        val (bench, run, rowing, swapped, swappedBack) = store.snapshot().planExercises
        assertEquals("LINEAR", bench.progression.scheme)
        assertEquals(targets, run.setTargets)
        listOf(run to 2, rowing to 3, swapped to 1).forEach { (exercise, blocks) ->
            assertEquals(blocks, exercise.targetSets)
            assertEquals(1, exercise.targetReps)
            assertEquals(0.0, exercise.targetWeightKg)
            assertEquals(BackupProgressionConfig(), exercise.progression)
        }
        assertEquals(emptyList(), swapped.setTargets)
        assertEquals(emptyList(), swappedBack.setTargets)
        assertEquals(emptyList(), BackupPayloadValidator.validate(store.snapshot(), CURRENT_BACKUP_SCHEMA_VERSION).errors)
    }

    @Test
    fun cardioSetsKeepTheirValuesAndThePlanKeepsItsTarget() = runTest {
        val store = store()
        val targets = CardioPlan.setTargets(CardioPlanTarget(1, CardioBlock(durationSeconds = 1_800)))
        val plan = store.plan("Mix", rows = listOf(
            row(BENCH, PlannedSet(reps = 8, weightKg = 60.0)),
            BackupPlanExercise(0L, 0L, RUN, 1, null, 1, 1, 0.0, setTargets = targets),
        ))
        val session = store.startWorkout("Mix", plan)
        val (benchTarget, runTarget) = store.snapshot().workoutPlanTargets
        assertEquals(targets, runTarget.setTargets)
        DeloadMode.entries.forEach { assertEquals(runTarget, DeloadTargetAdjustment.apply(runTarget, it)) }

        val id = store.addSet(cardioSet(session, RUN, steady).copy(rpe = 7.5, planTargetSnapshotId = runTarget.id))
        store.addSet(strengthSet(session, 6).copy(planTargetSnapshotId = benchTarget.id))
        assertEquals(steady, store.snapshot().workoutSets.single { it.id == id }.cardio)
        store.updateSet(store.snapshot().workoutSets.single { it.id == id }.copy(cardio = intervals))
        assertEquals(emptyList(), CardioFigures.recordedSets(store.snapshot(), 9_000L, "UTC"), "The workout is still running")
        store.finishWorkout(session)
        store.applyPerformedSetTargets(session)
        assertEquals(
            listOf(CardioSetRecord(id, session, RUN, completedAt = 2_000L, epochDay = 0L, block = intervals)),
            CardioFigures.recordedSets(store.snapshot(), 9_000L, "UTC"),
        )

        val stored = store.snapshot().workoutSets.single { it.id == id }
        assertEquals(intervals, stored.cardio)
        assertEquals(7.5, stored.rpe)
        assertEquals(listOf(6, 1), store.snapshot().planExercises.map { it.setTargets.single().reps })
        assertEquals(targets, store.snapshot().planExercises.last().setTargets)
    }

    @Test
    fun onlyAStrengthSetChangedInTheHistoryMakesSuggestionsStale() = runTest {
        val store = store()
        val plan = store.plan("Gemischt", rows = listOf(
            BackupPlanExercise(0L, 0L, BENCH, 0, null, 1, 5, 60.0, progression = linear),
            BackupPlanExercise(0L, 0L, RUN, 1, null, 1, 1, 0.0),
        ))
        val session = store.startWorkout("Gemischt", plan)
        val (bench, run) = store.snapshot().workoutPlanTargets.sortedBy { it.orderIndex }
        val strength = store.addSet(strengthSet(session, 5).copy(planTargetSnapshotId = bench.id))
        val cardio = store.addSet(cardioSet(session, RUN, steady).copy(planTargetSnapshotId = run.id))
        store.finishWorkout(session)
        ProgressionLifecycle(store, nowEpochMillis = { 3_000L }).generateForFinishedSession(session)
        val status = { store.snapshot().progressionSuggestions.single().status }
        assertEquals("PENDING", status())

        store.updateSet(store.snapshot().workoutSets.single { it.id == cardio }.copy(cardio = intervals))
        assertEquals(intervals, store.snapshot().workoutSets.single { it.id == cardio }.cardio)
        assertEquals("PENDING", status())
        store.deleteSet(cardio)
        assertEquals(listOf(strength), store.snapshot().workoutSets.map { it.id })
        assertEquals("PENDING", status())

        store.updateSet(store.snapshot().workoutSets.single().copy(weightKg = 55.0))
        assertEquals("STALE", status())
    }

    /** One store trains with cardio, the other without; everything about strength must be the same. */
    @Test
    fun cardioShowsUpInNoStrengthFigure() = runTest {
        val rows = listOf(
            BackupPlanExercise(0L, 0L, BENCH, 0, null, 1, 5, 60.0, progression = linear),
            BackupPlanExercise(0L, 0L, RUN, 1, null, 1, 1, 0.0, setTargets = CardioPlan.setTargets(CardioPlanTarget(1, steady))),
        )
        val (without, with) = listOf(false, true).map { cardio ->
            var now = 0L
            val store = store { now }
            val plan = store.plan("Mix", rows = rows)
            repeat(10) { week ->
                now = (week * 7 + 1) * DAY
                val session = store.startWorkout("Mix", plan)
                val (bench, run) = store.snapshot().workoutPlanTargets.filter { it.sessionId == session }
                store.addSet(strengthSet(session, 5 + week % 3, now).copy(planTargetSnapshotId = bench.id))
                if (cardio) {
                    store.addSet(cardioSet(session, RUN, steady, now).copy(planTargetSnapshotId = run.id))
                    store.addSet(cardioSet(session, ROW, intervals, now))
                }
                now += 3_600_000L
                store.finishWorkout(session)
                ProgressionLifecycle(store, nowEpochMillis = { now }).generateForFinishedSession(session)
            }
            store.snapshot()
        }
        val now = 68 * DAY

        assertEquals(20, with.workoutSets.size - without.workoutSets.size)
        assertTrue(without.personalRecords.isNotEmpty() && without.progressionSuggestions.isNotEmpty())
        assertEquals(without.personalRecords, with.personalRecords)
        assertTrue(with.progressionSuggestions.none { it.exerciseId != BENCH })
        assertEquals(without.progressionSuggestions.size, with.progressionSuggestions.size)
        // The set ids differ between the two stores, so the figures compare the same one without its cardio sets.
        val strengthOnly = with.copy(workoutSets = with.workoutSets.filter { it.cardio == null })
        listOf(
            { payload: BackupPayloadV1 -> SharedTrainingAnalytics.summarize(payload, now, "UTC") },
            { payload -> SharedRollingVolume.compute(payload, now, "UTC") },
            { payload -> SharedReadinessProjection.assess(payload, now, "UTC") },
        ).forEach { figure -> assertEquals<Any>(figure(strengthOnly), figure(with)) }
    }

    private suspend fun SharedStateStore.plan(name: String, category: String? = null, rows: List<BackupPlanExercise> = emptyList()) =
        saveTrainingPlan(BackupTrainingPlan(0L, name, 0L, category = category), rows)

    private fun SharedStateStore.category(planId: Long) = snapshot().trainingPlans.single { it.id == planId }.category

    private fun row(exerciseId: Long, set: PlannedSet) =
        BackupPlanExercise(0L, 0L, exerciseId, 0, null, 1, set.reps, set.weightKg, setTargets = listOf(set))

    private fun strengthSet(sessionId: Long, reps: Int, at: Long = 2_000L) =
        BackupWorkoutSet(0L, sessionId, BENCH, 1, reps, 60.0, NORMAL_SET_TYPE, at)

    private fun cardioSet(sessionId: Long, exerciseId: Long, block: CardioBlock, at: Long = 2_000L) =
        BackupWorkoutSet(0L, sessionId, exerciseId, 1, 0, 0.0, NORMAL_SET_TYPE, at, cardio = block)

    private fun store(now: () -> Long = { 1_000L }): SharedStateStore {
        var written: String? = null
        return SharedStateStore(
            object : SharedStatePersistence {
                override fun read(): String? = written
                override fun writeAtomically(serialized: String) { written = serialized }
            },
            seedExercises = listOf(
                BackupExercise(BENCH, "Testbank", "BRUST", "TRIZEPS", "LANGHANTEL", isCustom = true),
                BackupExercise(RUN, "Testlauf", "QUADRIZEPS", "WADEN", "CARDIO", isCustom = true),
                BackupExercise(ROW, "Testrudern", "RUECKEN", "BIZEPS", "CARDIO", isCustom = true),
            ),
            nowEpochMillis = now,
        )
    }

    private companion object {
        const val BENCH = 1_001L
        const val RUN = 1_002L
        const val ROW = 1_003L
        const val DAY = 86_400_000L
    }
}
