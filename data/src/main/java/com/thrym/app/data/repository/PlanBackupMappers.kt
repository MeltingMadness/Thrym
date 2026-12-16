package com.thrym.app.data.repository

import com.thrym.app.data.backup.BackupExercise
import com.thrym.app.data.backup.BackupMetaPlanItem
import com.thrym.app.data.backup.BackupMetaPlanSkip
import com.thrym.app.data.backup.BackupMetaTrainingPlan
import com.thrym.app.data.backup.BackupPersonalRecord
import com.thrym.app.data.backup.BackupPlanExercise
import com.thrym.app.data.backup.BackupProgressionConfig
import com.thrym.app.data.backup.BackupProgressionTarget
import com.thrym.app.data.backup.BackupTrainingMax
import com.thrym.app.data.backup.BackupTrainingPlan
import com.thrym.app.data.backup.BackupWorkoutPlanTarget
import com.thrym.app.data.backup.BackupWorkoutSession
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaPlanSkipEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.local.entity.PersonalRecordEntity
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.TrainingMaxEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.shared.plans.AlternativeExerciseIds

// Between the shared payload and Room: used by the backup, the plan templates and the programs. A new
// column must be mapped here, or all of them drop it.

internal fun ExerciseEntity.toBackup(): BackupExercise = BackupExercise(
    id = id,
    name = name,
    primaryMuscleGroup = primaryMuscleGroup,
    secondaryMuscleGroups = secondaryMuscleGroups,
    category = category,
    isCustom = isCustom,
    notes = notes,
    isArchived = isArchived,
    loadDistribution = loadDistribution
)

internal fun TrainingPlanEntity.toBackup(): BackupTrainingPlan = BackupTrainingPlan(
    id = id,
    name = name,
    createdAt = createdAt,
    category = category
)

internal fun MetaTrainingPlanEntity.toBackup(): BackupMetaTrainingPlan = BackupMetaTrainingPlan(
    id = id,
    name = name,
    createdAt = createdAt,
    programCycle = programCycle,
    programWeek = programWeek,
    programWeekStartedAt = programWeekStartedAt,
    programCycleStartedAt = programCycleStartedAt,
    category = category
)

internal fun BackupExercise.toEntity(): ExerciseEntity = ExerciseEntity(
    id = id,
    name = name,
    primaryMuscleGroup = primaryMuscleGroup,
    secondaryMuscleGroups = secondaryMuscleGroups,
    category = category,
    isCustom = isCustom,
    notes = notes,
    isArchived = isArchived,
    loadDistribution = loadDistribution
)

internal fun BackupTrainingPlan.toEntity(): TrainingPlanEntity = TrainingPlanEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    category = category
)

internal fun BackupPlanExercise.toEntity(): PlanExerciseEntity = PlanExerciseEntity(
    id = id,
    planId = planId,
    exerciseId = exerciseId,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    targetSets = targetSets,
    targetReps = targetReps,
    targetWeightKg = targetWeightKg,
    progression = progression.toEntity(),
    setTargetsJson = com.thrym.shared.plans.PlannedSets.encode(setTargets),
    restSeconds = restSeconds,
    alternativeExerciseIdsJson = AlternativeExerciseIds.encode(alternativeExerciseIds)
)

internal fun BackupProgressionConfig.toEntity(): ProgressionConfigColumns =
    ProgressionConfigColumns(
        scheme = scheme,
        incrementValue = incrementValue,
        incrementUnit = incrementUnit,
        incrementKg = incrementKg,
        minReps = minReps,
        maxReps = maxReps,
        targetTotalReps = targetTotalReps,
        targetRpe = targetRpe,
        rpeTolerance = rpeTolerance,
        stallThreshold = stallThreshold,
        backoffPercent = backoffPercent,
        ruleRevision = ruleRevision,
        successThreshold = successThreshold
    )

internal fun BackupMetaTrainingPlan.toEntity(): MetaTrainingPlanEntity = MetaTrainingPlanEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    programCycle = programCycle,
    programWeek = programWeek,
    programWeekStartedAt = programWeekStartedAt,
    programCycleStartedAt = programCycleStartedAt,
    category = category
)

internal fun TrainingMaxEntity.toBackup(): BackupTrainingMax = BackupTrainingMax(
    id = id,
    exerciseId = exerciseId,
    valueKg = valueKg,
    recordedAt = recordedAt
)

internal fun BackupTrainingMax.toEntity(): TrainingMaxEntity = TrainingMaxEntity(
    id = id,
    exerciseId = exerciseId,
    valueKg = valueKg,
    recordedAt = recordedAt
)

internal fun BackupMetaPlanItem.toEntity(): MetaPlanItemEntity = MetaPlanItemEntity(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    orderIndex = orderIndex
)

internal fun WorkoutSessionEntity.toBackup(): BackupWorkoutSession = BackupWorkoutSession(
    id = id,
    startTime = startTime,
    endTime = endTime,
    durationSeconds = durationSeconds,
    name = name,
    notes = notes,
    planId = planId,
    metaPlanId = metaPlanId,
    isDeload = isDeload
)

internal fun PlanExerciseEntity.toBackup(): BackupPlanExercise = BackupPlanExercise(
    id = id,
    planId = planId,
    exerciseId = exerciseId,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    targetSets = targetSets,
    targetReps = targetReps,
    targetWeightKg = targetWeightKg,
    progression = progression.toBackup(),
    setTargets = com.thrym.shared.plans.PlannedSets.decode(setTargetsJson),
    restSeconds = restSeconds,
    alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)
)

internal fun ProgressionConfigColumns.toBackup(): BackupProgressionConfig =
    BackupProgressionConfig(
        scheme = scheme,
        incrementValue = incrementValue,
        incrementUnit = incrementUnit,
        incrementKg = incrementKg,
        minReps = minReps,
        maxReps = maxReps,
        targetTotalReps = targetTotalReps,
        targetRpe = targetRpe,
        rpeTolerance = rpeTolerance,
        stallThreshold = stallThreshold,
        backoffPercent = backoffPercent,
        ruleRevision = ruleRevision,
        successThreshold = successThreshold
    )

internal fun ProgressionTargetColumns.toBackup(): BackupProgressionTarget =
    BackupProgressionTarget(sets = sets, reps = reps, weightKg = weightKg)

internal fun WorkoutPlanTargetEntity.toBackup(): BackupWorkoutPlanTarget =
    BackupWorkoutPlanTarget(
        id = id,
        sessionId = sessionId,
        planId = planId,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = supersetGroupId,
        target = target.toBackup(),
        progression = progression.toBackup(),
        setTargets = com.thrym.shared.plans.PlannedSets.decode(setTargetsJson),
        restSeconds = restSeconds,
        replacementExerciseId = replacementExerciseId,
        replacementCountsForHistory = replacementCountsForHistory,
        alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)
    )

internal fun PersonalRecordEntity.toBackup(): BackupPersonalRecord = BackupPersonalRecord(
    id = id,
    exerciseId = exerciseId,
    type = type,
    value = value,
    achievedAt = achievedAt
)

internal fun MetaPlanItemEntity.toBackup(): BackupMetaPlanItem = BackupMetaPlanItem(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    orderIndex = orderIndex
)

internal fun MetaPlanSkipEntity.toBackup(): BackupMetaPlanSkip = BackupMetaPlanSkip(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    skippedAt = skippedAt
)
