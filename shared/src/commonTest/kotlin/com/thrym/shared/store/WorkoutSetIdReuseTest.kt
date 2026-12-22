package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/**
 * Decided progression results keep the ids of their counted sets, even after such a set was
 * deleted. A new set must never get one of these ids, or the state is no longer valid.
 */
class WorkoutSetIdReuseTest {
    private var now = 1_000L

    /** The id of a deleted, counted set must not be given to a new set. */
    @Test
    fun newSetCanBeSavedAfterDeletingTheLastCountedSet() = runTest {
        val store = store()
        val planId = plan(store)
        val first = store.startWorkout("Push", planId)
        val ids = (1..3).map { store.addSet(set(store, first, it)) }
        now = 2_000L
        store.finishWorkout(first)
        ProgressionLifecycle(store) { now }.generateForFinishedSession(first)
        store.deleteSet(ids.last())
        now = 3_000L
        val second = store.startWorkout("Push", planId)

        val error = runCatching { store.addSet(set(store, second, 1)) }.exceptionOrNull()

        assertEquals(null, error?.message)
    }

    /** The same for a free set of another exercise in a workout without a plan. */
    @Test
    fun freeSetCanBeSavedAfterDeletingTheLastCountedSet() = runTest {
        val store = store()
        val planId = plan(store)
        val first = store.startWorkout("Push", planId)
        val ids = (1..3).map { store.addSet(set(store, first, it)) }
        now = 2_000L
        store.finishWorkout(first)
        ProgressionLifecycle(store) { now }.generateForFinishedSession(first)
        store.deleteSet(ids.last())
        now = 3_000L
        val second = store.startWorkout("Frei")

        val errors = (1..2).map {
            runCatching { store.addSet(set(store, second, 1).copy(exerciseId = 2L, planTargetSnapshotId = null)) }
                .exceptionOrNull()?.message
        }

        assertEquals(listOf<String?>(null, null), errors)
    }

    private fun set(store: SharedStateStore, session: Long, number: Int) = BackupWorkoutSet(
        id = 0L, sessionId = session, exerciseId = 1L, setNumber = number, reps = 8, weightKg = 100.0,
        setType = NORMAL_SET_TYPE, completedAt = now,
        planTargetSnapshotId = store.snapshot().workoutPlanTargets.firstOrNull { it.sessionId == session }?.id,
    )

    private suspend fun plan(store: SharedStateStore) = store.saveTrainingPlan(
        BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
        listOf(
            BackupPlanExercise(
                id = 0L, planId = 0L, exerciseId = 1L, orderIndex = 0,
                targetSets = 3, targetReps = 8, targetWeightKg = 100.0,
                progression = BackupProgressionConfig("LINEAR", 2.5, "METRIC", 2.5, stallThreshold = 2, backoffPercent = 10.0, ruleRevision = 2),
            ),
        ),
    )

    private fun store() = SharedStateStore(
        persistence = object : SharedStatePersistence {
            var text: String? = null
            override fun read() = text
            override fun writeAtomically(serialized: String) { text = serialized }
        },
        seedExercises = listOf(
            BackupExercise(1L, "Bankdruecken", "BRUST", "TRIZEPS", "LANGHANTEL", false),
            BackupExercise(2L, "Rudern", "RUECKEN", "", "LANGHANTEL", false),
        ),
        nowEpochMillis = { now },
    )
}
