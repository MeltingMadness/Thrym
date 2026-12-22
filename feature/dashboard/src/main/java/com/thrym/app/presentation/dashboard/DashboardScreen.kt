package com.thrym.app.presentation.dashboard

import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.thrym.app.presentation.common.rememberBackupFolderPicker
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.setLoadText
import com.thrym.app.presentation.common.weekFooterText
import com.thrym.app.presentation.common.weekProgressDescription
import com.thrym.app.presentation.common.weekProgressText
import com.thrym.shared.plans.MetaPlanNames
import com.thrym.shared.recognition.WeeklyGoalStatus
import com.thrym.feature.dashboard.R as UxR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.AthleticHero
import com.thrym.app.presentation.theme.AthleticNumber
import com.thrym.app.presentation.theme.AthleticLabel
import com.thrym.app.presentation.common.DashboardSkeleton
import com.thrym.app.presentation.common.DayCheckEffect
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import com.thrym.core.designsystem.R
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.thrymMotion
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.staggeredEntrance
import com.thrym.app.presentation.common.WeeklyMuscleVolumeCard
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.cardio.withCardioTarget
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberDateTimeFormatter
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.app.presentation.trainingmax.WorkoutStartSheet
import com.thrym.feature.dashboard.R as DashboardR
import org.koin.androidx.compose.koinViewModel

