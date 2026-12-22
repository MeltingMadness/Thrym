package com.thrym.shared.backup

import com.thrym.shared.readinessdata.ReadinessData
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

/**
 * Version of the backup payload, independent from the Room database version.
 *
 * Schema 12 stores the complete workout-set classification. Older payloads
 * only have the [BackupWorkoutSet.isWarmup] compatibility field and therefore
 * can represent NORMAL and WARMUP sets only.
 *
 * Schema 13 adds the optional readiness side channel [BackupPayloadV1.readinessData]
 * (daily check-ins and per-set intentions) without changing the workout graph.
 *
 * Schema 16 adds the optional per-exercise rest time
 * ([BackupPlanExercise.restSeconds], [BackupWorkoutPlanTarget.restSeconds]).
 * Every additive change of the next release shares this one step to 16; a
 * feature constant such as [PLAN_REST_BACKUP_SCHEMA_VERSION] names the version
 * that first allowed its fields, so the validator can reject them in older
 * payloads.
 *
 * Schema 17 adds the optional load distribution: the per-exercise switch
 * [BackupExercise.loadDistribution] and the three per-set parts
 * [BackupWorkoutSet.loadTopKg], [BackupWorkoutSet.loadMidKg] and
 * [BackupWorkoutSet.loadBottomKg]. All of them are omitted from the JSON
 * while unset, so data without a distribution exports exactly as before.
 *
 * Schema 18 adds training maxes ([BackupPayloadV1.trainingMaxes], the percentage, AMRAP and week
 * fields of [com.thrym.shared.plans.PlannedSet], the schemes `TM_CYCLE` and `TM_AMRAP`, the program
 * position of [BackupMetaTrainingPlan]), plan categories and cardio sets ([BackupWorkoutSet.cardio],
 * exercise category `CARDIO`). All of them are omitted from the JSON while unused.
 *
 * Schema 19 adds the exercise swap in a running plan workout and the alternatives of a plan
 * exercise: [BackupWorkoutSet.excludedFromExerciseHistory], [BackupWorkoutPlanTarget.replacementExerciseId]
 * with [BackupWorkoutPlanTarget.replacementCountsForHistory], and the lists
 * [BackupPlanExercise.alternativeExerciseIds] and [BackupWorkoutPlanTarget.alternativeExerciseIds].
 * All of them are omitted from the JSON while unused.
 */
const val CURRENT_BACKUP_SCHEMA_VERSION = 19
const val SET_TYPE_BACKUP_SCHEMA_VERSION = 12
const val READINESS_BACKUP_SCHEMA_VERSION = 13
const val SESSION_DELOAD_BACKUP_SCHEMA_VERSION = 13
const val PLAN_REST_BACKUP_SCHEMA_VERSION = 16
const val LOAD_DISTRIBUTION_BACKUP_SCHEMA_VERSION = 17
const val TRAINING_MAX_BACKUP_SCHEMA_VERSION = 18
const val EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19

const val NORMAL_SET_TYPE = "NORMAL"
const val WARMUP_SET_TYPE = "WARMUP"
const val DROP_SET_TYPE = "DROP_SET"
const val FAILURE_SET_TYPE = "FAILURE"
const val BACKOFF_SET_TYPE = "BACKOFF"

val SUPPORTED_BACKUP_SET_TYPES: Set<String> = setOf(
    NORMAL_SET_TYPE,
    WARMUP_SET_TYPE,
    DROP_SET_TYPE,
    FAILURE_SET_TYPE,
    BACKOFF_SET_TYPE
)

