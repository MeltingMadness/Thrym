package com.thrym.app.presentation.workout

import androidx.annotation.StringRes
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.model.weightStep
import com.thrym.core.designsystem.R
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.LoadPrefill
import com.thrym.shared.workout.LoadPrefillSource
import com.thrym.shared.workout.LoadSample
import com.thrym.shared.workout.SetLoad

/** What the input of the next set starts with. Both workout views use the same values. */
internal data class SetDraft(
    val entry: WeightEntry,
    /** The weight behind [entry] in kg with its sign; null when nothing is known. */
    val prefillKg: Double?,
    val reps: String,
    val repsPlaceholder: String?,
    /** The three load fields; null without load distribution. */
    val loadPrefill: LoadPrefill?,
    /** Where the weight of a planned set comes from; null outside the plan. */
    val weightSource: PlanSlotWeightSource? = null,
    /** The goal of a set with a percentage or with as many reps as possible; its [reps] stay empty. */
    val goal: SetGoal? = null
) {
    /**
     * The minimum of a set with as many reps as possible. What was done has to be entered, so this
     * number is never taken for the result.
     */
    val amrapMinimum: Int? get() = goal?.amrapMinimum
}

/** The sets that count as logged, in logging order. */
internal val ExerciseWithSets.loggedSets: List<WorkoutSet>
    get() = sets.filter { it.isLogged }

/** Only normal and failure sets count as work sets. */
internal val SetType.isCountedWorkSet: Boolean
    get() = this == SetType.NORMAL || this == SetType.FAILURE

/** The set type a plan slot asks for. */
internal fun PlannedSet.slotSetType(): SetType = when (kind) {
    "WARMUP" -> SetType.WARMUP
    "BACKOFF" -> SetType.BACKOFF
    else -> SetType.NORMAL
}

/** An RPE/RIR plan target needs an effort value, so it turns the RPE scale on for its exercise. */
internal fun ExerciseWithSets.rowIntensitySystem(configured: IntensitySystem): IntensitySystem =
    if (configured == IntensitySystem.OFF && planTarget?.config is ProgressionConfig.RpeRir) {
        IntensitySystem.RPE
    } else {
        configured
    }

internal fun ExerciseWithSets.weightHintKg(): Double? =
    targetWeightHintKg(planTarget, previousSession?.lastWorkSetWeightKg, exercise.category.name)

// Three fields for the next set: the model set of the previous workout (same set, else its
// last), else this workout's last set, else [fallbackKg] in "mid". Plan targets stay totals.
// A warm-up or backoff [slot] starts from its own kind, else from its own weight, and with
// percentages every set from [fallbackKg].
private fun ExerciseWithSets.loadPrefill(
    fallbackKg: Double,
    assistance: Boolean,
    assumedSets: List<LoadSample> = emptyList(),
    slot: PlannedSet? = null
): LoadPrefill? =
    if (usesLoadDistribution && !assistance) {
        loadDistributionPrefill(
            loggedSets, previousSession?.sets.orEmpty(), fallbackKg, assumedSets, slot?.kind ?: SetType.NORMAL.name, usesPercent
        )
    } else {
        null
    }

/** The next set in the plan slot [slot]; [assumedSets] see [loadDistributionPrefill]. */
internal fun ExerciseWithSets.planSlotDraft(
    slot: PlannedSet,
    unitSystem: UnitSystem,
    assumedSets: List<LoadSample> = emptyList()
): SetDraft {
    replaced?.let { return replacementSlotDraft(slot, it, unitSystem, assumedSets) }
    val lastWorkSet = loggedSets.lastOrNull { it.setType.isCountedWorkSet }
    val hasSetTargets = planTarget?.setTargets.orEmpty().isNotEmpty()
    val category = exercise.category.name
    val prefill = planSlotWeightPrefill(
        slot = slot,
        hasSetTargets = hasSetTargets,
        lastWorkSetWeightKg = lastWorkSet?.weightKg,
        previousWorkoutWeightKg = previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg),
        category = category,
        incrementKg = planTarget?.config?.weightStep?.kilograms
    )
    val entry = weightEntry(category, prefill.weightKg, weightHintKg(), unitSystem)
    return SetDraft(
        entry = entry,
        prefillKg = SetLoad.usableKg(category, prefill.weightKg),
        reps = when {
            slot.amrap -> ""
            hasSetTargets -> slot.reps.toString()
            else -> (lastWorkSet?.reps ?: slot.reps).toString()
        },
        // The "3+" of a set with as many reps as possible is added where it is shown.
        repsPlaceholder = if (slot.amrap) null else targetRepsText(),
        loadPrefill = loadPrefill(prefill.weightKg, entry.assistance, assumedSets, slot),
        weightSource = prefill.source,
        goal = slot.goal()
    )
}

/**
 * The next set of B in a replaced slot. The weights of the plan belong to A, so B starts from its
 * own last set, else from its previous workout; when the workout does not count for B (no
 * previous session then) weight and reps stay empty until B's first set.
 */
