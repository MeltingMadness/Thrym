package com.thrym.app.presentation.plans

import com.thrym.app.presentation.common.ThrymTopBar
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.core.designsystem.R
import com.thrym.app.presentation.trainingmax.WorkoutStartSheet
import com.thrym.feature.plans.R as PlansR
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberMetaPlanExpansion
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** Height of the floating button with its margin, minus the list's own padding and gap. */
private val FAB_CLEARANCE = 56.dp

/** The switch and the way to the templates, above the plans or meta plans. */
private const val LIST_HEADER_ITEMS = 2

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TrainingPlanListScreen(
    onCreatePlan: () -> Unit,
    onEditPlan: (Long) -> Unit,
    onStartWorkout: (sessionId: Long, planId: Long, metaPlanId: Long?) -> Unit,
    onCreateMetaPlan: () -> Unit,
    onEditMetaPlan: (Long) -> Unit,
    onOpenProgressionReview: () -> Unit,
    onOpenTemplates: () -> Unit,
    addedTemplate: AddedPlanTemplate? = null,
    onAddedTemplateShown: () -> Unit = {},
    viewModel: TrainingPlanListViewModel = koinViewModel(),
    metaPlanViewModel: MetaPlanListViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val metaState by metaPlanViewModel.uiState.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(PlansMode.PLANS) }
    val metaPlanExpansion = rememberMetaPlanExpansion()
    var deletePlanId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteMetaPlanId by rememberSaveable { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val addedMessage = addedTemplate?.let { stringResource(PlansR.string.plan_template_added, it.title) }
    val dims = thrymDimens

    // Coming back from a template: the new entry is in view, a meta plan with its workouts.
    LaunchedEffect(addedTemplate) {
        if (addedTemplate == null || addedMessage == null) return@LaunchedEffect
        val metaPlanId = addedTemplate.metaPlanId
        mode = if (metaPlanId == null) PlansMode.PLANS else PlansMode.META_PLANS
        metaPlanId?.let(metaPlanExpansion::expand)
        val position = snapshotFlow {
            if (metaPlanId == null) {
                state.plans.indexOfFirst { it.plan.id == addedTemplate.planId }
            } else {
                metaState.items.indexOfFirst { it.metaPlan.id == metaPlanId }
            }
        }.first { it >= 0 }
        listState.requestScrollToItem(LIST_HEADER_ITEMS + position)
        scope.launch { snackbarHostState.showSnackbar(addedMessage) }
        onAddedTemplateShown()
    }

    LaunchedEffect(state.error) {
        state.error?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearError()
        }
    }

    LaunchedEffect(metaState.error) {
        metaState.error?.let { message ->
            snackbarHostState.showSnackbar(message)
            metaPlanViewModel.clearError()
        }
    }

    ThrymScreenScaffold(
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(id = R.string.plans_title)) },
                actions = {
                    // Open and past progression outcomes, also when nothing is pending.
                    IconButton(onClick = onOpenProgressionReview) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = stringResource(id = R.string.plans_progression_review_cd)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            AddPlanButton(
                mode = mode,
                onFromTemplate = onOpenTemplates,
                onFromScratch = if (mode == PlansMode.PLANS) onCreatePlan else onCreateMetaPlan
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        if (state.isLoading || metaState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(dims.spacingMd),
                verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
            ) {
                item(key = "mode_switcher") {
                    PlansModeSwitcher(
                        selected = mode,
                        planCount = state.plans.size,
                        metaPlanCount = metaState.items.size,
                        onSelect = { mode = it },
                        modifier = Modifier.padding(bottom = dims.spacingXs)
                    )
                }
                item(key = "discover_templates") { DiscoverTemplatesRow(onClick = onOpenTemplates) }
                when (mode) {
                    PlansMode.PLANS -> {
                        if (state.plans.isEmpty() && state.plansInMetaPlansCount == 0) {
                            item(key = "plans_empty") {
                                PlansEmptyCard(
                                    title = stringResource(id = R.string.plans_empty_title),
                                    subtitle = stringResource(id = R.string.plans_empty_subtitle)
                                )
                            }
                        }
                        items(state.plans, key = { it.plan.id }) { item ->
                            SwipeToDeletePlanCard(
                                item = item,
                                onStart = {
                                    viewModel.startPlanWorkout(item.plan) { sessionId, planId ->
                                        onStartWorkout(sessionId, planId, null)
                                    }
                                },
                                onClick = { onEditPlan(item.plan.id) },
                                onDelete = { deletePlanId = item.plan.id }
                            )
                        }
                        if (state.plansInMetaPlansCount > 0) {
                            item(key = "plans_in_meta_plans") {
                                PlansInMetaPlansRow(
                                    count = state.plansInMetaPlansCount,
                                    onClick = {
                                        mode = PlansMode.META_PLANS
                                        // Both lists share the scroll position, and this row sits at the end.
                                        listState.requestScrollToItem(0)
                                    }
                                )
                            }
                        }
                    }

                    PlansMode.META_PLANS -> if (metaState.items.isEmpty()) {
                        item(key = "meta_empty") {
                            PlansEmptyCard(
                                title = stringResource(id = R.string.meta_plans_empty_title),
                                subtitle = stringResource(id = R.string.meta_plans_empty_subtitle)
                            ) {
                                MetaPlansEmptyActions(onOpenTemplates = onOpenTemplates, onCreateMetaPlan = onCreateMetaPlan)
                            }
                        }
                    } else {
                        items(metaState.items, key = { "meta_${it.metaPlan.id}" }) { item ->
                            MetaPlanListCard(
                                item = item,
                                expanded = metaPlanExpansion.isExpanded(item.metaPlan.id, metaState.items.size),
                                onToggle = { metaPlanExpansion.toggle(item.metaPlan.id, metaState.items.size) },
                                onEdit = { onEditMetaPlan(item.metaPlan.id) },
                                onDelete = { deleteMetaPlanId = item.metaPlan.id },
                                programActions = ProgramActions(
                                    onTrainingMaxes = { metaPlanViewModel.programs.openTrainingMaxes(item.metaPlan.id) },
                                    onChangeWeek = { metaPlanViewModel.programs.openChangeWeek(item.metaPlan.id) },
                                    onSuggestions = {
                                        metaPlanViewModel.programs.openSuggestions(item.metaPlan.id, item.workouts.map { it.plan })
                                    }
                                ),
                                onStartWorkout = { workout ->
                                    metaPlanViewModel.startWorkout(item.metaPlan.id, workout.plan) { sessionId, planId, metaPlanId ->
                                        onStartWorkout(sessionId, planId, metaPlanId)
                                    }
                                },
                                onEditWorkout = { workout -> onEditPlan(workout.plan.id) },
                                onDeleteWorkout = { workout -> deletePlanId = workout.plan.id }
                            )
                        }
                    }
                }
                // The floating button must not cover the last card's menu or start button.
                item(key = "fab_clearance") { Spacer(modifier = Modifier.height(FAB_CLEARANCE)) }
            }
        }

        // The workout knows its meta plan itself, also one it was only assigned to at the start.
        WorkoutStartSheet(viewModel.workoutStart) { sessionId, planId -> onStartWorkout(sessionId, planId, null) }
        WorkoutStartSheet(metaPlanViewModel.workoutStart) { sessionId, planId -> onStartWorkout(sessionId, planId, null) }

        MetaPlanProgramSheets(metaPlanViewModel.programs, metaState.items)

        deletePlanId?.let { id ->
            val plan = state.plans.firstOrNull { it.plan.id == id }?.plan
                ?: metaState.items.firstNotNullOfOrNull { item -> item.workouts.firstOrNull { it.plan.id == id }?.plan }
            if (plan != null) {
                DeletePlanDialog(
                    planName = plan.name,
                    metaPlanNames = metaState.items
                        .filter { item -> item.workouts.any { it.plan.id == id } }
                        .map { it.metaPlan.name },
                    onConfirm = {
                        viewModel.deletePlan(id)
                        deletePlanId = null
                    },
                    onDismiss = { deletePlanId = null }
                )
            }
        }

        deleteMetaPlanId?.let { id ->
            metaState.items.firstOrNull { it.metaPlan.id == id }?.let { item ->
                DeleteMetaPlanDialog(
                    item = item,
                    onConfirm = { deletePlans ->
                        metaPlanViewModel.deleteMetaPlan(id, deletePlans)
                        deleteMetaPlanId = null
                    },
                    onDismiss = { deleteMetaPlanId = null }
                )
            }
        }
    }
}

