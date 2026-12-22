package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.RpeAutoregulation
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.trainingmax.TrainingMaxTargets
import com.thrym.shared.trainingmax.TrainingPrograms
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadPrefill
import com.thrym.shared.workout.LoadSample
import com.thrym.shared.workout.SetLoad
import kotlinx.coroutines.flow.map
import java.util.Locale
import kotlin.random.Random

// Starts anywhere, so that a number saved before a process death is not given out again.
private val firstSubmissionId = Random.nextLong(1L, Long.MAX_VALUE / 2)
private val submissionIdSequence = java.util.concurrent.atomic.AtomicLong(firstSubmissionId)

internal fun nextSubmissionId(): Long = submissionIdSequence.incrementAndGet()

/** False for a number from before a process death: nothing is stored under it any more. */
internal fun isCurrentSubmission(id: Long): Boolean = id > firstSubmissionId && id <= submissionIdSequence.get()

/**
 * Parses user-typed decimal input (weight/intensity): comma and dot both work as the decimal
 * separator, and native digits are accepted. See [WeightFormatting.parseInputNumber].
 */
fun parseDecimal(text: String): Double? = WeightFormatting.parseInputNumber(text)

fun lastWorkSetReachedTarget(
    planTarget: WorkoutPlanTarget?,
    previousSets: List<WorkoutSet>
): Boolean {
    val target = planTarget ?: return false
    // With percentages every workout has other weights and reps.
    if (TrainingPrograms.usesPercent(target.setTargets)) return false
    if (target.target.reps <= 0 || target.target.weightKg == 0.0) return false
    val lastWorkSet = previousSets.lastOrNull { !it.isWarmup } ?: return false
    return lastWorkSet.reps >= target.target.reps &&
        (lastWorkSet.weightKg >= target.target.weightKg ||
            !PlannedSets.loadDiffers(plannedKg = target.target.weightKg, performedKg = lastWorkSet.weightKg))
}

internal enum class PlanSlotWeightSource { PLAN, LAST_SET, LAST_WORKOUT }

internal data class PlanSlotWeightPrefill(val weightKg: Double, val source: PlanSlotWeightSource)

/**
 * Weight prefilled for the next planned set. Individual set targets are taken as planned. A
 * simple target takes the last work set of this workout first; a target without weight (0 kg)
 * then falls back to the last work set of the previous matching workout, so an added load on a
 * bodyweight exercise (pull-ups + 10 kg) is offered again, unless the progression has led to
 * 0 kg ([SetLoad.isBodyweightTarget]). Same order as iOS
 * `IOSWorkoutExerciseRow.defaultWeightKg`.
 */
internal fun planSlotWeightPrefill(
    slot: PlannedSet,
    hasSetTargets: Boolean,
    lastWorkSetWeightKg: Double?,
    previousWorkoutWeightKg: Double?,
    category: String = "",
    incrementKg: Double? = null
): PlanSlotWeightPrefill = when {
    hasSetTargets -> PlanSlotWeightPrefill(slot.weightKg, PlanSlotWeightSource.PLAN)
    lastWorkSetWeightKg != null -> PlanSlotWeightPrefill(lastWorkSetWeightKg, PlanSlotWeightSource.LAST_SET)
    slot.weightKg == 0.0 && previousWorkoutWeightKg != null &&
        !SetLoad.isBodyweightTarget(slot.weightKg, previousWorkoutWeightKg, incrementKg) ->
        PlanSlotWeightPrefill(SetLoad.prefillKg(category, previousWorkoutWeightKg), PlanSlotWeightSource.LAST_WORKOUT)
    else -> PlanSlotWeightPrefill(slot.weightKg, PlanSlotWeightSource.PLAN)
}

/** The weight field of the next set: [assistance] labels it and gives the typed number its sign. */
internal data class WeightEntry(val assistance: Boolean, val text: String, val placeholder: String?)

