package com.thrym.app.presentation.trainingmax

import androidx.compose.runtime.Composable
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.core.designsystem.R
import java.text.NumberFormat
import java.util.Locale

/** "85 %" (de), "85%" (en); half steps keep their decimal. */
fun formatPercent(percent: Double, locale: Locale): String =
    NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 }.format(percent / 100.0)

/** "3+": at least so many reps, then as many as possible. */
fun UiStrings.minimumRepsText(minimum: Int): String = get(R.string.training_max_reps_minimum, minimum)

/** "90 % von 90 kg": the percentage of a started set and the training max it was calculated with. */
fun UiStrings.percentOfTrainingMaxText(percent: Double, trainingMaxKg: Double, unitSystem: UnitSystem): String = get(
    R.string.training_max_percent_of,
    formatPercent(percent, locale),
    WeightFormatting.formatWeight(trainingMaxKg, unitSystem, locale)
)

@Composable
internal fun weightText(weightKg: Double, unitSystem: UnitSystem): String =
    WeightFormatting.formatWeight(weightKg, unitSystem, rememberUiStrings().locale)
