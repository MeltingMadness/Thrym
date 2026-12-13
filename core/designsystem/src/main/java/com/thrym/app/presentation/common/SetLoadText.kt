package com.thrym.app.presentation.common

import androidx.compose.runtime.Composable
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.SetLoad

/**
 * Bodyweight and assisted exercises store the difference to the body weight as the set weight:
 * 0 kg is a plain bodyweight set, 10 kg is bodyweight plus 10 kg, -20 kg is 20 kg assistance.
 */
val Exercise.tracksAddedLoad: Boolean
    get() = SetLoad.isRelativeToBody(category.name)

/** Whether sets ask for three weights; assistance has no load to distribute. */
val Exercise.usesLoadDistribution: Boolean
    get() = loadDistribution && !SetLoad.isAssisted(category.name)

/**
 * Load of a set or target as text: "82.5 kg"; 0 kg reads "Bodyweight". With
 * [addedLoad] (a bodyweight exercise) any other weight reads "Bodyweight + 10 kg".
 * A negative weight is assistance and always reads "Bodyweight − 20 kg".
 */
fun UiStrings.setLoadText(weightKg: Double, unitSystem: UnitSystem, addedLoad: Boolean): String = when {
    weightKg == 0.0 -> get(R.string.weight_bodyweight)
    weightKg < 0.0 ->
        get(R.string.weight_bodyweight_minus_load, WeightFormatting.formatWeight(SetLoad.enteredKg(weightKg), unitSystem, locale))
    addedLoad -> get(R.string.weight_bodyweight_plus_load, WeightFormatting.formatWeight(weightKg, unitSystem, locale))
    else -> WeightFormatting.formatWeight(weightKg, unitSystem, locale)
}

@Composable
fun setLoadText(weightKg: Double, unitSystem: UnitSystem, addedLoad: Boolean): String =
    rememberUiStrings().setLoadText(weightKg, unitSystem, addedLoad)

/**
 * A weight where the exercise is not at hand: "82.5 kg", "0 kg"; assistance still reads
 * "Bodyweight − 20 kg".
 */
fun UiStrings.plainLoadText(weightKg: Double, unitSystem: UnitSystem): String =
    if (weightKg < 0.0) setLoadText(weightKg, unitSystem, addedLoad = false)
    else WeightFormatting.formatWeight(weightKg, unitSystem, locale)

@Composable
fun plainLoadText(weightKg: Double, unitSystem: UnitSystem): String =
    rememberUiStrings().plainLoadText(weightKg, unitSystem)