/**
 * Prefills the weight field of an exercise of [category] (stored code) by the rules of
 * [SetLoad]: the field never shows a sign. A hint of the other kind (a load under an assistance
 * field or the reverse) would be misread and is left out, and so is assistance left over from an
 * earlier category of an exercise with equipment.
 */
internal fun weightEntry(
    category: String,
    prefillKg: Double?,
    hintKg: Double?,
    unitSystem: UnitSystem,
    locale: Locale = Locale.getDefault()
): WeightEntry {
    val prefill = prefillKg?.let { SetLoad.usableKg(category, it) }
    val assistance = SetLoad.entersAssistance(category, prefill ?: 0.0)
    val hint = hintKg?.let { SetLoad.usableKg(category, it) }?.takeIf { it == 0.0 || (it < 0.0) == assistance }
    return WeightEntry(
        assistance = assistance,
        text = prefill?.let { formatWeightValue(it, unitSystem, locale) }.orEmpty(),
        placeholder = hint?.let { formatWeightValue(it, unitSystem, locale) }
    )
}

/**
 * Weight of the last work set (normal or failure) of the previous matching workout, newest by
 * completion time, then id. Drop and backoff sets do not count. Same rule as iOS
 * `previousWorkWeight`.
 */
internal fun previousWorkoutWorkSet(previousSets: List<WorkoutSet>): WorkoutSet? =
    previousSets
        .filter { it.setType == SetType.NORMAL || it.setType == SetType.FAILURE }
        .maxWithOrNull(compareBy<WorkoutSet>({ it.completedAt }, { it.id }))

internal fun previousWorkoutWorkSetWeightKg(previousSets: List<WorkoutSet>): Double? =
    previousWorkoutWorkSet(previousSets)?.weightKg

internal fun previousWorkoutWorkSetReps(previousSets: List<WorkoutSet>): Int? =
    previousWorkoutWorkSet(previousSets)?.reps

/**
 * Prefill of the three load inputs of an exercise with load distribution, by the shared rule
 * [LoadDistribution.prefill]: the same work set of the previous workout ([previousSets]), else
 * its last work set, else the last work set of this workout ([currentSets]); a model set without
 * distribution puts its total into "mid". [fallbackTotalKg] (what the single weight field would
 * be prefilled with, e.g. the plan target) goes into "mid" when there is no model set. The plan
 * target is never redistributed; show it as a hint as before. A warm-up or backoff slot
 * ([slotKind]) starts from its own kind or its own weight, and with
 * percentages in the plan ([usesPercent]) every set starts from [fallbackTotalKg]. [assumedSets] count as logged after
 * [currentSets]; the simple view previews the slots after the next one with them.
 */
fun loadDistributionPrefill(
    currentSets: List<WorkoutSet>,
    previousSets: List<WorkoutSet>,
    fallbackTotalKg: Double,
    assumedSets: List<LoadSample> = emptyList(),
    slotKind: String = SetType.NORMAL.name,
    usesPercent: Boolean = false
): LoadPrefill = LoadDistribution.prefill(
    currentSets = currentSets.withoutAssistance().sortedWith(loggingOrder).map { it.toLoadSample() } + assumedSets,
    previousSets = previousSets.withoutAssistance().sortedWith(loggingOrder).map { it.toLoadSample() },
    fallbackTotalKg = fallbackTotalKg.coerceAtLeast(0.0),
    slotKind = slotKind,
    usesPercent = usesPercent
)

/** Assistance has no load to distribute. */
private fun List<WorkoutSet>.withoutAssistance() = filter { it.weightKg >= 0.0 }

private val loggingOrder = compareBy<WorkoutSet>({ it.setNumber }, { it.completedAt }, { it.id })

private fun WorkoutSet.toLoadSample() = LoadSample(setType = setType.name, weightKg = weightKg, parts = loadParts)

/**
 * Passt ein Planziel an den aktiven Deload-Modus an (nur Anzeigeebene — die
 * gespeicherten Planziele und die Progressions-Auswertung bleiben unverändert).
 * Ohne aktiven Modus wird das Ziel unverändert zurückgegeben. Prozentsätze folgen in beiden
 * Modi ihrer eigenen Regel ([TrainingMaxTargets.forDeload]) und runden in [unitSystem].
 */