/** Test tag of the level card, which UI tests tap to open the achievements. */
private const val LEVEL_CARD_TAG = "dashboard_level_card"
private const val LIST_TAG = "dashboard_list"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onStartWorkout: (Long, Long?, Long?) -> Unit,
    onContinueWorkout: (Long, Long?, Long?) -> Unit,
    onOpenProgressionReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAchievements: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenBackupSettings: () -> Unit,
    viewModel: DashboardViewModel = koinViewModel(),
    folderBackupViewModel: FolderBackupCardViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val folderBackupNotice by folderBackupViewModel.notice.collectAsStateWithLifecycle()
    val chooseBackupFolder = rememberBackupFolderPicker(
        // The settings show the chosen folder and whether the first backup worked.
        onPicked = { folder ->
            folderBackupViewModel.chooseFolder(folder)
            onOpenBackupSettings()
        },
        onUnavailable = onOpenBackupSettings
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val dims = thrymDimens
    val liquidGlass = isLiquidGlass()

    // The greeting follows the hour like the rest follows the day.
    var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
    DayCheckEffect {
        viewModel.refreshCheckInDay()
        hour = LocalTime.now().hour
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    ThrymScreenScaffold(
        topBar = {
            // Liquid Glass shows date, greeting and settings in the list header instead.
            if (!liquidGlass) TopAppBar(
                title = { Text(stringResource(id = R.string.app_name)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                ),
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(id = R.string.settings_title)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (state.isLoading) {
            DashboardSkeleton(modifier = Modifier.padding(padding))
            return@ThrymScreenScaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag(LIST_TAG),
            contentPadding = PaddingValues(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingMd)
        ) {
            item {
                if (liquidGlass) {
                    GlassGreetingHeader(
                        greeting = stringResource(id = greetingRes(hour)),
                        today = state.checkIn.today ?: LocalDate.now(),
                        onOpenSettings = onOpenSettings
                    )
                } else {
                    GreetingHeader(hour)
                }
            }

            item {
                val isFirstTimeUser = state.lastWorkout == null && state.recentRecords.isEmpty()
                val recommended = recommendedPlan(state.metaPlanOptions, state.trainingPlans)
                val strings = rememberUiStrings()
                val previewExercises = recommended?.plan?.exercises
                    ?.mapNotNull { planned ->
                        val exercise = state.planExercises[planned.exerciseId]
                        planned.exerciseName.ifBlank { exercise?.localizedName().orEmpty() }.takeIf { it.isNotBlank() }
                            ?.let { strings.withCardioTarget(it, planned, exercise, state.unitSystem) }
                    }
                    ?.take(4) ?: emptyList()

                val startRecommended = {
                    // Start the suggested plan directly; without one, offer the choice.
                    when {
                        recommended == null -> viewModel.showPlanSelectionSheet()
                        recommended.metaPlan != null ->
                            viewModel.startNewWorkoutWithMetaPlan(recommended.metaPlan.metaPlanId, onSessionCreated = onStartWorkout)
                        else -> viewModel.startNewWorkoutWithPlan(recommended.plan) { sessionId, planId ->
                            onStartWorkout(sessionId, planId, null)
                        }
                    }
                }
                val continueActive = {
                    state.activeSession?.let { session ->
                        onContinueWorkout(session.id, session.planId, session.metaPlanId)
                    }
                    Unit
                }

                if (liquidGlass) {
                    GlassCommandCenterCard(
                        hasActiveSession = state.activeSession != null,
                        activeSessionName = state.activeSession?.name,
                        recommended = recommended,
                        unitSystem = state.unitSystem,
                        planExercises = state.planExercises,
                        onStartWorkout = startRecommended,
                        onChoosePlan = { viewModel.showPlanSelectionSheet() },
                        onFreeWorkout = { viewModel.startNewWorkout { sessionId, planId -> onStartWorkout(sessionId, planId, null) } },
                        onSkipPlan = { viewModel.skipCurrentMetaSubPlan(it) },
                        skippingMetaPlanId = state.skippingMetaPlanId,
                        onContinueWorkout = continueActive
                    )
                } else {
                    CommandCenterCard(
                        hasActiveSession = state.activeSession != null,
                        isFirstTimeUser = isFirstTimeUser,
                        recommended = recommended,
                        previewExercises = previewExercises,
                        onStartWorkout = startRecommended,
                        onChoosePlan = { viewModel.showPlanSelectionSheet() },
                        onFreeWorkout = { viewModel.startNewWorkout { sessionId, planId -> onStartWorkout(sessionId, planId, null) } },
                        onSkipPlan = { viewModel.skipCurrentMetaSubPlan(it) },
                        skippingMetaPlanId = state.skippingMetaPlanId,
                        onContinueWorkout = continueActive
                    )
                }
            }

            if (state.lastWorkout == null && state.recentRecords.isEmpty()) {
                item { OnboardingCard() }
            }

            // Always below the running workout.
            folderBackupNotice?.let { notice ->
                item(key = "folder_backup") {
                    FolderBackupCard(
                        notice = notice,
                        onChooseFolder = chooseBackupFolder,
                        onDismissHint = folderBackupViewModel::dismissHint,
                        onOpenBackupSettings = onOpenBackupSettings
                    )
                }
            }

            val deloadSuggested = state.trainingTrend.assessment?.trainingTrend?.deloadSuggested == true
            val rows = dashboardOpenItems(
                pendingProgressions = state.pendingProgressionCount,
                hasDeload = deloadSuggested || state.deloadMode != null,
                hasComeback = state.pauseDays != null && state.deloadMode == null && state.activeSession == null
            )
            if (rows.isNotEmpty()) {
                item(key = "open") {
                    DashboardOpenCard(
                        rows = rows,
                        state = state,
                        onProgression = onOpenProgressionReview,
                        onActivateDeload = viewModel::activateDeloadMode,
                        onDeactivateDeload = viewModel::deactivateDeloadMode
                    )
                }
            }
            item(key = "week_strip") {
                GlassWeekStrip(
                    days = state.weekDays,
                    workoutsThisWeek = state.workoutsThisWeek,
                    volumeKg = state.volumeThisWeekKg,
                    cardio = state.cardioThisWeek,
                    unitSystem = state.unitSystem,
                    weeklyGoal = state.weeklyGoal
                )
            }
            item(key = "today") {
                TodayCard(
                    checkIn = state.checkIn,
                    notice = state.checkInNotice,
                    assessment = state.trainingTrend.assessment,
                    onStartEdit = viewModel::startCheckInEdit,
                    onCancelEdit = viewModel::cancelCheckInEdit,
                    onSleepChange = viewModel::updateCheckInSleepQuality,
                    onEnergyChange = viewModel::updateCheckInEnergy,
                    onStressChange = viewModel::updateCheckInStress,
                    onSorenessChange = viewModel::updateCheckInSoreness,
                    onSave = viewModel::saveCheckIn,
                    onDelete = viewModel::deleteCheckIn,
                    onDismissNotice = viewModel::dismissCheckInNotice
                )
            }
            state.level?.let { level ->
                item(key = "level_ring") {
                    LevelCard(level = level, onClick = onOpenAchievements,
                        modifier = Modifier.fillMaxWidth().testTag(LEVEL_CARD_TAG))
                }
            }
            item(key = "statistics") { StatisticsLink(onClick = onOpenStatistics) }

            item {
                Spacer(modifier = Modifier.height(dims.spacingXl))
            }
        }

        // The workout knows its meta plan itself, also one it was only assigned to at the start.
        WorkoutStartSheet(viewModel.workoutStart) { sessionId, planId -> onStartWorkout(sessionId, planId, null) }

        if (state.showPlanSelectionSheet) {
            PlanSelectionSheet(
                plans = freePlans(state.metaPlanOptions, state.trainingPlans),
                metaPlanOptions = state.metaPlanOptions,
                skippingMetaPlanId = state.skippingMetaPlanId,
                onDismiss = viewModel::dismissPlanSelectionSheet,
                onPlanSelected = { plan -> 
                    viewModel.dismissPlanSelectionSheet()
                    viewModel.startNewWorkoutWithPlan(plan) { sessionId, planId ->
                        onStartWorkout(sessionId, planId, null)
                    }
                },
                onMetaPlanSelected = { metaPlanId, planId ->
                    viewModel.dismissPlanSelectionSheet()
                    viewModel.startNewWorkoutWithMetaPlan(metaPlanId, planId, onStartWorkout)
                },
                onSkipMetaPlan = viewModel::skipCurrentMetaSubPlan,
                onFreeWorkoutSelected = { 
                    viewModel.dismissPlanSelectionSheet()
                    viewModel.startNewWorkout { sessionId, planId ->
                        onStartWorkout(sessionId, planId, null)
                    }
                }
            )
        }
    }
}

/**
 * Deload-Karte.
 *
 * Die automatische Empfehlung stammt ausschließlich aus dem neuen
 * Trainingstrend; die frühere Ermüdungs-Heuristik wird hier nicht mehr gezeigt,
 * damit keine widersprüchlichen Zahlen nebeneinander stehen. Ein bereits aktiv
 * gewählter Modus bleibt unabhängig davon bedienbar und jederzeit beendbar.
 */
@Composable
internal fun DeloadCard(
    activeMode: DeloadMode?,
    isUpdating: Boolean,
    onActivate: (DeloadMode) -> Unit,
    onDeactivate: () -> Unit
) {
    val dims = thrymDimens

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.COLORED,
        semanticColor = MaterialTheme.semantic.warning
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
        ) {
            Text(
                text = stringResource(
                    id = if (activeMode != null) {
                        DashboardR.string.dashboard_audit_deload_title_active
                    } else {
                        DashboardR.string.dashboard_audit_deload_title_recommended
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (activeMode == null) {
                Text(
                    text = stringResource(DashboardR.string.dashboard_trend_deload_suggested),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = stringResource(
                        id = when (activeMode) {
                            DeloadMode.HALVE_SET_VOLUME -> R.string.deload_active_hint_volume
                            DeloadMode.REDUCE_INTENSITY_BY_15_PERCENT -> R.string.deload_active_hint_intensity
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = dims.spacingXs),
                horizontalArrangement = Arrangement.spacedBy(dims.spacingSm),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                if (activeMode == null) {
                    Button(
                        onClick = { onActivate(DeloadMode.HALVE_SET_VOLUME) },
                        modifier = Modifier.weight(1f),
                        enabled = !isUpdating
                    ) {
                        Text(stringResource(id = R.string.deload_mode_halve_volume))
                    }
                    TextButton(
                        onClick = { onActivate(DeloadMode.REDUCE_INTENSITY_BY_15_PERCENT) },
                        modifier = Modifier.weight(1f),
                        enabled = !isUpdating,
                        colors = ThrymInteractiveColors.textButton()
                    ) {
                        Text(stringResource(id = R.string.deload_mode_reduce_intensity))
                    }
                } else {
                    Text(
                        text = stringResource(id = R.string.deload_mode_active),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.semanticText.success
                    )
                    TextButton(onClick = onDeactivate, enabled = !isUpdating, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(id = R.string.deload_mode_end))
                    }
                }
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
        }
    }
}

private fun greetingRes(hour: Int): Int = when (hour) {
    in 5..11 -> R.string.dashboard_greeting_morning
    in 12..17 -> R.string.dashboard_greeting_day
    in 18..21 -> R.string.dashboard_greeting_evening
    else -> R.string.dashboard_greeting_late
}

@Composable
private fun GreetingHeader(hour: Int) {
    Column(modifier = Modifier.padding(bottom = 4.dp)) {
        Text(
            text = stringResource(UxR.string.dashboard_welcome_back),
            style = AthleticLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(id = greetingRes(hour)),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun CommandCenterCard(
    hasActiveSession: Boolean,
    isFirstTimeUser: Boolean,
    recommended: DashboardRecommendedPlan? = null,
    previewExercises: List<PlannedSetsLine> = emptyList(),
    onStartWorkout: () -> Unit,
    onChoosePlan: () -> Unit,
    onFreeWorkout: () -> Unit,
    onSkipPlan: (Long) -> Unit,
    skippingMetaPlanId: Long?,
    onContinueWorkout: () -> Unit
) {
    val dims = thrymDimens
    val motion = thrymMotion

    val scale = if (isFirstTimeUser && !hasActiveSession && !motion.reduced) {
        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        )
        animatedScale
    } else {
        1f
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // The subtitle names the meta-plan: "Herbstblock · Tag 1: Beine" → "Tag 1: Beine".
            val recommendedPlanName = recommended?.let {
                MetaPlanNames.subPlanTitle(it.plan.name, it.metaPlan?.metaPlanName)
            }
            val heroTag = if (hasActiveSession) {
                stringResource(id = R.string.dashboard_hero_active_tag)
            } else {
                stringResource(id = R.string.dashboard_hero_tag)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                modifier = Modifier.weight(1f),
                text = heroTag.uppercase(),
                style = AthleticLabel,
                color = MaterialTheme.accentText,
                fontWeight = FontWeight.ExtraBold
            )
            SkipPlanMenu(recommended?.metaPlan?.takeIf { !hasActiveSession && it.canSkip }, skippingMetaPlanId, onSkipPlan)
            }

            val heroTitle = if (hasActiveSession) {
                stringResource(id = R.string.dashboard_command_title)
            } else if (recommendedPlanName != null) {
                recommendedPlanName
            } else {
                stringResource(id = R.string.dashboard_command_title)
            }

            Text(
                text = heroTitle,
                style = AthleticHero,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Black,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            val heroSubtitle = if (hasActiveSession) {
                stringResource(id = R.string.dashboard_command_subtitle_active)
            } else if (recommended != null) {
                val exerciseCount = recommended.plan.exercises.size
                val lastDone = when (val days = recommended.lastDoneDaysAgo) {
                    null -> stringResource(R.string.dashboard_hero_last_done_never)
                    0L -> stringResource(R.string.dashboard_hero_last_done_today)
                    1L -> stringResource(R.string.dashboard_hero_last_done_yesterday)
                    else -> pluralStringResource(R.plurals.dashboard_hero_last_done_days, days.toInt(), days.toInt())
                }
                listOfNotNull(
                    recommended.metaPlan?.let { stringResource(R.string.dashboard_hero_from_meta, it.metaPlanName) },
                    pluralStringResource(R.plurals.plans_exercise_count, exerciseCount, exerciseCount),
                    lastDone
                ).joinToString(" · ")
            } else {
                stringResource(id = R.string.dashboard_command_subtitle_idle)
            }

            Text(
                text = heroSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (previewExercises.isNotEmpty() && !hasActiveSession) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                ) {
                    previewExercises.forEach { exercise ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        ) {
                            Text(
                                text = exercise.text,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .semantics { contentDescription = exercise.description }
                            )
                        }
                    }
                }
            }

            val buttonAction = if (hasActiveSession) onContinueWorkout else onStartWorkout
            Button(
                onClick = buttonAction,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .scale(scale)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hasActiveSession) {
                        stringResource(id = R.string.dashboard_hero_continue)
                    } else {
                        stringResource(id = R.string.dashboard_hero_start)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (!hasActiveSession) {
                CommandSecondaryActions(recommended != null, onChoosePlan, onFreeWorkout)
            }
        }
    }
}


@Composable
internal fun RecordCard(
    exerciseName: String,
    recordType: String,
    recordValue: String,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens

    ThrymSurfaceCard(
        modifier = modifier
            .width(140.dp)
            .heightIn(min = 120.dp),
        tone = ThrymSurfaceTone.COLORED,
        semanticColor = MaterialTheme.semantic.warning
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dims.spacingSm),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = exerciseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = recordType,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = recordValue,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.semanticText.warning
            )
        }
    }
}

@Composable
internal fun LastWorkoutCard(
    dateTime: String,
    durationMin: Int,
    exerciseCount: Int
) {
    val dims = thrymDimens

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.ACCENT
    ) {
        Column(modifier = Modifier.padding(dims.spacingSm)) {
            Text(
                text = dateTime,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = pluralStringResource(
                    id = R.plurals.dashboard_last_workout_meta,
                    count = exerciseCount,
                    durationMin,
                    exerciseCount
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold
    )
}

/** Record value in the user's unit (kg or lb), formatted like the statistics screen. */
@Composable
internal fun formatRecordValue(type: RecordType, value: Double, unitSystem: UnitSystem): String {
    return when (type) {
        // 0 kg or less is the best weight of an assisted exercise.
        RecordType.MAX_WEIGHT -> if (value <= 0.0) {
            setLoadText(value, unitSystem, addedLoad = false)
        } else {
            WeightFormatting.formatWeight(value, unitSystem)
        }
        RecordType.MAX_E1RM -> WeightFormatting.formatWeight(value, unitSystem)
        RecordType.MAX_REPS -> pluralStringResource(id = R.plurals.common_record_reps, count = value.toInt(), value.toInt())
        RecordType.MAX_VOLUME -> WeightFormatting.formatVolume(value, unitSystem)
    }
}

@Composable
private fun OnboardingCard() {
    val dims = thrymDimens

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = ThrymSurfaceTone.ACCENT
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dims.spacingLg),
            verticalArrangement = Arrangement.spacedBy(dims.spacingMd)
        ) {
            Text(
                text = stringResource(id = R.string.dashboard_onboarding_title, stringResource(id = R.string.app_name)),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(id = R.string.dashboard_onboarding_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

