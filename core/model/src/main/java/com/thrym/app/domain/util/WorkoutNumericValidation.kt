package com.thrym.app.domain.util

import com.thrym.app.domain.error.IntensityRangeException
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.workout.SetContent
import com.thrym.shared.workout.SetLoad

/**
 * Numeric boundaries shared by workout input and persistence paths.
 *
 * Workout records are stored as canonical kilograms and RPE values. Keeping these
 * checks in the model module prevents the UI, repository and test fakes from
 * quietly choosing different interpretations for malformed values.
 */
object WorkoutNumericValidation {
    const val MIN_RPE = SetContent.MIN_RPE
    const val MAX_RPE = SetContent.MAX_RPE
    const val MIN_RIR = 0.0
    const val MAX_RIR = 9.0

    /** Repetitions of a set that is logged now; see [SetContent.isValidReps] for a stored one. */
    fun isValidReps(reps: Int): Boolean = reps > 0

    /** Whether a weight may be stored. Negative means assistance, see [SetLoad]. */
    fun isValidWeightKg(weightKg: Double): Boolean = SetLoad.isValidWeightKg(weightKg)

    /**
     * Whether a weight from user input may be saved. [allowsAssistance]: the exercise counts from
     * the body weight or the edited set already had assistance; otherwise negative is rejected.
     */
    fun isValidInputWeightKg(weightKg: Double, allowsAssistance: Boolean): Boolean =
        isValidWeightKg(weightKg) && (weightKg >= 0.0 || allowsAssistance)

    fun isValidRpe(rpe: Double?): Boolean = SetContent.isValidRpe(rpe)

    fun isValidRir(rir: Double): Boolean =
        rir.isFinite() && rir in MIN_RIR..MAX_RIR

    /**
     * Converts the value entered on the active-workout intensity scale to the
     * canonical stored RPE. A blank value is represented by null; a non-blank
     * value must already have been parsed and satisfy its scale's bounds.
     */
    fun storedRpe(rawValue: Double, intensitySystem: IntensitySystem): Double? = when (intensitySystem) {
        IntensitySystem.OFF -> null
        IntensitySystem.RPE -> rawValue.also {
            if (!(it.isFinite() && it in MIN_RPE..MAX_RPE)) {
                throw IntensityRangeException(
                    IntensityRangeException.Reason.RPE_OUT_OF_RANGE,
                    "RPE must be between $MIN_RPE and $MAX_RPE"
                )
            }
        }
        IntensitySystem.RIR -> {
            if (!isValidRir(rawValue)) {
                throw IntensityRangeException(
                    IntensityRangeException.Reason.RIR_OUT_OF_RANGE,
                    "RIR must be between $MIN_RIR and $MAX_RIR"
                )
            }
            (10.0 - rawValue).also {
                // Keep the conversion guarded as well so an unusual future
                // scale cannot emit an invalid canonical value.
                require(isValidRpe(it)) { "RIR does not convert to a valid RPE" }
            }
        }
    }

    /**
     * Throws before a repository mutation can persist malformed set values. [stored] is the set
     * before an edit or its deletion: imported repetitions and RPE outside of the range may stay.
     */
    fun requireValidWorkoutSet(set: WorkoutSet, stored: WorkoutSet? = null) {
        require(set.setNumber > 0) { "Set number must be greater than 0" }
        require(if (set.isStrengthSet) SetContent.isValidReps(set.setType.name, set.reps) || set.reps == stored?.reps else SetContent.isConsistent(set.setType.name, set.reps, set.weightKg, set.cardio)) {
            if (set.isStrengthSet) "Reps must be greater than 0" else "Cardio sets need valid values and have no reps and no weight"
        }
        require(isValidWeightKg(set.weightKg)) { "Weight must be finite and not below the assistance limit" }
        require(isValidRpe(set.rpe) || set.rpe == stored?.rpe) { "RPE must be between $MIN_RPE and $MAX_RPE" }
        require(
            com.thrym.shared.workout.LoadDistribution.isConsistent(
                set.weightKg, set.loadTopKg, set.loadMidKg, set.loadBottomKg
            )
        ) { "Load parts must all be set, not negative and add up to the weight" }
    }
}
