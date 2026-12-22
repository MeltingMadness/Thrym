package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ProgressionLifecycleTest {

    @Test
    fun generationIsIdempotentAndNeverAutoAppliesPlanTarget() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 9_000L })

        val first = lifecycle.generateForFinishedSession(20L)
        val firstSuggestion = store.snapshot().progressionSuggestions.single()
        val second = lifecycle.generateForFinishedSession(20L)

        assertEquals(1, first.insertedCount)
        assertEquals(1, first.reviewItemCount)
        assertEquals(0, second.insertedCount)
        assertEquals(1, second.pendingCount)
        assertEquals(100.0, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals(firstSuggestion.id, store.snapshot().progressionSuggestions.single().id)
        assertEquals(
            firstSuggestion.countedSetIds,
            store.snapshot().progressionSuggestions.single().countedSetIds,
        )
        assertEquals(
            firstSuggestion.sourceTarget,
            store.snapshot().progressionSuggestions.single().sourceTarget,
        )
    }

    @Test
    fun acceptingEditedTargetUpdatesPlanOnlyAfterConfirmationAndKeepsSourceSnapshot() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 10_000L })
        lifecycle.generateForFinishedSession(20L)
        val suggestion = store.snapshot().progressionSuggestions.single()

        val result = lifecycle.acceptSuggestion(
            suggestionId = suggestion.id,
            finalTarget = BackupProgressionTarget(sets = 3, reps = 8, weightKg = 103.0),
        )

        val accepted = assertIs<ProgressionDecisionResult.Accepted>(result)
        assertEquals(setOf(suggestion.id), accepted.suggestionIds)
        assertEquals(103.0, store.snapshot().planExercises.single().targetWeightKg)
        val row = store.snapshot().progressionSuggestions.single()
        assertEquals("ACCEPTED", row.status)
        assertEquals(100.0, row.sourceTarget.weightKg)
        assertEquals(103.0, row.finalTarget?.weightKg)
        assertTrue(row.wasEdited)
    }

    @Test
    fun staleAcceptanceDoesNotApplyEditedPlanAndMarksOnlySelectedRow() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 11_000L })
        lifecycle.generateForFinishedSession(20L)
        val suggestion = store.snapshot().progressionSuggestions.single()
        store.transact { state ->
            state.copy(
                planExercises = state.planExercises.map {
                    it.copy(targetWeightKg = 101.0)
                },
            )
        }

        val result = lifecycle.acceptSuggestion(
            suggestion.id,
            BackupProgressionTarget(3, 8, 103.0),
        )

        assertEquals(setOf(suggestion.id), assertIs<ProgressionDecisionResult.Stale>(result).suggestionIds)
        assertEquals(101.0, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals("STALE", store.snapshot().progressionSuggestions.single().status)
        assertEquals(null, store.snapshot().progressionSuggestions.single().finalTarget)
    }

    /** Saving a plan numbers its supersets anew, which changes nothing about the exercises in them. */
    @Test
    fun aRenumberedSupersetKeepsItsSuggestionsAndADissolvedOneDoesNot() = runTest {
        suspend fun statuses(newGroup: Int?): List<String> {
            val store = twoIndependentPendingStore()
            store.transact { state ->
                state.copy(
                    planExercises = state.planExercises.map { it.copy(supersetGroupId = 2) },
                    workoutPlanTargets = state.workoutPlanTargets.map { it.copy(supersetGroupId = 2) },
                )
            }
            val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 11_500L })
            lifecycle.generateForFinishedSession(20L)
            store.transact { state ->
                state.copy(planExercises = state.planExercises.map { it.copy(supersetGroupId = newGroup) })
            }
            lifecycle.acceptSuggestions(
                store.snapshot().progressionSuggestions.associate { it.id to requireNotNull(it.suggestedTarget) },
            )
            return store.snapshot().progressionSuggestions.map { it.status }
        }
        assertEquals(listOf("ACCEPTED", "ACCEPTED"), statuses(newGroup = 1))
        assertEquals(listOf("STALE", "STALE"), statuses(newGroup = null))
    }

    @Test
    fun acceptingIndependentBatchUpdatesBothPlansAndPreservesSourceSnapshots() = runTest {
        val store = twoIndependentPendingStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 11_500L })
        lifecycle.generateForFinishedSession(20L)
        val before = store.snapshot()
        val suggestions = before.progressionSuggestions.sortedBy { it.orderIndex }
        assertEquals(2, suggestions.size)
        val first = suggestions[0]
        val second = suggestions[1]

        val result = lifecycle.acceptSuggestions(
            mapOf(
                first.id to BackupProgressionTarget(sets = 3, reps = 8, weightKg = 103.0),
                second.id to BackupProgressionTarget(sets = 3, reps = 8, weightKg = 63.0),
            ),
        )

        assertEquals(
            setOf(first.id, second.id),
            assertIs<ProgressionDecisionResult.Accepted>(result).suggestionIds,
        )
        val after = store.snapshot()
        assertEquals(
            mapOf(1L to 103.0, 2L to 63.0),
            after.planExercises.associate { it.exerciseId to it.targetWeightKg },
        )
        // Plan target snapshots are immutable evidence for the generated suggestions. They must
        // remain the exact source rows even though both current plan rows changed in one commit.
        assertEquals(before.workoutPlanTargets, after.workoutPlanTargets)
        assertEquals(before.progressionSuggestions.map { it.sourceTarget }, after.progressionSuggestions.map { it.sourceTarget })
        after.progressionSuggestions.forEach { row ->
            assertEquals("ACCEPTED", row.status)
            assertEquals(true, row.wasEdited)
            assertEquals(
                if (row.id == first.id) 103.0 else 63.0,
                row.finalTarget?.weightKg,
            )
        }
    }

    @Test
    fun staleMemberInBatchPreventsPartialPlanApplication() = runTest {
        val store = twoIndependentPendingStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 11_600L })
        lifecycle.generateForFinishedSession(20L)
        val before = store.snapshot()
        val suggestions = before.progressionSuggestions.sortedBy { it.orderIndex }
        val first = suggestions[0]
        val second = suggestions[1]
        store.transact { state ->
            state.copy(
                planExercises = state.planExercises.map { planExercise ->
                    if (planExercise.id == 100L) planExercise.copy(targetWeightKg = 101.0) else planExercise
                },
            )
        }

        val result = lifecycle.acceptSuggestions(
            mapOf(
                first.id to BackupProgressionTarget(sets = 3, reps = 8, weightKg = 103.0),
                second.id to BackupProgressionTarget(sets = 3, reps = 8, weightKg = 63.0),
            ),
        )

        assertEquals(setOf(first.id), assertIs<ProgressionDecisionResult.Stale>(result).suggestionIds)
        val after = store.snapshot()
        assertEquals(101.0, after.planExercises.single { it.exerciseId == 1L }.targetWeightKg)
        assertEquals(60.0, after.planExercises.single { it.exerciseId == 2L }.targetWeightKg)
        assertEquals("STALE", after.progressionSuggestions.single { it.id == first.id }.status)
        assertEquals("PENDING", after.progressionSuggestions.single { it.id == second.id }.status)
        assertEquals(before.workoutPlanTargets, after.workoutPlanTargets)
        assertEquals(null, after.progressionSuggestions.single { it.id == first.id }.finalTarget)
        assertEquals(null, after.progressionSuggestions.single { it.id == second.id }.finalTarget)
    }

    @Test
    fun invalidMemberInBatchLeavesBothPlansAndSuggestionsUnchanged() = runTest {
        val store = twoIndependentPendingStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 11_700L })
        lifecycle.generateForFinishedSession(20L)
        val before = store.snapshot()
        val suggestions = before.progressionSuggestions.sortedBy { it.orderIndex }
        val first = suggestions[0]
        val second = suggestions[1]

        val result = lifecycle.acceptSuggestions(
            mapOf(
                first.id to BackupProgressionTarget(sets = 0, reps = 8, weightKg = 103.0),
                second.id to BackupProgressionTarget(sets = 3, reps = 8, weightKg = 63.0),
            ),
        )

        val invalid = assertIs<ProgressionDecisionResult.Invalid>(result)
        assertTrue(invalid.message.contains("sets", ignoreCase = true))
        val after = store.snapshot()
        assertEquals(before.planExercises, after.planExercises)
        assertEquals(before.progressionSuggestions, after.progressionSuggestions)
        assertEquals(before.workoutPlanTargets, after.workoutPlanTargets)
    }

    @Test
    fun changedActualLoadBreaksFailureHistoryChain() = runTest {
        val store = twoSessionStore(firstWeight = 100.0, secondWeight = 110.0)
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 12_000L })

        assertEquals(2, lifecycle.generateMissingOutcomes())

        val rows = store.snapshot().progressionSuggestions.sortedBy { it.sourceSessionId }
        assertEquals(2, rows.size)
        assertEquals("REPEAT_TARGET", rows[0].reasonCode)
        assertEquals("INFORMATIONAL", rows[0].status)
        assertEquals("REPEAT_TARGET", rows[1].reasonCode)
        // The changed actual load cuts the prior failure chain. With no comparable
        // failure history, Android's engine proposes the recorded load for review.
        assertEquals("PENDING", rows[1].status)
        assertEquals(110.0, rows[1].suggestedTarget?.weightKg)
        assertEquals(110.0, rows[1].reasonArguments["actualWeightKg"])
    }

    @Test
    fun invalidEditedTargetLeavesPlanAndSuggestionUnchanged() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 13_000L })
        lifecycle.generateForFinishedSession(20L)
        val before = store.snapshot()
        val suggestion = before.progressionSuggestions.single()

        val result = lifecycle.acceptSuggestion(
            suggestion.id,
            BackupProgressionTarget(sets = 0, reps = 8, weightKg = Double.NaN),
        )

        assertIs<ProgressionDecisionResult.Invalid>(result)
        assertEquals(before.planExercises, store.snapshot().planExercises)
        assertEquals(before.progressionSuggestions, store.snapshot().progressionSuggestions)
    }

    @Test
    fun rejectingSuggestionNeverChangesPlan() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 14_000L })
        lifecycle.generateForFinishedSession(20L)
        val suggestion = store.snapshot().progressionSuggestions.single()

        val result = lifecycle.rejectSuggestion(suggestion.id)

        assertEquals(
            setOf(suggestion.id),
            assertIs<ProgressionDecisionResult.Rejected>(result).suggestionIds,
        )
        assertEquals(100.0, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals("REJECTED", store.snapshot().progressionSuggestions.single().status)
    }

    /** The clock ran ahead when the suggestion was created and was corrected before the decision. */
    @Test
    fun aClockSetBackNeverDatesADecisionBeforeTheSuggestion() = runTest {
        val editPlan: suspend (SharedStateStore) -> Unit = { store ->
            store.transact { state -> state.copy(planExercises = state.planExercises.map { it.copy(targetWeightKg = 101.0) }) }
        }
        val accept: suspend (SharedStateStore, ProgressionLifecycle) -> Unit = { store, lifecycle ->
            lifecycle.acceptSuggestion(
                store.snapshot().progressionSuggestions.single().id,
                BackupProgressionTarget(3, 8, 102.5),
            )
        }
        val decisions = mapOf<String, suspend (SharedStateStore, ProgressionLifecycle) -> Unit>(
            "REJECTED" to { store, lifecycle ->
                lifecycle.rejectSuggestion(store.snapshot().progressionSuggestions.single().id)
            },
            "ACCEPTED" to accept,
            "STALE" to { store, lifecycle ->
                editPlan(store)
                accept(store, lifecycle)
            },
            "STALE " to { store, lifecycle ->
                editPlan(store)
                lifecycle.reconcileOutstandingSuggestions()
            },
        )
        decisions.forEach { (status, decide) ->
            val store = singleSessionStore()
            var now = 9_000L
            val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { now })
            lifecycle.generateForFinishedSession(20L)
            now = 8_000L

            decide(store, lifecycle)

            val row = store.snapshot().progressionSuggestions.single()
            assertEquals(status.trim(), row.status)
            assertEquals(9_000L, row.decidedAtEpochMillis)
        }
    }

    @Test
    fun aClockSetBackDoesNotBlockTheEvaluationOfTheNextWorkout() = runTest {
        val store = twoSessionStore(100.0, 100.0)
        store.transact { state ->
            state.copy(workoutSets = state.workoutSets.map { it.copy(reps = 8) })
        }
        val both = store.snapshot()
        store.transact { state ->
            state.copy(
                workoutSessions = state.workoutSessions.filter { it.id == 20L },
                workoutSets = state.workoutSets.filter { it.sessionId == 20L },
                workoutPlanTargets = state.workoutPlanTargets.filter { it.sessionId == 20L },
            )
        }
        var now = 9_000L
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { now })
        lifecycle.generateForFinishedSession(20L)
        store.transact { state ->
            state.copy(
                workoutSessions = both.workoutSessions,
                workoutSets = both.workoutSets,
                workoutPlanTargets = both.workoutPlanTargets,
            )
        }
        now = 8_000L

        lifecycle.generateForFinishedSession(21L)

        val first = store.snapshot().progressionSuggestions.single { it.sourceSessionId == 20L }
        assertEquals("STALE", first.status)
        assertEquals(9_000L, first.decidedAtEpochMillis)
    }

    @Test
    fun autoApplyTakesSafeIncreaseIntoPlan() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 15_000L })
        lifecycle.generateForFinishedSession(20L)
        val suggestion = store.snapshot().progressionSuggestions.single()
        assertEquals("LOAD_ADVANCED", suggestion.reasonCode)

        val applied = lifecycle.autoApplySafeIncreases(20L)

        assertEquals(setOf(suggestion.id), applied)
        assertEquals(102.5, store.snapshot().planExercises.single().targetWeightKg)
        val row = store.snapshot().progressionSuggestions.single()
        assertEquals("ACCEPTED", row.status)
        assertEquals(false, row.wasEdited)
        assertEquals(emptySet(), lifecycle.autoApplySafeIncreases(20L))
    }

    @Test
    fun autoApplyExpiresWhatNoLongerFitsThePlan() = runTest {
        val store = twoIndependentPendingStore()
        // The second exercise was trained in a workout of its own, its plan row was edited later.
        store.transact { state ->
            state.copy(
                workoutSessions = state.workoutSessions + BackupWorkoutSession(21L, 3_000L, 4_000L, 1L, "B", "", planId = 10L),
                workoutSets = state.workoutSets.map { if (it.exerciseId == 2L) it.copy(sessionId = 21L) else it },
                workoutPlanTargets = state.workoutPlanTargets.map { if (it.exerciseId == 2L) it.copy(sessionId = 21L) else it },
            )
        }
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 15_000L })
        lifecycle.generateMissingOutcomes()
        store.transact { state ->
            state.copy(planExercises = state.planExercises.map { if (it.exerciseId == 2L) it.copy(targetWeightKg = 70.0) else it })
        }

        assertEquals(1, lifecycle.autoApplySafeIncreases(20L).size)

        assertEquals(
            mapOf(1L to "ACCEPTED", 2L to "STALE"),
            store.snapshot().progressionSuggestions.associate { it.exerciseId to it.status },
        )
    }

    @Test
    fun autoApplyLeavesNonIncreaseForReview() = runTest {
        val store = twoSessionStore(firstWeight = 100.0, secondWeight = 110.0)
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 16_000L })
        lifecycle.generateMissingOutcomes()
        val pending = store.snapshot().progressionSuggestions.single { it.sourceSessionId == 21L }
        assertEquals("PENDING", pending.status)

        val applied = lifecycle.autoApplySafeIncreases(21L)

        assertEquals(emptySet(), applied)
        assertEquals(100.0, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals("PENDING", store.snapshot().progressionSuggestions.single { it.id == pending.id }.status)
    }

    @Test
    fun autoApplyNeverLowersThePlanAfterALighterWorkout() = runTest {
        val linear = linearConfig().copy(ruleRevision = 2)
        val double = linear.copy(scheme = "DOUBLE", minReps = 8, maxReps = 12)
        listOf(
            Triple(linear, 8, "LOAD_ADVANCED"),
            Triple(double, 12, "LOAD_ADVANCED"),
            Triple(double, 9, "REP_TARGET_ADVANCED"),
        ).forEach { (config, reps, reason) ->
            val store = singleSessionStore(config = config, trainedWeightKg = 80.0, trainedReps = reps)
            val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 15_000L })
            lifecycle.generateForFinishedSession(20L)
            assertEquals(reason, store.snapshot().progressionSuggestions.single().reasonCode)

            assertEquals(emptySet(), lifecycle.autoApplySafeIncreases(20L), "${config.scheme} $reps")

            assertEquals(100.0, store.snapshot().planExercises.single().targetWeightKg)
            assertEquals("PENDING", store.snapshot().progressionSuggestions.single().status)
        }
    }

    @Test
    fun autoApplyOnlyTouchesSuggestionsOfGivenSession() = runTest {
        val store = singleSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 17_000L })
        lifecycle.generateForFinishedSession(20L)

        assertEquals(emptySet(), lifecycle.autoApplySafeIncreases(99L))
        assertEquals(100.0, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals("PENDING", store.snapshot().progressionSuggestions.single().status)
    }

    private fun singleSessionStore(
        weightKg: Double = 100.0,
        config: BackupProgressionConfig = linearConfig(),
        trainedWeightKg: Double = weightKg,
        trainedReps: Int = 8,
    ): SharedStateStore {
        val store = newStore()
        return runBlockingStoreTransaction(store) { state ->
            state.copy(
                workoutSessions = listOf(
                    BackupWorkoutSession(
                        id = 20L,
                        startTime = 1_000L,
                        endTime = 2_000L,
                        durationSeconds = 1L,
                        name = "Push",
                        notes = "",
                        planId = 10L,
                    ),
                ),
                workoutSets = listOf(
                    workoutSet(40L, 1, trainedReps, trainedWeightKg, 30L),
                    workoutSet(41L, 2, trainedReps, trainedWeightKg, 30L),
                    workoutSet(42L, 3, trainedReps, trainedWeightKg, 30L),
                ),
                trainingPlans = listOf(
                    com.thrym.shared.backup.BackupTrainingPlan(10L, "Push", 1_000L),
                ),
                planExercises = listOf(
                    BackupPlanExercise(
                        id = 100L,
                        planId = 10L,
                        exerciseId = 1L,
                        orderIndex = 0,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = weightKg,
                        progression = config,
                    ),
                ),
                workoutPlanTargets = listOf(
                    BackupWorkoutPlanTarget(
                        id = 30L,
                        sessionId = 20L,
                        planId = 10L,
                        exerciseId = 1L,
                        orderIndex = 0,
                        target = BackupProgressionTarget(3, 8, weightKg),
                        progression = config,
                    ),
                ),
            )
        }
    }

    @Test
    fun acceptedStepOfAnAssistedExerciseTakesSupportAway() = runTest {
        val store = singleSessionStore(weightKg = -20.0)
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 9_000L })
        lifecycle.generateForFinishedSession(20L)
        val suggestion = store.snapshot().progressionSuggestions.single()
        assertEquals(-17.5, suggestion.suggestedTarget?.weightKg)

        assertEquals(setOf(suggestion.id), lifecycle.autoApplySafeIncreases(20L))

        assertEquals(-17.5, store.snapshot().planExercises.single().targetWeightKg)
        assertEquals("ACCEPTED", store.snapshot().progressionSuggestions.single().status)
    }

    private fun twoSessionStore(firstWeight: Double, secondWeight: Double): SharedStateStore {
        val store = newStore()
        val config = linearConfig()
        return runBlockingStoreTransaction(store) { state ->
            state.copy(
                workoutSessions = listOf(
                    BackupWorkoutSession(20L, 1_000L, 2_000L, 1L, "A", "", planId = 10L),
                    BackupWorkoutSession(21L, 3_000L, 4_000L, 1L, "B", "", planId = 10L),
                ),
                workoutSets = listOf(
                    workoutSet(40L, 1, 7, firstWeight, 30L, sessionId = 20L),
                    workoutSet(41L, 2, 7, firstWeight, 30L, sessionId = 20L),
                    workoutSet(42L, 3, 7, firstWeight, 30L, sessionId = 20L),
                    workoutSet(50L, 1, 7, secondWeight, 31L, sessionId = 21L),
                    workoutSet(51L, 2, 7, secondWeight, 31L, sessionId = 21L),
                    workoutSet(52L, 3, 7, secondWeight, 31L, sessionId = 21L),
                ),
                trainingPlans = listOf(
                    com.thrym.shared.backup.BackupTrainingPlan(10L, "Push", 1_000L),
                ),
                planExercises = listOf(
                    BackupPlanExercise(100L, 10L, 1L, 0, targetSets = 3, targetReps = 8, targetWeightKg = 100.0, progression = config),
                ),
                workoutPlanTargets = listOf(
                    BackupWorkoutPlanTarget(30L, 20L, 10L, 1L, 0, target = BackupProgressionTarget(3, 8, 100.0), progression = config),
                    BackupWorkoutPlanTarget(31L, 21L, 10L, 1L, 0, target = BackupProgressionTarget(3, 8, 100.0), progression = config),
                ),
            )
        }
    }

    @Test
    fun replacedTargetGetsNoOutcomeAndTheNextOneChainsToTheOneBefore() = runTest {
        val store = replacedSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 12_000L })

        assertEquals(2, lifecycle.generateMissingOutcomes())

        val rows = store.snapshot().progressionSuggestions.associateBy { it.sourceTargetSnapshotId }
        assertEquals(setOf(30L, 32L), rows.keys)
        assertEquals("REPEAT_TARGET", rows.getValue(30L).reasonCode)
        // The second failure in a row: the replaced slot 31 does not break the chain.
        assertEquals("STALL_BACKOFF", rows.getValue(32L).reasonCode)
        assertEquals("PENDING", rows.getValue(32L).status)
        assertEquals(90.0, rows.getValue(32L).suggestedTarget?.weightKg)
        assertEquals(0, lifecycle.generateMissingOutcomes())
    }

    @Test
    fun nextWorkoutOfAAfterAReplacedOneStillProgresses() = runTest {
        val store = replacedSessionStore()
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 12_000L })

        assertEquals(1, lifecycle.generateForFinishedSession(20L).insertedCount)
        assertEquals(0, lifecycle.generateForFinishedSession(21L).insertedCount)
        assertEquals(1, lifecycle.generateForFinishedSession(22L).insertedCount)
    }

    @Test
    fun aReplacedSlotDoesNotMakeAnOlderSuggestionStale() = runTest {
        val store = replacedSessionStore(firstReps = 8, withNextSession = false)
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 12_000L })

        lifecycle.generateMissingOutcomes()

        assertEquals(
            "PENDING",
            store.snapshot().progressionSuggestions.single { it.sourceTargetSnapshotId == 30L }.status,
        )
    }

    /**
     * Session 20 trains A (exercise 1) at target 30. In session 21 the slot (target 31) is replaced
     * by exercise 2 after one set of A, and exercise 2 is kept apart from its history. Session 22
     * trains A again at target 32.
     */
    private fun replacedSessionStore(firstReps: Int = 7, withNextSession: Boolean = true): SharedStateStore {
        val store = newStore(
            additionalExercises = listOf(
                BackupExercise(2L, "Kurzhantelbankdruecken", "BRUST", "TRIZEPS", "KURZHANTEL", false),
            ),
        )
        val config = linearConfig()
        val target = BackupProgressionTarget(3, 8, 100.0)
        return runBlockingStoreTransaction(store) { state ->
            state.copy(
                workoutSessions = listOfNotNull(
                    BackupWorkoutSession(20L, 1_000L, 2_000L, 1L, "Push", "", planId = 10L),
                    BackupWorkoutSession(21L, 3_000L, 4_000L, 1L, "Push", "", planId = 10L),
                    BackupWorkoutSession(22L, 5_000L, 6_000L, 1L, "Push", "", planId = 10L)
                        .takeIf { withNextSession },
                ),
                workoutSets = listOf(
                    workoutSet(40L, 1, firstReps, 100.0, 30L),
                    workoutSet(41L, 2, firstReps, 100.0, 30L),
                    workoutSet(42L, 3, firstReps, 100.0, 30L),
                    workoutSet(50L, 1, 8, 100.0, 31L, sessionId = 21L),
                    workoutSet(60L, 1, 8, 40.0, null, sessionId = 21L, exerciseId = 2L, excluded = true),
                    workoutSet(61L, 2, 8, 40.0, null, sessionId = 21L, exerciseId = 2L, excluded = true),
                    workoutSet(62L, 3, 8, 40.0, null, sessionId = 21L, exerciseId = 2L, excluded = true),
                ) + if (withNextSession) {
                    listOf(
                        workoutSet(70L, 1, 7, 100.0, 32L, sessionId = 22L),
                        workoutSet(71L, 2, 7, 100.0, 32L, sessionId = 22L),
                        workoutSet(72L, 3, 7, 100.0, 32L, sessionId = 22L),
                    )
                } else {
                    emptyList()
                },
                trainingPlans = listOf(
                    com.thrym.shared.backup.BackupTrainingPlan(10L, "Push", 1_000L),
                ),
                planExercises = listOf(
                    BackupPlanExercise(100L, 10L, 1L, 0, targetSets = 3, targetReps = 8, targetWeightKg = 100.0, progression = config),
                ),
                workoutPlanTargets = listOfNotNull(
                    BackupWorkoutPlanTarget(30L, 20L, 10L, 1L, 0, target = target, progression = config),
                    BackupWorkoutPlanTarget(
                        31L, 21L, 10L, 1L, 0, target = target, progression = config,
                        replacementExerciseId = 2L, replacementCountsForHistory = false,
                    ),
                    BackupWorkoutPlanTarget(32L, 22L, 10L, 1L, 0, target = target, progression = config)
                        .takeIf { withNextSession },
                ),
            )
        }
    }

    private fun twoIndependentPendingStore(): SharedStateStore {
        val store = newStore(
            additionalExercises = listOf(
                BackupExercise(2L, "Kniebeuge", "BEINE", "GESAEß", "LANGHANTEL", false),
            ),
        )
        val config = linearConfig()
        return runBlockingStoreTransaction(store) { state ->
            state.copy(
                workoutSessions = listOf(
                    BackupWorkoutSession(20L, 1_000L, 2_000L, 1L, "Push", "", planId = 10L),
                ),
                workoutSets = listOf(
                    workoutSet(40L, 1, 8, 100.0, 30L, exerciseId = 1L),
                    workoutSet(41L, 2, 8, 100.0, 30L, exerciseId = 1L),
                    workoutSet(42L, 3, 8, 100.0, 30L, exerciseId = 1L),
                    workoutSet(50L, 1, 8, 60.0, 31L, exerciseId = 2L),
                    workoutSet(51L, 2, 8, 60.0, 31L, exerciseId = 2L),
                    workoutSet(52L, 3, 8, 60.0, 31L, exerciseId = 2L),
                ),
                trainingPlans = listOf(
                    com.thrym.shared.backup.BackupTrainingPlan(10L, "Push", 1_000L),
                ),
                planExercises = listOf(
                    BackupPlanExercise(
                        id = 100L,
                        planId = 10L,
                        exerciseId = 1L,
                        orderIndex = 0,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = 100.0,
                        progression = config,
                    ),
                    BackupPlanExercise(
                        id = 101L,
                        planId = 10L,
                        exerciseId = 2L,
                        orderIndex = 1,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = 60.0,
                        progression = config,
                    ),
                ),
                workoutPlanTargets = listOf(
                    BackupWorkoutPlanTarget(
                        id = 30L,
                        sessionId = 20L,
                        planId = 10L,
                        exerciseId = 1L,
                        orderIndex = 0,
                        target = BackupProgressionTarget(3, 8, 100.0),
                        progression = config,
                    ),
                    BackupWorkoutPlanTarget(
                        id = 31L,
                        sessionId = 20L,
                        planId = 10L,
                        exerciseId = 2L,
                        orderIndex = 1,
                        target = BackupProgressionTarget(3, 8, 60.0),
                        progression = config,
                    ),
                ),
            )
        }
    }

    private fun workoutSet(
        id: Long,
        setNumber: Int,
        reps: Int,
        weightKg: Double,
        targetId: Long?,
        sessionId: Long = 20L,
        exerciseId: Long = 1L,
        excluded: Boolean = false,
    ) = BackupWorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        setType = NORMAL_SET_TYPE,
        completedAt = 1_000L + id,
        planTargetSnapshotId = targetId,
        excludedFromExerciseHistory = excluded,
    )

    private fun linearConfig() = BackupProgressionConfig(
        scheme = "LINEAR",
        incrementValue = 2.5,
        incrementUnit = "METRIC",
        incrementKg = 2.5,
        stallThreshold = 2,
        backoffPercent = 10.0,
        ruleRevision = 1,
    )

    private fun newStore(
        additionalExercises: List<BackupExercise> = emptyList(),
    ): SharedStateStore = SharedStateStore(
        persistence = MemoryPersistence(),
        seedExercises = listOf(
            BackupExercise(1L, "Bankdruecken", "BRUST", "TRIZEPS", "LANGHANTEL", false),
        ) + additionalExercises,
        nowEpochMillis = { 500L },
    )

    private fun runBlockingStoreTransaction(
        store: SharedStateStore,
        transform: (com.thrym.shared.backup.BackupPayloadV1) -> com.thrym.shared.backup.BackupPayloadV1,
    ): SharedStateStore {
        kotlinx.coroutines.runBlocking { store.transact(transform) }
        return store
    }

    private class MemoryPersistence : SharedStatePersistence {
        private var serialized: String? = null

        override fun read(): String? = serialized

        override fun writeAtomically(serialized: String) {
            this.serialized = serialized
        }
    }
}
