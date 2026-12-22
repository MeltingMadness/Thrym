package com.thrym.app.data.parity

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.thrym.app.data.backup.BackupDocumentIo
import com.thrym.app.data.backup.RecoveryBackupStore
import com.thrym.app.data.backup.SafetyCopyUnavailableException
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.BackupRepositoryImpl
import com.thrym.app.data.repository.ExerciseRepositoryImpl
import com.thrym.app.data.repository.HighestCountedSetId
import com.thrym.app.data.repository.MetaTrainingPlanRepositoryImpl
import com.thrym.app.data.repository.ProgressionRepositoryImpl
import com.thrym.app.data.repository.ReadinessRepositoryImpl
import com.thrym.app.data.repository.TrainingMaxRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionDecisionResult
import com.thrym.app.domain.model.ProgressionOutcome
import com.thrym.app.domain.model.ProgressionSuggestionStatus
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.progression.ProgressionEngine
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.app.domain.util.BuildInfo
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.plans.AlternativeExerciseIds
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.ProgressionAutoApply
import com.thrym.shared.progression.ProgressionTargetInput
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import java.security.MessageDigest

/**
 * The Android repositories on a Room database in memory, wired as in `AppModule`. What the view
 * models do around a repository call is repeated here in the same order.
 */
class AndroidParitySide(private val environment: ParityEnvironment) : ParitySide {
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        ThrymDatabase::class.java
    ).build()
    private val document = MemoryDocument()
    private val transactions = RoomTransactionRunner(database)
    private val now = { environment.now }
    private val highestCountedSetId = HighestCountedSetId(database.progressionDao())
    private val readiness = ReadinessRepositoryImpl(
        transactions, database.readinessDataDao(), database.workoutSetDao(), now
    )
    private val programs = TrainingMaxRepositoryImpl(
        database = database,
        transactionRunner = transactions,
        unitSystem = flow { emit(if (environment.imperial) UnitSystem.IMPERIAL else UnitSystem.METRIC) },
        autoApplyIncreases = flow { emit(environment.autoApply) },
        now = now
    )
    private val exercises = ExerciseRepositoryImpl(database.exerciseDao())
    private val plans = TrainingPlanRepositoryImpl(database.trainingPlanDao(), programs, now)
    private val metaPlans = MetaTrainingPlanRepositoryImpl(database.metaTrainingPlanDao(), programs, now)
    private val workouts = WorkoutRepositoryImpl(
        sessionDao = database.workoutSessionDao(),
        setDao = database.workoutSetDao(),
        personalRecordDao = database.personalRecordDao(),
        trainingPlanDao = database.trainingPlanDao(),
        progressionDao = database.progressionDao(),
        transactionRunner = transactions,
        readinessRepository = readiness,
        trainingMaxRepository = programs,
        nowEpochMillis = now,
        highestCountedSetId = highestCountedSetId,
        currentDeloadMode = { DeloadMode.HALVE_SET_VOLUME.takeIf { environment.deload } }
    )
    private val progression = ProgressionRepositoryImpl(
        progressionDao = database.progressionDao(),
        sessionDao = database.workoutSessionDao(),
        setDao = database.workoutSetDao(),
        trainingPlanDao = database.trainingPlanDao(),
        engine = ProgressionEngine(),
        transactionRunner = transactions,
        nowEpochMillis = now,
        highestCountedSetId = highestCountedSetId
    )
    private val backup = backupRepository(document)

    /** Only previews documents. Its own instance, so that can run next to an export. */
    private val offeredDocument = MemoryDocument()
    private val previews = backupRepository(offeredDocument)

    private fun backupRepository(document: MemoryDocument) = BackupRepositoryImpl(
        transactionRunner = transactions,
        documentIo = document,
        recoveryStore = NoRecoveryStore(),
        exerciseDao = database.exerciseDao(),
        workoutSessionDao = database.workoutSessionDao(),
        workoutSetDao = database.workoutSetDao(),
        trainingPlanDao = database.trainingPlanDao(),
        metaTrainingPlanDao = database.metaTrainingPlanDao(),
        personalRecordDao = database.personalRecordDao(),
        progressionDao = database.progressionDao(),
        readinessDataDao = database.readinessDataDao(),
        trainingMaxDao = database.trainingMaxDao(),
        buildInfo = BuildInfo(versionName = "android", versionCode = 1),
        highestCountedSetId = highestCountedSetId
    )

    suspend fun seed() = database.exerciseDao().insertAll(ExerciseSeedData.getAll())

    override suspend fun payload(): BackupPayloadV1 = backup.currentPayload()

    override suspend fun export(): String {
        backup.exportBackup(Uri.EMPTY)
        return document.bytes.decodeToString()
    }

    override suspend fun importProblem(json: String): String? {
        offeredDocument.bytes = json.encodeToByteArray()
        return previews.previewImport(Uri.EMPTY).validationErrors.takeIf { it.isNotEmpty() }?.toString()
    }

    override suspend fun perform(action: ParityAction, ids: ParityIds): Boolean {
        when (action) {
            is ParityAction.SaveExercise -> {
                val exercise = action.exercise.toDomain()
                if (exercise.id == 0L) exercises.addCustomExercise(exercise)
                else exercises.updateCustomExercise(exercise.copy(id = ids.exercises.id(exercise.id)))
            }
            is ParityAction.DeleteExercise -> exercises.deleteCustomExercise(ids.exercises.id(action.exercise))
            is ParityAction.ReactivateExercise -> exercises.reactivateExercise(ids.exercises.id(action.exercise))
            is ParityAction.SetLoadDistribution ->
                exercises.setLoadDistribution(ids.exercises.id(action.exercise), action.enabled)
            is ParityAction.SavePlan -> plans.savePlan(
                TrainingPlan(
                    id = if (action.plan == 0L) 0L else ids.plans.id(action.plan),
                    name = action.name,
                    exercises = action.exercises.map { it.withStoredIds(ids).toDomain() },
                    category = action.category
                )
            )
            is ParityAction.DeletePlan -> plans.deletePlan(ids.plans.id(action.plan))
            is ParityAction.SetPlanCategory -> plans.setCategory(ids.plans.id(action.plan), action.category)
            is ParityAction.RenamePlanCategory -> plans.renameCategory(action.from, action.to)
            is ParityAction.SaveMetaPlan -> metaPlans.saveMetaPlan(
                MetaTrainingPlan(
                    id = if (action.metaPlan == 0L) 0L else ids.metaPlans.id(action.metaPlan),
                    name = action.name,
                    items = action.plans.mapIndexed { index, plan ->
                        MetaTrainingPlanItem(trainingPlanId = ids.plans.id(plan), orderIndex = index)
                    },
                    category = action.category
                )
            )
            is ParityAction.DeleteMetaPlan ->
                metaPlans.deleteMetaPlan(ids.metaPlans.id(action.metaPlan), action.deletePlans)
            is ParityAction.SetMetaPlanCategory ->
                metaPlans.setCategory(ids.metaPlans.id(action.metaPlan), action.category)
            is ParityAction.RenameMetaPlanCategory -> metaPlans.renameCategory(action.from, action.to)
            is ParityAction.SetTrainingMaxes ->
                programs.setTrainingMaxes(action.valuesKg.mapKeys { ids.exercises.id(it.key) })
            is ParityAction.SetProgramWeek -> programs.setProgramWeek(ids.metaPlans.id(action.metaPlan), action.week)
            is ParityAction.StartWorkout -> workouts.startWorkout(
                name = action.name,
                planId = action.plan?.let(ids.plans::id),
                metaPlanId = action.metaPlan?.let(ids.metaPlans::id),
                week = action.week
            )
            is ParityAction.SkipPlan ->
                return metaPlans.skipCurrentSubPlan(ids.metaPlans.id(action.metaPlan), ids.plans.id(action.expectedPlan))
            is ParityAction.AddSet ->
                workouts.addSet(action.set.withStoredIds(ids).copy(id = 0L).toDomain(), action.intention)
            is ParityAction.EditSet -> {
                val set = action.set.withStoredIds(ids).toDomain()
                if (workouts.getSessionById(set.sessionId)?.endTime == null) {
                    workouts.updateSet(set, action.intention)
                } else {
                    workouts.updateCompletedSet(set, action.intention)
                }
            }
            is ParityAction.DeleteSet -> {
                val id = ids.sets.id(action.set)
                val finished = database.workoutSetDao().getSetById(id)
                    ?.let { workouts.getSessionById(it.sessionId)?.endTime != null } == true
                if (finished) workouts.deleteCompletedSet(id) else workouts.deleteSet(id)
            }
            is ParityAction.DeleteSetAndUndo -> {
                val set = action.set.withStoredIds(ids)
                workouts.deleteSet(set.id)
                workouts.restoreSet(set.copy(id = 0L).toDomain(), action.intention)
            }
            is ParityAction.ReplaceExercise -> workouts.replaceExercise(
                sessionId = ids.sessions.id(action.session),
                targetId = ids.targets.id(action.target),
                replacementExerciseId = action.replacement?.let(ids.exercises::id),
                countsForHistory = action.countsForHistory
            )
            is ParityAction.FinishWorkout -> finish(action, ids)
            is ParityAction.ApplyPerformedSets -> plans.applyPerformedSetTargets(ids.sessions.id(action.session))
            is ParityAction.CancelWorkout -> workouts.deleteSession(ids.sessions.id(action.session))
            is ParityAction.DeleteSession -> workouts.deleteSession(ids.sessions.id(action.session))
            is ParityAction.EditNotes -> workouts.updateSessionNotes(ids.sessions.id(action.session), action.notes)
            is ParityAction.AcceptSuggestions -> return progression.acceptSuggestions(
                action.finalTargets.entries.associate { (suggestion, target) ->
                    ids.suggestions.id(suggestion) to ProgressionTarget(target.sets, target.reps, target.weightKg)
                }
            ) is ProgressionDecisionResult.Accepted
            is ParityAction.RejectSuggestion -> progression.rejectSuggestion(ids.suggestions.id(action.suggestion))
            is ParityAction.SaveCheckIn -> readiness.upsertCheckIn(action.checkIn)
            is ParityAction.DeleteCheckIn -> readiness.deleteCheckIn(action.date)
            is ParityAction.SwitchDeload -> if (action.on) {
                workouts.getActiveSession()?.let { active ->
                    val dao = database.workoutSessionDao()
                    dao.update(dao.getSessionById(active.id)!!.copy(isDeload = true))
                }
            }
            ParityAction.ResetData -> backup.resetUserData()
            ParityAction.RestartApp -> {
                progression.generateMissingOutcomes()
                progression.reconcileOutstandingSuggestions()
            }
            is ParityAction.ImportBackup -> {
                document.bytes = action.json.encodeToByteArray()
                val preview = backup.previewImport(Uri.EMPTY)
                require(preview.isValid) { preview.validationErrors.toString() }
                backup.importBackup(Uri.EMPTY, preview.sha256)
                progression.generateMissingOutcomes()
                progression.reconcileOutstandingSuggestions()
            }
        }
        return true
    }

    /** `ActiveWorkoutViewModel.finishWorkout`: a workout without sets is not kept. */
    private suspend fun finish(action: ParityAction.FinishWorkout, ids: ParityIds) {
        val sessionId = ids.sessions.id(action.session)
        if (workouts.getSessionById(sessionId)?.endTime == null && workouts.getSetCountForSession(sessionId) == 0) {
            workouts.deleteSession(sessionId)
            return
        }
        workouts.finishWorkout(
            sessionId,
            action.decisions.map { ReplacementDecisionInput(ids.targets.id(it.first), it.second) }
        )
        progression.generateOutcomesForSession(sessionId)
        if (action.decisions.any { it.second == ReplacementDecision.REPLACE_IN_PLAN }) {
            progression.reconcileOutstandingSuggestions()
        }
        if (environment.autoApply) autoApply(sessionId)
    }

    private suspend fun autoApply(sessionId: Long) {
        val selected = progression.observeReviewItems(sessionId).first()
            .filter { suggestion ->
                val outcome = suggestion.outcome
                suggestion.sourceTarget.sessionId == sessionId &&
                    suggestion.status == ProgressionSuggestionStatus.PENDING &&
                    ProgressionAutoApply.appliesWithoutReview(
                        outcome.type.name,
                        outcome.reasonCode.name,
                        source = outcome.sourceTarget.let { ProgressionTargetInput(it.sets, it.reps, it.weightKg) },
                        proposed = (outcome as? ProgressionOutcome.ProposeChange)?.proposedTarget
                            ?.let { ProgressionTargetInput(it.sets, it.reps, it.weightKg) }
                    )
            }
            .distinctBy { Triple(it.sourceTarget.planId, it.sourceTarget.exerciseId, it.sourceTarget.orderIndex) }
            .mapNotNull { suggestion ->
                (suggestion.outcome as? ProgressionOutcome.ProposeChange)?.let { suggestion.id to it.proposedTarget }
            }
            .toMap()
        if (selected.isNotEmpty()) {
            progression.acceptSuggestions(selected)
            progression.reconcileOutstandingSuggestions()
        }
        programs.applyAutomaticIncreases()
    }

    override fun close() = database.close()

    private fun BackupExercise.toDomain() = Exercise(
        id = id,
        name = name,
        primaryMuscleGroup = MuscleGroup.valueOf(primaryMuscleGroup),
        secondaryMuscleGroups = secondaryMuscleGroups.split(",").filter { it.isNotEmpty() }.map(MuscleGroup::valueOf),
        category = ExerciseCategory.valueOf(category),
        isCustom = isCustom,
        notes = notes,
        isArchived = isArchived,
        loadDistribution = loadDistribution
    )

    private fun BackupPlanExercise.toDomain(): PlanExercise = PlanExerciseEntity(
        id = id,
        planId = planId,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = supersetGroupId,
        targetSets = targetSets,
        targetReps = targetReps,
        targetWeightKg = targetWeightKg,
        setTargetsJson = PlannedSets.encode(setTargets),
        progression = progression.run {
            ProgressionConfigColumns(
                scheme, incrementValue, incrementUnit, incrementKg, minReps, maxReps, targetTotalReps,
                targetRpe, rpeTolerance, stallThreshold, backoffPercent, ruleRevision, successThreshold
            )
        },
        restSeconds = restSeconds,
        alternativeExerciseIdsJson = AlternativeExerciseIds.encode(alternativeExerciseIds)
    ).toDomain()

    private fun BackupWorkoutSet.toDomain(): WorkoutSet = WorkoutSetEntity(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        setType = resolvedSetType(),
        completedAt = completedAt,
        rpe = rpe,
        planTargetSnapshotId = planTargetSnapshotId,
        loadTopKg = loadTopKg,
        loadMidKg = loadMidKg,
        loadBottomKg = loadBottomKg,
        excludedFromExerciseHistory = excludedFromExerciseHistory
    ).withCardio(cardio).toDomain()
}

/** Stands in for the document the user picks. */
private class MemoryDocument : BackupDocumentIo {
    var bytes = ByteArray(0)

    override suspend fun writeVerified(uri: Uri, bytes: ByteArray) {
        this.bytes = bytes
    }

    override suspend fun readBytes(uri: Uri): ByteArray = bytes
}

/** The safety copies have their own tests, so nothing is kept here. */
private class NoRecoveryStore : RecoveryBackupStore {
    override suspend fun list(): List<RecoveryBackup> = emptyList()

    override suspend fun save(
        bytes: ByteArray,
        kind: SafetyCopyKind,
        workoutCount: Int,
        keep: RecoveryBackup?
    ) = RecoveryBackup(
        timestampMillis = 0L,
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
        sizeBytes = bytes.size.toLong(),
        kind = kind,
        workoutCount = workoutCount
    )

    override suspend fun load(backup: RecoveryBackup): ByteArray = throw SafetyCopyUnavailableException()

    override suspend fun keepAsBeforeChange(backup: RecoveryBackup) = Unit

    override suspend fun delete(backup: RecoveryBackup) = Unit
}
