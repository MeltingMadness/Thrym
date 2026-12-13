package com.thrym.shared.model

import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ExerciseCategory {
    LANGHANTEL,
    KURZHANTEL,
    MASCHINE,
    KABEL,
    EIGENGEWICHT,

    /** Bodyweight with support, stored as a negative weight, see `SetLoad`. */
    ASSISTIERT,

    /** Endurance; its sets carry a [com.thrym.shared.workout.CardioBlock] instead of weight and reps. */
    CARDIO;

    companion object {
        fun safeValueOf(name: String, fallback: ExerciseCategory = LANGHANTEL): ExerciseCategory =
            entries.firstOrNull { it.name == name } ?: fallback
    }
}

@Serializable
enum class MuscleGroup {
    BRUST,
    RUECKEN,

    /**
     * Legacy group from before the legs were split into [QUADRIZEPS] and [BEINBIZEPS]. Stays a
     * valid stored value (old backups, check-ins and custom exercises carry it) but is no longer
     * offered for a new choice, see [isSelectable] and [MuscleGroupOrder].
     */
    BEINE,
    SCHULTERN,
    BIZEPS,
    TRIZEPS,
    GESAESS,
    CORE,
    UNTERARME,
    WADEN,

    // Appended, never reordered: the names are stored keys, and the order of the constants is not
    // the display order (see MuscleGroupOrder).
    QUADRIZEPS,
    BEINBIZEPS;

    /** Whether editors, filters and the check-in offer this group for a new choice. */
    val isSelectable: Boolean get() = this != BEINE

    companion object {
        fun safeValueOf(name: String, fallback: MuscleGroup = BRUST): MuscleGroup =
            entries.firstOrNull { it.name == name } ?: fallback
    }
}

@Serializable
data class Exercise(
    val id: Long = 0,
    val name: String,
    val primaryMuscleGroup: MuscleGroup,
    val secondaryMuscleGroups: List<MuscleGroup> = emptyList(),
    val category: ExerciseCategory,
    val isCustom: Boolean = false,
    val notes: String = "",
    val isArchived: Boolean = false,
    /** Set input with three weights (top, mid, bottom); see [com.thrym.shared.workout.LoadDistribution]. */
    val loadDistribution: Boolean = false
)

@Serializable
data class WorkoutSession(
    val id: Long = 0,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime? = null,
    val durationSeconds: Long = 0,
    val name: String = "",
    val notes: String = "",
    val planId: Long? = null,
    val metaPlanId: Long? = null
)

@Serializable
data class WorkoutSet(
    val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val isWarmup: Boolean = false,
    val completedAt: LocalDateTime,
    val rpe: Double? = null,
    val planTargetSnapshotId: Long? = null,
    /** Optional load distribution in kg; all null or all set and adding up to [weightKg]. */
    val loadTopKg: Double? = null,
    val loadMidKg: Double? = null,
    val loadBottomKg: Double? = null
)

const val CURRENT_PROGRESSION_RULE_REVISION = 1

@Serializable
enum class ProgressionScheme {
    MANUAL,
    LINEAR,
    DOUBLE,
    TOTAL_REPS,
    RPE_RIR,
    TM_CYCLE,
    TM_AMRAP
}

@Serializable
data class WeightStep(
    val originalValue: Double,
    val originalUnit: UnitSystem,
    val kilograms: Double
)

@Serializable
data class FailurePolicy(
    val stallThreshold: Int = 2,
    val backoffPercent: Double = 10.0
)

@Serializable
sealed interface ProgressionConfig {
    val scheme: ProgressionScheme
    val ruleRevision: Int

    @Serializable
    @SerialName("manual")
    data class Manual(
        override val ruleRevision: Int = CURRENT_PROGRESSION_RULE_REVISION
    ) : ProgressionConfig {
        override val scheme = ProgressionScheme.MANUAL
    }

    @Serializable
    @SerialName("linear")
    data class Linear(
        val step: WeightStep,
        val failurePolicy: FailurePolicy = FailurePolicy(),
        override val ruleRevision: Int = CURRENT_PROGRESSION_RULE_REVISION
    ) : ProgressionConfig {
        override val scheme = ProgressionScheme.LINEAR
    }

    @Serializable
    @SerialName("double")
    data class DoubleProgression(
        val minReps: Int,
        val maxReps: Int,
        val step: WeightStep,
        val failurePolicy: FailurePolicy = FailurePolicy(),
        override val ruleRevision: Int = CURRENT_PROGRESSION_RULE_REVISION
    ) : ProgressionConfig {
        override val scheme = ProgressionScheme.DOUBLE
    }

    @Serializable
    @SerialName("totalReps")
    data class TotalReps(
        val targetTotalReps: Long,
        val step: WeightStep,
        val failurePolicy: FailurePolicy = FailurePolicy(),
        override val ruleRevision: Int = CURRENT_PROGRESSION_RULE_REVISION
    ) : ProgressionConfig {
        override val scheme = ProgressionScheme.TOTAL_REPS
    }

    @Serializable
    @SerialName("rpeRir")
    data class RpeRir(
        val targetRpe: Double,
        val tolerance: Double,
        val step: WeightStep,
        val failurePolicy: FailurePolicy = FailurePolicy(),
        override val ruleRevision: Int = CURRENT_PROGRESSION_RULE_REVISION
    ) : ProgressionConfig {
        override val scheme = ProgressionScheme.RPE_RIR
    }

    @Serializable
    @SerialName("invalid")
    data class Invalid(
        override val scheme: ProgressionScheme,
        override val ruleRevision: Int,
        val storageReason: String,
        val rawScheme: String = scheme.name
    ) : ProgressionConfig
}

@Serializable
data class PlanExercise(
    val id: Long = 0,
    val exerciseId: Long,
    val exerciseName: String = "",
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    val targetWeightKg: Double = 0.0,
    val progressionConfig: ProgressionConfig = ProgressionConfig.Manual()
)

@Serializable
data class TrainingPlan(
    val id: Long = 0,
    val name: String,
    val exercises: List<PlanExercise> = emptyList()
)

@Serializable
data class MetaTrainingPlanItem(
    val id: Long = 0,
    val trainingPlanId: Long,
    val orderIndex: Int
)

@Serializable
data class MetaTrainingPlan(
    val id: Long = 0,
    val name: String,
    val items: List<MetaTrainingPlanItem> = emptyList()
)

@Serializable
data class CompletedWorkoutSummary(
    val session: WorkoutSession,
    val exerciseCount: Int,
    val setCount: Int,
    val totalVolume: Double
)

@Serializable
data class PreviousExerciseSession(
    val sessionId: Long,
    val sessionStart: LocalDateTime,
    val sets: List<WorkoutSet>,
    val lastWorkSetWeightKg: Double?
)

@Serializable
data class LastPlanSession(
    val planId: Long,
    val lastStartTime: Long
)

@Serializable
data class LastMetaPlanSession(
    val planId: Long,
    val metaPlanId: Long,
    val lastStartTime: Long
)

@Serializable
enum class RecordType {
    MAX_WEIGHT,
    MAX_REPS,
    MAX_VOLUME,
    MAX_E1RM;

    companion object {
        fun safeValueOf(name: String, fallback: RecordType = MAX_WEIGHT): RecordType =
            entries.firstOrNull { it.name == name } ?: fallback
    }
}

@Serializable
data class PersonalRecord(
    val id: Long = 0,
    val exerciseId: Long,
    val type: RecordType,
    val value: Double,
    val achievedAt: LocalDateTime
)
