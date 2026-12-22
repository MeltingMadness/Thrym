package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.progression.PROGRESSION_WEIGHT_TOLERANCE_KG
import com.thrym.shared.progression.ProgressionSchemes
import kotlinx.serialization.Serializable

/** A recorded strength set of one card. [setType] is the resolved stored code. */
data class TrainingMaxCardSet(
    val id: Long,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val setType: String,
    val completedAt: Long,
)

/**
 * One exercise card of a **finished** workout: the frozen plan target with the sets that were
 * recorded for it (`planTargetSnapshotId`), not all sets of the exercise.
 */
data class TrainingMaxCard(
    val sessionId: Long,
    val startTime: Long,
    val metaPlanId: Long?,
    val isDeload: Boolean,
    val orderIndex: Int,
    val exerciseId: Long,
    val progression: BackupProgressionConfig,
    val setTargets: List<PlannedSet>,
    val sets: List<TrainingMaxCardSet>,
)

enum class TrainingMaxChange { INCREASE, KEEP, REDUCE }

enum class TrainingMaxReason {
    /** Every minimum of the cycle was reached. */
    CYCLE_COMPLETED,

    /** The minimum was missed, but in too few weeks for a reduction. */
    WEEK_MISSED,

    /** The minimum was missed in as many weeks as the plan allows, by default two. */
    WEEKS_MISSED,

    /**
     * A controlling set is missing or was too light, a week was skipped or left out, or there was no
     * workout: the user has to say.
     */
    TOP_SET_MISSING,

    /** Result of the controlling set, or every set done in a card without one. */
    REPS_REACHED,

    /** No increase several times in a row since the last change. */
    STALLED,
}

/**
 * An open suggestion for the training max of one exercise. The user can take every change, not only
 * [suggested]. Each decision, also [TrainingMaxChange.KEEP], writes an entry at
 * [TrainingMaxWeights.entryTime] with [decisionNotBefore]; "later" writes nothing. Suggestions are
 * not stored, they follow from the data.
 */
@Serializable
data class TrainingMaxSuggestion(
    val exerciseId: Long,
    val scheme: String,
    val currentKg: Double,
    val suggested: TrainingMaxChange,
    val reason: TrainingMaxReason,
    /** What [TrainingMaxChange.INCREASE] leads to. */
    val increasedKg: Double,
    /** What [TrainingMaxChange.REDUCE] leads to. */
    val reducedKg: Double,
    val decisionNotBefore: Long,
    /** `TM_CYCLE`: in how many weeks the minimum was missed. */
    val missedWeeks: Int = 0,
    /** `TM_AMRAP`: the workout behind the suggestion and the reps of its controlling set. */
    val sourceSessionId: Long? = null,
    val topSetReps: Int? = null,
) {
    fun valueKg(change: TrainingMaxChange): Double = when (change) {
        TrainingMaxChange.INCREASE -> increasedKg
        TrainingMaxChange.KEEP -> currentKg
        TrainingMaxChange.REDUCE -> reducedKg
    }

    val suggestedKg: Double get() = valueKg(suggested)

    /** "Steigerungen automatisch übernehmen" takes over increases only. */
    val isSafeIncrease: Boolean get() = suggested == TrainingMaxChange.INCREASE
}

/**
 * Suggestions for a new training max: `TM_CYCLE` once per exercise after a cycle of a program,
 * `TM_AMRAP` after every workout.
 *
 * Rules: `docs/features/trainingsmaximum.md`.
 */
object TrainingMaxSuggestions {
    /** Reps over the minimum of the controlling set: 2 reps in a 1+ set give one step, 6 give two. */
    private const val EXTRA_REPS_FOR_ONE_STEP = 1
    private const val EXTRA_REPS_FOR_TWO_STEPS = 5

