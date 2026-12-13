package com.thrym.app.presentation.trainingmax

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.shared.trainingmax.TrainingMaxChange
import com.thrym.shared.trainingmax.TrainingMaxReason
import com.thrym.shared.trainingmax.TrainingMaxSuggestion

/** Test tags of the card; those of a decision on one exercise end with its id. */
const val TRAINING_MAX_REVIEW_TAG = "training_max_review"
const val TRAINING_MAX_ACCEPT_TAG = "training_max_accept_"
const val TRAINING_MAX_ADJUST_TAG = "training_max_adjust_"
const val TRAINING_MAX_KEEP_TAG = "training_max_keep_"
const val TRAINING_MAX_LATER_TAG = "training_max_later"

/**
 * The open suggestions for a new training max, each with its reason and the possible decisions. At
 * the end of a cycle all exercises of the program are in this one card. Shows nothing without a
 * suggestion.
 */
@Composable
fun TrainingMaxReviewCard(review: TrainingMaxReview, unitSystem: UnitSystem, modifier: Modifier = Modifier) {
    val state by review.state.collectAsState()
    if (state.isEmpty) return
    var adjustedId by rememberSaveable { mutableStateOf<Long?>(null) }

    TrainingMaxReviewContent(
        state = state,
        unitSystem = unitSystem,
        onDecide = review::decide,
        onAdjust = { adjustedId = it },
        onLater = review::postpone,
        modifier = modifier
    )
    // Gone with its suggestion, for example after the value was saved elsewhere.
    state.items.find { it.suggestion.exerciseId == adjustedId }?.let { item ->
        TrainingMaxSheet(
            requests = listOf(
                TrainingMaxRequest(
                    exerciseId = item.suggestion.exerciseId,
                    exerciseName = item.exercise.name,
                    isCustom = item.exercise.isCustom,
                    initialKg = item.suggestion.suggestedKg
                )
            ),
            unitSystem = unitSystem,
            confirmLabel = stringResource(R.string.common_save),
            onConfirm = {
                adjustedId = null
                review.decide(it)
            },
            onDismiss = { adjustedId = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrainingMaxReviewContent(
    state: TrainingMaxReviewUiState,
    unitSystem: UnitSystem,
    onDecide: (valuesKg: Map<Long, Double>) -> Unit,
    onAdjust: (exerciseId: Long) -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = modifier.fillMaxWidth().testTag(TRAINING_MAX_REVIEW_TAG)) {
        Column(
            modifier = Modifier.padding(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
        ) {
            val cycle = state.completedCycle?.takeIf { state.items.isNotEmpty() }
            Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
                Text(
                    text = if (cycle != null) {
                        stringResource(R.string.training_max_review_cycle_title, cycle)
                    } else {
                        stringResource(R.string.training_max_review_title)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                // The weights below look like those of the sets just done, so the card says what they are.
                if (cycle != null) {
                    Text(
                        text = stringResource(R.string.training_max_review_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (state.applied.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
                    state.applied.forEach { ChangeText(it.exercise, it.fromKg, it.toKg, unitSystem) }
                    QuietText(stringResource(R.string.training_max_auto_applied))
                }
            }
            if (state.items.isNotEmpty() && !state.isPostponed) {
                state.items.forEachIndexed { index, item ->
                    if (index > 0 || state.applied.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val isPrimary = state.items.size == 1 || state.acceptable.singleOrNull() == item
                    ReviewItem(item, unitSystem, isPrimary, enabled = !state.isBusy, onDecide, onAdjust)
                }
            }
            state.message?.let { message ->
                Text(
                    text = stringResource(
                        when (message) {
                            TrainingMaxReviewMessage.SAVED -> R.string.training_max_saved
                            TrainingMaxReviewMessage.SAVE_FAILED -> R.string.training_max_save_failed
                            TrainingMaxReviewMessage.OUTDATED -> R.string.training_max_suggestion_outdated
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (message == TrainingMaxReviewMessage.SAVE_FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            when {
                state.items.isEmpty() -> QuietText(stringResource(R.string.training_max_review_hint))
                state.isPostponed -> QuietText(
                    stringResource(
                        if (state.waitsAtMetaPlan) R.string.training_max_later_hint else R.string.training_max_later_hint_workout
                    ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                else -> {
                    QuietText(stringResource(R.string.training_max_review_hint))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
                        val acceptable = state.acceptable
                        if (acceptable.size > 1) {
                            Button(
                                onClick = { onDecide(acceptable.associate { it.suggestion.exerciseId to it.suggestion.suggestedKg }) },
                                enabled = !state.isBusy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text(stringResource(R.string.training_max_accept_all)) }
                        }
                        TextButton(
                            onClick = onLater,
                            enabled = !state.isBusy,
                            colors = ThrymInteractiveColors.textButton(),
                            modifier = Modifier.heightIn(min = 48.dp).testTag(TRAINING_MAX_LATER_TAG)
                        ) { Text(stringResource(R.string.common_later)) }
                    }
                }
            }
        }
    }
}

/**
 * One exercise: the change, why, and the decisions. The suggested one comes first. Where the result
 * is open ([TrainingMaxReason.TOP_SET_MISSING]), all three changes are offered by name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewItem(
    item: TrainingMaxReviewItem,
    unitSystem: UnitSystem,
    isPrimary: Boolean,
    enabled: Boolean,
    onDecide: (valuesKg: Map<Long, Double>) -> Unit,
    onAdjust: (exerciseId: Long) -> Unit
) {
    val dims = thrymDimens
    val suggestion = item.suggestion
    val name = item.exercise.localized()
    val decide = { change: TrainingMaxChange -> onDecide(mapOf(suggestion.exerciseId to suggestion.valueKg(change))) }
    Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
        Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
            when {
                // "Bleibt bei" would sound decided while the card asks for a decision.
                item.needsChoice -> ValueText("$name ${weightText(suggestion.currentKg, unitSystem)}")
                suggestion.suggested == TrainingMaxChange.KEEP -> ValueText(
                    stringResource(R.string.training_max_unchanged_line, name, weightText(suggestion.currentKg, unitSystem))
                )
                else -> ChangeText(item.exercise, suggestion.currentKg, suggestion.suggestedKg, unitSystem)
            }
            QuietText(reasonText(item))
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
            verticalArrangement = Arrangement.spacedBy(dims.spacing2)
        ) {
            val keepDescription = stringResource(R.string.training_max_keep_cd, name)
            val keepModifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(TRAINING_MAX_KEEP_TAG + suggestion.exerciseId)
                .semantics { contentDescription = keepDescription }
            if (suggestion.suggested == TrainingMaxChange.KEEP) {
                SuggestedButton(
                    text = stringResource(R.string.training_max_option_keep),
                    isPrimary = isPrimary,
                    enabled = enabled,
                    modifier = keepModifier
                ) { decide(TrainingMaxChange.KEEP) }
                if (item.needsChoice) {
                    OptionButton(suggestion, TrainingMaxChange.INCREASE, name, unitSystem, enabled, decide)
                    OptionButton(suggestion, TrainingMaxChange.REDUCE, name, unitSystem, enabled, decide)
                }
            } else {
                val acceptDescription =
                    stringResource(R.string.training_max_accept_cd, name, weightText(suggestion.suggestedKg, unitSystem))
                SuggestedButton(
                    text = stringResource(R.string.progression_review_accept),
                    isPrimary = isPrimary,
                    enabled = enabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(TRAINING_MAX_ACCEPT_TAG + suggestion.exerciseId)
                        .semantics { contentDescription = acceptDescription }
                ) { decide(suggestion.suggested) }
            }
            val adjustDescription = stringResource(R.string.training_max_adjust_cd, name)
            OutlinedButton(
                onClick = { onAdjust(suggestion.exerciseId) },
                enabled = enabled,
                colors = ThrymInteractiveColors.outlinedButton(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(TRAINING_MAX_ADJUST_TAG + suggestion.exerciseId)
                    .semantics { contentDescription = adjustDescription }
            ) { Text(stringResource(R.string.training_max_adjust)) }
            if (suggestion.suggested != TrainingMaxChange.KEEP) {
                TextButton(
                    onClick = { decide(TrainingMaxChange.KEEP) },
                    enabled = enabled,
                    colors = ThrymInteractiveColors.textButton(),
                    modifier = keepModifier
                ) { Text(stringResource(R.string.training_max_option_keep)) }
            }
        }
    }
}

/** The suggested decision, filled unless the card has "accept all" as its filled button. */
@Composable
private fun SuggestedButton(text: String, isPrimary: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (isPrimary) {
        Button(onClick = onClick, enabled = enabled, modifier = modifier) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, colors = ThrymInteractiveColors.outlinedButton(), modifier = modifier) { Text(text) }
    }
}

@Composable
private fun OptionButton(
    suggestion: TrainingMaxSuggestion,
    change: TrainingMaxChange,
    name: String,
    unitSystem: UnitSystem,
    enabled: Boolean,
    onDecide: (TrainingMaxChange) -> Unit
) {
    val value = weightText(suggestion.valueKg(change), unitSystem)
    val label = stringResource(
        if (change == TrainingMaxChange.INCREASE) R.string.training_max_option_increase else R.string.training_max_option_reduce,
        value
    )
    OutlinedButton(
        onClick = { onDecide(change) },
        enabled = enabled,
        colors = ThrymInteractiveColors.outlinedButton(),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "$name, $label" }
    ) { Text(label) }
}

/** "Kniebeuge 127,5 → 130 kg", spoken as a sentence. */
@Composable
private fun ChangeText(exercise: ExerciseName, fromKg: Double?, toKg: Double, unitSystem: UnitSystem) {
    val name = exercise.localized()
    val to = weightText(toKg, unitSystem)
    val text = if (fromKg == null) {
        "$name $to"
    } else {
        "$name " + stringResource(R.string.training_max_change, WeightFormatting.formatWeightNumber(fromKg, unitSystem, currentLocale()), to)
    }
    val spoken = fromKg?.let { stringResource(R.string.training_max_change_cd, name, weightText(it, unitSystem), to) } ?: text
    ValueText(text, spoken)
}

/** A training max of one exercise. TalkBack also hears what the weight is. */
@Composable
private fun ValueText(text: String, spoken: String = text) {
    val description = "${stringResource(R.string.progression_scheme_training_max)}, $spoken"
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description }
    )
}

@Composable
private fun reasonText(item: TrainingMaxReviewItem): String {
    val suggestion = item.suggestion
    return when (suggestion.reason) {
        TrainingMaxReason.CYCLE_COMPLETED -> stringResource(R.string.training_max_reason_cycle_done)
        TrainingMaxReason.WEEK_MISSED, TrainingMaxReason.WEEKS_MISSED -> {
            val weeks = suggestion.missedWeeks.coerceAtLeast(1)
            pluralStringResource(R.plurals.training_max_reason_weeks_missed, weeks, weeks)
        }
        TrainingMaxReason.TOP_SET_MISSING -> stringResource(R.string.training_max_reason_top_set_missing)
        TrainingMaxReason.REPS_REACHED -> {
            val reps = suggestion.topSetReps
            val minimum = item.topSetMinimum
            if (reps == null || minimum == null) {
                stringResource(R.string.training_max_reason_all_sets)
            } else {
                pluralStringResource(
                    R.plurals.training_max_reason_top_set_reps,
                    reps,
                    reps,
                    rememberUiStrings().minimumRepsText(minimum)
                )
            }
        }
        TrainingMaxReason.STALLED ->
            pluralStringResource(R.plurals.training_max_reason_stalled, item.stallThreshold, item.stallThreshold)
    }
}

@Composable
private fun ExerciseName.localized(): String = localizedExerciseName(name, isCustom)
