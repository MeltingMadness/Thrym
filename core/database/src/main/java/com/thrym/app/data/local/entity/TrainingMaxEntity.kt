package com.thrym.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One entry in the training max history of an exercise (Room 18). The current value is the one with
 * the highest [recordedAt], then the highest [id].
 *
 * Entries go with their exercise and do not count as its use. Plans and meta plans have no
 * reference to them, so deleting a plan keeps the training max.
 */
@Entity(
    tableName = "training_maxes",
    foreignKeys = [
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("exerciseId", "recordedAt")]
)
data class TrainingMaxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    val valueKg: Double,
    /** Epoch millis on the same clock as `workout_sessions.startTime`, see [EpochConverter]. */
    val recordedAt: Long
)
