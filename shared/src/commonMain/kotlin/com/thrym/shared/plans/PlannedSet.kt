package com.thrym.shared.plans

import com.thrym.shared.progression.progressionWeightsDiffer
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.SetLoad
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Ordered, explicit targets. An empty list retains the classic uniform target.
 *
 * The fields after [weightKg] came with backup schema 18. They are only written when used: Android
 * compares the stored text of plan and workout, so an unchanged plan has to keep its exact text.
 */
@Serializable
data class PlannedSet(
    val kind: String = "NORMAL",
    val reps: Int = 10,
    val weightKg: Double = 0.0,
    /** Percent of the training max. In a plan [weightKg] is 0 then, a started workout has both. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val percent: Double? = null,
    /** The exercise whose training max [percent] refers to; null means the own exercise. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val percentOfExerciseId: Long? = null,
    /** As many reps as possible; [reps] is the minimum. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val amrap: Boolean = false,
    /** Program week from 1; null means every week. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val week: Int? = null,
    /** Only in a started workout: the training max [weightKg] was calculated with. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val trainingMaxKg: Double? = null,
    /** Cardio target; [reps] is the placeholder 1 and [weightKg] is 0. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cardio: CardioBlock? = null
) {
    val isWorkSet: Boolean get() = kind != "WARMUP"

    /** Uses a field that backup schema 18 introduced. */
    val usesTrainingMaxFields: Boolean
        get() = percent != null || percentOfExerciseId != null || amrap || week != null ||
            trainingMaxKg != null || cardio != null
}

object PlannedSets {
    const val MIN_PERCENT = 5.0
    const val MAX_PERCENT = 150.0
    const val MAX_WEEKS = 12
    const val MAX_TRAINING_MAX_KG = 1_000.0

    private val json = Json { encodeDefaults = true }
    fun encode(sets: List<PlannedSet>): String = json.encodeToString(sets)
    fun decode(value: String): List<PlannedSet> = json.decodeFromString(value)
    fun matchedIndices(targets: List<PlannedSet>, recordedKinds: List<String>): List<Int?> {
        val used = mutableSetOf<Int>()
        return targets.map { target ->
            recordedKinds.indices.firstOrNull { index ->
                index !in used && when (target.kind) {
                    "NORMAL" -> recordedKinds[index] in setOf("NORMAL", "FAILURE")
                    "BACKOFF" -> recordedKinds[index] in setOf("BACKOFF", "NORMAL") // Legacy recorded backoffs.
                    else -> recordedKinds[index] == target.kind
                }
            }?.also { used.add(it) }
        }
    }
    /**
     * Whether the performed values of a workout may replace these targets of the plan. Percentages are
     * recalculated with every training max, a workout holds only one of the weeks, and a cardio
     * target has neither weight nor reps.
     */
    fun takesPerformedValues(sets: List<PlannedSet>): Boolean =
        sets.none { it.percent != null || it.week != null || it.cardio != null }

    /**
     * Whether another load than planned was lifted. Weights are the same within the tolerance of the
     * progression: a load logged in lb misses the planned kg by a rounding error.
     */
    fun loadDiffers(plannedKg: Double, performedKg: Double): Boolean =
        progressionWeightsDiffer(plannedKg, performedKg)

    /** What [planned] becomes in the plan once [performed] is taken over. */
    fun withPerformedValues(planned: PlannedSet, performed: PlannedSet): PlannedSet = planned.copy(
        reps = if (planned.amrap) planned.reps else performed.reps,
        weightKg = if (loadDiffers(planned.weightKg, performed.weightKg)) performed.weightKg else planned.weightKg
    )

    /**
     * Only performed slots change; unperformed slots and their order stay intact. An AMRAP set keeps
     * its reps, because they are the minimum and not what was reached.
     */
    fun mergePerformed(targets: List<PlannedSet>, recorded: List<PlannedSet>): List<PlannedSet> =
        matchedIndices(targets, recorded.map { it.kind }).mapIndexed { index, recordedIndex ->
            val original = targets[index]
            recordedIndex?.let { withPerformedValues(original, recorded[it]) } ?: original
        }

