package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.readinessdata.ReadinessCheckIn
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.store.FaultyTrainingFiles.Fault
import com.thrym.shared.trainingmax.BENCH
import com.thrym.shared.trainingmax.SQUAT
import com.thrym.shared.trainingmax.cycleRule
import com.thrym.shared.trainingmax.wave
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Every writing operation of the store against a disk that refuses the write or stops halfway:
 * the last confirmed state stays on screen, on disk and after a restart, and the same operation
 * works once the disk does.
 */
class WriteFailureTest {
    private var now = 1_000_000L

    private class Opened(val files: FaultyTrainingFiles, val vault: TrainingDataVault) {
        val store: SharedStateStore get() = requireNotNull(vault.store)
        val data get() = store.snapshot()
    }

    private fun open(files: FaultyTrainingFiles, catalogVersion: MemoryCatalogVersion = MemoryCatalogVersion()) = Opened(
        files,
        TrainingDataVault(files, "", catalogVersion, nowEpochMillis = { ++now }),
    )

    private fun restart(files: FaultyTrainingFiles) =
        open(files, MemoryCatalogVersion(BuiltInCatalogUpgrades.currentVersion))

    /** Runs [operation] after [prepare], first with both faults, then on a working disk. */
    private suspend fun <T> keepsTheLastState(
        name: String,
        prepare: suspend Opened.() -> T,
        operation: suspend Opened.(T) -> Unit,
    ) {
        val opened = open(FaultyTrainingFiles())
        val prepared = opened.prepare()
        val confirmed = opened.data
        val bytes = opened.files.state
        for (fault in listOf(Fault.THROW, Fault.HALF)) {
            val failuresBefore = opened.files.failures
            opened.files.failAllWrites(fault)

            val result = runCatching { opened.operation(prepared) }

            opened.files.failAllWrites(null)
            assertTrue(result.exceptionOrNull() is TrainingFileException, "$name must report $fault, was $result")
            assertEquals(failuresBefore + 1, opened.files.failures, "$name stops at the first failure")
            assertEquals(confirmed, opened.data, "$name shows the confirmed state after $fault")
            assertEquals(bytes, opened.files.state, "$name leaves the file after $fault")
            assertEquals(confirmed, restart(opened.files).data, "$name after $fault and a restart")
        }
        opened.operation(prepared)
        // Without this an operation that never writes would pass.
        assertNotEquals(bytes, opened.files.state, "$name has to write")
        assertEquals(opened.data, restart(opened.files).data, "$name after a restart")
    }

    @Test
    fun exercisesPlansAndCategories() = runTest {
        keepsTheLastState("transact", {}) { store.transact { it.copy(exercises = it.exercises.dropLast(1)) } }
        keepsTheLastState("saveExercise", {}) { store.saveExercise(custom) }
        keepsTheLastState("setExerciseLoadDistribution", { store.saveExercise(custom) }) {
            store.setExerciseLoadDistribution(it, enabled = true)
        }
        keepsTheLastState("deleteExercise", { store.saveExercise(custom) }) { store.deleteExercise(it) }
        keepsTheLastState("saveTrainingPlan", {}) { plan() }
        keepsTheLastState("setTrainingPlanCategory", { plan() }) { store.setTrainingPlanCategory(it, "Kraft") }
        keepsTheLastState("renameTrainingPlanCategory", { store.setTrainingPlanCategory(plan(), "Kraft") }) {
            store.renameTrainingPlanCategory("Kraft", "Masse")
        }
        keepsTheLastState("deleteTrainingPlan", { plan() }) { store.deleteTrainingPlan(it) }
        keepsTheLastState("saveMetaTrainingPlan", { plan() }) { metaPlan(it) }
        keepsTheLastState("setMetaTrainingPlanCategory", { metaPlan(plan()) }) {
            store.setMetaTrainingPlanCategory(it, "Kraft")
        }
        keepsTheLastState(
            "renameMetaTrainingPlanCategory",
            { store.setMetaTrainingPlanCategory(metaPlan(plan()), "Kraft") },
        ) { store.renameMetaTrainingPlanCategory("Kraft", "Masse") }
        keepsTheLastState("deleteMetaTrainingPlan", { metaPlan(plan()) }) {
            store.deleteMetaTrainingPlan(it, deletePlans = true)
        }
        keepsTheLastState("skipMetaPlan", { plan().let { it to metaPlan(it, plan()) } }) { (plan, metaPlan) ->
            store.skipMetaPlan(metaPlan, plan)
        }
    }

