package com.thrym.app.presentation.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.trainingmax.formatPercent
import com.thrym.app.presentation.trainingmax.minimumRepsText
import com.thrym.app.presentation.trainingmax.percentOfTrainingMaxText
import com.thrym.core.designsystem.R
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.trainingmax.TrainingPrograms
import com.thrym.feature.workout.R as WorkoutR

/*
 * What both workout views show for an exercise of a program: the week, the training max, and for
 * every set its percentage and "as many reps as possible".
 */

/** One of several cards of the same exercise, such as 5-3-1 and the 5 × 10 after it. */
data class CardPart(val number: Int, val count: Int)

/** The goal of a set that is more than a weight and a number of reps. */
internal data class SetGoal(
    val reps: Int,
    val weightKg: Double,
    val amrap: Boolean,
    val percent: Double?,
    val trainingMaxKg: Double?
) {
    /** The number of reps to reach at least; null for a set with a fixed number. */
    val amrapMinimum: Int? get() = reps.takeIf { amrap }
}

/** Null for an ordinary set. */
internal fun PlannedSet.goal(): SetGoal? =
    if (!amrap && (percent == null || trainingMaxKg == null)) null else SetGoal(reps, weightKg, amrap, percent, trainingMaxKg)

internal val ExerciseWithSets.usesPercent: Boolean
    get() = TrainingPrograms.usesPercent(planTarget?.setTargets.orEmpty())

/** A deload lowers the sets of this card by its own rule, see `TrainingMaxTargets.forDeload`. */
internal val ExerciseWithSets.isPercentDeload: Boolean
    get() = usesPercent && planTarget != originalPlanTarget

/**
 * Numbers the cards of an exercise that is in the plan several times, where one of them goes by
 * percentage. [targets] are in plan order.
 */
internal fun cardParts(targets: List<WorkoutPlanTarget>): Map<Long, CardPart> = targets
    .groupBy { it.exerciseId }
    .values
    .filter { cards -> cards.size > 1 && cards.any { TrainingPrograms.usesPercent(it.setTargets) } }
    .flatMap { cards -> cards.mapIndexed { index, target -> target.id to CardPart(index + 1, cards.size) } }
    .toMap()

/**
 * The sets of the previous workout that were done at the same place of the plan. The exercise may
 * have several cards with quite different weights, and only this one is a fair comparison.
 */
internal fun setsAtPlanPosition(
    target: WorkoutPlanTarget,
    previousTargets: List<WorkoutPlanTarget>,
    previousSets: List<WorkoutSet>
): List<WorkoutSet> {
    val snapshotIds = previousTargets
        .filter { it.planId == target.planId && it.orderIndex == target.orderIndex && it.exerciseId == target.exerciseId }
        .mapTo(mutableSetOf()) { it.id }
    return previousSets.filter { it.planTargetSnapshotId in snapshotIds }
}

/** "Woche 2 · TM 90 kg", or only one of them; null without either. */
@Composable
internal fun programLineText(row: ExerciseWithSets, unitSystem: UnitSystem): Pair<String, String>? {
    val sets = row.planTarget?.setTargets.orEmpty()
    val week = sets.firstNotNullOfOrNull { it.week }
    val trainingMax = sets.firstNotNullOfOrNull { it.trainingMaxKg }
        ?.let { WeightFormatting.formatWeight(it, unitSystem, rememberUiStrings().locale) }
    return when {
        week != null && trainingMax != null ->
            stringResource(WorkoutR.string.training_max_card_week_tm, week, trainingMax) to
                stringResource(WorkoutR.string.training_max_card_week_tm_cd, week, trainingMax)
        trainingMax != null ->
            stringResource(R.string.training_max_short, trainingMax) to stringResource(R.string.training_max_short_cd, trainingMax)
        week != null -> stringResource(R.string.training_max_week_n, week).let { it to it }
        else -> null
    }
}

