package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Replacing an exercise in a running plan workout, in the store that iOS uses. */
class ExerciseSwapStoreTest {
    private val now = 1_000L
    private val linear = BackupProgressionConfig(scheme = "LINEAR", incrementValue = 2.5, incrementUnit = "METRIC", incrementKg = 2.5, ruleRevision = 2)

    @Test
    fun replaceExerciseStoresReplacementAndAnswer() = runTest {
        val persistence = MemoryPersistence()
        val store = store(persistence)
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)

        store.replaceExercise(session, target.id, B, countsForHistory = false)

        val replaced = store.target(session, 0)
        assertEquals(B, replaced.replacementExerciseId)
        assertEquals(false, replaced.replacementCountsForHistory)
        assertEquals(A, replaced.exerciseId)
        assertEquals(store.snapshot(), store(MemoryPersistence(persistence.serialized)).snapshot())
    }

    @Test
    fun replaceExerciseWithoutAnswerCounts() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())

        store.replaceExercise(session, store.target(session, 0).id, B, countsForHistory = null)

        assertEquals(true, store.target(session, 0).replacementCountsForHistory)
    }

    @Test
    fun backToOriginalClearsBothReplacementFields() = runTest {
        val persistence = MemoryPersistence()
        val store = store(persistence)
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, countsForHistory = false)
        val setId = store.addSet(freeSet(session, B))
        val loggedSet = store.snapshot().workoutSets.single { it.id == setId }

        store.replaceExercise(session, target.id, null, null)

        val back = store.target(session, 0)
        assertNull(back.replacementExerciseId)
        assertNull(back.replacementCountsForHistory)
        assertEquals(loggedSet, store.snapshot().workoutSets.single { it.id == setId })
        assertNull(loggedSet.planTargetSnapshotId)

        // Back to the original on a slot that is not replaced writes nothing.
        val writes = persistence.writes
        store.replaceExercise(session, target.id, null, null)
        assertEquals(writes, persistence.writes)
    }

    @Test
    fun replacingWithTheCurrentReplacementWritesNothing() = runTest {
        val persistence = MemoryPersistence()
        val store = store(persistence)
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, countsForHistory = false)
        val writes = persistence.writes

        store.replaceExercise(session, target.id, B, countsForHistory = true)

        assertEquals(writes, persistence.writes)
        assertEquals(false, store.target(session, 0).replacementCountsForHistory)
    }

    @Test
    fun replaceExerciseRejectsInvalidSwaps() = runTest {
        val store = store()
        val plan = store.planWith(row(A), row(C))
        val finished = store.startPlan(plan)
        val finishedTarget = store.target(finished, 0)
        store.finishWorkout(finished)
        val session = store.startPlan(plan)
        val first = store.target(session, 0)
        val second = store.target(session, 1)

        listOf(A, RUN, OLD, 999L).forEach { invalid ->
            assertFailsWith<IllegalArgumentException>("exercise $invalid") {
                store.replaceExercise(session, first.id, invalid, true)
            }
        }
        assertFailsWith<IllegalArgumentException> { store.replaceExercise(session, finishedTarget.id, B, true) }
        assertFailsWith<IllegalArgumentException> { store.replaceExercise(finished, finishedTarget.id, B, true) }
        assertFailsWith<IllegalArgumentException> { store.replaceExercise(999L, first.id, B, true) }
        store.replaceExercise(session, first.id, B, true)
        assertFailsWith<IllegalArgumentException> { store.replaceExercise(session, second.id, B, true) }
        assertNull(store.target(session, 1).replacementExerciseId)
    }

    @Test
    fun replacementOrAlternativeKeepsExerciseInUse() = runTest {
        val store = store()
        val withAlternative = store.planWith(row(A, alternatives = listOf(D)))
        val cable = store.snapshot().exercises.single { it.id == D }

        assertEquals(
            "Exercise $D is still referenced",
            assertFailsWith<IllegalArgumentException> { store.deleteExercise(D) }.message,
        )
        assertEquals(
            CARDIO_CATEGORY_LOCKED_MESSAGE,
            assertFailsWith<IllegalArgumentException> { store.saveExercise(cable.copy(category = "CARDIO")) }.message,
        )

        store.deleteTrainingPlan(withAlternative)
        val session = store.startPlan(store.planWith())
        store.replaceExercise(session, store.target(session, 0).id, D, true)
        assertEquals(
            "Exercise $D is still referenced",
            assertFailsWith<IllegalArgumentException> { store.deleteExercise(D) }.message,
        )
    }

    private suspend fun SharedStateStore.planWith(vararg rows: BackupPlanExercise): Long =
        saveTrainingPlan(BackupTrainingPlan(0L, "Push", 0L), rows.toList().ifEmpty { listOf(row(A)) })

    private suspend fun SharedStateStore.startPlan(planId: Long): Long = startWorkout("Push", planId)

    private fun SharedStateStore.target(session: Long, orderIndex: Int): BackupWorkoutPlanTarget =
        snapshot().workoutPlanTargets.single { it.sessionId == session && it.orderIndex == orderIndex }

    private fun row(exerciseId: Long, alternatives: List<Long> = emptyList()) = BackupPlanExercise(
        id = 0L,
        planId = 0L,
        exerciseId = exerciseId,
        orderIndex = 0,
        supersetGroupId = 1,
        targetSets = 3,
        targetReps = 8,
        targetWeightKg = 60.0,
        progression = linear,
        restSeconds = 90,
        alternativeExerciseIds = alternatives,
    )

    private fun freeSet(session: Long, exerciseId: Long) =
        BackupWorkoutSet(0L, session, exerciseId, 1, 8, 50.0, NORMAL_SET_TYPE, now)

    private fun store(persistence: MemoryPersistence = MemoryPersistence()) = SharedStateStore(
        persistence,
        seedExercises = listOf(
            BackupExercise(A, "Testbank", "BRUST", "TRIZEPS", "LANGHANTEL", isCustom = true),
            BackupExercise(B, "Testbank KH", "BRUST", "TRIZEPS", "KURZHANTEL", isCustom = true),
            BackupExercise(C, "Testpresse", "BRUST", "TRIZEPS", "MASCHINE", isCustom = true),
            BackupExercise(D, "Testzug", "BRUST", "TRIZEPS", "KABEL", isCustom = true),
            BackupExercise(RUN, "Testlauf", "QUADRIZEPS", "WADEN", "CARDIO", isCustom = true),
            BackupExercise(OLD, "Altbank", "BRUST", "TRIZEPS", "LANGHANTEL", isCustom = true, isArchived = true),
        ),
        nowEpochMillis = { now },
    )

    private class MemoryPersistence(var serialized: String? = null) : SharedStatePersistence {
        var writes = 0
            private set

        override fun read(): String? = serialized

        override fun writeAtomically(serialized: String) {
            this.serialized = serialized
            writes++
        }
    }

    private companion object {
        const val A = 1_001L
        const val B = 1_002L
        const val C = 1_003L
        const val D = 1_004L
        const val RUN = 1_005L
        const val OLD = 1_006L
    }
}