    /** Whether [sets] may be stored in a plan. A started workout has its own rules: [validInWorkout]. */
    fun valid(sets: List<PlannedSet>): Boolean = validCommon(sets) && sets.all {
        it.trainingMaxKg == null && (it.percent == null || it.weightKg == 0.0)
    } && validWeeks(sets)

    /**
     * Whether [sets] may be stored as the targets of a started workout. It holds the sets of one
     * week only, and every percentage comes with its frozen training max and the resulting weight.
     */
    fun validInWorkout(sets: List<PlannedSet>): Boolean = validCommon(sets) && sets.all {
        if (it.percent == null) it.trainingMaxKg == null else isValidTrainingMaxKg(it.trainingMaxKg) && it.weightKg > 0.0
    } && sets.mapNotNull { it.week }.distinct().size <= 1

    private fun validCommon(sets: List<PlannedSet>): Boolean = sets.size <= 100 && sets.all {
        it.kind in setOf("NORMAL", "WARMUP", "BACKOFF") && it.reps in 1..1000 &&
            SetLoad.isValidWeightKg(it.weightKg) &&
            (it.percent == null || isValidPercent(it.percent)) &&
            (it.percentOfExerciseId == null || it.percent != null) &&
            (!it.amrap || (it.isWorkSet && it.cardio == null)) &&
            (it.week == null || it.week in 1..MAX_WEEKS) &&
            (it.cardio == null || (it.cardio.isValid && it.reps == 1 && it.weightKg == 0.0 && it.percent == null))
    } && (sets.isEmpty() || sets.any { it.isWorkSet })

    /** Weeks run from 1 without a gap, and each of them has a work set (its own or one of every week). */
    private fun validWeeks(sets: List<PlannedSet>): Boolean {
        val weeks = sets.mapNotNull { it.week }.toSet()
        return (1..(weeks.maxOrNull() ?: 0)).all { week ->
            week in weeks && forWeek(sets, week).any { it.isWorkSet }
        }
    }

    /** Steps of 0.5 percent. */
    fun isValidPercent(percent: Double): Boolean =
        percent.isFinite() && percent in MIN_PERCENT..MAX_PERCENT && percent * 2 % 1.0 == 0.0

    fun isValidTrainingMaxKg(valueKg: Double?): Boolean =
        valueKg != null && valueKg.isFinite() && valueKg > 0.0 && valueKg <= MAX_TRAINING_MAX_KG

    /** The sets of [week]; sets without a week belong to every week. */
    fun forWeek(sets: List<PlannedSet>, week: Int): List<PlannedSet> =
        sets.filter { it.week == null || it.week == week }

    /** Number of sets stored next to the targets of a plan: the work sets of the first week. */
    fun planSetCount(sets: List<PlannedSet>): Int = forWeek(sets, 1).count { it.isWorkSet }

    /** Number of sets stored next to the targets of a started workout: it has only one week. */
    fun workoutSetCount(sets: List<PlannedSet>): Int = sets.count { it.isWorkSet }

    /** Whether a set takes its weight from the training max of the own exercise. */
    fun usesOwnTrainingMax(sets: List<PlannedSet>): Boolean =
        sets.any { it.percent != null && it.percentOfExerciseId == null }

    /** The other exercises whose training max these targets use. */
    fun referencedExerciseIds(sets: List<PlannedSet>): Set<Long> =
        sets.mapNotNullTo(mutableSetOf()) { it.percentOfExerciseId }

    /** After an exercise swap a reference may point to the own exercise; that is what null means. */
    fun withoutOwnReference(sets: List<PlannedSet>, exerciseId: Long): List<PlannedSet> =
        if (sets.none { it.percentOfExerciseId == exerciseId }) sets else sets.map {
            if (it.percentOfExerciseId == exerciseId) it.copy(percentOfExerciseId = null) else it
        }

    /**
     * Targets that an editor without fields for percent, AMRAP, weeks and cardio must show
     * read-only, because applying them from its form would drop those values.
     */
    fun usesTrainingMaxFields(sets: List<PlannedSet>): Boolean = sets.any { it.usesTrainingMaxFields }
}
