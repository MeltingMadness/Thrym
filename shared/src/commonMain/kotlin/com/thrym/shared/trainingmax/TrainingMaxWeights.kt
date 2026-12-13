package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.backup.WARMUP_SET_TYPE
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.KG_TO_LB
import com.thrym.shared.workout.SessionRecords
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

/** A recorded strength set as a source for the first training max. [setType] is the resolved stored code. */
data class TrainingMaxSourceSet(
    val weightKg: Double,
    val reps: Int,
    val setType: String,
    val completedAt: Long,
)

/**
 * Weights of the percentage programs: everything that is rounded, raised or lowered. Weights go in
 * and out in kg. The grid is 2.5 kg or 5 lb, depending on the unit the app uses at that moment; a
 * weight rounded to 5 lb is therefore no round number in kg.
 *
 * Rules: `docs/features/trainingsmaximum.md`.
 */
object TrainingMaxWeights {
    /** Share of the one-rep max a program starts with, in percent. */
    const val BEGINNER_SHARE_PERCENT = 85.0
    const val DEFAULT_SHARE_PERCENT = 90.0

    private const val FIRST_MAX_PERIOD_MILLIS = 12L * 7 * 24 * 60 * 60 * 1_000
    private const val FIRST_MAX_MAX_REPS = 8

    /** Part of a step that only comes from calculating with floating point numbers. */
    private const val STEP_EPSILON = 1e-6

    /** The grid in the unit of the user: 2.5 kg or 5 lb. */
    fun gridStep(unit: UnitSystem): Double = if (unit == UnitSystem.IMPERIAL) 5.0 else 2.5

    /** The weight of a set: [percent] of the training max, half a step up, at least one step. */
    fun setWeightKg(trainingMaxKg: Double, percent: Double, unit: UnitSystem): Double =
        roundedKg(trainingMaxKg * percent / 100.0, unit)

    /** [weightKg] on the grid, half a step up, at least one step. */
    fun roundedKg(weightKg: Double, unit: UnitSystem): Double {
        val step = gridStep(unit)
        return toKg(maxOf(1.0, floor(toDisplay(weightKg, unit) / step + 0.5 + STEP_EPSILON)) * step, unit)
    }

    /**
     * The first training max from the best estimated one-rep max of the last 12 weeks (work sets of
     * 1 to 8 reps), else from the stored record [recordE1rmKg]; null without either. [sets] are the
     * strength sets of the exercise.
     */
    fun firstTrainingMaxKg(
        sets: List<TrainingMaxSourceSet>,
        recordE1rmKg: Double?,
        sharePercent: Double,
        now: Long,
        unit: UnitSystem,
    ): Double? {
        val recentBest = sets
            .filter {
                it.setType != WARMUP_SET_TYPE && it.weightKg > 0.0 && it.reps in 1..FIRST_MAX_MAX_REPS &&
                    it.completedAt >= now - FIRST_MAX_PERIOD_MILLIS
            }
            .maxOfOrNull { SessionRecords.estimatedOneRepMaxKg(it.weightKg, it.reps) }
        return (recentBest ?: recordE1rmKg)?.let { fromOneRepMaxKg(it, sharePercent, unit) }
    }

    /** The first training max from a set the user enters as "weight × reps". */
    fun firstTrainingMaxKg(weightKg: Double, reps: Int, sharePercent: Double, unit: UnitSystem): Double? =
        if (reps < 1) null else fromOneRepMaxKg(SessionRecords.estimatedOneRepMaxKg(weightKg, reps), sharePercent, unit)

    private fun fromOneRepMaxKg(oneRepMaxKg: Double, sharePercent: Double, unit: UnitSystem): Double? =
        if (!oneRepMaxKg.isFinite() || oneRepMaxKg <= 0.0) null
        else roundedKg(oneRepMaxKg * sharePercent / 100.0, unit).takeIf(PlannedSets::isValidTrainingMaxKg)

    /**
     * The step of [progression] in [unit]. A step stored in the other unit becomes the usual one of
     * the new unit: 2.5 kg and 5 lb, 5 kg and 10 lb belong together.
     */
    fun stepIn(progression: BackupProgressionConfig, unit: UnitSystem): Double {
        val stored = progression.incrementValue?.takeIf { it.isFinite() && it > 0.0 } ?: return gridStep(unit)
        if (progression.incrementUnit == unit.name) return stored
        val storedKg = if (progression.incrementUnit == UnitSystem.IMPERIAL.name) stored / KG_TO_LB else stored
        return toDisplay(roundedKg(storedKg, unit), unit)
    }

    /**
     * The training max [steps] steps of [progression] above [trainingMaxKg].
     *
     * A training max may lie between the grid lines and stays there (91 → 93.5 kg). It only moves to
     * the grid when the unit changed: the stored step has the other unit, or the value is none a
     * user would enter in [unit]. Rounding then never takes the increase away, the result is at
     * least one grid step higher.
     */
    fun increasedKg(trainingMaxKg: Double, progression: BackupProgressionConfig, steps: Int, unit: UnitSystem): Double {
        val step = stepIn(progression, unit)
        val current = toDisplay(trainingMaxKg, unit)
        val plain = current + steps * step
        val unitChanged = progression.incrementUnit != unit.name || !isEnteredValue(current)
        val result = if (!unitChanged) plain else {
            val grid = gridStep(unit)
            val rounded = floor(plain / grid + 0.5 + STEP_EPSILON) * grid
            if (rounded - current >= grid - STEP_EPSILON) rounded else rounded + grid
        }
        return toKg(result, unit).coerceAtMost(PlannedSets.MAX_TRAINING_MAX_KG)
    }

    /** [percent] less, rounded down to the grid, but never above [trainingMaxKg]. */
    fun reducedKg(trainingMaxKg: Double, percent: Double, unit: UnitSystem): Double {
        val step = gridStep(unit)
        val steps = floor(toDisplay(trainingMaxKg * (100.0 - percent) / 100.0, unit) / step + STEP_EPSILON)
        return minOf(trainingMaxKg, toKg(maxOf(1.0, steps) * step, unit))
    }

    /**
     * The time of a new entry: after the last one and not before [notBefore] (the start of the
     * affected program cycle, or [TrainingMaxSuggestion.decisionNotBefore]). So a decision always
     * closes its suggestion, even if the clock was set back.
     */
    fun entryTime(now: Long, latest: BackupTrainingMax?, notBefore: Long?): Long =
        listOfNotNull(now, latest?.let { it.recordedAt + 1 }, notBefore).max()

    /** A number with at most two decimals; a weight converted from the other unit has more. */
    private fun isEnteredValue(display: Double): Boolean = abs(display * 100 - round(display * 100)) < 1e-4

    private fun toDisplay(weightKg: Double, unit: UnitSystem): Double =
        if (unit == UnitSystem.IMPERIAL) weightKg * KG_TO_LB else weightKg

    private fun toKg(display: Double, unit: UnitSystem): Double =
        if (unit == UnitSystem.IMPERIAL) display / KG_TO_LB else display
}
