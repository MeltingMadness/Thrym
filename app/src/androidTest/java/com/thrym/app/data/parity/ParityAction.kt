package com.thrym.app.data.parity

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.readinessdata.ReadinessCheckIn
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.ReplacementDecision
import kotlinx.datetime.LocalDate

/** What the user does. Every id is a position, see [ParityIds]; 0 is a new row. */
sealed interface ParityAction {
    data class SaveExercise(val exercise: BackupExercise) : ParityAction
    data class DeleteExercise(val exercise: Long) : ParityAction
    data class ReactivateExercise(val exercise: Long) : ParityAction
    data class SetLoadDistribution(val exercise: Long, val enabled: Boolean) : ParityAction

    data class SavePlan(
        val plan: Long,
        val name: String,
        val category: String?,
        val exercises: List<BackupPlanExercise>
    ) : ParityAction

    data class DeletePlan(val plan: Long) : ParityAction
    data class SetPlanCategory(val plan: Long, val category: String?) : ParityAction
    data class RenamePlanCategory(val from: String, val to: String) : ParityAction
    data class SaveMetaPlan(val metaPlan: Long, val name: String, val category: String?, val plans: List<Long>) : ParityAction
    data class DeleteMetaPlan(val metaPlan: Long, val deletePlans: Boolean) : ParityAction
    data class SetMetaPlanCategory(val metaPlan: Long, val category: String?) : ParityAction
    data class RenameMetaPlanCategory(val from: String, val to: String) : ParityAction
    data class SetTrainingMaxes(val valuesKg: Map<Long, Double>) : ParityAction
    data class SetProgramWeek(val metaPlan: Long, val week: Int) : ParityAction

    data class StartWorkout(val name: String, val plan: Long?, val metaPlan: Long?, val week: Int?) : ParityAction
    data class SkipPlan(val metaPlan: Long, val expectedPlan: Long) : ParityAction
    data class AddSet(val set: BackupWorkoutSet, val intention: SetIntention) : ParityAction
    data class EditSet(val set: BackupWorkoutSet, val intention: SetIntention?) : ParityAction
    data class DeleteSet(val set: Long) : ParityAction

    /** Deletes the set of a running workout and brings it back with "Rückgängig". */
    data class DeleteSetAndUndo(val set: BackupWorkoutSet, val intention: SetIntention) : ParityAction
    data class ReplaceExercise(
        val session: Long,
        val target: Long,
        val replacement: Long?,
        val countsForHistory: Boolean?
    ) : ParityAction

    data class FinishWorkout(val session: Long, val decisions: List<Pair<Long, ReplacementDecision>>) : ParityAction
    data class ApplyPerformedSets(val session: Long) : ParityAction
    data class CancelWorkout(val session: Long) : ParityAction
    data class DeleteSession(val session: Long) : ParityAction
    data class EditNotes(val session: Long, val notes: String) : ParityAction

    data class AcceptSuggestions(val finalTargets: Map<Long, BackupProgressionTarget>) : ParityAction
    data class RejectSuggestion(val suggestion: Long) : ParityAction

    data class SaveCheckIn(val checkIn: ReadinessCheckIn) : ParityAction
    data class DeleteCheckIn(val date: LocalDate) : ParityAction

    /** Switches the deload mode; switched on, it also marks the running workout. */
    data class SwitchDeload(val on: Boolean) : ParityAction
    data object ResetData : ParityAction

    /** The start of the app: both sides catch up on missing and outdated suggestions. */
    data object RestartApp : ParityAction

    /** Imports a backup, always one that the other side exported. */
    data class ImportBackup(val json: String) : ParityAction {
        override fun toString() = "ImportBackup(${json.length} characters)"
    }
}

/** Preferences and clock, which are not part of the stored data, for both sides. */
class ParityEnvironment(var now: Long) {
    var imperial = false
    var autoApply = false
    var deload = false
}

/** One platform's store with the steps its app runs around it. */
interface ParitySide {
    suspend fun payload(): com.thrym.shared.backup.BackupPayloadV1

    /** The backup as the user gets it. */
    suspend fun export(): String

    /** What the app says about [json] before it imports it, null if it is fine. */
    suspend fun importProblem(json: String): String?

    /**
     * Runs [action] with the stored [ids]. A refused one throws, or gives false where the app
     * reports it that way.
     */
    suspend fun perform(action: ParityAction, ids: ParityIds): Boolean

    fun close()
}

/** A set with positions as the store expects it. */
fun BackupWorkoutSet.withStoredIds(ids: ParityIds): BackupWorkoutSet = copy(
    id = if (id == 0L) 0L else ids.sets.id(id),
    sessionId = ids.sessions.id(sessionId),
    exerciseId = ids.exercises.id(exerciseId),
    planTargetSnapshotId = planTargetSnapshotId?.let(ids.targets::id)
)

/** A plan row with positions as the store expects it; the rows of a saved plan are always new ones. */
fun BackupPlanExercise.withStoredIds(ids: ParityIds): BackupPlanExercise = copy(
    id = 0L,
    planId = 0L,
    exerciseId = ids.exercises.id(exerciseId),
    setTargets = setTargets.map { set -> set.copy(percentOfExerciseId = set.percentOfExerciseId?.let(ids.exercises::id)) },
    alternativeExerciseIds = alternativeExerciseIds.map(ids.exercises::id)
)
