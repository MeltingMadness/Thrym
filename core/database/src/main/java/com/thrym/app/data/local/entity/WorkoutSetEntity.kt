package com.thrym.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.workout.CardioBlock

@Entity(
    tableName = "workout_sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = WorkoutPlanTargetEntity::class,
            parentColumns = ["id"],
            childColumns = ["planTargetSnapshotId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("sessionId"),
        Index("exerciseId"),
        Index("planTargetSnapshotId")
    ]
)
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val setType: String,
    val completedAt: Long, // epoch millis
    val rpe: Double? = null,
    val planTargetSnapshotId: Long? = null,
    /** Optional load distribution (Room 17), see [WorkoutSet.loadParts]. */
    val loadTopKg: Double? = null,
    val loadMidKg: Double? = null,
    val loadBottomKg: Double? = null,
    /** What a cardio set measured (Room 18), all null for strength sets; see [cardio]. */
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
    val intervalRounds: Int? = null,
    val intervalWorkSeconds: Int? = null,
    val intervalRestSeconds: Int? = null,
    /** Set does not count toward its exercise's history (Room 19), see [WorkoutSet.excludedFromExerciseHistory]. */
    @ColumnInfo(defaultValue = "0")
    val excludedFromExerciseHistory: Boolean = false
) {
    val cardio: CardioBlock?
        get() = CardioBlock.ofOrNull(
            durationSeconds, distanceMeters, intervalRounds, intervalWorkSeconds, intervalRestSeconds
        )

    fun withCardio(cardio: CardioBlock?): WorkoutSetEntity = copy(
        durationSeconds = cardio?.durationSeconds,
        distanceMeters = cardio?.distanceMeters,
        intervalRounds = cardio?.rounds,
        intervalWorkSeconds = cardio?.workSeconds,
        intervalRestSeconds = cardio?.restSeconds
    )

    val isWarmup: Boolean
        get() = setType == SetType.WARMUP.name

    fun toDomain(): WorkoutSet = WorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        setType = runCatching { SetType.valueOf(setType) }.getOrDefault(SetType.NORMAL),
        completedAt = EpochConverter.toLocalDateTime(completedAt),
        rpe = rpe,
        planTargetSnapshotId = planTargetSnapshotId,
        loadTopKg = loadTopKg,
        loadMidKg = loadMidKg,
        loadBottomKg = loadBottomKg,
        cardio = cardio,
        excludedFromExerciseHistory = excludedFromExerciseHistory
    )

    companion object {
        fun fromDomain(set: WorkoutSet): WorkoutSetEntity = WorkoutSetEntity(
            id = set.id,
            sessionId = set.sessionId,
            exerciseId = set.exerciseId,
            setNumber = set.setNumber,
            reps = set.reps,
            weightKg = set.weightKg,
            setType = set.setType.name,
            completedAt = EpochConverter.toLong(set.completedAt),
            rpe = set.rpe,
            planTargetSnapshotId = set.planTargetSnapshotId,
            loadTopKg = set.loadTopKg,
            loadMidKg = set.loadMidKg,
            loadBottomKg = set.loadBottomKg,
            excludedFromExerciseHistory = set.excludedFromExerciseHistory
        ).withCardio(set.cardio)
    }
}
