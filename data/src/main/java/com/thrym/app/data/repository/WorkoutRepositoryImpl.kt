package com.thrym.app.data.repository

import com.thrym.shared.backup.suggestionDecisionTime
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadEditResult
import com.thrym.shared.workout.SetLoad
import com.thrym.app.domain.model.CompletedSessionStart
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.PersonalRecordDao
import com.thrym.app.data.local.dao.ProgressionDao
import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.dao.WorkoutSessionDao
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.EpochConverter
import com.thrym.app.data.local.entity.PersonalRecordEntity
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.domain.model.ProgressionSuggestionStatus
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.local.relation.SessionWithSets
import com.thrym.app.domain.model.CompletedWorkoutSummary
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.PreviousExerciseSession
import com.thrym.app.domain.model.PreviousSessionScope
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.ReadinessRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.WorkoutCalculations
import com.thrym.app.domain.util.WorkoutNumericValidation
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.plans.AlternativeExerciseIds
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.ExerciseSwapRules
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import com.thrym.shared.workout.SetNumbers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private fun SessionWithSets.toCompletedWorkoutSummary(): CompletedWorkoutSummary {
    val workSets = sets.filter { set ->
        set.setType != SetType.WARMUP.name &&
            WorkoutNumericValidation.isValidReps(set.reps) &&
            WorkoutNumericValidation.isValidWeightKg(set.weightKg)
    }
    val totalVolume = workSets.fold(0.0) { total, set ->
        val setVolume = SetLoad.volumeKg(set.weightKg, set.reps)
        val next = total + setVolume
        if (setVolume.isFinite() && next.isFinite()) next else total
    }
    return CompletedWorkoutSummary(
        session = session.toDomain(),
        exerciseCount = sets.map { it.exerciseId }.distinct().size,
        setCount = sets.size,
        totalVolume = totalVolume,
        cardio = sets.mapNotNull { it.cardio }.takeIf { it.isNotEmpty() }?.let(CardioFigures::total)
    )
}