    /**
     * The open suggestions at the end of a cycle of the program [metaPlanId]. [planIds] are its
     * plans, [exercises] their current exercises and [events] everything that happened in it so far.
     * [cards] may hold any finished workouts.
     *
     * Open means: the program is past its first cycle and the training max is older than the
     * current cycle. What counts are the workouts of this program in between, and the skips: a week
     * in which the exercise was only skipped is not done, nor is one that was left out.
     */
    fun afterCycle(
        metaPlanId: Long,
        position: ProgramPosition,
        planIds: List<Long>,
        exercises: List<ProgramExercise>,
        events: List<ProgramEvent>,
        trainingMaxes: List<BackupTrainingMax>,
        cards: List<TrainingMaxCard>,
        unit: UnitSystem,
    ): List<TrainingMaxSuggestion> {
        val cycleStartedAt = position.cycleStartedAt
        if (position.cycle <= 1 || cycleStartedAt == null) return emptyList()
        val weekNumbers = cards.filter { it.metaPlanId == metaPlanId }.associate { it.startTime to it.weekNumber }
        val weekCount = ProgramWeeks.weekCount(exercises)
        // A skip that completed the cycle has the very time at which the new one began.
        val weeks = ProgramWeeks.pastWeeks(
            planIds = planIds,
            events = events.filter { if (it.isSkip) it.at <= cycleStartedAt else it.at < cycleStartedAt },
            weekNumber = { if (it.isSkip) null else weekNumbers[it.at] },
        )
        return exercises
            .filter { it.progression.scheme == ProgressionSchemes.TM_CYCLE }
            .groupBy { it.exerciseId }
            .mapNotNull { (exerciseId, exerciseCards) ->
                val latest = trainingMaxes.currentTrainingMax(exerciseId) ?: return@mapNotNull null
                if (latest.recordedAt >= cycleStartedAt) return@mapNotNull null
                val counted = cards.filter {
                    it.metaPlanId == metaPlanId && it.exerciseId == exerciseId && !it.isDeload &&
                        it.progression.scheme == ProgressionSchemes.TM_CYCLE &&
                        it.startTime >= latest.recordedAt && it.startTime < cycleStartedAt &&
                        judgedTargets(it).isNotEmpty()
                }.sortedWith(CARD_ORDER)
                val countedAt = counted.mapTo(mutableSetOf()) { it.startTime }
                val exercisePlanIds = exerciseCards.mapTo(mutableSetOf()) { it.planId }
                val hasSkippedWeek = weeks.any { week ->
                    week.any { it.isSkip && it.planId in exercisePlanIds && it.at > latest.recordedAt } &&
                        week.none { !it.isSkip && it.at in countedAt }
                }
                val hasLeftOutWeek = ProgramWeeks.leavesOutAWeek(
                    weeks = weeks.filter { week -> week.any { it.planId in exercisePlanIds } },
                    planIds = planIds,
                    weekCount = weekCount,
                    since = latest.recordedAt,
                    weekNumber = { if (it.isSkip) null else weekNumbers[it.at] },
                )
                val rules = exerciseCards.map { it.progression }
                val missedWeeks = missedWeeks(counted)
                val reason = when {
                    missedWeeks >= rules.maxOf { it.stallThreshold } -> TrainingMaxReason.WEEKS_MISSED
                    missedWeeks > 0 -> TrainingMaxReason.WEEK_MISSED
                    counted.isEmpty() || hasSkippedWeek || hasLeftOutWeek || counted.any { resultOf(it) == null } ->
                        TrainingMaxReason.TOP_SET_MISSING
                    else -> TrainingMaxReason.CYCLE_COMPLETED
                }
                TrainingMaxSuggestion(
                    exerciseId = exerciseId,
                    scheme = ProgressionSchemes.TM_CYCLE,
                    currentKg = latest.valueKg,
                    suggested = when (reason) {
                        TrainingMaxReason.CYCLE_COMPLETED -> TrainingMaxChange.INCREASE
                        TrainingMaxReason.WEEKS_MISSED -> TrainingMaxChange.REDUCE
                        else -> TrainingMaxChange.KEEP
                    },
                    reason = reason,
                    // Cards of the same exercise may have different rules: the careful one counts.
                    increasedKg = TrainingMaxWeights.increasedKg(
                        latest.valueKg,
                        rules.minBy { TrainingMaxWeights.stepIn(it, unit) },
                        steps = 1,
                        unit,
                    ),
                    reducedKg = TrainingMaxWeights.reducedKg(latest.valueKg, rules.minOf { it.backoffPercent }, unit),
                    decisionNotBefore = cycleStartedAt,
                    missedWeeks = missedWeeks,
                )
            }
    }

    /**
     * The open suggestion for [exerciseId] after its last workout with `TM_AMRAP`, or null. Only
     * workouts count that began with the current training max and in which the controlling set was
     * done; [cards] may hold any finished workouts.
     */
    fun afterWorkout(
        exerciseId: Long,
        trainingMaxes: List<BackupTrainingMax>,
        cards: List<TrainingMaxCard>,
        unit: UnitSystem,
    ): TrainingMaxSuggestion? {
        val latest = trainingMaxes.currentTrainingMax(exerciseId) ?: return null
        val results = cards
            .filter {
                it.exerciseId == exerciseId && !it.isDeload && it.startTime >= latest.recordedAt &&
                    it.progression.scheme == ProgressionSchemes.TM_AMRAP
            }
            .sortedWith(CARD_ORDER)
            .mapNotNull { card -> resultOf(card)?.let { card to it } }
        val (card, result) = results.lastOrNull() ?: return null
        val steps = stepsFor(result)
        val stalled = results.reversed().takeWhile { (_, earlier) -> stepsFor(earlier) == 0 }.size
        if (steps == 0 && stalled < card.progression.stallThreshold) return null
        return TrainingMaxSuggestion(
            exerciseId = exerciseId,
            scheme = ProgressionSchemes.TM_AMRAP,
            currentKg = latest.valueKg,
            suggested = if (steps > 0) TrainingMaxChange.INCREASE else TrainingMaxChange.REDUCE,
            reason = if (steps > 0) TrainingMaxReason.REPS_REACHED else TrainingMaxReason.STALLED,
            increasedKg = TrainingMaxWeights.increasedKg(latest.valueKg, card.progression, maxOf(1, steps), unit),
            reducedKg = TrainingMaxWeights.reducedKg(latest.valueKg, card.progression.backoffPercent, unit),
            decisionNotBefore = card.startTime + 1,
            sourceSessionId = card.sessionId,
            topSetReps = result.topSetReps,
        )
    }

