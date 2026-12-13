package com.thrym.app.data.repository

import com.thrym.app.data.backup.BackupExercise
import com.thrym.app.data.backup.BackupMetaPlanItem
import com.thrym.app.data.backup.BackupMetaTrainingPlan
import com.thrym.app.data.backup.BackupPlanExercise
import com.thrym.app.data.backup.BackupProgressionConfig
import com.thrym.app.data.backup.BackupTrainingPlan
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.TrainingPlanEntity

// Between the shared payload and Room, for exercises and plans: used by the backup and by the
// plan templates. A new column must be mapped here, or both drop it.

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
    createdAt = createdAt
)

internal fun MetaTrainingPlanEntity.toBackup(): BackupMetaTrainingPlan = BackupMetaTrainingPlan(
    id = id,
    name = name,
    createdAt = createdAt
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
    createdAt = createdAt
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
    restSeconds = restSeconds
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
    createdAt = createdAt
)

internal fun BackupMetaPlanItem.toEntity(): MetaPlanItemEntity = MetaPlanItemEntity(
    id = id,
    metaPlanId = metaPlanId,
    trainingPlanId = trainingPlanId,
    orderIndex = orderIndex
)
