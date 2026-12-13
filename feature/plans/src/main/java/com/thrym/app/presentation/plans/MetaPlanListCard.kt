package com.thrym.app.presentation.plans

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR

/** What the menu and the suggestion row of a program open. */
internal class ProgramActions(
    val onTrainingMaxes: () -> Unit,
    val onChangeWeek: () -> Unit,
    val onSuggestions: () -> Unit
)

/**
 * Meta plan card of the plans tab. The header names the next workout and toggles the list of
 * workouts; below them starts the next one. A program also shows its week and open suggestions.
 */
@Composable
internal fun MetaPlanListCard(
    item: MetaPlanListItemUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCategory: () -> Unit,
    programActions: ProgramActions,
    onStartWorkout: (MetaPlanWorkoutUi) -> Unit,
    onEditWorkout: (MetaPlanWorkoutUi) -> Unit,
    onDeleteWorkout: (MetaPlanWorkoutUi) -> Unit
) {
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.COLORED,
        semanticColor = MaterialTheme.semantic.violet,
        alpha = 0.68f
    ) {
        MetaPlanHeader(item, expanded, onToggle, onEdit, onDelete, onCategory, programActions)
        item.program?.suggestionCount?.takeIf { it > 0 }?.let { count ->
            SuggestionRow(count, programActions.onSuggestions, Modifier.testTag("meta_plan_suggestions_${item.metaPlan.id}"))
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth()) {
                item.program?.week?.let { week ->
                    Text(
                        text = pluralStringResource(
                            PlansR.plurals.training_max_week_progress, item.workouts.size, week.doneCount, item.workouts.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = thrymDimens.spacingLg).padding(bottom = thrymDimens.spacingXs)
                    )
                }
                item.workouts.forEach { workout ->
                    RowDivider()
                    MetaPlanWorkoutRow(
                        workout = workout,
                        onStart = { onStartWorkout(workout) },
                        onEdit = { onEditWorkout(workout) },
                        onDelete = { onDeleteWorkout(workout) }
                    )
                }
                RowDivider()
                MetaPlanFooter(item, onStartWorkout, onEdit)
            }
        }
    }
}

/** The way to the suggestions that were left for later after a workout. */
@Composable
private fun SuggestionRow(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dims = thrymDimens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(start = dims.spacingLg, end = dims.spacingMd, top = dims.spacingXs, bottom = dims.spacingXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dims.spacingSm)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
            contentDescription = null,
            tint = MaterialTheme.semanticText.violet,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = pluralStringResource(PlansR.plurals.training_max_open_suggestions, count, count),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = thrymDimens.spacingLg),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}

