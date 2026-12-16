package com.thrym.app.data.local.entity

import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.thrym.app.domain.model.PlanExercise
import com.thrym.shared.plans.AlternativeExerciseIds

@Entity(
    tableName = "plan_exercises",
    foreignKeys = [
        ForeignKey(
            entity = TrainingPlanEntity::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("planId"), Index("exerciseId")]
)
data class PlanExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val planId: Long,
    val exerciseId: Long,
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    val targetWeightKg: Double = 0.0,
    @androidx.room.ColumnInfo(defaultValue = "'[]'")
    val setTargetsJson: String = "[]",
    @Embedded(prefix = "progression")
    val progression: ProgressionConfigColumns = ProgressionConfigColumns(),
    /** Rest time for all work sets in seconds; `null` uses the global setting (DB v16+). */
    val restSeconds: Int? = null,
    /** Alternative exercise ids as a JSON list (DB v19+), see [AlternativeExerciseIds]. */
    @androidx.room.ColumnInfo(defaultValue = "'[]'")
    val alternativeExerciseIdsJson: String = "[]"
) {
    fun toDomain(): PlanExercise = PlanExercise(
        id = id,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = supersetGroupId,
        targetSets = targetSets,
        targetReps = targetReps,
        targetWeightKg = targetWeightKg,
        progressionConfig = progression.toDomain(),
        setTargets = com.thrym.shared.plans.PlannedSets.decode(setTargetsJson),
        restSeconds = restSeconds,
        alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)
    )

    companion object {
        fun fromDomain(planId: Long, exercise: PlanExercise): PlanExerciseEntity =
            PlanExerciseEntity(
                id = exercise.id,
                planId = planId,
                exerciseId = exercise.exerciseId,
                orderIndex = exercise.orderIndex,
                supersetGroupId = exercise.supersetGroupId,
                targetSets = exercise.targetSets,
                targetReps = exercise.targetReps,
                targetWeightKg = exercise.targetWeightKg,
                progression = ProgressionConfigColumns.fromDomain(exercise.progressionConfig),
                setTargetsJson = com.thrym.shared.plans.PlannedSets.encode(exercise.setTargets),
                restSeconds = exercise.restSeconds,
                alternativeExerciseIdsJson = AlternativeExerciseIds.encode(exercise.alternativeExerciseIds)
            )
    }
}