/** The lines under the name of an exercise of a program. [details] adds what an open card explains. */
@Composable
internal fun ProgramLines(row: ExerciseWithSets, unitSystem: UnitSystem, details: Boolean) {
    val line = programLineText(row, unitSystem)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        row.part?.let {
            Text(cardPartText(it), style = MaterialTheme.typography.bodySmall, color = quiet)
        }
        line?.let { (text, spoken) ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.accentText,
                modifier = Modifier.clearAndSetSemantics { contentDescription = spoken }
            )
        }
        if (details) {
            row.trainingMaxOf?.let { source ->
                Text(
                    text = stringResource(R.string.training_max_uses_tm_of, row.exercise.localizedName(), source.localizedName()),
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet
                )
            }
            if (row.isPercentDeload) {
                Text(
                    text = stringResource(WorkoutR.string.training_max_deload_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet
                )
            }
        }
    }
}

/** The name of the exercise, with "Teil 1 von 2" where the plan has several cards of it. */
@Composable
internal fun ExerciseWithSets.cardName(): String =
    listOfNotNull(exercise.localizedName(), part?.let { cardPartText(it) }).joinToString(" · ")

@Composable
internal fun cardPartText(part: CardPart): String =
    stringResource(WorkoutR.string.training_max_card_part, part.number, part.count)

/**
 * The goal for TalkBack. [withReps] also names the weight and the reps of a set with a fixed
 * number, which next to the fields of the set would be said twice.
 */
@Composable
internal fun setGoalSpokenText(goal: SetGoal, unitSystem: UnitSystem, withReps: Boolean): String {
    val strings = rememberUiStrings()
    val weight = WeightFormatting.formatWeight(goal.weightKg, unitSystem, strings.locale)
    val target = when {
        goal.amrap ->
            pluralStringResource(WorkoutR.plurals.training_max_amrap_target_cd, goal.reps, weight, goal.reps)
        withReps -> "$weight, ${goal.reps} ${pluralStringResource(R.plurals.common_reps_unit, goal.reps)}"
        else -> null
    }
    val share = if (goal.percent != null && goal.trainingMaxKg != null) {
        stringResource(
            WorkoutR.string.training_max_percent_of_tm_cd,
            formatPercent(goal.percent, strings.locale),
            WeightFormatting.formatWeight(goal.trainingMaxKg, unitSystem, strings.locale)
        )
    } else {
        null
    }
    return listOfNotNull(target, share).joinToString(", ")
}

/** What the plus of "3+" means, at the set it belongs to. */
@Composable
internal fun AmrapHintText(minimum: Int, textAlign: TextAlign? = null) {
    Text(
        text = stringResource(WorkoutR.string.training_max_amrap_hint, minimum),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign
    )
}

/** Asks for the result of a set with as many reps as possible after a tap on the check. */
@Composable
internal fun AmrapRepsMissingText() {
    Text(
        text = stringResource(WorkoutR.string.training_max_amrap_enter_reps),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.semanticText.danger,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

/** "80 kg × 3+ · 90 % von 90 kg"; the weight and the reps only where the fields do not say them. */
@Composable
internal fun SetGoalText(goal: SetGoal, unitSystem: UnitSystem, modifier: Modifier = Modifier) {
    val strings = rememberUiStrings()
    val weight = WeightFormatting.formatWeight(goal.weightKg, unitSystem, strings.locale)
    val percent = goal.percent
    val trainingMaxKg = goal.trainingMaxKg
    val hasPercent = percent != null && trainingMaxKg != null
    val text = listOfNotNull(
        if (goal.amrap) {
            stringResource(R.string.training_max_weight_reps, weight, strings.minimumRepsText(goal.reps))
        } else {
            null
        },
        if (hasPercent) strings.percentOfTrainingMaxText(percent, trainingMaxKg, unitSystem) else null
    ).joinToString(" · ")
    val spoken = setGoalSpokenText(goal, unitSystem, withReps = false)
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.accentText,
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken }
    )
}