internal fun applyDeloadToTarget(
    target: WorkoutPlanTarget,
    deloadMode: DeloadMode?,
    unitSystem: UnitSystem = UnitSystem.METRIC
): WorkoutPlanTarget = when {
    deloadMode == null -> target
    TrainingPrograms.usesPercent(target.setTargets) -> {
        val sets = TrainingMaxTargets.forDeload(target.setTargets, unitSystem.toSharedUnit())
        target.copy(target = target.target.copy(sets = sets.count { it.isWorkSet }), setTargets = sets)
    }
    else -> applyDeloadMode(target, deloadMode)
}

private fun applyDeloadMode(target: WorkoutPlanTarget, deloadMode: DeloadMode): WorkoutPlanTarget = when (deloadMode) {
    DeloadMode.HALVE_SET_VOLUME -> target.copy(
        target = target.target.copy(
            sets = maxOf(1, (target.target.sets + 1) / 2)
        ),
        setTargets = target.setTargets.let { slots ->
            var work = 0
            slots.filter { it.kind == "WARMUP" || ++work <= maxOf(1, (target.target.sets + 1) / 2) }
        }
    )
    DeloadMode.REDUCE_INTENSITY_BY_15_PERCENT -> target.copy(
        target = target.target.copy(
            weightKg = roundToOneDecimal(SetLoad.reducedKg(target.target.weightKg, DELOAD_INTENSITY_CUT))
        ),
        setTargets = target.setTargets.map { it.copy(weightKg = roundToOneDecimal(SetLoad.reducedKg(it.weightKg, DELOAD_INTENSITY_CUT))) }
    )
}

private const val DELOAD_INTENSITY_CUT = 0.15

internal fun roundToOneDecimal(value: Double): Double =
    kotlin.math.round(value * 10.0) / 10.0

/**
 * Returns whether logging [newSetType] completes the planned slots for one exact row.
 * NORMAL and FAILURE fulfill work slots; warmups, drops and backoffs do not. The active
 * deload mode changes the effective set target used for this decision.
 */
internal fun isPlannedExerciseComplete(
    planTarget: WorkoutPlanTarget?,
    deloadMode: DeloadMode?,
    previousSets: List<WorkoutSet>,
    newSetType: SetType,
    unitSystem: UnitSystem = UnitSystem.METRIC
): Boolean {
    val effectiveTarget = planTarget?.let { applyDeloadToTarget(it, deloadMode, unitSystem) } ?: return false
    if (effectiveTarget.setTargets.isNotEmpty()) {
        return com.thrym.shared.plans.PlannedSets.matchedIndices(
            effectiveTarget.setTargets, previousSets.map { it.setType.name } + newSetType.name
        ).all { it != null }
    }
    val targetSetCount = effectiveTarget.target.sets
    if (targetSetCount <= 0) return false

    val normalSetCount = previousSets.count { it.setType == SetType.NORMAL || it.setType == SetType.FAILURE } +
        if (newSetType == SetType.NORMAL || newSetType == SetType.FAILURE) 1 else 0
    return normalSetCount >= targetSetCount
}

internal fun configuredBackoffPercent(config: ProgressionConfig?): Double = when (config) {
    is ProgressionConfig.Linear -> config.failurePolicy.backoffPercent
    is ProgressionConfig.DoubleProgression -> config.failurePolicy.backoffPercent
    is ProgressionConfig.TotalReps -> config.failurePolicy.backoffPercent
    is ProgressionConfig.RpeRir -> config.failurePolicy.backoffPercent
    is ProgressionConfig.TrainingMax -> config.failurePolicy.backoffPercent
    null,
    is ProgressionConfig.Manual,
    is ProgressionConfig.Invalid -> RpeAutoregulation.DEFAULT_BACKOFF_PERCENT
}
