package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.ReplacementDecision.KEEP_PLAN
import com.thrym.shared.workout.ReplacementDecision.REMEMBER_AS_ALTERNATIVE
import com.thrym.shared.workout.ReplacementDecision.REPLACE_IN_PLAN
import com.thrym.shared.workout.ReplacementDecisionInput
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun addSetDerivesHistoryExclusionItself() = runTest {
        val store = store()
        val plan = store.planWith()
        val session = store.startPlan(plan)
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, countsForHistory = false)

        assertFalse(store.flagOf(store.addSet(slotSet(session, target).copy(excludedFromExerciseHistory = true))))
        assertTrue(store.flagOf(store.addSet(freeSet(session, B))))
        assertFalse(store.flagOf(store.addSet(freeSet(session, C).copy(excludedFromExerciseHistory = true))))

        store.finishWorkout(session)
        val next = store.startPlan(plan)
        store.replaceExercise(next, store.target(next, 0).id, B, countsForHistory = true)
        assertFalse(store.flagOf(store.addSet(freeSet(next, B))))
    }

    @Test
    fun swappingAToBToAToBKeepsOneFlagPerExercise() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, countsForHistory = false)
        assertTrue(store.flagOf(store.addSet(freeSet(session, B))))

        store.replaceExercise(session, target.id, null, null)
        store.replaceExercise(session, target.id, B, countsForHistory = true)

        assertEquals(false, store.target(session, 0).replacementCountsForHistory)
        assertTrue(store.flagOf(store.addSet(freeSet(session, B))))
        assertEquals(
            listOf(true),
            store.snapshot().workoutSets.filter { it.exerciseId == B }.map { it.excludedFromExerciseHistory }.distinct(),
        )
    }

    @Test
    fun chainSwapAToBToCKeepsEarlierSets() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, countsForHistory = false)
        val firstB = store.addSet(freeSet(session, B))

        store.replaceExercise(session, target.id, C, countsForHistory = true)

        assertEquals(C, store.target(session, 0).replacementExerciseId)
        assertEquals(true, store.target(session, 0).replacementCountsForHistory)
        assertTrue(store.flagOf(firstB))
        // B is an additional exercise now and keeps its flag.
        assertTrue(store.flagOf(store.addSet(freeSet(session, B))))
        assertFalse(store.flagOf(store.addSet(freeSet(session, C))))

        store.replaceExercise(session, target.id, B, countsForHistory = true)
        assertEquals(false, store.target(session, 0).replacementCountsForHistory)
    }

    @Test
    fun adHocExerciseTakesOverSlotWithItsCountingSets() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        assertFalse(store.flagOf(store.addSet(freeSet(session, B))))

        store.replaceExercise(session, store.target(session, 0).id, B, countsForHistory = false)

        assertEquals(true, store.target(session, 0).replacementCountsForHistory)
    }

    @Test
    fun undoRestoresOriginalFlagOnlyWithoutOtherFreeSets() = runTest {
        val store = store()
        val plan = store.planWith()
        val first = store.startPlan(plan)
        val firstTarget = store.target(first, 0)
        store.replaceExercise(first, firstTarget.id, B, countsForHistory = false)
        val deleted = store.addSet(freeSet(first, B))
        assertTrue(store.flagOf(deleted))
        store.deleteSet(deleted)
        store.replaceExercise(first, firstTarget.id, null, null)
        assertTrue(store.flagOf(store.addSet(freeSet(first, B), restoredExcludedFromExerciseHistory = true)))
        store.finishWorkout(first)

        val second = store.startPlan(plan)
        assertFalse(store.flagOf(store.addSet(freeSet(second, B))))
        // Earlier free sets of the session win over the restored flag.
        assertFalse(store.flagOf(store.addSet(freeSet(second, B), restoredExcludedFromExerciseHistory = true)))
        assertFalse(
            store.flagOf(store.addSet(slotSet(second, store.target(second, 0)), restoredExcludedFromExerciseHistory = true)),
        )
        store.finishWorkout(second)

        val third = store.startPlan(plan)
        store.replaceExercise(third, store.target(third, 0).id, B, countsForHistory = false)
        assertFalse(store.flagOf(store.addSet(freeSet(third, B), restoredExcludedFromExerciseHistory = false)))
        // The slot follows the restored set in the same write: one flag per exercise and workout.
        assertEquals(true, store.target(third, 0).replacementCountsForHistory)
    }

    @Test
    fun updateSetKeepsStoredFlag() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        store.replaceExercise(session, store.target(session, 0).id, B, countsForHistory = false)
        val id = store.addSet(freeSet(session, B))
        val stored = store.snapshot().workoutSets.single { it.id == id }

        store.updateSet(stored.copy(reps = 9, excludedFromExerciseHistory = false))

        val updated = store.snapshot().workoutSets.single { it.id == id }
        assertEquals(9, updated.reps)
        assertTrue(updated.excludedFromExerciseHistory)
    }

    @Test
    fun aSeparateReplacementGetsNoRecordWhileLogging() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        store.replaceExercise(session, store.target(session, 0).id, B, countsForHistory = false)

        store.addSet(BackupWorkoutSet(0L, session, B, 1, 8, 40.0, NORMAL_SET_TYPE, now))

        assertTrue(store.snapshot().workoutSets.single { it.exerciseId == B }.excludedFromExerciseHistory)
        assertTrue(store.snapshot().personalRecords.none { it.exerciseId == B })
        store.finishWorkout(session)
        assertTrue(store.snapshot().personalRecords.none { it.exerciseId == B })
    }

    @Test
    fun saveTrainingPlanNormalizesAlternatives() = runTest {
        val store = store()
        val plan = store.planWith(row(A, alternatives = listOf(B, B, A, C)))
        assertEquals(listOf(B, C), store.snapshot().planExercises.single().alternativeExerciseIds)

        listOf(
            row(A, alternatives = listOf(999L)),
            row(A, alternatives = listOf(RUN)),
            row(RUN, alternatives = listOf(B)),
        ).forEach { invalid ->
            assertFailsWith<IllegalArgumentException>("$invalid") {
                store.saveTrainingPlan(BackupTrainingPlan(plan, "Push", 0L), listOf(invalid))
            }
        }

        store.saveTrainingPlan(BackupTrainingPlan(plan, "Push", 0L), listOf(row(A)))
        assertEquals(emptyList(), store.snapshot().planExercises.single().alternativeExerciseIds)
    }

    @Test
    fun startWorkoutFreezesAlternatives() = runTest {
        val store = store()
        val plan = store.planWith(row(A, alternatives = listOf(B, OLD)))
        val session = store.startPlan(plan)
        assertEquals(listOf(B, OLD), store.target(session, 0).alternativeExerciseIds)

        store.saveTrainingPlan(BackupTrainingPlan(plan, "Push", 0L), listOf(row(A, alternatives = listOf(C))))

        assertEquals(listOf(B, OLD), store.target(session, 0).alternativeExerciseIds)
    }

    @Test
    fun finishWithRememberAppendsAlternativeOnce() = runTest {
        listOf(listOf(C) to listOf(C, B), listOf(B) to listOf(B)).forEach { (before, after) ->
            val store = store()
            val session = store.startPlan(store.planWith(row(A, alternatives = before)))
            val target = store.target(session, 0)
            store.replaceExercise(session, target.id, B, true)

            store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, REMEMBER_AS_ALTERNATIVE)))

            assertEquals(after, store.snapshot().planExercises.single().alternativeExerciseIds)
            assertNotNull(store.session(session).endTime)
        }
    }

    @Test
    fun finishWithReplaceInPlanSwapsMainExercise() = runTest {
        // Individual set targets exist only without a target progression (MANUAL), so the
        // progression rule is checked on a second, LINEAR row without them.
        val store = store()
        val withSetTargets = row(A, alternatives = listOf(B, C))
            .copy(progression = BackupProgressionConfig(), setTargets = List(3) { PlannedSet(reps = 8, weightKg = 60.0) })
        val session = store.startPlan(store.planWith(withSetTargets, row(C)))
        val before = store.snapshot().planExercises.sortedBy { it.orderIndex }
        val first = store.target(session, 0)
        val second = store.target(session, 1)
        store.replaceExercise(session, first.id, B, true)
        store.replaceExercise(session, second.id, D, true)

        store.finishWorkout(
            session,
            listOf(ReplacementDecisionInput(first.id, REPLACE_IN_PLAN), ReplacementDecisionInput(second.id, REPLACE_IN_PLAN)),
        )

        val (row, linearRow) = store.snapshot().planExercises.sortedBy { it.orderIndex }
        assertEquals(B, row.exerciseId)
        assertEquals(before[0].id, row.id)
        assertEquals(before[0].orderIndex, row.orderIndex)
        assertEquals(0.0, row.targetWeightKg)
        assertEquals(listOf(0.0, 0.0, 0.0), row.setTargets.map { it.weightKg })
        assertEquals(listOf(8, 8, 8), row.setTargets.map { it.reps })
        assertEquals(before[0].progression, row.progression)
        assertEquals(90, row.restSeconds)
        assertEquals(1, row.supersetGroupId)
        assertEquals(listOf(A, C), row.alternativeExerciseIds)

        assertEquals(before[1].copy(exerciseId = D, targetWeightKg = 0.0, alternativeExerciseIds = listOf(C)), linearRow)
        assertEquals(linear, linearRow.progression)
    }

    @Test
    fun finishWithKeepPlanChangesNothing() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith(row(A, alternatives = listOf(C))))
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, true)
        val before = store.snapshot().planExercises

        store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, KEEP_PLAN)))

        assertEquals(before, store.snapshot().planExercises)
        assertNotNull(store.session(session).endTime)
    }

    @Test
    fun finishSkipsDecisionsSilentlyWhenNotApplicable() = runTest {
        // (a) The plan changed during the workout: slot 0 is C now.
        run {
            val store = store()
            val plan = store.planWith()
            val session = store.startPlan(plan)
            val target = store.target(session, 0)
            store.replaceExercise(session, target.id, B, true)
            store.saveTrainingPlan(BackupTrainingPlan(plan, "Push", 0L), listOf(row(C)))
            val changed = store.snapshot().planExercises

            store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, REMEMBER_AS_ALTERNATIVE)))

            assertEquals(changed, store.snapshot().planExercises)
            assertNotNull(store.session(session).endTime)
        }
        // (b) The plan was deleted during the workout.
        run {
            val store = store()
            val plan = store.planWith()
            val session = store.startPlan(plan)
            val target = store.target(session, 0)
            store.replaceExercise(session, target.id, B, true)
            store.deleteTrainingPlan(plan)

            store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, REPLACE_IN_PLAN)))

            assertNotNull(store.session(session).endTime)
            assertTrue(store.snapshot().planExercises.isEmpty())
        }
        // (c) A slot that is not replaced and a target that does not exist.
        run {
            val store = store()
            val session = store.startPlan(store.planWith(row(A), row(C)))
            store.replaceExercise(session, store.target(session, 0).id, B, true)
            val before = store.snapshot().planExercises

            store.finishWorkout(
                session,
                listOf(
                    ReplacementDecisionInput(store.target(session, 1).id, REPLACE_IN_PLAN),
                    ReplacementDecisionInput(999L, REMEMBER_AS_ALTERNATIVE),
                ),
            )

            assertEquals(before, store.snapshot().planExercises)
        }
        // (d) A percentage slot keeps its exercise.
        run {
            val store = store()
            store.setTrainingMaxes(mapOf(A to 100.0))
            val percentRow = row(A).copy(
                progression = BackupProgressionConfig(),
                setTargets = List(3) { PlannedSet(reps = 5, percent = 75.0) },
            )
            val session = store.startPlan(store.planWith(percentRow))
            val target = store.target(session, 0)
            store.replaceExercise(session, target.id, B, true)
            val before = store.snapshot().planExercises

            store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, REPLACE_IN_PLAN)))

            assertEquals(before, store.snapshot().planExercises)
            assertNotNull(store.session(session).endTime)
        }
    }

    @Test
    fun finishIsIdempotentAndIgnoresDecisionsOnRetry() = runTest {
        val store = store()
        val session = store.startPlan(store.planWith())
        val target = store.target(session, 0)
        store.replaceExercise(session, target.id, B, true)
        store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, KEEP_PLAN)))
        val finished = store.snapshot()

        store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, REMEMBER_AS_ALTERNATIVE)))

        assertEquals(finished.planExercises, store.snapshot().planExercises)
        assertEquals(finished.workoutSessions, store.snapshot().workoutSessions)
    }

    @Test
    fun applyPerformedSetTargetsSkipsReplacedTarget() = runTest {
        listOf(REPLACE_IN_PLAN, KEEP_PLAN).forEach { decision ->
            val store = store()
            val session = store.startPlan(store.planWith())
            val target = store.target(session, 0)
            val before = store.snapshot().planExercises.single()
            store.addSet(slotSet(session, target).copy(reps = 10, weightKg = 70.0))
            store.replaceExercise(session, target.id, B, true)
            store.finishWorkout(session, listOf(ReplacementDecisionInput(target.id, decision)))
            val finished = store.snapshot().planExercises

            store.applyPerformedSetTargets(session)

            assertEquals(finished, store.snapshot().planExercises, "$decision")
            val row = finished.single()
            if (decision == REPLACE_IN_PLAN) {
                assertEquals(B, row.exerciseId)
                assertEquals(0.0, row.targetWeightKg)
            } else {
                assertEquals(before, row)
            }
        }
    }

    @Test
    fun cancelWorkoutRemovesReplacementWithTheSession() = runTest {
        val store = store()
        val plan = store.planWith()
        val session = store.startPlan(plan)
        store.replaceExercise(session, store.target(session, 0).id, B, false)
        store.addSet(freeSet(session, B))

        store.cancelWorkout(session)

        assertTrue(store.snapshot().workoutPlanTargets.none { it.sessionId == session })
        assertTrue(store.snapshot().workoutSets.none { it.sessionId == session })
        val next = store.startPlan(plan)
        assertFalse(store.flagOf(store.addSet(freeSet(next, B))))
    }

    @Test
    fun deletingThePlanKeepsHistoryExclusionOfSets() = runTest {
        val store = store()
        val plan = store.planWith()
        val session = store.startPlan(plan)
        val target = store.target(session, 0)
        val slotSetId = store.addSet(slotSet(session, target))
        store.replaceExercise(session, target.id, B, false)
        val freeSetId = store.addSet(freeSet(session, B))
        store.finishWorkout(session)

        store.deleteTrainingPlan(plan)

        val sets = store.snapshot().workoutSets.associateBy { it.id }
        assertTrue(sets.getValue(freeSetId).excludedFromExerciseHistory)
        assertNull(sets.getValue(freeSetId).planTargetSnapshotId)
        assertFalse(sets.getValue(slotSetId).excludedFromExerciseHistory)
        assertNull(sets.getValue(slotSetId).planTargetSnapshotId)
        assertTrue(store.snapshot().workoutPlanTargets.isEmpty())
    }

    private fun SharedStateStore.session(id: Long) = snapshot().workoutSessions.single { it.id == id }

    private fun SharedStateStore.flagOf(setId: Long): Boolean =
        snapshot().workoutSets.single { it.id == setId }.excludedFromExerciseHistory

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

    private fun slotSet(session: Long, target: BackupWorkoutPlanTarget) =
        freeSet(session, target.exerciseId).copy(planTargetSnapshotId = target.id)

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
