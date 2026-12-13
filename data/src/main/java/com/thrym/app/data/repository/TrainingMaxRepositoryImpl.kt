package com.thrym.app.data.repository

import com.thrym.app.data.backup.BackupPayloadV1
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.local.entity.EpochConverter
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.TrainingPrograms
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import com.thrym.shared.model.UnitSystem as SharedUnitSystem

/**
 * Reads the rows [TrainingPrograms] needs into its payload form and writes what it decides. The
 * workout and plan repositories use [advancingWeeks] and [startPlan], so that the week of a program
 * changes in the same transaction as the data it depends on.
 */
class TrainingMaxRepositoryImpl(
    private val database: ThrymDatabase,
    private val transactionRunner: TransactionRunner,
    private val unitSystem: Flow<UnitSystem>,
    /** "Steigerungen automatisch übernehmen", see [startPlan]. */
    private val autoApplyIncreases: Flow<Boolean> = flowOf(false),
    private val now: () -> Long = { EpochConverter.toLong(LocalDateTime.now()) }
) : TrainingMaxRepository {
    private val exerciseDao = database.exerciseDao()
    private val sessionDao = database.workoutSessionDao()
    private val setDao = database.workoutSetDao()
    private val planDao = database.trainingPlanDao()
    private val metaPlanDao = database.metaTrainingPlanDao()
    private val progressionDao = database.progressionDao()
    private val trainingMaxDao = database.trainingMaxDao()

    override fun observeTrainingMaxes(): Flow<List<BackupTrainingMax>> =
        trainingMaxDao.observeAll().map { rows -> rows.map { it.toBackup() } }

    override fun observePrograms(): Flow<List<ProgramStatus>> =
        database.invalidationTracker
            .createFlow(
                "plan_exercises", "meta_training_plans", "meta_plan_items", "workout_sessions", "meta_plan_skips",
                emitInitialState = true
            )
            .map { transactionRunner.runInTransaction { TrainingPrograms.statuses(planData().withEvents()) } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    override fun observeSuggestions(): Flow<List<OpenTrainingMaxSuggestion>> = combine(
        database.invalidationTracker.createFlow(
            "plan_exercises", "meta_training_plans", "meta_plan_items", "workout_sessions", "meta_plan_skips",
            "workout_sets", "workout_plan_targets", "training_maxes",
            emitInitialState = true
        ),
        unitSystem.distinctUntilChanged()
    ) { _, unit ->
        transactionRunner.runInTransaction { TrainingPrograms.openSuggestions(suggestionData(), unit.toShared()) }
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    override suspend fun prepareStart(planId: Long, metaPlanId: Long?, week: Int?): WorkoutStartPreparation =
        transactionRunner.runInTransaction {
            TrainingPrograms.prepareStart(startData(planId), planId, metaPlanId, week, now())
        }

    override suspend fun firstTrainingMaxKg(exerciseId: Long, sharePercent: Double): Double? {
        val unit = currentUnit()
        return transactionRunner.runInTransaction {
            TrainingPrograms.firstTrainingMaxKg(
                data = NO_DATA.copy(
                    workoutSessions = sessionDao.getAllSessionsList().map { it.toBackup() },
                    workoutSets = setDao.getSetsForExerciseList(exerciseId).map { it.toBackupWorkoutSet() },
                    personalRecords = database.personalRecordDao().getRecordsForExercisesList(listOf(exerciseId))
                        .map { it.toBackup() }
                ),
                exerciseId = exerciseId,
                sharePercent = sharePercent,
                unit = unit,
                now = now()
            )
        }
    }

    override suspend fun setTrainingMaxes(valuesKg: Map<Long, Double>) {
        transactionRunner.runInTransaction { insertTrainingMaxes(suggestionData(), valuesKg, now()) }
    }

    override suspend fun applyAutomaticIncreases(): Map<Long, Double> {
        val unit = currentUnit()
        return transactionRunner.runInTransaction { insertAutomaticIncreases(unit, now()) }
    }

    override suspend fun setProgramWeek(metaPlanId: Long, week: Int) {
        transactionRunner.runInTransaction {
            val changed = TrainingPrograms.inWeek(planData().withEvents(), metaPlanId, week, now())
            metaPlanDao.updateMetaPlan(changed.toEntity())
        }
    }

    /** Runs [write] and, in the same transaction, begins the next week of every program that is done. */
    internal suspend fun <T> advancingWeeks(write: suspend () -> T): T = transactionRunner.runInTransaction {
        write().also { advanceWeeks(now()) }
    }

    /** Read it before the transaction of a start; the preferences are not part of the database. */
    internal suspend fun currentUnit(): SharedUnitSystem = unitSystem.first().toShared()

    /** Read before the transaction of a start, like [currentUnit]. */
    internal suspend fun appliesIncreasesAutomatically(): Boolean = autoApplyIncreases.first()

    /** The meta plan a started workout belongs to and the exercises with the targets to freeze. */
    internal class StartedPlan(val metaPlanId: Long?, val exercises: List<PlanExerciseEntity>)

    /**
     * Only inside of the transaction that writes the workout, which starts at [startTime]. With
     * [autoApplyIncreases] the workout already uses the increases nobody has to be asked for.
     * [applyAutomaticIncreases] after the last workout misses those of a cycle that ended without
     * one: by a skip, or because a plan was deleted or taken out.
     */
    internal suspend fun startPlan(
        planId: Long,
        metaPlanId: Long?,
        week: Int?,
        unit: SharedUnitSystem,
        autoApplyIncreases: Boolean,
        startTime: Long
    ): StartedPlan {
        advanceWeeks(startTime)
        if (autoApplyIncreases) insertAutomaticIncreases(unit, startTime)
        val stored = planDao.getExercisesForPlan(planId)
        val start = TrainingPrograms.resolveStart(startData(planId), planId, metaPlanId, week, unit, startTime)
        val resolved = start.exercises.associateBy { it.id }
        return StartedPlan(
            metaPlanId = start.metaPlanId,
            exercises = stored.map { row ->
                val exercise = resolved.getValue(row.id)
                if (!TrainingPrograms.usesWeeksOrPercent(exercise.setTargets)) row else row.copy(
                    targetSets = exercise.targetSets,
                    targetReps = exercise.targetReps,
                    targetWeightKg = exercise.targetWeightKg,
                    setTargetsJson = PlannedSets.encode(exercise.setTargets)
                )
            }
        )
    }

    private suspend fun advanceWeeks(at: Long) {
        val data = planData()
        if (!TrainingPrograms.hasPrograms(data)) return
        TrainingPrograms.advancedMetaPlans(data.withEvents(), at).forEach { metaPlanDao.updateMetaPlan(it.toEntity()) }
    }

    private suspend fun insertAutomaticIncreases(unit: SharedUnitSystem, at: Long): Map<Long, Double> {
        val data = suggestionData()
        return TrainingPrograms.automaticIncreases(data, unit).also { insertTrainingMaxes(data, it, at) }
    }

    private suspend fun insertTrainingMaxes(data: BackupPayloadV1, valuesKg: Map<Long, Double>, at: Long) {
        valuesKg.map { (exerciseId, valueKg) -> TrainingPrograms.trainingMaxEntry(data, exerciseId, valueKg, at) }
            .forEach { trainingMaxDao.insert(it.toEntity()) }
    }

    private suspend fun planData() = NO_DATA.copy(
        planExercises = planDao.getAllPlanExercisesList().map { it.toBackup() },
        metaTrainingPlans = metaPlanDao.getAllMetaPlansList().map { it.toBackup() },
        metaPlanItems = metaPlanDao.getAllMetaPlanItemsList().map { it.toBackup() }
    )

    private suspend fun BackupPayloadV1.withEvents() = if (!TrainingPrograms.hasPrograms(this)) this else copy(
        workoutSessions = sessionDao.getAllSessionsList().map { it.toBackup() },
        metaPlanSkips = metaPlanDao.getAllMetaPlanSkipsList().map { it.toBackup() }
    )

    private suspend fun startData(planId: Long): BackupPayloadV1 = planData().withEvents().copy(
        exercises = exerciseDao.getAllExercisesList().map { it.toBackup() },
        trainingMaxes = trainingMaxes(),
        workoutPlanTargets = progressionDao.getTargetsWithWeeks(planId).map { it.toBackup() }
    )

    private suspend fun suggestionData(): BackupPayloadV1 {
        val trainingMaxes = trainingMaxes()
        if (trainingMaxes.isEmpty()) return NO_DATA
        return planData().copy(
            trainingMaxes = trainingMaxes,
            workoutSessions = sessionDao.getAllSessionsList().map { it.toBackup() },
            metaPlanSkips = metaPlanDao.getAllMetaPlanSkipsList().map { it.toBackup() },
            workoutPlanTargets = progressionDao.getTrainingMaxTargets().map { it.toBackup() },
            workoutSets = setDao.getSetsOfTrainingMaxTargets().map { it.toBackupWorkoutSet() }
        )
    }

    private suspend fun trainingMaxes() = trainingMaxDao.getAll().map { it.toBackup() }

    private fun UnitSystem.toShared() = SharedUnitSystem.valueOf(name)

    private companion object {
        val NO_DATA = BackupPayloadV1(
            formatVersion = 1,
            schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
            appVersion = "",
            exportedAtEpochMillis = 0L,
            exercises = emptyList(),
            workoutSessions = emptyList(),
            workoutSets = emptyList(),
            trainingPlans = emptyList(),
            planExercises = emptyList(),
            personalRecords = emptyList()
        )
    }
}

/** [write] on its own without [this], as tests without programs do. */
internal suspend fun <T> TrainingMaxRepositoryImpl?.advancingWeeksIfPresent(write: suspend () -> T): T =
    if (this == null) write() else advancingWeeks(write)