private fun ExerciseWithSets.replacementSlotDraft(
    slot: PlannedSet,
    replaced: ReplacedSlotUi,
    unitSystem: UnitSystem,
    assumedSets: List<LoadSample>
): SetDraft {
    val lastWorkSet = loggedSets.lastOrNull { it.setType.isCountedWorkSet }
    val category = exercise.category.name
    val previousKg = previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg)?.let { SetLoad.prefillKg(category, it) }
    val prefill = when {
        lastWorkSet != null -> PlanSlotWeightPrefill(lastWorkSet.weightKg, PlanSlotWeightSource.LAST_SET)
        previousKg != null -> PlanSlotWeightPrefill(previousKg, PlanSlotWeightSource.LAST_WORKOUT)
        else -> null
    }
    val entry = weightEntry(
        category = category,
        prefillKg = prefill?.weightKg,
        hintKg = previousSession?.lastWorkSetWeightKg?.let { SetLoad.prefillKg(category, it) },
        unitSystem = unitSystem
    )
    return SetDraft(
        entry = entry,
        prefillKg = prefill?.weightKg?.let { SetLoad.usableKg(category, it) },
        reps = when {
            !replaced.countsForHistory && loggedSets.isEmpty() -> ""
            planTarget?.setTargets.orEmpty().isNotEmpty() -> slot.reps.toString()
            else -> (lastWorkSet?.reps ?: slot.reps).toString()
        },
        repsPlaceholder = slot.reps.toString(),
        loadPrefill = loadPrefill(prefill?.weightKg ?: 0.0, entry.assistance, assumedSets, slot),
        weightSource = prefill?.source
    )
}

/**
 * The weight a plan slot still to come shows in the detailed view; null leaves it open. The
 * weights of a replaced slot belong to A, so B shows its own prefill as in the simple view, and a
 * 0 that an exercise with equipment does not take for granted stays open instead of reading as
 * body weight.
 */
internal fun ExerciseWithSets.upcomingSlotWeightKg(slot: PlannedSet, unitSystem: UnitSystem): Double? {
    if (replaced == null) return slot.weightKg
    val draft = planSlotDraft(slot, unitSystem)
    return (draft.loadPrefill?.parts?.totalKg ?: draft.prefillKg)?.takeUnless { it == 0.0 && untouchedZeroNeedsWeight() }
}

/**
 * Where the values of the next set in a plan slot come from, for the line above its entry; null
 * for no line. A replacement takes nothing from the plan: without values of its own its entry has
 * no line, like that of an added exercise.
 */
@StringRes
internal fun ExerciseWithSets.planSlotValueSource(draft: SetDraft): Int? = when (draft.loadPrefill?.source) {
    LoadPrefillSource.PREVIOUS_SAME_SET,
    LoadPrefillSource.PREVIOUS_LAST_SET -> R.string.workout_value_source_last_workout
    LoadPrefillSource.THIS_WORKOUT -> R.string.workout_value_source_last_set
    LoadPrefillSource.FALLBACK, null -> when (draft.weightSource) {
        PlanSlotWeightSource.LAST_SET -> R.string.workout_value_source_last_set
        PlanSlotWeightSource.LAST_WORKOUT -> R.string.workout_value_source_last_workout
        PlanSlotWeightSource.PLAN, null -> if (replaced == null) R.string.workout_value_source_plan else null
    }
}

/** A set beyond the plan. A warm-up, drop or backoff set says nothing about the next work set. */
internal fun ExerciseWithSets.extraSetDraft(unitSystem: UnitSystem): SetDraft {
    val last = loggedSets.lastOrNull { it.setType.isCountedWorkSet }
    val category = exercise.category.name
    val prefillKg = last?.weightKg ?: weightHintKg()
    val entry = weightEntry(category, prefillKg, weightHintKg(), unitSystem)
    val target = planTarget?.target
    return SetDraft(
        entry = entry,
        prefillKg = prefillKg?.let { SetLoad.usableKg(category, it) },
        reps = (last?.reps ?: target?.reps)?.toString().orEmpty(),
        repsPlaceholder = targetRepsText(),
        loadPrefill = loadPrefill(prefillKg ?: 0.0, entry.assistance)
    )
}

/** The next set of an exercise without a plan: from its last work set, else from the last workout. */
internal fun ExerciseWithSets.freeSetDraft(unitSystem: UnitSystem): SetDraft {
    val last = loggedSets.lastOrNull { it.setType.isCountedWorkSet }
    val category = exercise.category.name
    val prefillKg = last?.weightKg ?: previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg)
        ?.let { SetLoad.prefillKg(category, it) }
    val entry = weightEntry(
        category = category,
        prefillKg = prefillKg,
        hintKg = previousSession?.lastWorkSetWeightKg?.let { SetLoad.prefillKg(category, it) },
        unitSystem = unitSystem
    )
    return SetDraft(
        entry = entry,
        prefillKg = prefillKg?.let { SetLoad.usableKg(category, it) },
        reps = (last?.reps ?: previousSession?.sets?.let(::previousWorkoutWorkSetReps))?.toString().orEmpty(),
        repsPlaceholder = null,
        loadPrefill = loadPrefill(0.0, entry.assistance)
    )
}

private fun ExerciseWithSets.targetRepsText(): String? =
    planTarget?.target?.reps?.takeIf { it > 0 }?.toString()
