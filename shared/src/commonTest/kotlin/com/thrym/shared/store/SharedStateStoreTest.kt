package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPersonalRecord
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.DROP_SET_TYPE
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.readinessdata.ReadinessCheckIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString

class SharedStateStoreTest {

    private val payloadFormat = kotlinx.serialization.json.Json {
        encodeDefaults = true
        explicitNulls = true
    }

    private val exercise = BackupExercise(
        id = 1L,
        name = "Bench press",
        primaryMuscleGroup = "CHEST",
        secondaryMuscleGroups = "TRICEPS",
        category = "BARBELL",
        isCustom = false,
    )

    @Test
    fun firstLaunchSeedsAndPersistsCatalog() {
        val persistence = MemoryPersistence()

        val store = newStore(persistence)

        assertEquals(listOf(exercise), store.snapshot().exercises)
        assertEquals(1, persistence.writeCount)
        assertTrue(persistence.value.orEmpty().contains("Bench press"))
    }

    @Test
    fun workoutPlanSessionAndSetRoundTripAsOneGraph() = runTest {
        val persistence = MemoryPersistence()
        var now = 1_000L
        val store = newStore(persistence) { now }
        val planId = store.saveTrainingPlan(
            plan = BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            exercises = listOf(
                BackupPlanExercise(
                    id = 0L,
                    planId = 0L,
                    exerciseId = exercise.id,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 8,
                    targetWeightKg = 60.0,
                ),
            ),
        )
        val sessionId = store.startWorkout(name = "Monday", planId = planId)
        val target = store.snapshot().workoutPlanTargets.single()
        val setId = store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 60.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
                planTargetSnapshotId = target.id,
            ),
        )
        now = 2_000L
        store.finishWorkout(sessionId)

        val snapshot = store.snapshot()
        assertEquals(planId, snapshot.trainingPlans.single().id)
        assertEquals(sessionId, snapshot.workoutSessions.single().id)
        assertEquals(setId, snapshot.workoutSets.single().id)
        assertEquals(target.id, snapshot.workoutSets.single().planTargetSnapshotId)
        assertEquals(1L, snapshot.workoutSessions.single().durationSeconds)

        val reloaded = newStore(MemoryPersistence(persistence.value))
        assertEquals(snapshot, reloaded.snapshot())
    }

    /** Undo brings a set back with its number, which the next set may have taken in the meantime. */
    @Test
    fun aRestoredSetWhoseNumberIsTakenGetsTheNextFreeOne() = runTest {
        val store = newStore(MemoryPersistence())
        val planId = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            listOf(
                BackupPlanExercise(
                    id = 0L, planId = 0L, exerciseId = exercise.id, orderIndex = 0,
                    targetSets = 3, targetReps = 8, targetWeightKg = 60.0,
                    progression = BackupProgressionConfig("LINEAR", 2.5, "METRIC", 2.5, ruleRevision = 2),
                ),
            ),
        )
        val session = store.startWorkout("Push", planId)
        val targetId = store.snapshot().workoutPlanTargets.single().id
        fun set(number: Int, targetId: Long?) = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = exercise.id, setNumber = number, reps = 8, weightKg = 60.0,
            setType = NORMAL_SET_TYPE, completedAt = 1_000L, planTargetSnapshotId = targetId,
        )
        (1..2).forEach { store.addSet(set(it, targetId)) }
        val deleted = store.addSet(set(3, targetId))
        // A free set of the same exercise counts on its own.
        store.addSet(set(1, targetId = null))
        store.deleteSet(deleted)
        store.addSet(set(3, targetId))

        store.addSet(set(3, targetId), restoredExcludedFromExerciseHistory = null)

        val sets = store.snapshot().workoutSets
        assertEquals(listOf(1, 2, 3, 4), sets.filter { it.planTargetSnapshotId == targetId }.map { it.setNumber })
        assertEquals(listOf(1), sets.filter { it.planTargetSnapshotId == null }.map { it.setNumber })
        store.finishWorkout(session)
        ProgressionLifecycle(store) { 2_000L }.generateForFinishedSession(session)
        assertEquals("LOAD_ADVANCED", store.snapshot().progressionSuggestions.single().reasonCode)
    }

    @Test
    fun startWorkoutResumesMatchingRequestedContextAndGenericResume() = runTest {
        val store = newStore(MemoryPersistence())
        val planId = store.saveTrainingPlan(
            plan = BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            exercises = emptyList(),
        )
        val metaPlanId = store.saveMetaTrainingPlan(
            plan = BackupMetaTrainingPlan(id = 0L, name = "Upper", createdAt = 0L),
            items = emptyList(),
        )

        val activeSessionId = store.startWorkout(
            name = "Push",
            planId = planId,
            metaPlanId = metaPlanId,
        )

        assertEquals(
            activeSessionId,
            store.startWorkout(planId = planId, metaPlanId = metaPlanId),
        )
        // Plan-list and meta-plan callers provide only the context they selected; an omitted
        // identifier is intentionally treated as unspecified for the active-session match.
        assertEquals(activeSessionId, store.startWorkout(planId = planId))
        assertEquals(activeSessionId, store.startWorkout(metaPlanId = metaPlanId))
        // A caller without plan context is the dashboard's generic resume action.
        assertEquals(activeSessionId, store.startWorkout())
        assertEquals(1, store.snapshot().workoutSessions.count { it.endTime == null })
    }

    @Test
    fun startWorkoutRejectsDifferentRequestedPlanOrMetaPlanWithoutMutation() = runTest {
        val store = newStore(MemoryPersistence())
        val firstPlanId = store.saveTrainingPlan(
            plan = BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            exercises = emptyList(),
        )
        val secondPlanId = store.saveTrainingPlan(
            plan = BackupTrainingPlan(id = 0L, name = "Pull", createdAt = 0L),
            exercises = emptyList(),
        )
        val firstMetaPlanId = store.saveMetaTrainingPlan(
            plan = BackupMetaTrainingPlan(id = 0L, name = "Upper", createdAt = 0L),
            items = emptyList(),
        )
        val secondMetaPlanId = store.saveMetaTrainingPlan(
            plan = BackupMetaTrainingPlan(id = 0L, name = "Lower", createdAt = 0L),
            items = emptyList(),
        )
        val activeSessionId = store.startWorkout(
            name = "Push",
            planId = firstPlanId,
            metaPlanId = firstMetaPlanId,
        )
        val before = store.snapshot()

        val planConflict = assertFailsWith<IllegalStateException> {
            store.startWorkout(planId = secondPlanId)
        }
        assertTrue(planConflict.message.orEmpty().contains("anderes Training aktiv"))
        assertFailsWith<IllegalStateException> {
            store.startWorkout(metaPlanId = secondMetaPlanId)
        }

        assertEquals(before, store.snapshot())
        assertEquals(activeSessionId, store.snapshot().workoutSessions.single().id)
    }

    @Test
    fun failedAtomicWriteDoesNotPublishCandidate() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val before = store.snapshot()
        persistence.failWrites = true

        assertFailsWith<IllegalStateException> {
            store.saveExercise(
                exercise.copy(id = 0L, name = "Pull-up", isCustom = true),
            )
        }

        assertEquals(before, store.snapshot())
    }

    @Test
    fun importRejectsSnapshotThatChangedAfterBackupPreview() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val expectedSnapshot = store.snapshot()
        val serializedImport = store.exportJson()

        store.saveExercise(exercise.copy(id = 0L, name = "Pull-up", isCustom = true))
        val changedSnapshot = store.snapshot()
        val changedSerialized = persistence.value
        val writesBeforeStaleImport = persistence.writeCount

        assertFailsWith<IllegalStateException> {
            store.importJsonIfUnchanged(serializedImport, expectedSnapshot)
        }

        assertEquals(changedSnapshot, store.snapshot())
        assertEquals(changedSerialized, persistence.value)
        assertEquals(writesBeforeStaleImport, persistence.writeCount)
    }

    @Test
    fun guardedImportSavesCanonicalRecoveryBeforePublishingCandidate() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val expectedSnapshot = store.snapshot()
        val imported = expectedSnapshot.copy(
            exercises = listOf(exercise.copy(id = 42L, name = "Imported")),
        )
        val importedJson = kotlinx.serialization.json.Json {
            encodeDefaults = true
            explicitNulls = true
        }.encodeToString(imported)
        var recovery: RecoverySnapshot? = null

        store.importJsonIfUnchangedWithRecovery(
            serialized = importedJson,
            expectedSnapshot = expectedSnapshot,
        ) { snapshot ->
            recovery = snapshot
        }

        val savedRecovery = requireNotNull(recovery)
        assertEquals(expectedSnapshot, savedRecovery.payload)
        assertEquals(
            expectedSnapshot,
            SharedStateStore.decodeAndUpgradeForPreview(savedRecovery.serialized),
        )
        // The backup's exercise, then the built-ins the import appends (BuiltInCatalogUpgrades).
        assertEquals(listOf("Imported") + builtInsAfterIronLog, store.snapshot().exercises.map { it.name })
    }

    @Test
    fun recoveryWriteFailureLeavesGuardedImportUntouched() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val before = store.snapshot()
        val beforeSerialized = persistence.value
        val importedJson = store.exportJson()

        assertFailsWith<IllegalStateException> {
            store.importJsonIfUnchangedWithRecovery(
                serialized = importedJson,
                expectedSnapshot = before,
            ) {
                error("recovery adapter failed")
            }
        }

        assertEquals(before, store.snapshot())
        assertEquals(beforeSerialized, persistence.value)
    }

    @Test
    fun restoreWithRecoveryGuardsCurrentGraphAndSavesItBeforeReplacement() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val original = store.snapshot()
        val imported = original.copy(
            exercises = listOf(exercise.copy(id = 42L, name = "Imported")),
        )
        val importedJson = kotlinx.serialization.json.Json {
            encodeDefaults = true
            explicitNulls = true
        }.encodeToString(imported)
        var importedRecovery: RecoverySnapshot? = null
        store.importJsonIfUnchangedWithRecovery(
            serialized = importedJson,
            expectedSnapshot = original,
        ) { importedRecovery = it }
        val candidate = requireNotNull(importedRecovery)

        var restoreRecovery: RecoverySnapshot? = null
        store.restoreWithRecovery(
            candidate = candidate,
            expectedCurrent = store.snapshot(),
        ) { restoreRecovery = it }

        // Import and restore both append the built-ins a graph lacks (BuiltInCatalogUpgrades).
        assertEquals(BuiltInCatalogUpgrades.upgradeImported(imported), restoreRecovery?.payload)
        assertEquals(BuiltInCatalogUpgrades.upgradeImported(original), store.snapshot())
    }

    @Test
    fun staleRestoreRejectsBeforeRecoveryWrite() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val original = store.snapshot()
        val candidate = RecoverySnapshot(
            payload = original,
            serialized = store.exportJson(),
        )
        store.saveExercise(exercise.copy(id = 0L, name = "Changed", isCustom = true))
        val before = store.snapshot()
        val writesBefore = persistence.writeCount
        var callbackCalled = false

        assertFailsWith<IllegalStateException> {
            store.restoreWithRecovery(
                candidate = candidate,
                expectedCurrent = original,
            ) {
                callbackCalled = true
            }
        }

        assertFalse(callbackCalled)
        assertEquals(before, store.snapshot())
        assertEquals(writesBefore, persistence.writeCount)
    }

    @Test
    fun malformedPersistedStateFailsClosed() {
        val exception = assertFailsWith<IllegalArgumentException> {
            newStore(MemoryPersistence("{not-json"))
        }

        assertTrue(exception.message.orEmpty().contains("Malformed workout state"))
    }

    @Test
    fun positivePlanExerciseIdMustBelongToEditedPlan() = runTest {
        val store = newStore(MemoryPersistence())
        val planId = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            listOf(
                BackupPlanExercise(
                    id = 0L,
                    planId = 0L,
                    exerciseId = exercise.id,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 8,
                    targetWeightKg = 60.0,
                ),
            ),
        )

        assertFailsWith<IllegalArgumentException> {
            store.saveTrainingPlan(
                BackupTrainingPlan(id = planId, name = "Push", createdAt = 0L),
                listOf(
                    BackupPlanExercise(
                        id = 999L,
                        planId = planId,
                        exerciseId = exercise.id,
                        orderIndex = 0,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = 60.0,
                    ),
                ),
            )
        }
    }

    /** Such a set is hidden in the history, so its weight must not stay the best. */
    @Test
    fun aSetWithoutRepsHoldsNoPersonalRecord() = runTest {
        val store = newStore(MemoryPersistence())
        val session = store.startWorkout(name = "History")
        fun set(number: Int, reps: Int, weightKg: Double) = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = exercise.id, setNumber = number, reps = reps, weightKg = weightKg,
            setType = NORMAL_SET_TYPE, completedAt = 1_000L,
        )
        val heavy = store.addSet(set(1, 5, 90.0).copy(setType = "FAILURE"))
        store.addSet(set(2, 1, 85.0))
        store.finishWorkout(session)

        store.updateSet(store.snapshot().workoutSets.single { it.id == heavy }.copy(reps = 0))

        val records = store.snapshot().personalRecords.associate { it.type to it.value }
        assertEquals(85.0, records["MAX_WEIGHT"])
        assertEquals(85.0, records["MAX_E1RM"])
    }

    /** Any other set without reps would vanish from the history and could not be corrected any more. */
    @Test
    fun onlyASetToFailureCanHaveNoReps() = runTest {
        val store = newStore(MemoryPersistence())
        val session = store.startWorkout(name = "History")
        fun set(type: String, reps: Int) = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = exercise.id, setNumber = 1, reps = reps, weightKg = 60.0,
            setType = type, completedAt = 1_000L,
        )

        assertFailsWith<IllegalArgumentException> { store.addSet(set("NORMAL", 0)) }
        assertFailsWith<IllegalArgumentException> { store.addSet(set("FAILURE", -1)) }
        store.addSet(set("FAILURE", 0))
        store.addSet(set("NORMAL", 5))
        val before = store.snapshot()
        assertFailsWith<IllegalArgumentException> {
            store.updateSet(before.workoutSets.single { it.setType == "NORMAL" }.copy(reps = 0))
        }

        assertEquals(before, store.snapshot())
        assertEquals(listOf(0, 5), before.workoutSets.map { it.reps })
    }

    @Test
    fun notesAreStoredWithoutTheSpaceAroundThem() = runTest {
        val store = newStore(MemoryPersistence())
        store.startWorkout(name = "History")

        store.updateSession(store.snapshot().workoutSessions.single().copy(notes = " Line 1\nLine 2 \n"))

        assertEquals("Line 1\nLine 2", store.snapshot().workoutSessions.single().notes)
    }

    @Test
    fun rpeStaysOnItsScaleButAnImportedValueSurvivesAnEdit() = runTest {
        val store = newStore(MemoryPersistence())
        val session = store.startWorkout(name = "History")
        val set = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = exercise.id, setNumber = 1, reps = 5, weightKg = 60.0,
            setType = NORMAL_SET_TYPE, completedAt = 1_000L,
        )
        listOf(0.0, 10.5, Double.NaN).forEach { rpe ->
            assertFailsWith<IllegalArgumentException> { store.addSet(set.copy(rpe = rpe)) }
        }
        store.addSet(set.copy(rpe = 8.0))
        store.importJson(store.exportJson().replace(Regex("\"rpe\": ?8.0"), "\"rpe\":0.0"))
        val imported = store.snapshot().workoutSets.single()
        assertEquals(0.0, imported.rpe)

        store.updateSet(imported.copy(reps = 6))
        assertEquals(6 to 0.0, store.snapshot().workoutSets.single().let { it.reps to it.rpe })
        assertFailsWith<IllegalArgumentException> { store.updateSet(imported.copy(rpe = 0.5)) }

        // Undo brings back what was deleted.
        store.deleteSet(imported.id)
        store.addSet(imported.copy(id = 0L), restoredExcludedFromExerciseHistory = false)
        assertEquals(0.0, store.snapshot().workoutSets.single().rpe)
    }

    /** Backups may hold a set without reps. Deleting it by mistake must not lose it. */
    @Test
    fun undoBringsAnImportedSetWithoutRepsBack() = runTest {
        val store = newStore(MemoryPersistence())
        val session = store.startWorkout(name = "History")
        val set = BackupWorkoutSet(
            id = 0L, sessionId = session, exerciseId = exercise.id, setNumber = 1, reps = 5, weightKg = 60.0,
            setType = NORMAL_SET_TYPE, completedAt = 1_000L,
        )
        store.addSet(set)
        store.importJson(store.exportJson().replace(Regex("\"reps\": ?5"), "\"reps\":0"))
        val imported = store.snapshot().workoutSets.single()
        assertEquals(0, imported.reps)

        store.deleteSet(imported.id)
        store.addSet(imported.copy(id = 0L), restoredExcludedFromExerciseHistory = false)

        assertEquals(0, store.snapshot().workoutSets.single().reps)
    }

    @Test
    fun sessionCrudAndDeletionRebuildPersonalRecords() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val firstSession = store.startWorkout(name = "Heavy")
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = firstSession,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 100.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
            ),
        )
        now = 2_000L
        store.finishWorkout(firstSession)

        now = 3_000L
        val secondSession = store.startWorkout(name = "Light")
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = secondSession,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 4,
                weightKg = 80.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
            ),
        )
        now = 4_000L
        store.finishWorkout(secondSession)

        val storedSecond = store.snapshot().workoutSessions.single { it.id == secondSession }
        store.updateSession(storedSecond.copy(name = "Light edited", notes = "Keep form"))
        store.deleteSession(firstSession)

        val afterDelete = store.snapshot()
        assertEquals(1, afterDelete.workoutSessions.size)
        assertEquals("Light edited", afterDelete.workoutSessions.single().name)
        assertEquals(80.0, afterDelete.personalRecords.single { it.type == "MAX_WEIGHT" }.value)
        assertEquals(4.0, afterDelete.personalRecords.single { it.type == "MAX_REPS" }.value)
        assertEquals(320.0, afterDelete.personalRecords.single { it.type == "MAX_VOLUME" }.value)

        val cancelledSession = store.startWorkout(name = "Abandoned")
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = cancelledSession,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 20,
                weightKg = 200.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
            ),
        )
        store.cancelWorkout(cancelledSession)

        val afterCancel = store.snapshot()
        assertTrue(afterCancel.workoutSessions.none { it.id == cancelledSession })
        assertEquals(80.0, afterCancel.personalRecords.single { it.type == "MAX_WEIGHT" }.value)
        assertTrue(afterCancel.workoutSets.none { it.sessionId == cancelledSession })
    }

    @Test
    fun completedHistorySetUpdateRebuildsRecordsAndKeepsIdentityImmutable() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val sessionId = store.startWorkout(name = "History")
        val setId = store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 100.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
            ),
        )
        now = 2_000L
        store.finishWorkout(sessionId)

        val stored = store.snapshot().workoutSets.single()
        store.updateSet(stored.copy(reps = 8, weightKg = 90.0, rpe = 8.0))

        val updated = store.snapshot().workoutSets.single()
        assertEquals(setId, updated.id)
        assertEquals(stored.sessionId, updated.sessionId)
        assertEquals(stored.exerciseId, updated.exerciseId)
        assertEquals(stored.setNumber, updated.setNumber)
        assertEquals(stored.setType, updated.setType)
        assertEquals(stored.completedAt, updated.completedAt)
        assertEquals(stored.planTargetSnapshotId, updated.planTargetSnapshotId)
        assertEquals(90.0, updated.weightKg)
        assertEquals(8, updated.reps)
        assertEquals(90.0, store.snapshot().personalRecords.single { it.type == "MAX_WEIGHT" }.value)
        assertEquals(8.0, store.snapshot().personalRecords.single { it.type == "MAX_REPS" }.value)

        val beforeIdentityFailure = store.snapshot()
        assertFailsWith<IllegalArgumentException> {
            store.updateSet(updated.copy(setType = DROP_SET_TYPE))
        }
        assertEquals(beforeIdentityFailure, store.snapshot())
    }

    @Test
    fun completedHistorySetEditStalesPendingProgressionWithoutChangingSourceSnapshot() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val config = linearProgressionConfig()
        val planId = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            listOf(
                BackupPlanExercise(
                    id = 0L,
                    planId = 0L,
                    exerciseId = exercise.id,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 8,
                    targetWeightKg = 100.0,
                    progression = config,
                ),
            ),
        )
        val sessionId = store.startWorkout(name = "Push", planId = planId)
        val targetId = store.snapshot().workoutPlanTargets.single().id
        repeat(3) { index ->
            store.addSet(
                BackupWorkoutSet(
                    id = 0L,
                    sessionId = sessionId,
                    exerciseId = exercise.id,
                    setNumber = index + 1,
                    reps = 8,
                    weightKg = 100.0,
                    setType = NORMAL_SET_TYPE,
                    completedAt = now + index,
                    planTargetSnapshotId = targetId,
                ),
            )
        }
        now = 2_000L
        store.finishWorkout(sessionId)
        ProgressionLifecycle(store, nowEpochMillis = { 3_000L })
            .generateForFinishedSession(sessionId)

        val before = store.snapshot().progressionSuggestions.single()
        assertEquals("PENDING", before.status)
        val sourceTarget = before.sourceTarget
        val countedSetIds = before.countedSetIds
        val editedSet = store.snapshot().workoutSets.first()
        now = 3_000L
        store.updateSet(editedSet.copy(weightKg = 95.0))

        val after = store.snapshot().progressionSuggestions.single()
        assertEquals("STALE", after.status)
        assertEquals(sourceTarget, after.sourceTarget)
        assertEquals(countedSetIds, after.countedSetIds)
        assertEquals(3_000L, after.decidedAtEpochMillis)
    }

    @Test
    fun deletingCompletedSetKeepsAcceptedProgressionHistoryAndRebuildsRecords() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val config = linearProgressionConfig()
        val planId = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            listOf(
                BackupPlanExercise(
                    id = 0L,
                    planId = 0L,
                    exerciseId = exercise.id,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 8,
                    targetWeightKg = 100.0,
                    progression = config,
                ),
            ),
        )
        val sessionId = store.startWorkout(name = "Push", planId = planId)
        val targetId = store.snapshot().workoutPlanTargets.single().id
        repeat(3) { index ->
            store.addSet(
                BackupWorkoutSet(
                    id = 0L,
                    sessionId = sessionId,
                    exerciseId = exercise.id,
                    setNumber = index + 1,
                    reps = 8,
                    weightKg = 100.0,
                    setType = NORMAL_SET_TYPE,
                    completedAt = now + index,
                    planTargetSnapshotId = targetId,
                ),
            )
        }
        now = 2_000L
        store.finishWorkout(sessionId)
        val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 3_000L })
        lifecycle.generateForFinishedSession(sessionId)
        val pending = store.snapshot().progressionSuggestions.single()
        val accepted = assertIs<ProgressionDecisionResult.Accepted>(
            lifecycle.acceptSuggestion(
                suggestionId = pending.id,
                finalTarget = requireNotNull(pending.suggestedTarget),
            ),
        )
        assertEquals(setOf(pending.id), accepted.suggestionIds)
        val acceptedBeforeDelete = store.snapshot().progressionSuggestions.single()
        val sourceTarget = acceptedBeforeDelete.sourceTarget
        val evidenceIds = acceptedBeforeDelete.countedSetIds
        val deletedSet = store.snapshot().workoutSets.first()

        store.deleteSet(deletedSet.id)

        val after = store.snapshot()
        val acceptedAfterDelete = after.progressionSuggestions.single()
        assertEquals("ACCEPTED", acceptedAfterDelete.status)
        assertEquals(sourceTarget, acceptedAfterDelete.sourceTarget)
        assertEquals(evidenceIds, acceptedAfterDelete.countedSetIds)
        assertEquals(2, after.workoutSets.size)
        assertEquals(100.0, after.personalRecords.single { it.type == "MAX_WEIGHT" }.value)
        assertEquals(8.0, after.personalRecords.single { it.type == "MAX_REPS" }.value)
        assertEquals(102.5, after.planExercises.single().targetWeightKg)
    }

    @Test
    fun metaPlanSkipUsesCurrentRotationAndRejectsActiveWorkout() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val firstPlan = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L),
            emptyList(),
        )
        val secondPlan = store.saveTrainingPlan(
            BackupTrainingPlan(id = 0L, name = "Pull", createdAt = 0L),
            emptyList(),
        )
        val metaPlan = store.saveMetaTrainingPlan(
            BackupMetaTrainingPlan(id = 0L, name = "Upper", createdAt = 0L),
            listOf(
                BackupMetaPlanItem(id = 0L, metaPlanId = 0L, trainingPlanId = firstPlan, orderIndex = 0),
                BackupMetaPlanItem(id = 0L, metaPlanId = 0L, trainingPlanId = secondPlan, orderIndex = 1),
            ),
        )

        // A fresh rotation starts at the first item; a stale dashboard expecting the second item
        // must not create a row.
        assertFalse(store.skipMetaPlan(metaPlan, secondPlan))
        assertTrue(store.snapshot().metaPlanSkips.isEmpty())

        assertTrue(store.skipMetaPlan(metaPlan, firstPlan))
        assertEquals(
            listOf(firstPlan),
            store.snapshot().metaPlanSkips.map { it.trainingPlanId },
        )
        assertEquals(now, store.snapshot().metaPlanSkips.single().skippedAt)

        now = 2_000L
        // The first skip makes the second plan current; using the old first-plan expectation is
        // stale and is rejected atomically.
        assertFalse(store.skipMetaPlan(metaPlan, firstPlan))
        assertTrue(store.skipMetaPlan(metaPlan, secondPlan))

        val activeSession = store.startWorkout(
            name = "Active",
            planId = firstPlan,
            metaPlanId = metaPlan,
        )
        assertFalse(store.skipMetaPlan(metaPlan, firstPlan))
        assertEquals(2, store.snapshot().metaPlanSkips.size)
        store.cancelWorkout(activeSession)
    }

    @Test
    fun startingAMetaPlanWithoutAPlanStartsTheNextWorkoutOfTheRotation() = runTest {
        var now = 1_000L
        val store = newStore(MemoryPersistence()) { now }
        val push = store.savePlanWithExercise("Push")
        val pull = store.savePlanWithExercise("Pull")
        val meta = store.saveMeta("Split", push, pull)

        // Callers without a plan know only the meta-plan's name.
        val first = store.startWorkout(name = "Split", metaPlanId = meta)
        store.snapshot().workoutSessions.single().let {
            assertEquals(push to meta, it.planId to it.metaPlanId)
            assertEquals("Push", it.name)
        }
        assertEquals(push, store.snapshot().workoutPlanTargets.single().planId)
        assertEquals(first, store.startWorkout(name = "Split", metaPlanId = meta))
        store.finishWithOneSet(first)

        now = 2_000L
        val second = store.startWorkout(metaPlanId = meta)
        store.snapshot().workoutSessions.single { it.id == second }.let {
            assertEquals(pull, it.planId)
            assertEquals("Pull", it.name)
        }
        store.finishWithOneSet(second)

        now = 3_000L
        // A named plan always wins over the rotation.
        val chosen = store.startWorkout(name = "Pull", planId = pull, metaPlanId = meta)
        assertEquals(pull, store.snapshot().workoutSessions.single { it.id == chosen }.planId)
    }

    @Test
    fun startingAMetaPlanWithoutWorkoutsStaysAnEmptySession() = runTest {
        val store = newStore(MemoryPersistence())
        val meta = store.saveMeta("Split")

        store.startWorkout(name = "Split", metaPlanId = meta)

        val session = store.snapshot().workoutSessions.single()
        assertEquals(null to meta, session.planId to session.metaPlanId)
        assertEquals("Split", session.name)
        assertTrue(store.snapshot().workoutPlanTargets.isEmpty())
    }

    /** The workout pairs only neighbours, so a plan must not keep a group whose exercises are apart. */
    @Test
    fun savingAPlanDissolvesSupersetsThatWereBrokenUp() = runTest {
        val store = newStore(MemoryPersistence())
        val rows = listOf(1, null, 1, 5, 5).mapIndexed { index, group ->
            BackupPlanExercise(
                id = 0L, planId = 0L, exerciseId = exercise.id, orderIndex = index, supersetGroupId = group,
                targetSets = 3, targetReps = 8, targetWeightKg = 60.0,
            )
        }

        store.saveTrainingPlan(BackupTrainingPlan(id = 0L, name = "Push", createdAt = 0L), rows)

        assertEquals(listOf(null, null, null, 1, 1), store.snapshot().planExercises.map { it.supersetGroupId })
    }

    @Test
    fun deletingAMetaPlanKeepsItsPlansByDefault() = runTest {
        val store = newStore(MemoryPersistence())
        val push = store.savePlanWithExercise("Push")
        val meta = store.saveMeta("Split", push)
        store.finishWithOneSet(store.startWorkout(name = "Push", planId = push, metaPlanId = meta))

        store.deleteMetaTrainingPlan(meta)

        val after = store.snapshot()
        assertTrue(after.metaTrainingPlans.isEmpty())
        assertEquals(listOf(push), after.trainingPlans.map { it.id })
        assertEquals(push to null, after.workoutSessions.single().let { it.planId to it.metaPlanId })
        assertEquals(1, after.workoutPlanTargets.size)
    }

    /** Without the plan its targets would go, and with them every exercise that has no set yet. */
    @Test
    fun aPlanTheRunningWorkoutUsesCannotBeDeleted() = runTest {
        val store = newStore(MemoryPersistence())
        val push = store.savePlanWithExercise("Push")
        val pull = store.savePlanWithExercise("Pull")
        val meta = store.saveMeta("Split", push)
        val session = store.startWorkout(name = "Push", planId = push)
        val before = store.snapshot()

        val messages = listOf(
            assertFailsWith<IllegalStateException> { store.deleteTrainingPlan(push) },
            assertFailsWith<IllegalStateException> { store.deleteMetaTrainingPlan(meta, deletePlans = true) },
        ).map { it.message }

        assertEquals(List(2) { PLAN_IN_USE_MESSAGE }, messages)
        assertEquals(before, store.snapshot())
        // What leaves the plan alone stays possible.
        store.deleteTrainingPlan(pull)
        store.deleteMetaTrainingPlan(meta)
        assertEquals(1, store.snapshot().workoutPlanTargets.size)

        store.finishWorkout(session)
        store.deleteTrainingPlan(push)
        assertTrue(store.snapshot().trainingPlans.isEmpty())
    }

    @Test
    fun deletingAMetaPlanWithItsPlansIsOneWriteAndKeepsSharedPlansAndHistory() = runTest {
        var now = 1_000L
        val persistence = MemoryPersistence()
        val store = newStore(persistence) { now }
        val push = store.savePlanWithExercise("Push")
        val shared = store.savePlanWithExercise("Pull")
        val standalone = store.savePlanWithExercise("Legs")
        val meta = store.saveMeta("Split", push, shared, push)
        val otherMeta = store.saveMeta("Other", shared)

        val session = store.startWorkout(name = "Push", planId = push, metaPlanId = meta)
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = session,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 60.0,
                setType = NORMAL_SET_TYPE,
                completedAt = now,
                planTargetSnapshotId = store.snapshot().workoutPlanTargets.single().id,
            ),
        )
        store.finishWorkout(session)
        now = 2_000L
        assertTrue(store.skipMetaPlan(meta, shared))

        val before = store.snapshot()
        persistence.failWrites = true
        assertFailsWith<IllegalStateException> { store.deleteMetaTrainingPlan(meta, deletePlans = true) }
        assertEquals(before, store.snapshot())
        persistence.failWrites = false

        val writes = persistence.writeCount
        store.deleteMetaTrainingPlan(meta, deletePlans = true)

        assertEquals(writes + 1, persistence.writeCount)
        val after = store.snapshot()
        assertEquals(listOf(shared, standalone), after.trainingPlans.map { it.id })
        assertEquals(listOf(shared, standalone), after.planExercises.map { it.planId })
        assertEquals(listOf(otherMeta), after.metaTrainingPlans.map { it.id })
        assertEquals(listOf(otherMeta to shared), after.metaPlanItems.map { it.metaPlanId to it.trainingPlanId })
        assertTrue(after.metaPlanSkips.isEmpty())
        assertTrue(after.workoutPlanTargets.isEmpty())
        assertEquals(null to null, after.workoutSessions.single().let { it.planId to it.metaPlanId })
        assertEquals(before.workoutSets.single().copy(planTargetSnapshotId = null), after.workoutSets.single())
        assertEquals(before.personalRecords, after.personalRecords)
    }

    @Test
    fun importKeepsPayloadExercisesAndOnlyAppendsNewerBuiltIns() = runTest {
        val store = newStore(MemoryPersistence())
        val imported = store.snapshot().copy(
            exercises = listOf(exercise.copy(id = 42L, name = "Imported")),
        )
        val importedJson = kotlinx.serialization.json.Json {
            encodeDefaults = true
            explicitNulls = true
        }.encodeToString(imported)

        val result = store.importJson(importedJson)

        // Local seed rows do not come back; only the built-ins of later catalog versions follow.
        assertEquals(listOf("Imported") + builtInsAfterIronLog, result.exercises.map { it.name })
        assertEquals(List(1 + builtInsAfterIronLog.size) { 42L + it }, result.exercises.map { it.id })
        assertTrue(result.exercises.none { it.id == exercise.id })
    }

    @Test
    fun previewDecoderMatchesCanonicalImportState() {
        val store = newStore(MemoryPersistence())

        val preview = SharedStateStore.decodeAndUpgradeForPreview(store.exportJson())

        assertEquals(store.snapshot(), preview)
    }

    @Test
    fun upsertCheckInRejectsEntirelyEmptyCheckInAndDeleteClearsTheDay() = runTest {
        val store = newStore(MemoryPersistence())
        val date = LocalDate(2026, 9, 11)

        store.upsertCheckIn(ReadinessCheckIn(localDate = date, energy = 3))

        assertFailsWith<IllegalArgumentException> {
            store.upsertCheckIn(ReadinessCheckIn(localDate = date))
        }
        // The rejected write must not have replaced the answered day.
        assertEquals(3, store.snapshot().readinessData.checkIns.single().energy)

        store.deleteCheckIn(date)

        assertTrue(store.snapshot().readinessData.checkIns.isEmpty())
    }

    @Test
    fun individualTargetsRoundTripAndPartialFinishPreservesOpenSlots() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val slots = listOf(
            com.thrym.shared.plans.PlannedSet("WARMUP", 10, 20.0),
            com.thrym.shared.plans.PlannedSet("NORMAL", 8, 60.0),
            com.thrym.shared.plans.PlannedSet("BACKOFF", 10, 55.0))
        val planId = store.saveTrainingPlan(BackupTrainingPlan(0, "Push", 0), listOf(
            BackupPlanExercise(0, 0, exercise.id, 0, targetSets = 2, targetReps = 8, targetWeightKg = 60.0, setTargets = slots)))
        val sessionId = store.startWorkout("Push", planId)
        val target = store.snapshot().workoutPlanTargets.single()
        assertEquals(slots, target.setTargets)
        store.addSet(BackupWorkoutSet(0, sessionId, exercise.id, 1, 9, 20.0, setType = "WARMUP", completedAt = 1000, planTargetSnapshotId = target.id))
        store.addSet(BackupWorkoutSet(0, sessionId, exercise.id, 2, 7, 60.0, setType = "NORMAL", completedAt = 1000, planTargetSnapshotId = target.id))
        store.finishWorkout(sessionId)
        assertEquals(slots, store.snapshot().planExercises.single().setTargets, "Finishing must never modify a plan")
        store.applyPerformedSetTargets(sessionId)
        val expected = listOf(slots[0].copy(reps = 9), slots[1].copy(reps = 7), slots[2])
        assertEquals(expected, store.snapshot().planExercises.single().setTargets)
        assertEquals(slots, store.snapshot().workoutPlanTargets.single().setTargets, "Snapshots remain immutable")
        assertEquals(store.snapshot(), newStore(MemoryPersistence(persistence.value)).snapshot())
    }

    @Test
    fun planRestTimeIsSavedSnapshottedAndSurvivesReloadAndApply() = runTest {
        val persistence = MemoryPersistence()
        val store = newStore(persistence)
        val second = store.saveExercise(exercise.copy(id = 0L, name = "Rows", isCustom = true))
        val planId = store.saveTrainingPlan(BackupTrainingPlan(0, "Push", 0), listOf(
            BackupPlanExercise(0, 0, exercise.id, 0, supersetGroupId = 1, targetSets = 2, targetReps = 8, targetWeightKg = 60.0, restSeconds = 150),
            BackupPlanExercise(0, 0, second, 1, supersetGroupId = 1, targetSets = 2, targetReps = 8, targetWeightKg = 40.0)))
        assertEquals(listOf(150, null), store.snapshot().planExercises.map { it.restSeconds })

        // Each superset member keeps its own value in the frozen snapshot.
        val sessionId = store.startWorkout("Push", planId)
        assertEquals(listOf(150, null), store.snapshot().workoutPlanTargets.sortedBy { it.orderIndex }.map { it.restSeconds })

        // Changing the plan later does not change the running workout.
        val plan = store.snapshot().trainingPlans.single()
        store.saveTrainingPlan(plan, store.snapshot().planExercises.sortedBy { it.orderIndex }.map { it.copy(restSeconds = 60) })
        assertEquals(listOf(150, null), store.snapshot().workoutPlanTargets.sortedBy { it.orderIndex }.map { it.restSeconds })

        // Applying performed sets rewrites the targets but keeps the plan's current rest time
        // (60), not the snapshot's (150). A rest change after the start does not block applying.
        val target = store.snapshot().workoutPlanTargets.single { it.orderIndex == 0 }
        store.saveTrainingPlan(plan, store.snapshot().planExercises.sortedBy { it.orderIndex }.mapIndexed { index, row ->
            row.copy(restSeconds = if (index == 0) 60 else null)
        })
        store.addSet(BackupWorkoutSet(0, sessionId, exercise.id, 1, 10, 60.0, setType = "NORMAL", completedAt = 1000, planTargetSnapshotId = target.id))
        store.finishWorkout(sessionId)
        store.applyPerformedSetTargets(sessionId)
        val applied = store.snapshot().planExercises.single { it.orderIndex == 0 }
        assertEquals(10, applied.setTargets.first().reps)
        assertEquals(60, applied.restSeconds)
        assertEquals(listOf(150, null), store.snapshot().workoutPlanTargets.sortedBy { it.orderIndex }.map { it.restSeconds })

        assertEquals(store.snapshot(), newStore(MemoryPersistence(persistence.value)).snapshot())
    }

    @Test
    fun planRestTimeOutsideTheEditorRangeIsRejected() = runTest {
        val store = newStore(MemoryPersistence())
        listOf(0, 10, 601).forEach { seconds ->
            assertFailsWith<IllegalArgumentException>("rest $seconds") {
                store.saveTrainingPlan(BackupTrainingPlan(0, "Push", 0), listOf(
                    BackupPlanExercise(0, 0, exercise.id, 0, targetSets = 3, targetReps = 8, targetWeightKg = 60.0, restSeconds = seconds)))
            }
        }
        assertTrue(store.snapshot().trainingPlans.isEmpty())
    }

    @Test
    fun individualTargetsRejectStalePlanAndActiveSession() = runTest {
        val store = newStore(MemoryPersistence())
        val planId = store.saveTrainingPlan(BackupTrainingPlan(0, "Push", 0), listOf(
            BackupPlanExercise(0, 0, exercise.id, 0, targetSets = 3, targetReps = 10, targetWeightKg = 60.0)))
        val sessionId = store.startWorkout("Push", planId)
        val target = store.snapshot().workoutPlanTargets.single()
        store.addSet(BackupWorkoutSet(0, sessionId, exercise.id, 1, 9, 60.0, setType = "NORMAL", completedAt = 1000, planTargetSnapshotId = target.id))
        assertFailsWith<IllegalStateException> { store.applyPerformedSetTargets(sessionId) }
        store.finishWorkout(sessionId)
        val plan = store.snapshot().trainingPlans.single()
        val changed = store.snapshot().planExercises.single().copy(targetWeightKg = 70.0)
        store.saveTrainingPlan(plan, listOf(changed))
        assertFailsWith<IllegalStateException> { store.applyPerformedSetTargets(sessionId) }
        assertEquals(70.0, store.snapshot().planExercises.single().targetWeightKg)
    }

    @Test
    fun rebuildingRecordsAcrossExercisesKeepsIdsUnique() = runTest {
        var now = 1_000L
        val second = exercise.copy(id = 2L, name = "Kurzhantelrudern")
        val store = SharedStateStore(
            persistence = MemoryPersistence(),
            seedExercises = listOf(exercise, second),
            nowEpochMillis = { now },
        )
        val sessionId = store.startWorkout(name = "Gym")
        listOf(exercise.id to 100.0, second.id to 60.0).forEachIndexed { index, (exerciseId, weight) ->
            store.addSet(
                BackupWorkoutSet(
                    id = 0L,
                    sessionId = sessionId,
                    exerciseId = exerciseId,
                    setNumber = 1,
                    reps = 5,
                    weightKg = weight,
                    setType = NORMAL_SET_TYPE,
                    completedAt = now + index,
                ),
            )
        }
        val liveIds = store.snapshot().personalRecords.associate { (it.exerciseId to it.type) to it.id }
        assertEquals(6, liveIds.size)
        now = 2_000L
        // Finishing adds the first volume record of the first exercise. It used to take the old id
        // of the second exercise's weight record, and the duplicate blocked the whole save.
        store.finishWorkout(sessionId)

        val records = store.snapshot().personalRecords
        assertEquals(8, records.size)
        assertEquals(8, records.map { it.id }.toSet().size)
        val finishedIds = records.associate { (it.exerciseId to it.type) to it.id }
        liveIds.forEach { (key, id) -> assertEquals(id, finishedIds[key], "record $key changed its id") }
        val maxLiveId = liveIds.values.max()
        assertEquals(
            setOf(maxLiveId + 1, maxLiveId + 2),
            records.filter { it.type == "MAX_VOLUME" }.map { it.id }.toSet(),
        )
    }

    @Test
    fun newRecordsSkipEveryIdOfAnImportedDuplicateRecord() = runTest {
        val store = newStore(MemoryPersistence())
        // A backup may hold two rows for one logical record. Only one of them survives the rebuild,
        // but the new records must not take the id of the other one either.
        store.importJson(
            payloadJson(
                store.snapshot().copy(
                    personalRecords = listOf(
                        BackupPersonalRecord(id = 2L, exerciseId = exercise.id, type = "MAX_WEIGHT", value = 100.0, achievedAt = 500L),
                        BackupPersonalRecord(id = 1L, exerciseId = exercise.id, type = "MAX_WEIGHT", value = 100.0, achievedAt = 400L),
                    ),
                ),
            ),
        )
        val sessionId = store.startWorkout(name = "Gym")

        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 100.0,
                setType = NORMAL_SET_TYPE,
                completedAt = 1_000L,
            ),
        )

        val records = store.snapshot().personalRecords.associate { it.type to it.id }
        assertEquals(1L, records["MAX_WEIGHT"])
        assertEquals(setOf(3L, 4L), setOf(records.getValue("MAX_REPS"), records.getValue("MAX_E1RM")))
    }

    @Test
    fun recordIdAtTheTopOfTheRangeDoesNotBlockNewRecords() = runTest {
        val store = newStore(MemoryPersistence())
        store.importJson(
            payloadJson(
                store.snapshot().copy(
                    personalRecords = listOf(
                        BackupPersonalRecord(id = Long.MAX_VALUE, exerciseId = exercise.id, type = "MAX_WEIGHT", value = 100.0, achievedAt = 500L),
                    ),
                ),
            ),
        )
        val sessionId = store.startWorkout(name = "Gym")

        // A bodyweight set drops the imported weight record and adds a new reps record.
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 0.0,
                setType = NORMAL_SET_TYPE,
                completedAt = 1_000L,
            ),
        )

        val record = store.snapshot().personalRecords.single()
        assertEquals("MAX_REPS", record.type)
        assertEquals(1L, record.id)
    }

    @Test
    fun singleRepSetCountsItsWeightAsE1rm() = runTest {
        val store = newStore(MemoryPersistence())
        val sessionId = store.startWorkout(name = "Heavy")
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 1,
                reps = 1,
                weightKg = 100.0,
                setType = NORMAL_SET_TYPE,
                completedAt = 1_000L,
            ),
        )

        val single = store.snapshot().personalRecords.single { it.type == "MAX_E1RM" }
        assertEquals(100.0, single.value)
        assertEquals(1_000L, single.achievedAt)

        // 90 kg × 4 is an e1RM of 102 kg. Plain Epley would rate the single at 103.3 kg and keep it.
        store.addSet(
            BackupWorkoutSet(
                id = 0L,
                sessionId = sessionId,
                exerciseId = exercise.id,
                setNumber = 2,
                reps = 4,
                weightKg = 90.0,
                setType = NORMAL_SET_TYPE,
                completedAt = 1_500L,
            ),
        )

        val best = store.snapshot().personalRecords.single { it.type == "MAX_E1RM" }
        assertEquals(102.0, best.value, 1e-9)
        assertEquals(1_500L, best.achievedAt)
        assertEquals(single.id, best.id)
    }

    @Test
    fun launchRepairsTheSingleRepE1rmOfOlderIosBuildsOnce() = runTest {
        val persistence = MemoryPersistence()
        val legacy = withSingleRepHistory(
            newStore(persistence).snapshot(),
            e1rmKgByExercise = mapOf(exercise.id to LEGACY_SINGLE_REP_E1RM_KG),
        )
        persistence.value = payloadJson(legacy)

        val store = newStore(persistence)

        val e1rm = store.snapshot().personalRecords.single { it.type == "MAX_E1RM" }
        val legacyE1rm = legacy.personalRecords.single { it.type == "MAX_E1RM" }
        assertEquals(legacyE1rm.id, e1rm.id)
        assertEquals(102.0, e1rm.value, 1e-9)
        assertEquals(1_500L, e1rm.achievedAt)
        assertEquals(
            legacy.personalRecords.filterNot { it.type == "MAX_E1RM" },
            store.snapshot().personalRecords.filterNot { it.type == "MAX_E1RM" },
        )

        // The repaired state is on disk, so the next launch neither changes nor writes anything.
        val writes = persistence.writeCount
        assertEquals(store.snapshot(), newStore(persistence).snapshot())
        assertEquals(writes, persistence.writeCount)
    }

    @Test
    fun importRepairsOnlyE1rmRecordsOfTheOldRule() = runTest {
        val second = exercise.copy(id = 2L, name = "Kniebeuge")
        val store = SharedStateStore(
            persistence = MemoryPersistence(),
            seedExercises = listOf(exercise, second),
            nowEpochMillis = { 1_000L },
        )
        // The second exercise keeps an e1RM that its sets do not explain, e.g. from a set Android
        // deleted later. Only a value of the old iOS rule is repaired.
        val backup = payloadJson(
            withSingleRepHistory(
                store.snapshot(),
                e1rmKgByExercise = mapOf(exercise.id to LEGACY_SINGLE_REP_E1RM_KG, second.id to 110.0),
            ),
        )

        store.importJson(backup)

        val e1rm = store.snapshot().personalRecords
            .filter { it.type == "MAX_E1RM" }
            .associateBy { it.exerciseId }
        assertEquals(102.0, e1rm.getValue(exercise.id).value, 1e-9)
        assertEquals(110.0, e1rm.getValue(second.id).value)
        assertEquals(1_000L, e1rm.getValue(second.id).achievedAt)
        assertEquals(
            BuiltInCatalogUpgrades.upgradeImported(SharedStateStore.decodeAndUpgradeForPreview(backup)),
            store.snapshot(),
        )
    }

    /**
     * One finished session with 100 kg × 1 and 90 kg × 4 for each exercise, and its records as an
     * older iOS build stored them, with the given e1RM achieved by the single.
     */
    private fun withSingleRepHistory(
        base: BackupPayloadV1,
        e1rmKgByExercise: Map<Long, Double>,
    ): BackupPayloadV1 {
        val exerciseIds = e1rmKgByExercise.keys.sorted()
        val sets = exerciseIds.flatMapIndexed { index, exerciseId ->
            listOf(1 to 100.0, 4 to 90.0).mapIndexed { setIndex, (reps, weightKg) ->
                BackupWorkoutSet(
                    id = index * 2L + setIndex + 1L,
                    sessionId = 1L,
                    exerciseId = exerciseId,
                    setNumber = setIndex + 1,
                    reps = reps,
                    weightKg = weightKg,
                    setType = NORMAL_SET_TYPE,
                    completedAt = 1_000L + setIndex * 500L,
                )
            }
        }
        val records = exerciseIds.flatMapIndexed { index, exerciseId ->
            listOf(
                Triple("MAX_WEIGHT", 100.0, 1_000L),
                Triple("MAX_REPS", 4.0, 1_500L),
                Triple("MAX_E1RM", e1rmKgByExercise.getValue(exerciseId), 1_000L),
                Triple("MAX_VOLUME", 460.0, 1_500L),
            ).mapIndexed { typeIndex, (type, value, achievedAt) ->
                BackupPersonalRecord(
                    id = index * 4L + typeIndex + 1L,
                    exerciseId = exerciseId,
                    type = type,
                    value = value,
                    achievedAt = achievedAt,
                )
            }
        }
        return base.copy(
            workoutSessions = listOf(
                BackupWorkoutSession(
                    id = 1L,
                    startTime = 500L,
                    endTime = 2_000L,
                    durationSeconds = 1L,
                    name = "Heavy",
                    notes = "",
                ),
            ),
            workoutSets = sets,
            personalRecords = records,
        )
    }

    /** The built-ins of catalog version 2 and later; IronLog shipped the 79 before them. */
    private val builtInsAfterIronLog = DefaultExerciseCatalog.exercises().drop(79).map { it.name }

    private suspend fun SharedStateStore.savePlanWithExercise(name: String): Long = saveTrainingPlan(
        BackupTrainingPlan(id = 0L, name = name, createdAt = 0L),
        listOf(
            BackupPlanExercise(
                id = 0L,
                planId = 0L,
                exerciseId = exercise.id,
                orderIndex = 0,
                targetSets = 3,
                targetReps = 8,
                targetWeightKg = 60.0,
            ),
        ),
    )

    /** A workout without a set would be discarded. */
    private suspend fun SharedStateStore.finishWithOneSet(sessionId: Long) {
        addSet(
            BackupWorkoutSet(
                id = 0L, sessionId = sessionId, exerciseId = exercise.id, setNumber = 1, reps = 8, weightKg = 60.0,
                setType = NORMAL_SET_TYPE, completedAt = 1_000L,
            ),
        )
        finishWorkout(sessionId)
    }

    private suspend fun SharedStateStore.saveMeta(name: String, vararg planIds: Long): Long =
        saveMetaTrainingPlan(
            BackupMetaTrainingPlan(id = 0L, name = name, createdAt = 0L),
            planIds.mapIndexed { index, planId ->
                BackupMetaPlanItem(id = 0L, metaPlanId = 0L, trainingPlanId = planId, orderIndex = index)
            },
        )

    private fun newStore(
        persistence: MemoryPersistence,
        now: () -> Long = { 1_000L },
    ) = SharedStateStore(
        persistence = persistence,
        seedExercises = listOf(exercise),
        nowEpochMillis = now,
    )

    private fun payloadJson(payload: BackupPayloadV1): String = payloadFormat.encodeToString(payload)

    private fun linearProgressionConfig() = BackupProgressionConfig(
        scheme = "LINEAR",
        incrementValue = 2.5,
        incrementUnit = "METRIC",
        incrementKg = 2.5,
        stallThreshold = 2,
        backoffPercent = 10.0,
        ruleRevision = 1,
    )

    private companion object {
        /** 100 kg × 1 by plain Epley, the value older iOS builds stored. */
        const val LEGACY_SINGLE_REP_E1RM_KG = 100.0 * (1.0 + 1.0 / 30.0)
    }

    private class MemoryPersistence(
        var value: String? = null,
        var failWrites: Boolean = false,
    ) : SharedStatePersistence {
        var writeCount: Int = 0
            private set

        override fun read(): String? = value

        override fun writeAtomically(serialized: String) {
            check(!failWrites) { "injected write failure" }
            value = serialized
            writeCount += 1
        }
    }
}