    /** The AMRAP set with the highest percentage of the own training max: it controls the training max. */
    fun controllingTarget(setTargets: List<PlannedSet>): PlannedSet? =
        setTargets.filter { it.isWorkSet && it.amrap && it.usesOwnMax }.maxByOrNull { it.percent ?: 0.0 }

    /**
     * The set that counts for [controllingTarget]: the first recorded work set with at least its
     * weight. Matching by position would be wrong as soon as one set was left out.
     *
     * With a low training max other planned sets have the same weight after rounding (95 % and 90 %
     * of 35 kg). Then nobody can tell which one was left out, so all of them have to be recorded,
     * and the controlling one is found by its place among them.
     */
    fun controllingSet(card: TrainingMaxCard): TrainingMaxCardSet? {
        val target = controllingTarget(card.setTargets) ?: return null
        val sameWeight = card.setTargets.filter { it.isWorkSet && it.weightKg.reaches(target.weightKg) }
        val recorded = card.workSets.filter { it.weightKg.reaches(target.weightKg) }.sortedWith(SET_ORDER)
        if (recorded.size < sameWeight.size) return null
        return recorded[sameWeight.indexOf(target)]
    }

    /** [minimumReached] with the reps of the controlling set; both null in a card without one. */
    private class CardResult(val minimumReached: Boolean, val topSetReps: Int?, val extraReps: Int?)

    /**
     * Null if the card cannot be judged, because its controlling set is missing or was too light. A
     * card without an AMRAP set is judged by all its sets and needs as many as planned.
     */
    private fun resultOf(card: TrainingMaxCard): CardResult? {
        val target = controllingTarget(card.setTargets)
        if (target != null) {
            val reps = controllingSet(card)?.reps ?: return null
            return CardResult(reps >= target.reps, reps, reps - target.reps)
        }
        val targets = judgedTargets(card)
        if (targets.isEmpty() || card.workSets.size < targets.size) return null
        return CardResult(allReached(targets, card.workSets), null, null)
    }

    /** A week may have no percentage of the own training max; then its card says nothing about it. */
    private fun judgedTargets(card: TrainingMaxCard): List<PlannedSet> =
        card.setTargets.filter { it.isWorkSet && it.usesOwnMax }

    private fun stepsFor(result: CardResult): Int = when {
        result.extraReps == null -> if (result.minimumReached) 1 else 0
        result.extraReps >= EXTRA_REPS_FOR_TWO_STEPS -> 2
        result.extraReps >= EXTRA_REPS_FOR_ONE_STEP -> 1
        else -> 0
    }

    /**
     * Whether every target has its own recorded set with enough weight and reps, in any order. Going
     * up in weight, each recorded set takes the hardest target it fulfils; that finds a complete
     * assignment whenever there is one.
     */
    private fun allReached(targets: List<PlannedSet>, sets: List<TrainingMaxCardSet>): Boolean {
        val open = targets.toMutableList()
        sets.sortedBy { it.weightKg }.forEach { set ->
            open.filter { set.weightKg.reaches(it.weightKg) && set.reps >= it.reps }
                .maxByOrNull { it.reps }
                ?.let { open.remove(it) }
        }
        return open.isEmpty()
    }

    /**
     * Weeks with at least one missed minimum. Workouts that follow each other with the same week
     * number belong to the same week; the number alone would merge two cycles.
     */
    private fun missedWeeks(sortedCards: List<TrainingMaxCard>): Int {
        var missed = 0
        var week: Int? = null
        var weekCounted = false
        sortedCards.forEachIndexed { index, card ->
            val cardWeek = card.weekNumber
            if (index == 0 || cardWeek != week) {
                week = cardWeek
                weekCounted = false
            }
            if (!weekCounted && resultOf(card)?.minimumReached == false) {
                missed++
                weekCounted = true
            }
        }
        return missed
    }

    private val PlannedSet.usesOwnMax: Boolean get() = percent != null && percentOfExerciseId == null

    private val TrainingMaxCard.weekNumber: Int? get() = setTargets.firstNotNullOfOrNull { it.week }

    private val TrainingMaxCard.workSets: List<TrainingMaxCardSet>
        get() = sets.filter { it.reps > 0 && (it.setType == "NORMAL" || it.setType == "FAILURE") }

    private fun Double.reaches(targetKg: Double): Boolean = this >= targetKg - PROGRESSION_WEIGHT_TOLERANCE_KG - 1e-9

    private val SET_ORDER = compareBy<TrainingMaxCardSet>({ it.setNumber }, { it.completedAt }, { it.id })
    private val CARD_ORDER = compareBy<TrainingMaxCard>({ it.startTime }, { it.sessionId }, { it.orderIndex })
}
