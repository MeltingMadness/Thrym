package com.thrym.app.presentation.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadDistributionFormatter
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPosition
import java.util.Locale

/*
 * Android side of the load distribution ("Lastverteilung"). The rules (sum, prefill, edit) live
 * in the shared `com.thrym.shared.workout.LoadDistribution`; this file formats and parses for
 * the UI. Order everywhere: top · mid · bottom ([LoadPosition.entries]).
 */

/** Label of an input field or a spoken position: "Top load" / "Ladung oben" … */
@get:StringRes
val LoadPosition.labelRes: Int
    get() = when (this) {
        LoadPosition.TOP -> R.string.load_position_top
        LoadPosition.MID -> R.string.load_position_mid
        LoadPosition.BOTTOM -> R.string.load_position_bottom
    }

/**
 * Visible text of a load with distribution: "50 kg (20 · 20 · 10)", in the user's unit and
 * locale. The parts carry no unit; the total does.
 */
fun UiStrings.loadDistributionText(parts: LoadParts, unitSystem: UnitSystem): String =
    LoadDistributionFormatter.display(
        totalText = WeightFormatting.formatWeight(parts.totalKg, unitSystem, locale),
        parts = parts,
        formatPart = { WeightFormatting.formatWeightNumber(it, unitSystem, locale) }
    )

/**
 * Spoken text: "50 kg: top load 20 kg, middle load 20 kg, bottom load 10 kg". [totalText]
 * replaces the spoken total, e.g. "Bodyweight + 50 kg" on a bodyweight exercise.
 */
fun UiStrings.loadDistributionContentDescription(
    parts: LoadParts,
    unitSystem: UnitSystem,
    totalText: String = WeightFormatting.formatWeight(parts.totalKg, unitSystem, locale)
): String {
    val arguments = LoadDistributionFormatter.accessibilityArguments(
        totalText = totalText,
        parts = parts,
        formatPart = { WeightFormatting.formatWeight(it, unitSystem, locale) }
    )
    return get(R.string.load_distribution_content_description, *arguments.toTypedArray())
}

/** "Total 50 kg" under the three inputs; [totalKg] is the sum of the parsed inputs. */
fun UiStrings.loadDistributionTotalText(totalKg: Double, unitSystem: UnitSystem): String =
    get(R.string.load_distribution_total, WeightFormatting.formatWeight(totalKg, unitSystem, locale))

/**
 * Visible load of a logged set: the usual [setLoadText] ("80 kg", "Bodyweight + 10 kg") and, with
 * a stored distribution, its parts in brackets: "50 kg (20 · 20 · 10)". A distribution stays
 * visible after the exercise's switch was turned off; one of 0 kg in total is left out
 * ([LoadDistributionFormatter.shownParts], the same rule as on iOS).
 */
fun UiStrings.setLoadTextWithDistribution(set: WorkoutSet, unitSystem: UnitSystem, addedLoad: Boolean): String {
    val load = setLoadText(set.weightKg, unitSystem, addedLoad)
    val parts = LoadDistributionFormatter.shownParts(set.loadParts) ?: return load
    return "$load (${LoadDistributionFormatter.compactParts(parts) { WeightFormatting.formatWeightNumber(it, unitSystem, locale) }})"
}

/**
 * Spoken load of a logged set with the three positions written out; null without a shown
 * distribution (the visible text reads fine then).
 */
fun UiStrings.setLoadContentDescription(set: WorkoutSet, unitSystem: UnitSystem, addedLoad: Boolean = false): String? =
    LoadDistributionFormatter.shownParts(set.loadParts)?.let {
        loadDistributionContentDescription(it, unitSystem, totalText = setLoadText(set.weightKg, unitSystem, addedLoad))
    }

@Composable
fun loadDistributionText(parts: LoadParts, unitSystem: UnitSystem): String =
    rememberUiStrings().loadDistributionText(parts, unitSystem)

@Composable
fun loadDistributionContentDescription(parts: LoadParts, unitSystem: UnitSystem): String =
    rememberUiStrings().loadDistributionContentDescription(parts, unitSystem)

