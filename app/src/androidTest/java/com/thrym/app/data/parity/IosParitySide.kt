package com.thrym.app.data.parity

import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.store.ProgressionDecisionResult
import com.thrym.shared.store.ProgressionLifecycle
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput

/**
 * The iOS store. [SharedStateStore] is plain Kotlin and runs here as on the iPhone; only
 * `IosTrainingFeature`, which turns the commands of the app into calls, needs iOS. Its calls are
 * repeated here in the same order.
 */
class IosParitySide(private val environment: ParityEnvironment) : ParitySide {
    private val persistence = object : SharedStatePersistence {
        var stored: String? = null
        override fun read(): String? = stored
        override fun writeAtomically(serialized: String) {
            stored = serialized
        }
    }
    private var store = open()
    private val lifecycle get() = ProgressionLifecycle(store) { environment.now }
    private val unit get() = if (environment.imperial) UnitSystem.IMPERIAL else UnitSystem.METRIC

    private fun open() = SharedStateStore(persistence, appVersion = "ios", nowEpochMillis = { environment.now })

    override suspend fun payload(): BackupPayloadV1 = store.snapshot()

    override suspend fun export(): String = store.exportJson()

    override suspend fun importProblem(json: String): String? =
        runCatching { SharedStateStore.decodeAndUpgradeForPreview(json) }.exceptionOrNull()?.toString()