    @Test
    fun workoutsAndSets() = runTest {
        keepsTheLastState("startWorkout", { plan() }) { store.startWorkout("Push", it) }
        keepsTheLastState("markSessionDeload", { store.startWorkout("Push", plan()) }) { store.markSessionDeload(it) }
        keepsTheLastState("replaceExercise", { store.startWorkout("Push", plan()) }) {
            store.replaceExercise(it, data.workoutPlanTargets.single().id, SQUAT, countsForHistory = true)
        }
        keepsTheLastState("addSet", { store.startWorkout("Push", plan()) }) { addSet(it) }
        keepsTheLastState("updateSet", { addSet(store.startWorkout("Push", plan())) }) {
            store.updateSet(data.workoutSets.single().copy(reps = 9))
        }
        keepsTheLastState("deleteSet", { addSet(store.startWorkout("Push", plan())) }) { store.deleteSet(it) }
        keepsTheLastState("updateSetIntention", { addSet(store.startWorkout("Push", plan())) }) {
            store.updateSetIntention(it, SetIntention.PLANNED_FAILURE)
        }
        keepsTheLastState("finishWorkout", { store.startWorkout("Push", plan()).also { addSet(it) } }) {
            store.finishWorkout(it)
        }
        keepsTheLastState("finishWorkout without a set", { store.startWorkout("Push", plan()) }) {
            store.finishWorkout(it)
        }
        keepsTheLastState("cancelWorkout", { store.startWorkout("Push", plan()).also { addSet(it) } }) {
            store.cancelWorkout(it)
        }
        keepsTheLastState("updateSession", { train(plan()) }) {
            store.updateSession(data.workoutSessions.single().copy(notes = "Neue Notiz"))
        }
        keepsTheLastState("applyPerformedSetTargets", { train(plan()) }) { store.applyPerformedSetTargets(it) }
        keepsTheLastState("generateMissingOutcomes", { train(plan()) }) {
            ProgressionLifecycle(store).generateMissingOutcomes()
        }
        keepsTheLastState("deleteSession", { train(plan()) }) { store.deleteSession(it) }
    }

    @Test
    fun trainingMaxesProgramsAndCheckIns() = runTest {
        keepsTheLastState("setTrainingMaxes", {}) { store.setTrainingMaxes(mapOf(SQUAT to 90.0)) }
        keepsTheLastState("setProgramWeek", { metaPlan(waveDay()) }) { store.setProgramWeek(it, 2) }
        keepsTheLastState("applyAutomaticTrainingMaxIncreases", {
            store.setTrainingMaxes(mapOf(SQUAT to 90.0))
            val day = waveDay()
            val program = metaPlan(day)
            repeat(3) { train(day, program) }
        }) { store.applyAutomaticTrainingMaxIncreases(UnitSystem.METRIC) }
        keepsTheLastState("upsertCheckIn", {}) { store.upsertCheckIn(ReadinessCheckIn(day, energy = 3)) }
        keepsTheLastState("deleteCheckIn", { store.upsertCheckIn(ReadinessCheckIn(day, energy = 3)) }) {
            store.deleteCheckIn(day)
        }
    }

