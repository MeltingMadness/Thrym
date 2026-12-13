package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.trainingmax.TrainingMaxWeights
import java.util.Locale

/** An exercise whose training max is asked for. */
data class TrainingMaxRequest(
    val exerciseId: Long,
    /** Stored name; built-in exercises are translated where it is shown. */
    val exerciseName: String,
    val isCustom: Boolean,
    /** The value to start with when it is not the first one: the current or the suggested one. */
    val initialKg: Double? = null,
    /** What the past sets suggest, by share of the one-rep max in percent. */
    val suggestedKgByShare: Map<Double, Double> = emptyMap(),
    /** Other exercises of the plan that take their weights from this training max. */
    val usedBy: List<ExerciseName> = emptyList()
) {
    fun prefillKg(sharePercent: Double): Double? = initialKg ?: suggestedKgByShare[sharePercent]
}

data class ExerciseName(val name: String, val isCustom: Boolean)

/** What the user typed for one exercise, as text so that no keystroke is lost. */
data class TrainingMaxInput(
    /** Null until the user changes the prefilled value. */
    val directText: String? = null,
    /** Work the training max out from a set instead of entering it. */
    val fromSet: Boolean = false,
    val setWeightText: String = "",
    val setRepsText: String = ""
) {
    fun shownDirectText(prefillKg: Double?, unitSystem: UnitSystem, locale: Locale): String =
        directText ?: prefillKg?.let {
            WeightFormatting.formatInputNumber(WeightFormatting.convertToDisplay(it, unitSystem), locale = locale)
        }.orEmpty()

    /** True once something was typed that [valueKg] cannot use. */
    fun isInvalid(prefillKg: Double?, sharePercent: Double, unitSystem: UnitSystem): Boolean =
        valueKg(prefillKg, sharePercent, unitSystem) == null &&
            if (fromSet) setWeightText.isNotBlank() && setRepsText.isNotBlank() else !directText.isNullOrBlank()

    /** The training max in kg, or null while it is missing or out of range. */
    fun valueKg(prefillKg: Double?, sharePercent: Double, unitSystem: UnitSystem): Double? = when {
        fromSet -> {
            val weight = WeightFormatting.parseInputNumber(setWeightText)
            val reps = setRepsText.toWholeNumber()
            if (weight == null || reps == null) null else TrainingMaxWeights.firstTrainingMaxKg(
                weightKg = WeightFormatting.convertToKg(weight, unitSystem),
                reps = reps,
                sharePercent = sharePercent,
                unit = unitSystem.toSharedUnit()
            )
        }
        directText == null -> prefillKg
        else -> WeightFormatting.parseInputNumber(directText)?.let { WeightFormatting.convertToKg(it, unitSystem) }
    }?.takeIf(PlannedSets::isValidTrainingMaxKg)

    private fun String.toWholeNumber(): Int? =
        WeightFormatting.parseInputNumber(this)?.takeIf { it % 1.0 == 0.0 && it in 1.0..MAX_REPS }?.toInt()

    private companion object {
        const val MAX_REPS = 100.0
    }
}