/** Quiet last row of the plan list: the plans listed with their meta plan, and the way there. */
@Composable
private fun PlansInMetaPlansRow(count: Int, onClick: () -> Unit) {
    val dims = thrymDimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plans_in_meta_plans")
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = dims.spacingLg, vertical = dims.spacingSm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = pluralStringResource(R.plurals.plans_in_meta_plans, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun PlansEmptyCard(title: String, subtitle: String, actions: (@Composable () -> Unit)? = null) {
    val dims = thrymDimens
    ThrymSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = dims.spacingLg),
        tone = ThrymSurfaceTone.ELEVATED
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dims.spacingLg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(dims.spacingXs))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actions != null) {
                Spacer(modifier = Modifier.height(dims.spacingMd))
                actions()
            }
        }
    }
}

/** Next to each other where the labels fit, otherwise below each other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaPlansEmptyActions(onOpenTemplates: () -> Unit, onCreateMetaPlan: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm, Alignment.CenterHorizontally)) {
        Button(onClick = onOpenTemplates) {
            Text(stringResource(PlansR.string.plan_template_discover_title), textAlign = TextAlign.Center)
        }
        OutlinedButton(onClick = onCreateMetaPlan, colors = ThrymInteractiveColors.outlinedButton()) {
            Text(stringResource(PlansR.string.plan_template_menu_build_yourself), textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDeletePlanCard(
    item: PlanListItem,
    onStart: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            val progress = dismissState.progress
            if (dismissState.targetValue == SwipeToDismissBoxValue.Settled && dismissState.currentValue == SwipeToDismissBoxValue.Settled) {
                Box(modifier = Modifier.fillMaxSize())
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = progress), shape = MaterialTheme.shapes.large)
                        .padding(end = thrymDimens.spacingLg),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(id = R.string.common_delete),
                        tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = progress)
                    )
                }
            }
        }
    ) {
        PlanCard(item = item, onStart = onStart, onClick = onClick, onLongClick = onDelete)
    }
}

/** "6 exercises · last trained yesterday", for a plan and for a workout of a meta plan. */
@Composable
internal fun planDetails(exerciseCount: Int, lastDoneDaysAgo: Long?): String = listOf(
    pluralStringResource(R.plurals.plans_exercise_count, exerciseCount, exerciseCount),
    when (lastDoneDaysAgo) {
        null -> stringResource(R.string.dashboard_hero_last_done_never)
        0L -> stringResource(R.string.dashboard_hero_last_done_today)
        1L -> stringResource(R.string.dashboard_hero_last_done_yesterday)
        else -> pluralStringResource(R.plurals.dashboard_hero_last_done_days, lastDoneDaysAgo.toInt(), lastDoneDaysAgo.toInt())
    }
).joinToString(" · ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlanCard(
    item: PlanListItem,
    onStart: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val dims = thrymDimens
    val glass = isLiquidGlass()

    ThrymSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        tone = ThrymSurfaceTone.ELEVATED
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (glass) dims.spacingLg else dims.spacingMd)
        ) {
            Text(
                text = item.plan.name,
                style = if (glass) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = if (glass) FontWeight.ExtraBold else FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = planDetails(item.plan.exercises.size, item.lastDoneDaysAgo),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (item.exercises.isNotEmpty()) {
                val unknownExercise = stringResource(PlansR.string.plan_unknown_exercise)
                Spacer(modifier = Modifier.height(dims.spacingSm))
                Text(
                    text = item.exercises.map { it?.localizedName() ?: unknownExercise }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(dims.spacingSm))
            if (glass) {
                GlassStartPill(
                    text = stringResource(id = R.string.dashboard_start_workout),
                    onClick = onStart,
                    modifier = Modifier.align(Alignment.End)
                )
            } else FilledTonalButton(
                onClick = onStart,
                modifier = Modifier.align(Alignment.End)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(dims.spacingXs))
                Text(text = stringResource(id = R.string.dashboard_start_workout))
            }
        }
    }
}