    override suspend fun perform(action: ParityAction, ids: ParityIds): Boolean {
        when (action) {
            is ParityAction.SaveExercise -> store.saveExercise(
                action.exercise.copy(id = if (action.exercise.id == 0L) 0L else ids.exercises.id(action.exercise.id))
            )
            is ParityAction.DeleteExercise -> {
                val id = ids.exercises.id(action.exercise)
                val stored = requireNotNull(store.snapshot().exercises.firstOrNull { it.id == id })
                // The app offers to archive an exercise that is in use, Android does it by itself.
                if (runCatching { store.deleteExercise(id) }.isFailure) {
                    require(!stored.isArchived)
                    store.saveExercise(stored.copy(isArchived = true))
                }
            }
            is ParityAction.ReactivateExercise -> {
                val id = ids.exercises.id(action.exercise)
                store.saveExercise(store.snapshot().exercises.single { it.id == id }.copy(isArchived = false))
            }
            is ParityAction.SetLoadDistribution ->
                store.setExerciseLoadDistribution(ids.exercises.id(action.exercise), action.enabled)
            is ParityAction.SavePlan -> store.saveTrainingPlan(
                BackupTrainingPlan(
                    id = if (action.plan == 0L) 0L else ids.plans.id(action.plan),
                    name = action.name,
                    createdAt = 0L,
                    category = action.category
                ),
                action.exercises.map { it.withStoredIds(ids) }
            )
            is ParityAction.DeletePlan -> store.deleteTrainingPlan(ids.plans.id(action.plan))
            is ParityAction.SetPlanCategory -> store.setTrainingPlanCategory(ids.plans.id(action.plan), action.category)
            is ParityAction.RenamePlanCategory -> store.renameTrainingPlanCategory(action.from, action.to)
            is ParityAction.SaveMetaPlan -> store.saveMetaTrainingPlan(
                BackupMetaTrainingPlan(
                    id = if (action.metaPlan == 0L) 0L else ids.metaPlans.id(action.metaPlan),
                    name = action.name,
                    createdAt = 0L,
                    category = action.category
                ),
                action.plans.mapIndexed { index, plan -> BackupMetaPlanItem(0L, 0L, ids.plans.id(plan), index) }
            )
            is ParityAction.DeleteMetaPlan ->
                store.deleteMetaTrainingPlan(ids.metaPlans.id(action.metaPlan), action.deletePlans)
            is ParityAction.SetMetaPlanCategory ->
                store.setMetaTrainingPlanCategory(ids.metaPlans.id(action.metaPlan), action.category)
            is ParityAction.RenameMetaPlanCategory -> store.renameMetaTrainingPlanCategory(action.from, action.to)
            is ParityAction.SetTrainingMaxes ->
                store.setTrainingMaxes(action.valuesKg.mapKeys { ids.exercises.id(it.key) })
            is ParityAction.SetProgramWeek -> store.setProgramWeek(ids.metaPlans.id(action.metaPlan), action.week)
            is ParityAction.StartWorkout -> store.startWorkout(
                name = action.name,
                planId = action.plan?.let(ids.plans::id),
                metaPlanId = action.metaPlan?.let(ids.metaPlans::id),
                isDeload = environment.deload,
                unit = unit,
                week = action.week,
                autoApplyTrainingMaxes = environment.autoApply
            )
            is ParityAction.SkipPlan ->
                return store.skipMetaPlan(ids.metaPlans.id(action.metaPlan), ids.plans.id(action.expectedPlan))
            is ParityAction.AddSet -> store.addSet(action.set.withStoredIds(ids).copy(id = 0L), action.intention)
            is ParityAction.EditSet -> store.updateSet(action.set.withStoredIds(ids), action.intention)
            is ParityAction.DeleteSet -> store.deleteSet(ids.sets.id(action.set))
            is ParityAction.DeleteSetAndUndo -> {
                val set = action.set.withStoredIds(ids)
                store.deleteSet(set.id)
                store.addSet(set.copy(id = 0L), action.intention, set.excludedFromExerciseHistory)
            }
            is ParityAction.ReplaceExercise -> store.replaceExercise(
                sessionId = ids.sessions.id(action.session),
                targetId = ids.targets.id(action.target),
                replacementExerciseId = action.replacement?.let(ids.exercises::id),
                countsForHistory = action.countsForHistory
            )
            is ParityAction.FinishWorkout -> finish(action, ids)
            is ParityAction.ApplyPerformedSets -> store.applyPerformedSetTargets(ids.sessions.id(action.session))
            is ParityAction.CancelWorkout -> store.cancelWorkout(ids.sessions.id(action.session))
            is ParityAction.DeleteSession -> store.deleteSession(ids.sessions.id(action.session))
            is ParityAction.EditNotes -> {
                val id = ids.sessions.id(action.session)
                store.updateSession(store.snapshot().workoutSessions.single { it.id == id }.copy(notes = action.notes))
            }
            is ParityAction.AcceptSuggestions -> return lifecycle.acceptSuggestions(
                action.finalTargets.mapKeys { ids.suggestions.id(it.key) }
            ) is ProgressionDecisionResult.Accepted
            is ParityAction.RejectSuggestion ->
                return lifecycle.rejectSuggestion(ids.suggestions.id(action.suggestion)) is ProgressionDecisionResult.Rejected
            is ParityAction.SaveCheckIn -> store.upsertCheckIn(action.checkIn)
            is ParityAction.DeleteCheckIn -> store.deleteCheckIn(action.date)
            is ParityAction.SwitchDeload -> if (action.on) {
                store.snapshot().workoutSessions.firstOrNull { it.endTime == null }?.let { store.markSessionDeload(it.id) }
            }
            ParityAction.ResetData -> store.resetUserData(saveRecovery = {})
            ParityAction.RestartApp -> {
                store = open()
                catchUp()
            }
            is ParityAction.ImportBackup -> {
                store.importJson(action.json)
                catchUp()
            }
        }
        return true
    }

    private suspend fun finish(action: ParityAction.FinishWorkout, ids: ParityIds) {
        val sessionId = ids.sessions.id(action.session)
        store.finishWorkout(sessionId, action.decisions.map { ReplacementDecisionInput(ids.targets.id(it.first), it.second) })
        if (store.snapshot().workoutSessions.none { it.id == sessionId }) return
        lifecycle.generateForFinishedSession(sessionId)
        if (action.decisions.any { it.second == ReplacementDecision.REPLACE_IN_PLAN }) {
            lifecycle.reconcileOutstandingSuggestions()
        }
        if (environment.autoApply) {
            lifecycle.autoApplySafeIncreases(sessionId)
            store.applyAutomaticTrainingMaxIncreases(unit)
        }
    }

    private suspend fun catchUp() {
        lifecycle.generateMissingOutcomes()
        lifecycle.reconcileOutstandingSuggestions()
    }

    override fun close() = Unit
}