    @Test
    fun importRestoreAndReset() = runTest {
        val backup = open(FaultyTrainingFiles()).apply { train(plan()) }.store.exportJson()
        keepsTheLastState("importJson", {}) { store.importJson(backup) }
        keepsTheLastState("importJsonIfUnchanged", {}) { store.importJsonIfUnchanged(backup, data) }
        // The copy is the first write of these, so it is the one that fails.
        keepsTheLastState("importBackup", { train(plan()) }) { vault.importBackup(backup.replace("Push", "Pull"), data) }
        keepsTheLastState("mergeIfUnchangedWithRecovery", { train(plan()) }) {
            vault.withSafetyCopy { save ->
                store.mergeIfUnchangedWithRecovery(data.copy(exercises = data.exercises + custom.copy(id = 900L)), data, save)
            }
        }
        keepsTheLastState("resetUserData", { train(plan()) }) { vault.resetUserData() }
        keepsTheLastState("restore", {
            train(plan())
            vault.resetUserData()
            vault.copies().single().fileName
        }) { vault.restore(it) }
    }

    @Test
    fun aCopyThatWorksDoesNotHideAFailedReplacement() = runTest {
        val opened = open(FaultyTrainingFiles()).apply { train(plan()) }
        val confirmed = opened.data
        val bytes = opened.files.state
        opened.files.writeFault = { if (it == TrainingDataVault.STATE_FILE) Fault.HALF else null }

        assertTrue(runCatching { opened.vault.resetUserData() }.isFailure)

        assertEquals(confirmed, opened.data)
        assertEquals(bytes, opened.files.state)
        assertEquals(confirmed, restart(opened.files).data)
    }

    private val day = LocalDate(2026, 12, 22)
    private val custom = BackupExercise(0L, "Testübung", "BRUST", "", "LANGHANTEL", isCustom = true)

    private suspend fun Opened.plan(): Long = store.saveTrainingPlan(
        BackupTrainingPlan(0L, "Push", 0L),
        listOf(
            BackupPlanExercise(
                id = 0L, planId = 0L, exerciseId = BENCH, orderIndex = 0,
                targetSets = 1, targetReps = 8, targetWeightKg = 60.0,
                progression = cycleRule.copy(scheme = "LINEAR", ruleRevision = 2),
            ),
        ),
    )

    private suspend fun Opened.waveDay(): Long = store.saveTrainingPlan(
        BackupTrainingPlan(0L, "Kniebeuge", 0L),
        listOf(
            BackupPlanExercise(
                id = 0L, planId = 0L, exerciseId = SQUAT, orderIndex = 0,
                targetSets = PlannedSets.planSetCount(wave), targetReps = wave.first().reps, targetWeightKg = 0.0,
                progression = cycleRule, setTargets = wave,
            ),
        ),
    )

    private suspend fun Opened.metaPlan(vararg planIds: Long): Long = store.saveMetaTrainingPlan(
        BackupMetaTrainingPlan(0L, "Rotation", 0L),
        planIds.mapIndexed { index, planId -> BackupMetaPlanItem(0L, 0L, planId, index) },
    )

    private suspend fun Opened.addSet(session: Long): Long {
        val target = data.workoutPlanTargets.single { it.sessionId == session }
        return store.addSet(
            BackupWorkoutSet(0L, session, target.exerciseId, 1, 7, 62.5, NORMAL_SET_TYPE, ++now, planTargetSnapshotId = target.id),
        )
    }

    /** A finished workout with every planned set done as planned. */
    private suspend fun Opened.train(planId: Long, metaPlanId: Long? = null): Long {
        now += 60_000L
        val session = store.startWorkout("Training", planId, metaPlanId)
        val target = data.workoutPlanTargets.single { it.sessionId == session }
        val planned = target.setTargets.ifEmpty { listOf(PlannedSet(reps = 7, weightKg = 62.5)) }
        planned.forEachIndexed { index, set ->
            store.addSet(
                BackupWorkoutSet(
                    0L, session, target.exerciseId, index + 1, set.reps, set.weightKg, NORMAL_SET_TYPE, ++now,
                    planTargetSnapshotId = target.id,
                ),
            )
        }
        store.finishWorkout(session)
        return session
    }
}
