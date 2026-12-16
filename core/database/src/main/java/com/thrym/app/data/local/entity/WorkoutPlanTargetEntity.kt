package com.thrym.app.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workout_plan_targets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        ),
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
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index("sessionId"),
        Index("planId"),
        Index("exerciseId"),
        Index(value = ["planId", "exerciseId", "orderIndex"]),
        Index(value = ["sessionId", "orderIndex"], unique = true)
    ]
)
data class WorkoutPlanTargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val planId: Long,
    val exerciseId: Long,
    val orderIndex: Int,
    val supersetGroupId: Int?,
    @androidx.room.ColumnInfo(defaultValue = "'[]'")
    val setTargetsJson: String = "[]",
    @Embedded(prefix = "target") val target: ProgressionTargetColumns,
    @Embedded(prefix = "progression") val progression: ProgressionConfigColumns,
    /** Plan rest time frozen at workout start; `null` uses the global setting (DB v16+). */
    val restSeconds: Int? = null,
    /** Exercise that replaced this slot in the running workout (DB v19+); no foreign key. */
    val replacementExerciseId: Long? = null,
    /** Whether the replacement's sets count toward its history; set together with [replacementExerciseId]. */
    val replacementCountsForHistory: Boolean? = null,
    /** Alternatives of the plan exercise frozen at workout start, as a JSON list (DB v19+). */
    @androidx.room.ColumnInfo(defaultValue = "'[]'")
    val alternativeExerciseIdsJson: String = "[]"
)