class WorkoutRepositoryImpl(
    private val sessionDao: WorkoutSessionDao,
    private val setDao: WorkoutSetDao,
    private val personalRecordDao: PersonalRecordDao,
    private val trainingPlanDao: TrainingPlanDao,
    private val progressionDao: ProgressionDao,
    private val transactionRunner: TransactionRunner,
    /**
     * Stores the optional per-set intention in the readiness document. It is
     * written inside the same transaction as the set itself, so a logged set and
     * its intention can never diverge. Left null only by legacy test construction
     * that does not exercise intentions.
     */
    private val readinessRepository: ReadinessRepository? = null,
    /**
     * Resolves percentages and weeks of a plan and moves the weeks of programs. Left null only by
     * test construction without programs; a plan is copied as it is then.
     */
    private val trainingMaxRepository: TrainingMaxRepositoryImpl? = null,
    /**
     * Real time. The way through a local date-time would put the second pass of the hour that
     * happens twice in autumn one hour too early, and the end before the start.
     */
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    /** Must be the instance the backup and progression repositories use. Without it every set reads anew. */
    private val highestCountedSetId: HighestCountedSetId? = null,
    /** Called after a workout was finished and stored. Must return at once and not throw. */
    private val onWorkoutFinished: () -> Unit = {},
    /**
     * Supplies the deload mode that is active when a session starts. The app wires
     * this to the preferences store; the default keeps unit tests free of prefs.
     *
     * The value is captured once at session start so history never derives the
     * deload context retroactively from the current switch.
     */
    private val currentDeloadMode: suspend () -> DeloadMode? = { null }
) : WorkoutRepository {
    private val startWorkoutMutex = Mutex()

    suspend fun startWorkout(name: String = ""): Long =
        startWorkout(name = name, planId = null, metaPlanId = null)

    override suspend fun startWorkout(
        name: String,
        planId: Long?,
        metaPlanId: Long?,
        week: Int?
    ): Long {
        return startWorkoutMutex.withLock {
            // Invariant: there can only be one active session.
            sessionDao.getActiveSession()?.let { return@withLock it.id }

            // Read before opening the write transaction: the session records the
            // deload context that was in effect when it started.
            val isDeload = currentDeloadMode() != null
            val unit = trainingMaxRepository?.currentUnit() ?: UnitSystem.METRIC
            val autoApplyIncreases = trainingMaxRepository?.appliesIncreasesAutomatically() ?: false

            transactionRunner.runInTransaction {
                sessionDao.getActiveSession()?.let { return@runInTransaction it.id }
                if (planId != null) {
                    require(trainingPlanDao.getPlanById(planId) != null) {
                        "Training plan $planId does not exist"
                    }
                }
                val startTime = nowEpochMillis()
                val started = planId?.let {
                    trainingMaxRepository?.startPlan(it, metaPlanId, week, unit, autoApplyIncreases, startTime)
                        ?: TrainingMaxRepositoryImpl.StartedPlan(metaPlanId, trainingPlanDao.getExercisesForPlan(it))
                }
                val sessionId = sessionDao.insert(
                    WorkoutSessionEntity(
                        startTime = startTime,
                        name = name,
                        planId = planId,
                        metaPlanId = started?.metaPlanId ?: metaPlanId,
                        isDeload = isDeload
                    )
                )
                if (planId != null && started != null) {
                    val targets = started.exercises
                        .sortedBy { it.orderIndex }
                        .map { planExercise ->
                            WorkoutPlanTargetEntity(
                                sessionId = sessionId,
                                planId = planId,
                                exerciseId = planExercise.exerciseId,
                                orderIndex = planExercise.orderIndex,
                                supersetGroupId = planExercise.supersetGroupId,
                                target = ProgressionTargetColumns(
                                    sets = planExercise.targetSets,
                                    reps = planExercise.targetReps,
                                    weightKg = planExercise.targetWeightKg
                                ),
                                progression = planExercise.progression,
                                setTargetsJson = planExercise.setTargetsJson,
                                restSeconds = planExercise.restSeconds,
                                // Archived ones too; the workout screen leaves them out.
                                alternativeExerciseIdsJson = planExercise.alternativeExerciseIdsJson
                            )
                        }
                    val insertedIds = progressionDao.insertTargets(targets)
                    check(insertedIds.size == targets.size && insertedIds.all { it > 0L }) {
                        "Incomplete plan target snapshot"
                    }
                }
                sessionId
            }
        }
    }

    override suspend fun finishWorkout(
        sessionId: Long,
        decisions: List<ReplacementDecisionInput>
    ) {
        val finishedNow = trainingMaxRepository.advancingWeeksIfPresent {
            finishInTransaction(sessionId, decisions)
        }
        if (finishedNow) onWorkoutFinished()
    }

    /** False if there was nothing left to finish. */
    private suspend fun finishInTransaction(sessionId: Long, decisions: List<ReplacementDecisionInput>): Boolean =
        transactionRunner.runInTransaction {
            val session = sessionDao.getSessionById(sessionId) ?: return@runInTransaction false
            // Finishing is deliberately idempotent. A retry after a successful commit must not
            // move the completion timestamp or rebuild records against a different snapshot.
            if (session.endTime != null) return@runInTransaction false

            // As in SharedStateStore.finishWorkout: a clock set back never ends it before its start.
            val endTime = nowEpochMillis().coerceAtLeast(session.startTime)
            sessionDao.update(
                session.copy(
                    endTime = endTime,
                    durationSeconds = (endTime - session.startTime) / 1000
                )
            )
            applyReplacementDecisions(sessionId, decisions)
            // Personal records only count finished workouts (see recalculatePersonalRecords), so
            // this session's sets become eligible for records exactly now that it is completed.
            setDao.getExerciseIdsForSession(sessionId).forEach { exerciseId ->
                recalculatePersonalRecords(exerciseId)
            }
            true
        }

    /**
     * Same rules as `SharedStateStore.withReplacementDecisions`. Only the first decision per
     * target counts. A decision is skipped silently when its target is not a slot of this session
     * or not replaced, when the plan no longer has the planned exercise at the slot's position
     * (changed or deleted during the workout), or, for [ReplacementDecision.REPLACE_IN_PLAN], when
     * the snapshot or the plan row works with a training max or percentages. It never throws, so
     * finishing always works.
     *
     * REMEMBER_AS_ALTERNATIVE appends the replacement to the row's alternatives; REPLACE_IN_PLAN
     * makes it the row's exercise with all weights at 0, keeping sets, reps, rest, superset and
     * progression rule, and swaps the original into the alternatives; KEEP_PLAN changes nothing.
     */
    private suspend fun applyReplacementDecisions(sessionId: Long, decisions: List<ReplacementDecisionInput>) {
        if (decisions.isEmpty()) return
        val targets = progressionDao.getTargetsForSession(sessionId).associateBy { it.id }
        decisions.distinctBy { it.targetId }.forEach { input ->
            val target = targets[input.targetId] ?: return@forEach
            val replacement = target.replacementExerciseId ?: return@forEach
            val row = trainingPlanDao.getPlanExerciseAt(target.planId, target.exerciseId, target.orderIndex)
                ?: return@forEach
            val alternatives = AlternativeExerciseIds.decode(row.alternativeExerciseIdsJson)
            val changed = when (input.decision) {
                ReplacementDecision.KEEP_PLAN -> row
                ReplacementDecision.REMEMBER_AS_ALTERNATIVE ->
                    ExerciseSwapRules.alternativesAfterRemember(alternatives, replacement)
                        .takeIf { it != alternatives }
                        ?.let { row.copy(alternativeExerciseIdsJson = AlternativeExerciseIds.encode(it)) }
                        ?: row
                ReplacementDecision.REPLACE_IN_PLAN ->
                    if (
                        ExerciseSwapRules.isTrainingMaxOrPercentSlot(
                            target.progression.scheme,
                            PlannedSets.decode(target.setTargetsJson)
                        ) ||
                        ExerciseSwapRules.isTrainingMaxOrPercentSlot(row.progression.scheme, PlannedSets.decode(row.setTargetsJson))
                    ) {
                        row
                    } else {
                        row.copy(
                            exerciseId = replacement,
                            targetWeightKg = 0.0,
                            setTargetsJson = PlannedSets.encode(
                                PlannedSets.decode(row.setTargetsJson).map { it.copy(weightKg = 0.0) }
                            ),
                            alternativeExerciseIdsJson = AlternativeExerciseIds.encode(
                                ExerciseSwapRules.alternativesAfterReplace(alternatives, row.exerciseId, replacement)
                            )
                        )
                    }
            }
            if (changed != row) trainingPlanDao.updateExercise(changed)
        }
    }

    override suspend fun getActiveSession(): WorkoutSession? =
        sessionDao.getActiveSession()?.toDomain()

    override fun observeActiveSession(): Flow<WorkoutSession?> =
        sessionDao.observeActiveSession().map { it?.toDomain() }

    override suspend fun addSet(set: WorkoutSet, intention: SetIntention): Long =
        insertSet(set, intention, restoredFlag = null)

    override suspend fun restoreSet(set: WorkoutSet, intention: SetIntention): Long =
        insertSet(set, intention, restoredFlag = set.excludedFromExerciseHistory)

    /**
     * Same rules as `SharedStateStore.addSet`: the repository decides whether the set counts
     * toward its exercise's history and ignores the caller's flag. A set of a plan slot always
     * counts, a free set follows [ExerciseSwapRules.historyExclusionForNewFreeSet] with
     * [restoredFlag] for a set brought back by undo. When the first free set of an exercise that
     * replaces a slot gets another flag than the slot's answer, the slot follows it in the same
     * transaction, so every exercise keeps one flag per workout. A set number that is already
     * taken gives way to the next free one, see [SetNumbers.freeNumber].
     */
    private suspend fun insertSet(set: WorkoutSet, intention: SetIntention, restoredFlag: Boolean?): Long =
        transactionRunner.runInTransaction {
            // Undo brings an imported set back as it was.
            WorkoutNumericValidation.requireValidWorkoutSet(set, stored = set.takeIf { restoredFlag != null })
            requireActiveSession(set.sessionId)
            set.planTargetSnapshotId?.let { targetId ->
                val target = progressionDao.getTargetById(targetId)
                check(
                    target != null &&
                        target.sessionId == set.sessionId &&
                        target.exerciseId == set.exerciseId
                ) {
                    "Plan target $targetId does not belong to session ${set.sessionId} and exercise ${set.exerciseId}"
                }
            }
            val excluded = if (set.planTargetSnapshotId != null) {
                false
            } else {
                val freeFlags = freeSetFlags(set.sessionId, set.exerciseId)
                val replacedTarget = progressionDao.getTargetsForSession(set.sessionId)
                    .firstOrNull { it.replacementExerciseId == set.exerciseId }
                ExerciseSwapRules.historyExclusionForNewFreeSet(
                    existingFreeSetFlags = freeFlags,
                    activeReplacementCountsForHistory = replacedTarget?.replacementCountsForHistory,
                    restoredFlag = restoredFlag
                ).also { flag ->
                    if (freeFlags.isEmpty() && replacedTarget != null && replacedTarget.replacementCountsForHistory != !flag) {
                        progressionDao.updateTarget(replacedTarget.copy(replacementCountsForHistory = !flag))
                    }
                }
            }
            val setNumber = SetNumbers.freeNumber(
                wanted = set.setNumber,
                taken = setDao.getSetsForSessionList(set.sessionId)
                    .filter { it.exerciseId == set.exerciseId && it.planTargetSnapshotId == set.planTargetSnapshotId }
                    .map { it.setNumber }
            )
            val id = setDao.insert(
                WorkoutSetEntity.fromDomain(set).copy(
                    id = newSetId(),
                    setNumber = setNumber,
                    completedAt = EpochConverter.toLong(set.completedAt, notAfter = nowEpochMillis()),
                    excludedFromExerciseHistory = excluded
                )
            )
            // Same transaction as the insert: a set is never observable without the
            // intention the user chose for it.
            applySetIntention(id, intention)
            // The insert and the exact PR rebuild must share one transaction and run before
            // any observer can compare records, otherwise a concurrent delete/update could
            // recalculate first and the stale add-set values would resurrect a ghost PR.
            if (!set.isWarmup) {
                recalculatePersonalRecords(set.exerciseId)
            }
            id
        }

    /**
     * The id for a new set, 0 to let the database count on. Decided progression results keep the
     * ids of their counted sets after such a set was deleted. The database counter knows them on
     * the device where they were given out, but not after an import on another one, so the new set
     * goes above them (same rule as `nextWorkoutSetId` in `:shared`).
     */
    private suspend fun newSetId(): Long {
        val highestCounted = highestCountedSetId?.get() ?: HighestCountedSetId.read(progressionDao)
        return if (highestCounted > (setDao.getHighestSetId() ?: 0L)) highestCounted + 1L else 0L
    }

    override suspend fun updateSet(set: WorkoutSet, intention: SetIntention?) {
        transactionRunner.runInTransaction {
            val stored = setDao.getSetById(set.id)
                ?: throw IllegalStateException("Workout set ${set.id} does not exist")
            WorkoutNumericValidation.requireValidWorkoutSet(set.withLoadParts(null), stored = stored.toDomain())
            val reconciled = reconcileLoadParts(stored, set)
            WorkoutNumericValidation.requireValidWorkoutSet(reconciled, stored = stored.toDomain())
            requireActiveSession(stored.sessionId)
            val updated = editedEntity(stored, reconciled)
            check(
                updated.sessionId == stored.sessionId &&
                    updated.exerciseId == stored.exerciseId &&
                    updated.setNumber == stored.setNumber &&
                    updated.setType == stored.setType &&
                    updated.completedAt == stored.completedAt &&
                    updated.planTargetSnapshotId == stored.planTargetSnapshotId &&
                    (updated.cardio == null) == (stored.cardio == null)
            ) {
                "Workout set identity fields cannot be changed"
            }
            setDao.update(updated)
            applySetIntention(updated.id, intention)
            recalculatePersonalRecords(stored.exerciseId)
        }
    }

    override suspend fun updateCompletedSet(set: WorkoutSet, intention: SetIntention?) {
        transactionRunner.runInTransaction {
            val stored = setDao.getSetById(set.id)
                ?: throw IllegalStateException("Workout set ${set.id} does not exist")
            WorkoutNumericValidation.requireValidWorkoutSet(set.withLoadParts(null), stored = stored.toDomain())
            val reconciled = reconcileLoadParts(stored, set)
            WorkoutNumericValidation.requireValidWorkoutSet(reconciled, stored = stored.toDomain())
            requireCompletedSession(stored.sessionId)
            val updated = editedEntity(stored, reconciled)
            check(
                updated.sessionId == stored.sessionId &&
                    updated.exerciseId == stored.exerciseId &&
                    updated.setNumber == stored.setNumber &&
                    updated.setType == stored.setType &&
                    updated.completedAt == stored.completedAt &&
                    updated.planTargetSnapshotId == stored.planTargetSnapshotId &&
                    (updated.cardio == null) == (stored.cardio == null)
            ) {
                "Workout set identity fields cannot be changed"
            }
            setDao.update(updated)
            applySetIntention(updated.id, intention)
            // Cardio never counts for the progression, so no suggestion rests on it.
            if (updated != stored && stored.cardio == null) markPendingSuggestionsStale(stored.sessionId)
            recalculatePersonalRecords(stored.exerciseId)
        }
    }

    override suspend fun deleteCompletedSet(setId: Long) {
        transactionRunner.runInTransaction {
            val stored = setDao.getSetById(setId) ?: return@runInTransaction
            requireCompletedSession(stored.sessionId)
            setDao.deleteSet(setId)
            readinessRepository?.pruneSetIntentions(listOf(setId))
            if (stored.cardio == null) markPendingSuggestionsStale(stored.sessionId)
            recalculatePersonalRecords(stored.exerciseId)
        }
    }

    override suspend fun updateSessionNotes(sessionId: Long, notes: String) {
        transactionRunner.runInTransaction {
            val session = sessionDao.getSessionById(sessionId)
                ?: throw IllegalStateException("Workout session $sessionId does not exist")
            val trimmed = notes.trim()
            if (session.notes != trimmed) sessionDao.update(session.copy(notes = trimmed))
        }
    }

    /**
     * The load distribution of an edited set, by the shared rule [LoadDistribution.reconcileEdit]
     * (same as the iOS store): parts that add up are taken; without parts the stored ones stay
     * while they still add up to the new total; stale parts with a changed total are dropped.
     */
    private fun reconcileLoadParts(stored: WorkoutSetEntity, set: WorkoutSet): WorkoutSet =
        when (val result = LoadDistribution.reconcileEdit(stored.toDomain().loadParts, set.weightKg, set.loadParts)) {
            is LoadEditResult.Accepted -> set.withLoadParts(result.parts)
            is LoadEditResult.Rejected -> throw IllegalArgumentException(result.reason)
        }

    /**
     * The row of an edited set. The history flag is decided when the set is added; an edit keeps it.
     * So does the stored time as long as it reads the same: the local time of a set cannot say
     * which pass of a repeated hour it means.
     */
    private fun editedEntity(stored: WorkoutSetEntity, edited: WorkoutSet): WorkoutSetEntity {
        val entity = WorkoutSetEntity.fromDomain(edited)
        val sameTime = EpochConverter.toLocalDateTime(entity.completedAt) == EpochConverter.toLocalDateTime(stored.completedAt)
        return entity.copy(
            completedAt = if (sameTime) stored.completedAt else entity.completedAt,
            excludedFromExerciseHistory = stored.excludedFromExerciseHistory
        )
    }

    private suspend fun requireCompletedSession(sessionId: Long): WorkoutSessionEntity {
        val session = sessionDao.getSessionById(sessionId)
        check(session != null && session.endTime != null) {
            "Workout session $sessionId is not completed"
        }
        return session
    }

    /**
     * A corrected history no longer matches what the coach evaluated, so open suggestions
     * from that session must not be applied. Same rule as the shared store: decided rows stay
     * untouched, pending rows become STALE and stay visible as history.
     */
    private suspend fun markPendingSuggestionsStale(sessionId: Long) {
        val now = nowEpochMillis()
        progressionDao.getPendingSuggestions()
            .filter { it.sourceSessionId == sessionId }
            .forEach { row ->
                progressionDao.updateSuggestion(
                    row.copy(
                        status = ProgressionSuggestionStatus.STALE.name,
                        decidedAtEpochMillis = suggestionDecisionTime(now, row.createdAtEpochMillis)
                    )
                )
            }
    }

    override suspend fun deleteSet(setId: Long) {
        transactionRunner.runInTransaction {
            val stored = setDao.getSetById(setId) ?: return@runInTransaction
            requireActiveSession(stored.sessionId)
            setDao.deleteSet(setId)
            // Dropped in the same transaction so no intention record can outlive its set.
            readinessRepository?.pruneSetIntentions(listOf(setId))
            recalculatePersonalRecords(stored.exerciseId)
        }
    }

    /** Same checks and no-ops as `SharedStateStore.replaceExercise`. */
    override suspend fun replaceExercise(
        sessionId: Long,
        targetId: Long,
        replacementExerciseId: Long?,
        countsForHistory: Boolean?
    ) {
        transactionRunner.runInTransaction {
            requireActiveSession(sessionId)
            val target = progressionDao.getTargetById(targetId)
            check(target != null && target.sessionId == sessionId) {
                "Plan target $targetId does not belong to session $sessionId"
            }
            if (replacementExerciseId == null) {
                if (target.replacementExerciseId != null) {
                    progressionDao.updateTarget(target.copy(replacementExerciseId = null, replacementCountsForHistory = null))
                }
                return@runInTransaction
            }
            require(replacementExerciseId != target.exerciseId) {
                "Exercise $replacementExerciseId is the planned exercise of target $targetId"
            }
            require(trainingPlanDao.getExistingExerciseIds(listOf(replacementExerciseId)).isNotEmpty()) {
                "Exercise $replacementExerciseId does not exist"
            }
            require(trainingPlanDao.getArchivedExerciseIds(listOf(replacementExerciseId)).isEmpty()) {
                "Exercise $replacementExerciseId is archived"
            }
            val cardioIds = trainingPlanDao.getCardioExerciseIds().toSet()
            require((replacementExerciseId in cardioIds) == (target.exerciseId in cardioIds)) {
                "Exercise $replacementExerciseId has another kind than exercise ${target.exerciseId}"
            }
            require(
                progressionDao.getTargetsForSession(sessionId)
                    .none { it.id != targetId && it.replacementExerciseId == replacementExerciseId }
            ) { "Exercise $replacementExerciseId already replaces another exercise in session $sessionId" }
            if (target.replacementExerciseId == replacementExerciseId) return@runInTransaction
            // Sets stay as they are: free sets of the replacement remain free sets.
            val counts = ExerciseSwapRules.countsForHistoryOnSwap(
                freeSetFlags(sessionId, replacementExerciseId),
                countsForHistory ?: true
            )
            progressionDao.updateTarget(
                target.copy(replacementExerciseId = replacementExerciseId, replacementCountsForHistory = counts)
            )
        }
    }

    override suspend fun hasCountedHistory(exerciseId: Long): Boolean =
        setDao.hasCountedCompletedSets(exerciseId)

    /** The history flags of the free sets (without a plan slot) of [exerciseId] in [sessionId]. */
    private suspend fun freeSetFlags(sessionId: Long, exerciseId: Long): List<Boolean> =
        setDao.getSetsForSessionList(sessionId)
            .filter { it.exerciseId == exerciseId && it.planTargetSnapshotId == null }
            .map { it.excludedFromExerciseHistory }

    override fun observeSetIntentions(): Flow<Map<Long, SetIntention>> =
        readinessRepository?.observeSetIntentions() ?: flowOf(emptyMap())

    /**
     * Writes the intention inside the caller's transaction. The readiness store runs
     * its own [TransactionRunner]; Room joins nested transactions, so the set write and
     * this write commit or roll back as one unit.
     *
     * Tri-state, matching the shared store and the [WorkoutRepository] contract: `null`
     * leaves the stored record untouched (a plain reps/weight edit must not erase an
     * answer), [SetIntention.UNKNOWN] removes it, and a concrete value replaces it.
     */
    private suspend fun applySetIntention(setId: Long, intention: SetIntention?) {
        val readiness = readinessRepository ?: return
        when (intention) {
            null -> return
            SetIntention.UNKNOWN -> readiness.clearSetIntention(setId)
            else -> readiness.setSetIntention(setId, intention)
        }
    }

    private suspend fun requireActiveSession(sessionId: Long): WorkoutSessionEntity {
        val session = sessionDao.getSessionById(sessionId)
        check(session != null && session.endTime == null) {
            "Workout session $sessionId is not active"
        }
        return session
    }

    override fun getSetsForSession(sessionId: Long): Flow<List<WorkoutSet>> =
        setDao.getSetsForSession(sessionId).map { list -> list.map { it.toDomain() } }

    override suspend fun getSetsForSessionList(sessionId: Long): List<WorkoutSet> =
        setDao.getSetsForSessionList(sessionId).map { it.toDomain() }

    override suspend fun getSetsForSessionsList(sessionIds: List<Long>): List<WorkoutSet> {
        if (sessionIds.isEmpty()) return emptyList()
        return setDao.getSetsForSessions(sessionIds).map { it.toDomain() }
    }

    override fun getAllCompletedSessions(): Flow<List<WorkoutSession>> =
        sessionDao.getAllCompletedSessions().map { list -> list.map { it.toDomain() } }

    override fun getPagedCompletedSessions(): Flow<PagingData<WorkoutSession>> {
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            pagingSourceFactory = { sessionDao.getPagedCompletedSessions() }
        ).flow.map { pagingData ->
            pagingData.map { it.toDomain() }
        }
    }

    override fun getPagedCompletedWorkoutSummaries(): Flow<PagingData<CompletedWorkoutSummary>> {
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            pagingSourceFactory = { sessionDao.getPagedCompletedSessionsWithSets() }
        ).flow.map { pagingData ->
            pagingData.map(SessionWithSets::toCompletedWorkoutSummary)
        }
    }

    override fun getPagedCompletedWorkoutSummaries(
        planId: Long?,
        fromEpochMillis: Long?,
        toEpochMillis: Long?,
        searchQuery: String?,
        matchingExerciseNames: List<String>
    ): Flow<PagingData<CompletedWorkoutSummary>> {
        val searchPattern = historySearchPattern(searchQuery)
        val exerciseNames = if (searchPattern == null) emptyList() else matchingExerciseNames
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            pagingSourceFactory = {
                sessionDao.getPagedCompletedSessionsWithSetsFiltered(
                    planId = planId,
                    fromEpochMillis = fromEpochMillis,
                    toEpochMillis = toEpochMillis,
                    searchPattern = searchPattern,
                    exerciseNames = exerciseNames
                )
            }
        ).flow.map { pagingData ->
            pagingData.map(SessionWithSets::toCompletedWorkoutSummary)
        }
    }

    override suspend fun getSessionById(id: Long): WorkoutSession? =
        sessionDao.getSessionById(id)?.toDomain()

    override fun observeSessionById(id: Long): Flow<WorkoutSession?> =
        sessionDao.observeSessionById(id).map { it?.toDomain() }

    override suspend fun deleteSession(sessionId: Long) {
        transactionRunner.runInTransaction {
            // Personal records have no FK/cascade relationship to sessions or sets, so capture the
            // affected exercises before deleting and rebuild their records afterwards, otherwise
            // stale ("orphaned") records referencing now-deleted sets would remain forever.
            val affectedExerciseIds = setDao.getExerciseIdsForSession(sessionId)
            val setIds = setDao.getSetsForSessionList(sessionId).map { it.id }
            sessionDao.deleteSession(sessionId)
            readinessRepository?.pruneSetIntentions(setIds)
            affectedExerciseIds.forEach { exerciseId -> recalculatePersonalRecords(exerciseId) }
        }
    }

    /**
     * Rebuilds MAX_WEIGHT / MAX_REPS / MAX_E1RM / MAX_VOLUME personal records for [exerciseId]
     * from whatever work sets remain, updating or removing PR rows as needed.
     */
    private suspend fun recalculatePersonalRecords(exerciseId: Long) {
        // The query already drops sets outside the exercise's history; checked again here because
        // this is the only writer of personal_records.
        val allWorkSets = setDao.getSetsForExerciseList(exerciseId)
            .filter { set ->
                !set.excludedFromExerciseHistory &&
                    set.setType != SetType.WARMUP.name &&
                    WorkoutNumericValidation.isValidReps(set.reps) &&
                    WorkoutNumericValidation.isValidWeightKg(set.weightKg)
            }
            // The order decides about the last digit of the volume. This is the one of the iOS store.
            .sortedBy { it.id }

        // Weight/reps/E1RM records are per-set achievements and stay live during a
        // session (a set just completed IS a personal record). Volume is per-session
        // and must only reflect finished workouts: the partial volume of an active or
        // abandoned session must never set or hold the MAX_VOLUME record. finishWorkout()
        // triggers this rebuild once the session is completed.
        // Equal bests: the latest one, as in PersonalRecordRebuilder.
        val bestWeightSet = allWorkSets.maxWithOrNull(bestBy { it.weightKg })
        upsertOrClearRecord(
            exerciseId,
            RecordType.MAX_WEIGHT,
            bestWeightSet?.weightKg,
            bestWeightSet?.completedAt,
            // With assistance in play the weight record is the least assistance, 0 kg or less
            // (same rule as PersonalRecordRebuilder in :shared).
            signed = allWorkSets.any { it.weightKg < 0.0 }
        )

        val bestRepsSet = allWorkSets.maxWithOrNull(bestBy { it.reps.toDouble() })
        upsertOrClearRecord(exerciseId, RecordType.MAX_REPS, bestRepsSet?.reps?.toDouble(), bestRepsSet?.completedAt)

        val bestE1rmSet = allWorkSets.maxWithOrNull(bestBy { WorkoutCalculations.calculateE1RM(it.weightKg, it.reps) })
        upsertOrClearRecord(
            exerciseId,
            RecordType.MAX_E1RM,
            bestE1rmSet?.let { WorkoutCalculations.calculateE1RM(it.weightKg, it.reps) },
            bestE1rmSet?.completedAt
        )

        val completedSessionIds = if (allWorkSets.isEmpty()) {
            emptySet()
        } else {
            setDao.getCompletedSessionIdsForExercise(exerciseId).toSet()
        }
        val completedWorkSets = allWorkSets.filter { it.sessionId in completedSessionIds }

        val volumeBySession = completedWorkSets
            .groupBy { it.sessionId }
            .mapNotNull { (sessionId, sets) ->
                val volume = sets.fold(0.0) { total, set ->
                    val setVolume = SetLoad.volumeKg(set.weightKg, set.reps)
                    val next = total + setVolume
                    if (setVolume.isFinite() && next.isFinite()) next else total
                }
                sessionId to volume
            }
            .toMap()
        val bestVolumeSessionId = volumeBySession.entries
            .maxWithOrNull(compareBy<Map.Entry<Long, Double>> { it.value }.thenBy { it.key })?.key
        val bestVolume = bestVolumeSessionId?.let { volumeBySession[it] }
        val bestVolumeAchievedAt = bestVolumeSessionId
            ?.let { sid -> completedWorkSets.filter { it.sessionId == sid }.maxOfOrNull(WorkoutSetEntity::completedAt) }
        upsertOrClearRecord(exerciseId, RecordType.MAX_VOLUME, bestVolume, bestVolumeAchievedAt)
    }

    private fun bestBy(value: (WorkoutSetEntity) -> Double): Comparator<WorkoutSetEntity> =
        compareBy(value).thenBy { it.completedAt }.thenBy { it.id }

    private suspend fun upsertOrClearRecord(
        exerciseId: Long,
        type: RecordType,
        value: Double?,
        achievedAt: Long?,
        signed: Boolean = false
    ) {
        val existing = personalRecordDao.getRecord(exerciseId, type.name)
        // A non-positive value (e.g. 0.0 volume from zero-weight sets) is no record at all:
        // clear the row instead of persisting a bogus "Rekord: 0,0 kg". [signed] values count as is.
        val recordValue = value?.takeIf { it.isFinite() && (it > 0.0 || signed) }
        if (recordValue == null || achievedAt == null) {
            if (existing != null) personalRecordDao.deleteRecord(exerciseId, type.name)
            return
        }
        personalRecordDao.insert(
            PersonalRecordEntity(
                id = existing?.id ?: 0,
                exerciseId = exerciseId,
                type = type.name,
                value = recordValue,
                achievedAt = achievedAt
            )
        )
    }

    override suspend fun getExerciseIdsForSession(sessionId: Long): List<Long> =
        setDao.getExerciseIdsForSession(sessionId)

    override suspend fun getSetCountForSession(sessionId: Long): Int =
        setDao.getSetCountForSession(sessionId)

    override suspend fun getTotalVolumeForSession(sessionId: Long): Double =
        setDao.getTotalVolumeForSession(sessionId)
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?: 0.0

    override suspend fun getCompletedSessionCountSince(sinceEpochMillis: Long): Int =
        sessionDao.getCompletedSessionCountSince(sinceEpochMillis)

    override suspend fun getCompletedSessionCountBetween(
        sinceEpochMillis: Long,
        untilEpochMillis: Long
    ): Int = sessionDao.getCompletedSessionCountBetween(sinceEpochMillis, untilEpochMillis)

    override suspend fun getLastCompletedSession(): WorkoutSession? =
        sessionDao.getLastCompletedSession()?.toDomain()

    override suspend fun getLastCompletedSessionBefore(untilEpochMillis: Long): WorkoutSession? =
        sessionDao.getLastCompletedSessionBefore(untilEpochMillis)?.toDomain()

    override suspend fun getAllCompletedSessionsList(): List<WorkoutSession> =
        sessionDao.getAllCompletedSessionsList().map { it.toDomain() }

    override suspend fun getCompletedSessionStarts(): List<CompletedSessionStart> =
        sessionDao.getCompletedSessionStarts().map { row ->
            CompletedSessionStart(EpochConverter.toLocalDateTime(row.startTime), row.isDeload)
        }

    override suspend fun getPreviousSessionDataForExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>,
        scope: PreviousSessionScope
    ): Map<Long, PreviousExerciseSession> {
        if (exerciseIds.isEmpty()) return emptyMap()

        val latestSets = when (scope) {
            PreviousSessionScope.Global -> setDao.getMostRecentCompletedSetsForExercises(
                currentSessionId = currentSessionId,
                exerciseIds = exerciseIds
            )
            is PreviousSessionScope.NormalPlan ->
                setDao.getMostRecentCompletedSetsForNormalPlanExercises(
                    currentSessionId = currentSessionId,
                    exerciseIds = exerciseIds,
                    planId = scope.planId
                )
            is PreviousSessionScope.MetaPlan ->
                setDao.getMostRecentCompletedSetsForMetaPlanExercises(
                    currentSessionId = currentSessionId,
                    exerciseIds = exerciseIds,
                    planId = scope.planId,
                    metaPlanId = scope.metaPlanId
                )
            is PreviousSessionScope.SharedPlan ->
                setDao.getMostRecentCompletedSetsForPlanExercises(
                    currentSessionId = currentSessionId,
                    exerciseIds = exerciseIds,
                    planId = scope.planId
                )
        }
        if (latestSets.isEmpty()) return emptyMap()

        val sessionIds = latestSets.map { it.sessionId }.distinct()
        val sessionById = sessionDao.getSessionsByIds(sessionIds).associateBy { it.id }

        return latestSets
            .groupBy { it.exerciseId }
            .mapNotNull { (exerciseId, setsForExercise) ->
                val sessionId = setsForExercise.first().sessionId
                val sessionStart = sessionById[sessionId]?.toDomain()?.startTime ?: return@mapNotNull null
                val domainSets = setsForExercise.map(WorkoutSetEntity::toDomain)
                exerciseId to PreviousExerciseSession(
                    sessionId = sessionId,
                    sessionStart = sessionStart,
                    sets = domainSets,
                    lastWorkSetWeightKg = domainSets.lastOrNull { !it.isWarmup && it.isStrengthSet }?.weightKg
                )
            }
            .toMap()
    }

    override fun observeLastSessionPerPlan(): Flow<List<com.thrym.app.domain.model.LastPlanSession>> =
        sessionDao.observeLastSessionPerPlan().map { rows ->
            rows.map { com.thrym.app.domain.model.LastPlanSession(it.planId, it.lastStartTime) }
        }

    override fun observeLastSessionPerMetaPlanSubPlan(): Flow<List<com.thrym.app.domain.model.LastMetaPlanSession>> =
        sessionDao.observeLastSessionPerMetaPlanSubPlan().map { rows ->
            rows.map { com.thrym.app.domain.model.LastMetaPlanSession(it.planId, it.metaPlanId, it.lastStartTime) }
        }
}

/**
 * Turns user text into a LIKE pattern for the history search. `%`, `_` and the escape
 * character itself are escaped so they match literally; blank input means no filter.
 */
fun historySearchPattern(query: String?): String? {
    val trimmed = query?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val escaped = trimmed
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
    return "%$escaped%"
}