@Composable
private fun MetaPlanHeader(
    item: MetaPlanListItemUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCategory: () -> Unit,
    programActions: ProgramActions
) {
    val dims = thrymDimens
    val stateLabel = stringResource(if (expanded) R.string.common_expanded else R.string.common_collapsed)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("meta_plan_header_${item.metaPlan.id}")
            .semantics { stateDescription = stateLabel }
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(start = dims.spacingLg, end = dims.spacingMd, top = dims.spacingSm, bottom = dims.spacingSm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = dims.spacingXs),
            verticalArrangement = Arrangement.spacedBy(dims.spacing2)
        ) {
            Text(
                text = item.metaPlan.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            item.program?.week?.let { week ->
                Text(
                    text = stringResource(PlansR.string.training_max_week_of_cycle, week.week, week.weekCount, week.cycle),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.semanticText.violet
                )
            }
            Text(
                text = listOfNotNull(
                    pluralStringResource(R.plurals.meta_plans_workout_count, item.workouts.size, item.workouts.size),
                    item.nextWorkout?.let { stringResource(R.string.plan_selection_meta_continue_with, it.title) }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        MoreActionsMenu(
            name = item.metaPlan.name,
            actions = listOfNotNull(
                MenuAction(stringResource(R.string.training_max_plural), onClick = programActions.onTrainingMaxes)
                    .takeIf { item.program?.trainingMaxes?.isNotEmpty() == true },
                MenuAction(stringResource(PlansR.string.training_max_menu_change_week), onClick = programActions.onChangeWeek)
                    .takeIf { item.program?.week != null },
                MenuAction(stringResource(R.string.common_edit), onClick = onEdit),
                MenuAction(stringResource(R.string.exercises_category_label), onClick = onCategory),
                MenuAction(stringResource(R.string.common_delete), destructive = true, onClick = onDelete)
            )
        )
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaPlanWorkoutRow(
    workout: MetaPlanWorkoutUi,
    onStart: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val dims = thrymDimens
    val editLabel = stringResource(R.string.common_edit)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("meta_plan_workout_${workout.plan.id}")
            .clickable(role = Role.Button, onClickLabel = editLabel, onClick = onEdit)
            // The menu keeps the column of the one in the header, left of the arrow.
            .padding(start = dims.spacingLg, end = dims.spacingMd + 24.dp, top = dims.spacingXs, bottom = dims.spacingXs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        workout.weekState?.let {
            WeekStateIcon(it)
            Spacer(Modifier.width(dims.spacingSm))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = dims.spacingXs),
            verticalArrangement = Arrangement.spacedBy(dims.spacing2)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dims.spacingSm),
                verticalArrangement = Arrangement.spacedBy(dims.spacing2),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = workout.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (workout.isNext) NextBadge()
            }
            Text(
                text = planDetails(workout.plan.exercises.size, workout.lastDoneDaysAgo),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        MoreActionsMenu(
            name = workout.title,
            actions = listOf(
                MenuAction(stringResource(R.string.dashboard_start_workout), onClick = onStart),
                MenuAction(editLabel, onClick = onEdit),
                MenuAction(stringResource(R.string.common_delete), destructive = true, onClick = onDelete)
            )
        )
    }
}

/** Told apart by its shape as well, not only by the color. */
@Composable
private fun WeekStateIcon(state: ProgramWorkoutState) {
    val (icon, description) = when (state) {
        ProgramWorkoutState.DONE -> Icons.Default.CheckCircle to PlansR.string.training_max_workout_done_cd
        ProgramWorkoutState.SKIPPED -> Icons.Default.SkipNext to PlansR.string.training_max_workout_skipped_cd
        ProgramWorkoutState.OPEN -> Icons.Default.RadioButtonUnchecked to PlansR.string.training_max_workout_open_cd
    }
    Icon(
        imageVector = icon,
        contentDescription = stringResource(description),
        tint = if (state == ProgramWorkoutState.DONE) MaterialTheme.semanticText.success else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
private fun NextBadge() {
    Text(
        text = stringResource(R.string.meta_plans_next_badge),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.semanticText.violet,
        modifier = Modifier
            .background(MaterialTheme.semantic.violet.copy(alpha = 0.16f), RoundedCornerShape(percent = 50))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

/** Starts the next workout; a meta plan without workouts points to its editor instead. */
@Composable
private fun MetaPlanFooter(
    item: MetaPlanListItemUi,
    onStartWorkout: (MetaPlanWorkoutUi) -> Unit,
    onEdit: () -> Unit
) {
    val dims = thrymDimens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dims.spacingLg, vertical = dims.spacingMd),
        verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
    ) {
        val next = item.nextWorkout
        if (next == null) {
            Text(
                text = stringResource(R.string.meta_plans_no_workouts),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onEdit,
                modifier = Modifier.align(Alignment.End),
                colors = ThrymInteractiveColors.outlinedButton()
            ) {
                Text(stringResource(R.string.common_edit))
            }
            return@Column
        }
        val label = stringResource(R.string.meta_plans_start_workout, next.title)
        val tag = Modifier.testTag("meta_plan_start_${item.metaPlan.id}")
        if (isLiquidGlass()) {
            GlassStartPill(text = label, onClick = { onStartWorkout(next) }, modifier = tag.align(Alignment.End))
        } else {
            Button(onClick = { onStartWorkout(next) }, modifier = tag.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(dims.spacingXs))
                Text(label)
            }
        }
    }
}

internal class MenuAction(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

@Composable
private fun MoreActionsMenu(name: String, actions: List<MenuAction>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.common_more_actions_cd, name)
            )
        }
        ActionsMenu(expanded = open, onDismiss = { open = false }, actions = actions)
    }
}

/** The menu itself, for callers that open it in another way than with a button. */
@Composable
internal fun ActionsMenu(expanded: Boolean, onDismiss: () -> Unit, actions: List<MenuAction>) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = action.label,
                        color = if (action.destructive) MaterialTheme.semanticText.danger else MaterialTheme.colorScheme.onSurface
                    )
                },
                onClick = {
                    onDismiss()
                    action.onClick()
                }
            )
        }
    }
}
