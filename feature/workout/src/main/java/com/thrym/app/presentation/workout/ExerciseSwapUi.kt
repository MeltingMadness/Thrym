package com.thrym.app.presentation.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.workout.ReplacementDecision

/**
 * What the card of a plan slot needs to replace its exercise: the menu entry opens the picker,
 * a chip swaps at once ([onSwapTo] with null goes back to the planned exercise). Rows that are no
 * plan slot get none.
 */
internal class ExerciseSwapCardInput(
    val onReplace: () -> Unit,
    val onSwapTo: (Long?) -> Unit
)

/** "Replace exercise" in the card menu; locked while a set of the card is being saved. */
@Composable
internal fun swapMenuItems(swap: ExerciseSwapCardInput?, isLogging: Boolean): List<ExerciseMenuItem> =
    swap?.let { listOf(ExerciseMenuItem(stringResource(WorkoutR.string.workout_swap_action), enabled = !isLogging, onClick = it.onReplace)) }
        .orEmpty()

/**
 * The name of the exercise in a card with "instead of A" below it on a replaced slot. The name
 * reads "B, replaces A" to the screen reader.
 */
@Composable
internal fun SwapAwareTitle(row: ExerciseWithSets, name: String, style: TextStyle, modifier: Modifier = Modifier) {
    val original = row.replaced?.original?.localizedName()
    Column(modifier) {
        val spoken = original?.let { stringResource(WorkoutR.string.workout_swap_replaces_cd, name, it) }
        Text(
            text = name,
            style = style,
            fontWeight = FontWeight.Bold,
            modifier = spoken?.let { Modifier.semantics { contentDescription = it } } ?: Modifier
        )
        original?.let { ReplacedInsteadOfLine(it) }
    }
}

/** The small "instead of A" line under the name of a replaced slot. */
@Composable
internal fun ReplacedInsteadOfLine(original: String, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(WorkoutR.string.workout_swap_instead_of, original),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/**
 * Notes of a card: that its exercise does not count toward its history (a replaced slot the user
 * kept apart, or B's sets left behind as an added exercise), and how many work sets A had before
 * the swap.
 */
@Composable
internal fun ReplacedSlotNotes(row: ExerciseWithSets) {
    if (row.showsHistoryExclusionNote()) {
        Text(
            text = stringResource(R.string.exercise_history_excluded, row.exercise.localizedName()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val replaced = row.replaced ?: return
    val priorCount = row.priorWorkSetCount()
    if (priorCount > 0) {
        Text(
            text = pluralStringResource(
                WorkoutR.plurals.workout_swap_prior_sets,
                priorCount,
                replaced.original.localizedName(),
                priorCount
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The alternatives of a slot as chips; on a replaced slot the first one goes back to A. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwapChipsRow(chips: List<SwapChipUi>, enabled: Boolean, onSwap: (Long?) -> Unit) {
    if (chips.isEmpty()) return
    val dims = thrymDimens
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = dims.spacingXs),
        horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)
    ) {
        chips.forEach { chip ->
            val name = chip.exercise.localizedName()
            if (chip.backToOriginal) {
                AssistChip(
                    onClick = { onSwap(null) },
                    enabled = enabled,
                    label = { Text(stringResource(WorkoutR.string.workout_swap_back_to, name)) },
                    colors = ThrymInteractiveColors.assistChip(),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            } else {
                val spoken = stringResource(WorkoutR.string.workout_swap_switch_to_cd, name)
                AssistChip(
                    onClick = { onSwap(chip.exercise.id) },
                    enabled = enabled,
                    label = { Text(name) },
                    colors = ThrymInteractiveColors.assistChip(),
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = spoken }
                )
            }
        }
    }
}

/** "Use the history of B?" before B takes a slot; tapping outside swaps nothing. */
@Composable
internal fun HistoryQuestionDialog(exerciseName: String, onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(WorkoutR.string.workout_swap_history_title, exerciseName)) },
        text = { Text(stringResource(WorkoutR.string.workout_swap_history_message, exerciseName)) },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(WorkoutR.string.workout_swap_history_yes))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(WorkoutR.string.workout_swap_history_no))
            }
        }
    )
}

/** The finish sheet's section "Replaced exercises": per slot what happens to the plan. */
@Composable
internal fun ReplacedExercisesSection(
    choices: List<ReplacedSlotChoice>,
    selected: (ReplacedSlotChoice) -> ReplacementDecision,
    enabled: Boolean,
    onSelect: (ReplacedSlotChoice, ReplacementDecision) -> Unit
) {
    if (choices.isEmpty()) return
    val dims = thrymDimens
    Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
        Text(
            text = stringResource(WorkoutR.string.workout_swap_finish_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        choices.forEach { choice ->
            val replacement = choice.replacement.localizedName()
            val original = choice.original.localizedName()
            val rowTitle = stringResource(WorkoutR.string.workout_swap_finish_row, replacement, original)
            // One group per slot: the row heads its options, and each option names its row, so with
            // two replaced slots "Save as alternative" says which one it belongs to.
            Column(
                Modifier.selectableGroup().semantics { isTraversalGroup = true },
                verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
            ) {
                Text(
                    text = rowTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                choice.options.forEach { option ->
                    val isSelected = selected(choice) == option
                    val optionText = when (option) {
                        ReplacementDecision.REMEMBER_AS_ALTERNATIVE -> stringResource(WorkoutR.string.workout_swap_decision_remember)
                        ReplacementDecision.REPLACE_IN_PLAN -> stringResource(WorkoutR.string.workout_swap_decision_replace, replacement, original)
                        ReplacementDecision.KEEP_PLAN -> stringResource(WorkoutR.string.workout_swap_decision_keep)
                    }
                    val spoken = stringResource(WorkoutR.string.workout_swap_decision_cd, rowTitle, optionText)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = isSelected,
                                enabled = enabled,
                                role = Role.RadioButton,
                                onClick = { onSelect(choice, option) }
                            )
                            .semantics { contentDescription = spoken },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = isSelected, onClick = null, enabled = enabled)
                            Text(text = optionText, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
}