@Serializable
data class BackupPayloadV1(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtEpochMillis: Long,
    val exercises: List<BackupExercise>,
    val workoutSessions: List<BackupWorkoutSession>,
    val workoutSets: List<BackupWorkoutSet>,
    val trainingPlans: List<BackupTrainingPlan>,
    val planExercises: List<BackupPlanExercise>,
    val personalRecords: List<BackupPersonalRecord>,
    val metaTrainingPlans: List<BackupMetaTrainingPlan> = emptyList(),
    val metaPlanItems: List<BackupMetaPlanItem> = emptyList(),
    val metaPlanSkips: List<BackupMetaPlanSkip> = emptyList(),
    val workoutPlanTargets: List<BackupWorkoutPlanTarget> = emptyList(),
    val progressionSuggestions: List<BackupProgressionSuggestion> = emptyList(),
    /**
     * Additive readiness side channel: optional daily check-ins and per-set
     * intentions. The default is an empty document, so a schema-12 payload
     * decodes to "no readiness data" and every set stays
     * [com.thrym.shared.readinessdata.SetIntention.UNKNOWN].
     */
    val readinessData: ReadinessData = ReadinessData(),
    /** Schema 18+: every training max that was set, oldest first. Omitted from the JSON while empty. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val trainingMaxes: List<BackupTrainingMax> = emptyList()
)

/**
 * One entry in the training max history of an exercise (schema 18+). The current value is the one
 * with the highest [recordedAt], then the highest [id], see [currentTrainingMax].
 */
@Serializable
data class BackupTrainingMax(
    val id: Long,
    val exerciseId: Long,
    val valueKg: Double,
    /** Same clock as [BackupWorkoutSession.startTime]. */
    val recordedAt: Long
)

/** The training max of [exerciseId] that counts now, or null if none was ever set. */
fun List<BackupTrainingMax>.currentTrainingMax(exerciseId: Long): BackupTrainingMax? =
    filter { it.exerciseId == exerciseId }.maxWithOrNull(compareBy({ it.recordedAt }, { it.id }))

@Serializable
data class BackupExercise(
    val id: Long,
    val name: String,
    val primaryMuscleGroup: String,
    val secondaryMuscleGroups: String,
    val category: String,
    val isCustom: Boolean,
    val notes: String = "",
    val isArchived: Boolean = false,
    /**
     * Schema 17+: the set input asks for three weights (top, mid, bottom) instead of
     * one, for plate-loaded machines with several lever arms. `false` is omitted from the JSON.
     * A display setting of the exercise, not part of its identity: the built-in catalog upgrade
     * ignores it (see [com.thrym.shared.catalog.BuiltInCatalogUpgrades]).
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val loadDistribution: Boolean = false
)

@Serializable
data class BackupWorkoutSession(
    val id: Long,
    val startTime: Long,
    val endTime: Long?,
    val durationSeconds: Long,
    val name: String,
    val notes: String,
    val planId: Long? = null,
    val metaPlanId: Long? = null,
    /**
     * Whether this session was carried out under the explicit deload mode.
     *
     * `true` marks a session the platform knowingly started (or continued) while a
     * deload was active, so the readiness trend can remove it from the comparison
     * series instead of reading an intentionally lighter unit as fatigue.
     *
     * The flag is intentionally nullable and additive:
     * * `null` (legacy sessions, schema <= 12) means "not recorded" - the trend
     *   engine maps it to `UNKNOWN` and never applies today's setting
     *   retroactively to an old session;
     * * `false` means the platform explicitly recorded a non-deload session;
     * * `true` is only ever set from a known deload state and is never cleared by
     *   a later settings change.
     */
    val isDeload: Boolean? = null
)

@Serializable
data class BackupWorkoutSet(
    val id: Long,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val setType: String? = null,
    val completedAt: Long,
    val rpe: Double? = null,
    val planTargetSnapshotId: Long? = null,
    /**
     * Compatibility field used by schema 11 and earlier payloads. New
     * exports leave it null so the canonical [setType] value is authoritative.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val isWarmup: Boolean? = null,
    /**
     * Schema 17+: the optional load distribution of the set, in kg like [weightKg]. Either all
     * three are null (no distribution: older sets, exercises without the switch) or all three
     * are set and add up to [weightKg], which stays the total every statistic uses. See
     * [com.thrym.shared.workout.LoadDistribution]. Null values are omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val loadTopKg: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val loadMidKg: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val loadBottomKg: Double? = null,
    /**
     * Schema 18+: what a cardio set measured. Such a set is `NORMAL` with 0 reps and 0 kg, see
     * [com.thrym.shared.workout.SetContent]. Null for strength sets and then omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cardio: com.thrym.shared.workout.CardioBlock? = null,
    /**
     * Schema 19+: the set was done as a replacement that the user kept apart from the history of
     * its exercise (no records, no progression, no prefill). Only free sets without a
     * [planTargetSnapshotId] carry it, and only the store sets it. `false` is omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val excludedFromExerciseHistory: Boolean = false
) {
    /** True when any of the three load parts is stored. */
    val hasLoadParts: Boolean
        get() = loadTopKg != null || loadMidKg != null || loadBottomKg != null

    /** The stored load distribution, or null without one. */
    fun loadParts(): com.thrym.shared.workout.LoadParts? =
        com.thrym.shared.workout.LoadDistribution.partsOrNull(loadTopKg, loadMidKg, loadBottomKg)

    /** This set with [parts] as its distribution (null clears it); [weightKg] is left as it is. */
    fun withLoadParts(parts: com.thrym.shared.workout.LoadParts?): BackupWorkoutSet = copy(
        loadTopKg = parts?.topKg,
        loadMidKg = parts?.midKg,
        loadBottomKg = parts?.bottomKg,
    )

    /** Resolve a legacy warmup flag without flattening any current set type. */
    fun resolvedSetType(): String =
        if (setType == null && isWarmup == true) {
            WARMUP_SET_TYPE
        } else {
            setType ?: NORMAL_SET_TYPE
        }

    /**
     * A non-null legacy flag is only meaningful for NORMAL/WARMUP records.
     * Rejecting it for DROP_SET/FAILURE avoids silently accepting a payload
     * whose old and new representations disagree.
     */
    fun hasConflictingWarmupFlag(): Boolean = when (setType) {
        null -> false
        NORMAL_SET_TYPE -> isWarmup == true
        WARMUP_SET_TYPE -> isWarmup == false
        DROP_SET_TYPE, FAILURE_SET_TYPE -> isWarmup == true
        else -> isWarmup == true
    }
}

/** Whether the set counts for the history of its exercise: records, progression, prefill, statistics. */
fun BackupWorkoutSet.countsForExerciseHistory(): Boolean = !excludedFromExerciseHistory

@Serializable
data class BackupTrainingPlan(
    val id: Long,
    val name: String,
    val createdAt: Long,
    /** Schema 18+: free text of 1 to 40 characters, null without a category. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val category: String? = null
)

@Serializable
data class BackupPlanExercise(
    val id: Long,
    val planId: Long,
    val exerciseId: Long,
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val targetSets: Int,
    val targetReps: Int,
    val targetWeightKg: Double,
    val progression: BackupProgressionConfig = BackupProgressionConfig(),
    val setTargets: List<com.thrym.shared.plans.PlannedSet> = emptyList(),
    /**
     * Rest time in seconds for all work sets of this exercise (schema 16+).
     * `null` uses the global setting and is omitted from the JSON, so a plan
     * without its own rest exports exactly as before. See
     * [com.thrym.shared.plans.PlanRestTime].
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val restSeconds: Int? = null,
    /**
     * Schema 19+: exercises offered in a workout to replace this one, in the order they were
     * added. Empty is omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val alternativeExerciseIds: List<Long> = emptyList()
)

@Serializable
data class BackupProgressionConfig(
    val scheme: String = "MANUAL",
    val incrementValue: Double? = null,
    val incrementUnit: String? = null,
    val incrementKg: Double? = null,
    val minReps: Int? = null,
    val maxReps: Int? = null,
    val targetTotalReps: Long? = null,
    val targetRpe: Double? = null,
    val rpeTolerance: Double? = null,
    val stallThreshold: Int = 2,
    val backoffPercent: Double = 10.0,
    val ruleRevision: Int = 1,
    val successThreshold: Int = 1
)

@Serializable
data class BackupProgressionTarget(val sets: Int, val reps: Int, val weightKg: Double)

@Serializable
data class BackupWorkoutPlanTarget(
    val id: Long,
    val sessionId: Long,
    val planId: Long,
    val exerciseId: Long,
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val target: BackupProgressionTarget,
    val progression: BackupProgressionConfig,
    val setTargets: List<com.thrym.shared.plans.PlannedSet> = emptyList(),
    /** Plan rest time frozen at workout start (schema 16+), `null` = global setting. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val restSeconds: Int? = null,
    /**
     * Schema 19+: the exercise that took this slot's place in the workout, with
     * [replacementCountsForHistory] whether its sets count for its own history. Both are set or
     * both are null; null is omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val replacementExerciseId: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val replacementCountsForHistory: Boolean? = null,
    /**
     * Schema 19+: the plan's alternatives frozen at workout start, in the order they were added.
     * Empty is omitted from the JSON.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val alternativeExerciseIds: List<Long> = emptyList()
)

@Serializable
data class BackupProgressionSuggestion(
    val id: Long,
    val sourceSessionId: Long,
    val sourceTargetSnapshotId: Long,
    val planId: Long,
    val exerciseId: Long,
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val sourceTarget: BackupProgressionTarget,
    val sourceProgression: BackupProgressionConfig,
    val outcomeType: String,
    val reasonCode: String,
    val reasonArguments: Map<String, Double> = emptyMap(),
    val countedSetIds: List<Long> = emptyList(),
    val streakEffect: String,
    val suggestedTarget: BackupProgressionTarget? = null,
    val status: String,
    val wasEdited: Boolean = false,
    val finalTarget: BackupProgressionTarget? = null,
    val createdAtEpochMillis: Long,
    val decidedAtEpochMillis: Long? = null
)

@Serializable
data class BackupPersonalRecord(
    val id: Long,
    val exerciseId: Long,
    val type: String,
    val value: Double,
    val achievedAt: Long
)

@Serializable
data class BackupMetaTrainingPlan(
    val id: Long,
    val name: String,
    val createdAt: Long,
    /**
     * Schema 18+: position in a program with weeks, see `docs/features/trainingsmaximum.md`. Never
     * taken from an edit form: saving a meta plan keeps the stored values.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val programCycle: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val programWeek: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val programWeekStartedAt: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val programCycleStartedAt: Long? = null,
    /** Schema 18+: free text of 1 to 40 characters, null without a category. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val category: String? = null
) {
    val hasProgramPosition: Boolean
        get() = programCycle != 1 || programWeek != 1 || programWeekStartedAt != null || programCycleStartedAt != null
}

/** Category text of plans and meta plans as it is stored: trimmed, null when blank. */
object PlanCategory {
    const val MAX_LENGTH = 40

    fun normalized(category: String?): String? = category?.trim()?.takeIf { it.isNotEmpty() }

    fun isValid(category: String?): Boolean =
        category == null || (category.isNotBlank() && category.length <= MAX_LENGTH)
}

@Serializable
data class BackupMetaPlanItem(
    val id: Long,
    val metaPlanId: Long,
    val trainingPlanId: Long,
    val orderIndex: Int
)

@Serializable
data class BackupMetaPlanSkip(
    val id: Long,
    val metaPlanId: Long,
    val trainingPlanId: Long,
    val skippedAt: Long
)

/** Upgrade live plans only; snapshots and decided suggestions retain their recorded rules. */
fun BackupProgressionConfig.forCurrentPlan(): BackupProgressionConfig =
    if (scheme in setOf("LINEAR", "DOUBLE", "TOTAL_REPS", "RPE_RIR") && ruleRevision == 1)
        copy(ruleRevision = 2) else this

/**
 * The id for the next new workout set. Decided progression results keep the ids of their counted
 * sets after such a set was deleted, so these ids stay taken: reused by another set, they would
 * point at a set of a different target and the whole state would be invalid.
 */
fun BackupPayloadV1.nextWorkoutSetId(): Long {
    val highestSet = workoutSets.maxOfOrNull { it.id } ?: 0L
    val highestCounted = progressionSuggestions.flatMap { it.countedSetIds }.maxOrNull() ?: 0L
    val highest = maxOf(highestSet, highestCounted)
    require(highest < Long.MAX_VALUE) { "No free id remains" }
    return highest + 1L
}
