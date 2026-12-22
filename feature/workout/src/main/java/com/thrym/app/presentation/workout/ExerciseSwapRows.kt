package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.ExerciseSwapRules
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.SetLoad

/*
 * Rules of a plan slot whose exercise A was replaced by B in the running workout. B takes the
 * slot's place, superset, rest and the sets A left open, but no weights and no coach: it behaves
 * like an added exercise. The iOS workout follows the same rules.
 */

/**
 * The target left for the replacement of [slot] after A's [priorSets]. Open are the slots
 * [PlannedSets.matchedIndices] does not fill with A's logged sets of any kind; they keep only their
 * kind, reps and cardio goal. Without set targets B gets the planned sets minus A's counted work
 * sets. Weight and coach are dropped, everything else of the slot stays.
 */
internal fun replacementTarget(slot: WorkoutPlanTarget, priorSets: List<WorkoutSet>): WorkoutPlanTarget {
    val logged = priorSets.filter { it.isLogged }
    if (slot.setTargets.isEmpty()) {
        val countedWorkSets = logged.count { it.setType.isCountedWorkSet }
        val sets = (slot.target.sets - countedWorkSets).coerceAtLeast(0)
        return slot.copy(target = ProgressionTarget(sets, slot.target.reps, 0.0), config = ProgressionConfig.Manual())
    }
    val matched = PlannedSets.matchedIndices(slot.setTargets, logged.map { it.setType.name })
    val open = slot.setTargets.filterIndexed { index, _ -> matched[index] == null }
        .map { PlannedSet(kind = it.kind, reps = it.reps, cardio = it.cardio) }
    return slot.copy(
        target = ProgressionTarget(open.count { it.isWorkSet }, slot.target.reps, 0.0),
        config = ProgressionConfig.Manual(),
        setTargets = open
    )
}

/**
 * The chips under [target]: on a replaced slot first "back to A", then the alternatives that are
 * not archived, of the same kind, neither A nor the current replacement, and not a replacement at
 * another slot ([blockedIds]).
 */
internal fun swapChips(
    target: WorkoutPlanTarget,
    exercisesById: Map<Long, Exercise>,
    blockedIds: Set<Long>
): List<SwapChipUi> {
    val original = exercisesById[target.exerciseId] ?: return emptyList()
    val back = if (target.replacementExerciseId != null) listOf(SwapChipUi(original, backToOriginal = true)) else emptyList()
    val alternatives = target.alternativeExerciseIds.distinct()
        .mapNotNull(exercisesById::get)
        .filter {
            !it.isArchived && it.id != target.exerciseId && it.id != target.replacementExerciseId &&
                it.id !in blockedIds && it.category.isCardio == original.category.isCardio
        }
        .map { SwapChipUi(it, backToOriginal = false) }
    return back + alternatives
}

/** The exercises replacing a plan slot right now. */
internal fun List<ExerciseWithSets>.activeReplacementIds(): Set<Long> =
    mapNotNullTo(HashSet()) { row -> row.exercise.id.takeIf { row.replaced != null } }

/**
 * What the picker for a replacement of [original]'s slot offers: [pinnedIds] on top, and only
 * exercises for which [isOffered] holds.
 */
internal data class SwapPickerOffer(
    val original: Exercise,
    val pinnedIds: List<Long>,
    val isOffered: (Exercise) -> Boolean
)

/**
 * The picker for the slot [key]: the same kind as the planned exercise, neither it nor the current
 * replacement, and nothing that replaces another slot. An added exercise may take the slot.
 */
internal fun List<ExerciseWithSets>.swapPickerOffer(key: WorkoutExerciseKey.Planned): SwapPickerOffer? {
    val row = firstOrNull { it.key == key } ?: return null
    val original = row.replaced?.original ?: row.exercise
    val blocked = activeReplacementIds() - row.exercise.id
    return SwapPickerOffer(
        original = original,
        pinnedIds = row.swapChips.filterNot { it.backToOriginal }.map { it.exercise.id },
        isOffered = {
            it.category.isCardio == original.category.isCardio && it.id != original.id &&
                it.id != row.exercise.id && it.id !in blocked
        }
    )
}

/** Planned sets of the slot, including those A filled before the swap. */
internal fun ExerciseWithSets.plannedSlotCount(): Int =
    (planTarget?.loggingSlots()?.size ?: 0) + (replaced?.priorSlotCount ?: 0)

/**
 * A's sets before the swap for "Before: A · N sets": logged sets except warm-ups, as on iOS. With
 * none the line is left out.
 */
internal fun ExerciseWithSets.priorWorkSetCount(): Int =
    replaced?.priorSets.orEmpty().count { it.isLogged && it.setType != SetType.WARMUP }

