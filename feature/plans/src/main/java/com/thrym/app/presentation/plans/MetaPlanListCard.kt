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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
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

/**
 * Meta plan card of the plans tab. The header names the next workout and toggles the list of
 * workouts; below them starts the next one.
 */
@Composable
internal fun MetaPlanListCard(
    item: MetaPlanListItemUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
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
        MetaPlanHeader(item, expanded, onToggle, onEdit, onDelete)
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth()) {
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
    onDelete: () -> Unit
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
            actions = listOf(
                MenuAction(stringResource(R.string.common_edit), onClick = onEdit),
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

private class MenuAction(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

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
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.label,
                            color = if (action.destructive) MaterialTheme.semanticText.danger else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        open = false
                        action.onClick()
                    }
                )
            }
        }
    }
}