/**
 * The three text fields of the set input while the load distribution is on, as typed, in the
 * user's unit. Hold it in `rememberSaveable` state with [LoadPartsInputSaver] and turn it into kg with [toLoadPartsKg] when the set is logged.
 *
 * An empty field counts as 0. A field that is not a number >= 0 makes the whole input invalid.
 */
data class LoadPartsInput(
    val top: String = "",
    val mid: String = "",
    val bottom: String = ""
) {
    operator fun get(position: LoadPosition): String = when (position) {
        LoadPosition.TOP -> top
        LoadPosition.MID -> mid
        LoadPosition.BOTTOM -> bottom
    }

    /** This input with [position] changed to [text]. */
    fun with(position: LoadPosition, text: String): LoadPartsInput = when (position) {
        LoadPosition.TOP -> copy(top = text)
        LoadPosition.MID -> copy(mid = text)
        LoadPosition.BOTTOM -> copy(bottom = text)
    }

    /** Whether [position] holds text that is neither empty nor a number >= 0. */
    fun isInvalid(position: LoadPosition): Boolean = parseField(this[position]) == null

    /** The parts in kg (each typed value converted from [unitSystem]); null if a field is invalid. */
    fun toLoadPartsKg(unitSystem: UnitSystem): LoadParts? {
        val values = LoadPosition.entries.map { position ->
            parseField(this[position])?.let { WeightFormatting.convertToKg(it, unitSystem) } ?: return null
        }
        return LoadParts(values[0], values[1], values[2])
    }

    /**
     * Like [toLoadPartsKg], but a field that still shows its prefilled text ([initial], made from
     * [original] by [fromParts]) keeps the exact kg of [original]: 20 kg shown as "44.09" lb must
     * not come back as 19.9989 kg when only the reps were corrected. Same rule as on iOS.
     */
    fun toLoadPartsKg(unitSystem: UnitSystem, unchangedFrom: LoadPartsInput, original: LoadParts): LoadParts? {
        val entered = toLoadPartsKg(unitSystem) ?: return null
        return LoadDistribution.keepUnchangedParts(entered, original) { this[it] == unchangedFrom[it] }
    }

    /** Sum of the parts in kg for the "Total" line; null while a field is invalid. */
    fun totalKg(unitSystem: UnitSystem): Double? = toLoadPartsKg(unitSystem)?.totalKg

    companion object {
        /**
         * Prefilled fields for [parts] (kg), in [unitSystem] and the input format of [locale]. A
         * part of 0 stays an empty field: it shows the placeholder "0", and typing "20" there
         * gives 20 instead of "020".
         */
        fun fromParts(
            parts: LoadParts,
            unitSystem: UnitSystem,
            locale: Locale = Locale.getDefault()
        ): LoadPartsInput {
            fun text(kg: Double) = if (kg == 0.0) "" else WeightFormatting.formatInputNumber(
                WeightFormatting.convertToDisplay(kg, unitSystem),
                locale = locale
            )
            return LoadPartsInput(text(parts.topKg), text(parts.midKg), text(parts.bottomKg))
        }

        private fun parseField(text: String): Double? {
            if (text.isBlank()) return 0.0
            return WeightFormatting.parseInputNumber(text)?.takeIf { it.isFinite() && it >= 0.0 }
        }
    }
}

/** Keeps typed load parts over rotation and process death. */
val LoadPartsInputSaver: Saver<LoadPartsInput, Any> = listSaver(
    save = { listOf(it.top, it.mid, it.bottom) },
    restore = { (top, mid, bottom) -> LoadPartsInput(top, mid, bottom) }
)

/** Composable form of [UiStrings.setLoadTextWithDistribution]. */
@Composable
fun setLoadTextWithDistribution(set: WorkoutSet, unitSystem: UnitSystem, addedLoad: Boolean): String =
    rememberUiStrings().setLoadTextWithDistribution(set, unitSystem, addedLoad)

/** Composable form of [UiStrings.setLoadContentDescription]; null without a shown distribution. */
@Composable
fun setLoadContentDescription(set: WorkoutSet, unitSystem: UnitSystem, addedLoad: Boolean = false): String? =
    rememberUiStrings().setLoadContentDescription(set, unitSystem, addedLoad)
