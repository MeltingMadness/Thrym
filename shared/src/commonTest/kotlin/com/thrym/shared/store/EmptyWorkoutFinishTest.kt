package com.thrym.shared.store

import com.thrym.shared.analytics.SharedTrainingAnalytics
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** Finishing a workout without a single set discards it, as the Android app does. */
class EmptyWorkoutFinishTest {

    @Test
    fun finishingWithoutSetsLeavesNoWorkoutBehind() = runTest {
        val fixture = fixture()
        fixture.startAndFinishA()
        assertEquals(emptyList(), fixture.store.snapshot().workoutSessions)
    }

    @Test
    fun finishingWithoutSetsDoesNotMoveTheRotation() = runTest {
        val fixture = fixture()
        assertEquals("A", fixture.nextPlan())
        fixture.startAndFinishA()
        assertEquals("A", fixture.nextPlan())
    }

    @Test
    fun finishingWithoutSetsDoesNotCountAsWorkoutThisWeek() = runTest {
        val fixture = fixture()
        fixture.startAndFinishA()
        assertEquals(0, fixture.analytics().workoutsThisWeek)
    }

    @Test
    fun finishingWithASetKeepsTheWorkout() = runTest {
        val fixture = fixture()
        fixture.startAndFinishA(sets = 1)
        assertEquals(listOf("A"), fixture.store.snapshot().workoutSessions.map { it.name })
        assertEquals("B", fixture.nextPlan())
        assertEquals(1, fixture.analytics().workoutsThisWeek)
    }

    private class Fixture(val store: SharedStateStore, val clock: Clock, val planA: Long, val metaId: Long) {
        suspend fun startAndFinishA(sets: Int = 0) {
            clock.now += 60_000
            val id = store.startWorkout(name = "A", planId = planA, metaPlanId = metaId)
            val target = store.snapshot().workoutPlanTargets.single { it.sessionId == id }
            repeat(sets) { index ->
                store.addSet(
                    BackupWorkoutSet(
                        id = 0, sessionId = id, exerciseId = 1, setNumber = index + 1, reps = 8, weightKg = 60.0,
                        setType = "NORMAL", completedAt = clock.now, planTargetSnapshotId = target.id,
                    ),
                )
            }
            clock.now += 60_000
            store.finishWorkout(id)
            // A second tap on "Beenden" changes nothing.
            store.finishWorkout(id)
        }

        fun analytics() = SharedTrainingAnalytics.summarize(store.snapshot(), clock.now + 1, "UTC")
        fun nextPlan() = analytics().metaRotationSuggestions.single().nextTrainingPlanName
    }

    private class Clock(var now: Long = 1_760_000_000_000)

    private suspend fun fixture(): Fixture {
        val clock = Clock()
        val store = SharedStateStore(
            persistence = object : SharedStatePersistence {
                private var value: String? = null
                override fun read() = value
                override fun writeAtomically(serialized: String) { value = serialized }
            },
            seedExercises = listOf(BackupExercise(1, "Bankdrücken", "BRUST", "", "LANGHANTEL", isCustom = false)),
            nowEpochMillis = { clock.now },
        )
        suspend fun plan(name: String) = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0, name = name, createdAt = 0),
            listOf(BackupPlanExercise(id = 0, planId = 0, exerciseId = 1, orderIndex = 0, targetSets = 3, targetReps = 8, targetWeightKg = 60.0)),
        )
        val a = plan("A")
        val b = plan("B")
        val meta = store.saveMetaTrainingPlan(
            BackupMetaTrainingPlan(id = 0, name = "AB", createdAt = 0),
            listOf(
                BackupMetaPlanItem(id = 0, metaPlanId = 0, trainingPlanId = a, orderIndex = 0),
                BackupMetaPlanItem(id = 0, metaPlanId = 0, trainingPlanId = b, orderIndex = 1),
            ),
        )
        return Fixture(store, clock, a, meta)
    }
}