/**
 * Whether the card says "Doesn't count toward the history of B": on a slot replaced by B when the
 * user kept the workout apart, and on an added exercise whose sets are kept out, which is what B's
 * sets become after "back to A" or a swap on to C.
 */
internal fun ExerciseWithSets.showsHistoryExclusionNote(): Boolean =
    replaced?.let { !it.countsForHistory } ?: sets.any { it.excludedFromExerciseHistory }

/** Every set of this row in the workout: A's sets before the swap, then the row's own. */
internal val ExerciseWithSets.sessionSets: List<WorkoutSet>
    get() = replaced?.priorSets.orEmpty() + sets

/** Logged sets of the workout for its head, A's before a swap included. */
internal fun List<ExerciseWithSets>.loggedSetCount(): Int = sumOf { row -> row.sessionSets.count { it.isLogged } }

/** Volume of the workout for its head, A's sets before a swap included. */
internal fun List<ExerciseWithSets>.loggedVolumeKg(): Double = flatMap { it.sessionSets }.workVolumeKg()

/** The volume of a workout: warm-ups stay out, as in the history and the statistics. Same rule as on iOS. */
internal fun List<WorkoutSet>.workVolumeKg(): Double =
    filter { it.reps > 0 && !it.isWarmup }.sumOf { SetLoad.volumeKg(it.weightKg, it.reps) }

/** Exercises with a logged set, as the history counts them: one with two cards counts once. */
internal fun List<ExerciseWithSets>.trainedExerciseCount(): Int =
    filter { row -> row.sets.any { it.isLogged } }.distinctBy { it.exercise.id }.size

/** Sets by exercise for the cardio figures of the head: A's before a swap stay with A. */
internal fun List<ExerciseWithSets>.cardioLogged(): List<Pair<Exercise, List<WorkoutSet>>> =
    forSummary().map { it.exercise to it.sets }

/**
 * The rows of the summary: a replaced slot shows A with its sets before the swap as a row of its
 * own, followed by B. Without such sets only B is left.
 */
internal fun List<ExerciseWithSets>.forSummary(): List<ExerciseWithSets> = flatMap { row ->
    val replaced = row.replaced ?: return@flatMap listOf(row)
    if (replaced.priorSets.isEmpty()) return@flatMap listOf(row)
    listOf(
        ExerciseWithSets(key = row.key, exercise = replaced.original, sets = replaced.priorSets),
        row
    )
}

/** A replaced slot in the finish sheet with its [options]; the first is preselected. */
internal data class ReplacedSlotChoice(
    val targetId: Long,
    val replacement: Exercise,
    val original: Exercise,
    val options: List<ReplacementDecision>
)

/**
 * The replaced slots to decide on when finishing, by the plan as it is now. A slot whose plan row
 * `(orderIndex, exerciseId == A)` is gone has nothing to decide and is left out, like the
 * repository skips it. "Replace in plan" is not offered when the slot or the plan row works with a
 * training max or percentages.
 */
internal fun replacedSlotChoices(rows: List<ExerciseWithSets>, plan: TrainingPlan?): List<ReplacedSlotChoice> =
    rows.mapNotNull { row ->
        val replaced = row.replaced ?: return@mapNotNull null
        val slot = row.originalPlanTarget ?: return@mapNotNull null
        val planRow = plan?.exercises?.firstOrNull { it.orderIndex == slot.orderIndex && it.exerciseId == slot.exerciseId }
            ?: return@mapNotNull null
        val trainingMax = ExerciseSwapRules.isTrainingMaxOrPercentSlot(slot.config.scheme.name, slot.setTargets) ||
            ExerciseSwapRules.isTrainingMaxOrPercentSlot(planRow.progressionConfig.scheme.name, planRow.setTargets)
        ReplacedSlotChoice(
            targetId = slot.id,
            replacement = row.exercise,
            original = replaced.original,
            options = ExerciseSwapRules.decisionOptions(row.exercise.id in planRow.alternativeExerciseIds, trainingMax)
        )
    }

/** What the picker does with an exercise created from it. */
internal enum class CreatedExerciseHandling { SELECT_AND_CLOSE, TICK }

/**
 * A created exercise is picked right away in a single selection and ticked in a multi-selection.
 * One the picker does not offer is neither: only the dialog closes.
 */
internal fun createdExerciseHandling(singleSelection: Boolean, offered: Boolean): CreatedExerciseHandling? = when {
    !offered -> null
    singleSelection -> CreatedExerciseHandling.SELECT_AND_CLOSE
    else -> CreatedExerciseHandling.TICK
}
