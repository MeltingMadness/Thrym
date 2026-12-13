package com.thrym.app.presentation.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.thrym.core.designsystem.R
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.rememberMetaPlanExpansion
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.shared.plans.MetaPlanNames

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanSelectionSheet(
    plans: List<DashboardPlanStatus>,
    metaPlanOptions: List<DashboardMetaPlanOption>,
    skippingMetaPlanId: Long?,
    onDismiss: () -> Unit,
    onPlanSelected: (TrainingPlan) -> Unit,
    onMetaPlanSelected: (metaPlanId: Long, planId: Long) -> Unit,
    onSkipMetaPlan: (Long) -> Unit,
    onFreeWorkoutSelected: () -> Unit
) {
    val dims = thrymDimens
    val expansion = rememberMetaPlanExpansion()
    // Fully expanded: the partial height cut off "Freies Training" at the bottom.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = dims.spacingMd)
        ) {
            Text(
                text = stringResource(id = R.string.plan_selection_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = dims.spacingMd, vertical = dims.spacingXs)
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = dims.spacingMd, vertical = dims.spacingXs),
                verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
            ) {
                item(key = "meta_header") {
                    Text(
                        text = stringResource(id = R.string.plan_selection_meta_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = dims.spacingMd, vertical = dims.spacingXs)
                    )
                }

                if (metaPlanOptions.isEmpty()) {
                    item(key = "meta_empty") {
                        ThrymSurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            tone = ThrymSurfaceTone.MUTED
                        ) {
                            ListItem(
                                headlineContent = { Text(stringResource(id = R.string.plan_selection_meta_empty)) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                            )
                        }
                    }
                } else {
                    items(metaPlanOptions, key = { "meta-${it.metaPlanId}" }) { option ->
                        MetaPlanOptionCard(
                            option = option,
                            enabled = skippingMetaPlanId != option.metaPlanId,
                            expanded = expansion.isExpanded(option.metaPlanId, metaPlanOptions.size),
                            onToggle = { expansion.toggle(option.metaPlanId, metaPlanOptions.size) },
                            onStart = { planId -> onMetaPlanSelected(option.metaPlanId, planId) },
                            onSkip = { onSkipMetaPlan(option.metaPlanId) }
                        )
                    }
                }

                item(key = "meta_plan_divider") {
                    HorizontalDivider(modifier = Modifier.padding(vertical = dims.spacingXs))
                }

                items(plans, key = { "plan-${it.plan.id}" }) { plan ->
                    val lastDoneDaysAgo = plan.lastDoneDaysAgo
                    ThrymSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlanSelected(plan.plan) }
                            .semantics { role = Role.Button },
                        tone = ThrymSurfaceTone.ELEVATED
                    ) {
                        ListItem(
                            headlineContent = { Text(plan.plan.name) },
                            supportingContent = {
                                Text(
                                    text = lastDoneLabel(lastDoneDaysAgo),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingContent = {
                                Icon(
                                    Icons.AutoMirrored.Filled.Assignment,
                                    contentDescription = plan.plan.name
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }

                if (plans.isNotEmpty()) {
                    item(key = "normal_plan_divider") {
                        HorizontalDivider(modifier = Modifier.padding(vertical = dims.spacingXs))
                    }
                }

                item(key = "free_workout") {
                    ThrymSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onFreeWorkoutSelected() }
                            .semantics { role = Role.Button },
                        tone = ThrymSurfaceTone.ELEVATED
                    ) {
                        ListItem(
                            headlineContent = { Text(stringResource(id = R.string.plan_selection_free_workout)) },
                            supportingContent = { Text(stringResource(id = R.string.plan_selection_free_workout_subtitle)) },
                            leadingContent = {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = stringResource(id = R.string.plan_selection_free_workout),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}

/**
 * One meta plan: a tap on the top starts the next workout. Below it "Skip" and the arrow for the
 * other workouts, each of which starts with a tap and still counts for the rotation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaPlanOptionCard(
    option: DashboardMetaPlanOption,
    enabled: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onStart: (planId: Long) -> Unit,
    onSkip: () -> Unit
) {
    val dims = thrymDimens
    val next = option.rotationPlans.firstOrNull()
    val others = option.rotationPlans.drop(1)
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        ListItem(
            modifier = if (next == null) {
                Modifier
            } else {
                Modifier
                    .testTag("meta_option_${option.metaPlanId}")
                    .clickable(enabled = enabled, role = Role.Button) { onStart(next.plan.id) }
            },
            headlineContent = { Text(option.metaPlanName) },
            supportingContent = {
                if (next == null) {
                    Text(stringResource(id = R.string.meta_plans_no_workouts))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
                        Text(
                            text = stringResource(
                                id = R.string.plan_selection_meta_continue_with,
                                MetaPlanNames.subPlanTitle(next.plan.name, option.metaPlanName)
                            )
                        )
                        Text(text = lastDoneLabel(next.lastDoneDaysAgo), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            leadingContent = {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
        if (next == null) return@ThrymSurfaceCard

        // Wraps instead of squeezing the labels on a small display or with a large font. The arrow
        // comes second, so that it stays next to the rows it opens.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dims.spacingXs),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = onSkip,
                enabled = option.canSkip && enabled,
                colors = ThrymInteractiveColors.textButton()
            ) {
                Text(stringResource(id = R.string.plan_selection_meta_skip))
            }
            if (others.isNotEmpty()) {
                val stateLabel = stringResource(if (expanded) R.string.common_expanded else R.string.common_collapsed)
                Row(
                    modifier = Modifier
                        .testTag("meta_option_toggle_${option.metaPlanId}")
                        .clip(MaterialTheme.shapes.medium)
                        .semantics { stateDescription = stateLabel }
                        .clickable(role = Role.Button, onClick = onToggle)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = dims.spacingMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)
                ) {
                    Text(
                        text = pluralStringResource(id = R.plurals.meta_plans_other_workouts, others.size, others.size),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                }
            }
        }

        if (expanded) {
            others.forEach { workout ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("meta_option_workout_${workout.plan.id}")
                        .clickable(enabled = enabled, role = Role.Button) { onStart(workout.plan.id) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = dims.spacingLg, vertical = dims.spacingSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dims.spacingSm)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = MetaPlanNames.subPlanTitle(workout.plan.name, option.metaPlanName),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = lastDoneLabel(workout.lastDoneDaysAgo),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun lastDoneLabel(daysAgo: Long?): String {
    return when (daysAgo) {
        null -> stringResource(id = R.string.plan_selection_meta_last_done_never)
        0L -> stringResource(id = R.string.plan_selection_meta_last_done_today)
        1L -> stringResource(id = R.string.plan_selection_meta_last_done_yesterday)
        else -> pluralStringResource(
            id = R.plurals.plan_selection_meta_last_done_days_ago,
            count = daysAgo.toInt(),
            daysAgo.toInt()
        )
    }
}
