package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

/**
 * "Satzwerte übernehmen" after a workout with two exercises: exercise 1 progresses with the coach
 * (3 x 8 at 100 kg), exercise 2 is manual (3 x 10 at 20 kg) and was trained with 22.5 kg.
 */
class ApplyPerformedSetTargetsTest {
    private val linear = BackupProgressionConfig(
        scheme = "LINEAR", incrementValue = 2.5, incrementUnit = "METRIC", incrementKg = 2.5, ruleRevision = 2,
    )

    @Test
    fun coachIncreaseOfAnotherExerciseDoesNotBlockTheOthers() = runTest {
        val store = finishedWorkout(repsOfFirst = 8)
        store.applyCoachIncrease()

        store.applyPerformedSetTargets(SESSION)

        assertEquals(22.5, store.planRow(2L).targetWeightKg)
        assertEquals(102.5, store.planRow(1L).targetWeightKg)
        assertEquals(linear, store.planRow(1L).progression)
    }

    /** More repetitions than planned differ from the plan, but the coach has already used them. */
    @Test
    fun coachIncreaseStaysWhenMoreRepetitionsWereDone() = runTest {
        val store = finishedWorkout(repsOfFirst = 9)
        store.applyCoachIncrease()

        store.applyPerformedSetTargets(SESSION)

        assertEquals(22.5, store.planRow(2L).targetWeightKg)
        assertEquals(102.5, store.planRow(1L).targetWeightKg)
        assertEquals(emptyList(), store.planRow(1L).setTargets)
    }

    /** In lb the logged weight is read back from the shown text and misses the plan by a rounding error. */
    @Test
    fun anExerciseTrainedAsPlannedInPoundsKeepsItsProgression() = runTest {
        val store = finishedWorkout(repsOfFirst = 8, weightOfFirst = 99.99955)

        store.applyPerformedSetTargets(SESSION)

        assertEquals(linear, store.planRow(1L).progression)
        assertEquals(emptyList(), store.planRow(1L).setTargets)
        assertEquals(22.5, store.planRow(2L).targetWeightKg)
    }

    @Test
    fun anEditOfAnExerciseTrainedAsPlannedDoesNotBlockTheOthers() = runTest {
        val store = finishedWorkout(repsOfFirst = 8)
        store.editFirst(weightKg = 90.0)

        store.applyPerformedSetTargets(SESSION)

        assertEquals(90.0, store.planRow(1L).targetWeightKg)
        assertEquals(22.5, store.planRow(2L).targetWeightKg)
    }

    @Test
    fun anEditOfAnExerciseTrainedDifferentlyIsStillRefused() = runTest {
        val store = finishedWorkout(repsOfFirst = 9)
        store.applyCoachIncrease()
        store.editFirst(weightKg = 90.0)

        assertFailsWith<IllegalStateException> { store.applyPerformedSetTargets(SESSION) }

        assertEquals(20.0, store.planRow(2L).targetWeightKg)
    }

    /** The message is a key of the iOS string catalog. */
    @Test
    fun valuesNoPlanMayHoldAreRefusedWithAMessageForTheUser() = runTest {
        val store = finishedWorkout(repsOfFirst = 1_212)

        val error = assertFailsWith<IllegalStateException> { store.applyPerformedSetTargets(SESSION) }

        assertEquals(
            "Ein Satz im Plan darf höchstens 1000 Wiederholungen haben. Bitte korrigiere das Training im Verlauf.",
            error.message,
        )
        assertEquals(20.0, store.planRow(2L).targetWeightKg)
    }

    private suspend fun finishedWorkout(repsOfFirst: Int, weightOfFirst: Double = 100.0): SharedStateStore {
        val store = SharedStateStore(
            persistence = object : SharedStatePersistence {
                private var value: String? = null
                override fun read(): String? = value
                override fun writeAtomically(serialized: String) { value = serialized }
            },
            seedExercises = listOf(
                BackupExercise(1L, "Bankdruecken", "BRUST", "TRIZEPS", "LANGHANTEL", false),
                BackupExercise(2L, "Curl", "BIZEPS", "", "KURZHANTEL", false),
            ),
            nowEpochMillis = { 1_000L },
        )
        val planId = store.saveTrainingPlan(
            BackupTrainingPlan(0L, "Push", 0L),
            listOf(
                BackupPlanExercise(0L, 0L, 1L, 0, targetSets = 3, targetReps = 8, targetWeightKg = 100.0, progression = linear),
                BackupPlanExercise(0L, 0L, 2L, 1, targetSets = 3, targetReps = 10, targetWeightKg = 20.0),
            ),
        )
        assertEquals(SESSION, store.startWorkout("Push", planId))
        val (first, second) = store.snapshot().workoutPlanTargets.sortedBy { it.orderIndex }
        (1..3).forEach { number ->
            store.addSet(set(first.id, exerciseId = 1L, number, repsOfFirst, weightOfFirst))
            store.addSet(set(second.id, exerciseId = 2L, number, 10, 22.5))
        }
        store.finishWorkout(SESSION)
        return store
    }

    private fun set(targetId: Long, exerciseId: Long, number: Int, reps: Int, weightKg: Double) = BackupWorkoutSet(
        id = 0L, sessionId = SESSION, exerciseId = exerciseId, setNumber = number, reps = reps, weightKg = weightKg,
        setType = NORMAL_SET_TYPE, completedAt = 1_000L, planTargetSnapshotId = targetId,
    )

    private suspend fun SharedStateStore.applyCoachIncrease() {
        val lifecycle = ProgressionLifecycle(this, nowEpochMillis = { 9_000L })
        lifecycle.generateForFinishedSession(SESSION)
        assertEquals(1, lifecycle.autoApplySafeIncreases(SESSION).size)
        assertEquals(102.5, planRow(1L).targetWeightKg)
    }

    private suspend fun SharedStateStore.editFirst(weightKg: Double) {
        val state = snapshot()
        saveTrainingPlan(
            state.trainingPlans.single(),
            state.planExercises.sortedBy { it.orderIndex }.map { if (it.exerciseId == 1L) it.copy(targetWeightKg = weightKg) else it },
        )
    }

    private fun SharedStateStore.planRow(exerciseId: Long) = snapshot().planExercises.single { it.exerciseId == exerciseId }

    private companion object {
        const val SESSION = 1L
    }
}
