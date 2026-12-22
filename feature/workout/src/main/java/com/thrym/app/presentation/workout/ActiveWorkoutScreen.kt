package com.thrym.app.presentation.workout

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.rememberCoroutineScope
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.feature.workout.R as WorkoutR
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.abs
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.core.designsystem.R
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.domain.model.AppPreferences
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.WorkoutLoggingStyle
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.LoadingScreen
import com.thrym.shared.readinessdata.SetIntention
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.spring
import com.thrym.app.presentation.cardio.cardioLine
import com.thrym.app.presentation.cardio.cardioSummary
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.app.presentation.common.RestTimer
import com.thrym.app.presentation.common.WorkoutTimer
import com.thrym.app.presentation.common.ExerciseForm
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.HapticFeedbackHelper
import com.thrym.app.presentation.common.rememberHapticFeedback
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.thrymMotion
import com.thrym.shared.workout.SessionOrderMove
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import com.thrym.app.presentation.workout.lockscreen.ReportWorkoutScreenVisibility
import com.thrym.app.presentation.workout.lockscreen.RequestRestTimerNotificationPermission

/** Screen position of a moved block: its list item [offset] when it sat at [fromIndex]. */
private data class MoveAnchor(val key: String, val fromIndex: Int, val offset: Int)

@Composable
private fun RestDockRow.glassPauseInfo(exercises: List<ExerciseWithSets>, simpleView: Boolean): GlassPauseInfo {
    val exercise = exercises.find { it.key == exerciseKey }
    return GlassPauseInfo(
        timer = timer,
        exerciseName = exercise?.cardName().orEmpty(),
        nextSetNumber = exercise?.nextSetNumber(simpleView) ?: 1
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun ActiveWorkoutScreen(
    onWorkoutFinished: () -> Unit,
    onProgressionReview: (Long) -> Unit,
    onWorkoutDetails: (Long) -> Unit = {},
    onPlanEditor: (Long) -> Unit = {},
    viewModel: ActiveWorkoutViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val appPreferencesRepository: AppPreferencesRepository = koinInject()
    val loadedPreferences by appPreferencesRepository.preferences.collectAsStateWithLifecycle<AppPreferences?>(
        initialValue = null
    )
    val preferences = loadedPreferences ?: AppPreferences()
    // "Einfach" in the settings: only sets, weight and reps, see SimpleExerciseCard.
    val simpleView = preferences.workoutLoggingStyle == WorkoutLoggingStyle.SIMPLE
    val simpleTapGuard = remember { LogTapGuard() }
    val setEntries = rememberSaveable(saver = SetEntries.Saver) { SetEntries() }
    val cardioEntries = rememberSaveable(saver = CardioEntries.Saver) { CardioEntries() }
    RequestRestTimerNotificationPermission(
        restRunning = state.restTimers.isNotEmpty(),
        lockScreenEnabled = preferences.lockScreenRestTimerEnabled,
        onAnswered = viewModel::refreshLockScreenRest
    )
    ReportWorkoutScreenVisibility(onVisibleChange = viewModel::setWorkoutScreenVisible)
    val snackbarHostState = remember { SnackbarHostState() }
    // The undo message appears at the top, so it never covers the log button below. A record
    // has no message: its set row gets a marker, see SessionSetBadges.
    val undoSnackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val uiStrings by rememberUpdatedState(rememberUiStrings())
    val dims = thrymDimens
    val haptic = rememberHapticFeedback()
    val view = LocalView.current
    // One instance that moves into the Liquid Glass pause while it is open, so the hosts keep
    // their messages and timers.
    val topNotices = remember {
        movableContentOf { modifier: Modifier ->
            WorkoutTopNotices(undoSnackbarHostState, modifier)
        }
    }
    val activeSession = (state.sessionPhase as? ActiveWorkoutSessionPhase.Active)?.session
    val liquidGlass = isLiquidGlass()
    var pauseOpen by rememberSaveable { mutableStateOf(false) }
    var pauseRowKey by rememberSaveable { mutableStateOf<String?>(null) }
    var seenRestStarts by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var restStartsInitialized by remember { mutableStateOf(false) }
    var dockHeight by remember { mutableStateOf(0.dp) }
    // The rest dock would cover the set being typed, and above the keyboard there is little room.
    val keyboardOpen by rememberUpdatedState(WindowInsets.isImeVisible)
    var listHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val currentRestTimers by rememberUpdatedState(state.restTimers)

    val exerciseGroups = state.exerciseGroups
    val reducedMotion = thrymMotion.reduced

    // The list scrolls to the finish card once, when the athlete's own log or edit completes
    // the plan. A tap arms the scroll together with the list it saw; the next list either
    // completes the plan or disarms it, so a later undo or deload switch never scrolls.
    // Plain arrays, because arming must not restart the effects below.
    val finishScrollArmed = remember { booleanArrayOf(false) }
    val finishScrollArmedFor = remember { arrayOfNulls<List<ExerciseWithSets>>(1) }

    // In a superset a work set moves on to the next member with open sets. Its card scrolls into
    // view, and the logged exercise's pause stays in the dock instead of covering that card.
    val cardRequesters = remember { mutableMapOf<String, BringIntoViewRequester>() }
    // The jump aims at the next member's set entry; positions are read when it runs.
    val entryCoordinates = remember { mutableMapOf<String, LayoutCoordinates>() }
    val listCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var supersetJump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // Sets in the workout when the jump was asked for; it runs once the new set is stored.
    val supersetJumpSetCount = remember { intArrayOf(0) }
    val supersetJumpRestTimers = remember { arrayOfNulls<Any>(1) }
    val currentExercises by rememberUpdatedState(state.exercisesWithSets)
    val supersetPauseSkip = remember { arrayOfNulls<WorkoutExerciseKey>(1) }
    // An exercise added from the picker becomes the active one, see WorkoutEvent.ExerciseFocus.
    // The token repeats a focus on the same exercise.
    var addFocusRequest by remember { mutableStateOf<Pair<WorkoutEvent.ExerciseFocus, Int>?>(null) }
    // Its card key marks it as current in the head and rail until the plan's focus moves on.
    var addedFocusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var expansionOverrides by rememberSaveable { mutableStateOf(mapOf<String, Boolean>()) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            // The undo message gets its own coroutine, because a snackbar suspends until it is
            // dismissed and the collector must keep taking events meanwhile.
            when (event) {
                is WorkoutEvent.NewRecords -> {
                    // The set row shows the marker; the record itself gets one success haptic,
                    // and TalkBack hears "1 neuer Rekord · Bankdrücken" once.
                    if (event.records.isEmpty()) return@collect
                    haptic.confirm()
                    view.announce(liveRecordTitle(uiStrings, event))
                }
                is WorkoutEvent.ExerciseFocus -> {
                    // An added exercise that was picked again keeps its input.
                    if (event.key is WorkoutExerciseKey.Planned) {
                        // Swapped: what was typed for the exercise before must not come back with it.
                        val slotKey = event.key.stableListKey()
                        setEntries.dropSlot(slotKey)
                        cardioEntries.dropSlot(slotKey)
                    }
                    addFocusRequest = event to ((addFocusRequest?.second ?: 0) + 1)
                }
                is WorkoutEvent.SetDeleted -> {
                    launch {
                        val result = undoSnackbarHostState.showSnackbar(
                            message = event.cardioBlock?.let { context.getString(R.string.cardio_block_deleted, it) }
                                ?: context.getString(R.string.workout_set_deleted, event.setNumber),
                            actionLabel = context.getString(R.string.common_undo),
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            finishScrollArmed[0] = false
                            viewModel.undoDeleteSet(event.setId)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(state.logSuccessSubmissions) {
        if (cardioEntries.dropLogged(state.logSuccessSubmissions)) haptic.confirm()
        setEntries.dropLogged(state.logSuccessSubmissions)
    }

    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        setEntries.submissionFailed()
        val result = snackbarHostState.showSnackbar(
            message = error.message,
            actionLabel = error.retry?.let { context.getString(R.string.common_retry) },
            withDismissAction = true,
            duration = SnackbarDuration.Long
        )
        when (result) {
            SnackbarResult.ActionPerformed -> viewModel.retryLastError()
            else -> viewModel.clearError()
        }
    }

    // An empty workout is deleted when it is finished, so there is no summary to show. The finish
    // state and the missing session come from two sources and may arrive in either order.
    val emptyWorkoutDiscarded = activeSession == null && state.finishState == WorkoutFinishState.CompletedWithoutReview
    LaunchedEffect(emptyWorkoutDiscarded) {
        if (emptyWorkoutDiscarded) onWorkoutFinished()
    }

    val setBadges by viewModel.setBadges.collectAsStateWithLifecycle()
    val completionRecordInputs by viewModel.completionRecordInputs.collectAsStateWithLifecycle()
    val completionFacts by viewModel.completionFacts.collectAsStateWithLifecycle()
    val completionCelebration by viewModel.completionCelebration.collectAsStateWithLifecycle()
    val completionLoaded by viewModel.completionLoaded.collectAsStateWithLifecycle()
    LaunchedEffect(activeSession?.endTime) {
        if (activeSession?.endTime != null) viewModel.loadCompletionRecords()
    }
    if (activeSession?.endTime != null) {
        WorkoutCompletionScreen(
            session = activeSession,
            // A replaced slot shows A's sets before the swap as A's own card.
            rows = state.exercisesWithSets.forSummary(),
            recordInputs = completionRecordInputs,
            facts = completionFacts,
            celebration = completionCelebration,
            gamificationEnabled = preferences.gamificationEnabled,
            unitSystem = preferences.unitSystem,
            trainingMaxReview = viewModel.trainingMaxReview,
            loaded = completionLoaded,
            finishState = state.finishState,
            onClose = onWorkoutFinished,
            onDetails = { onWorkoutDetails(activeSession.id) },
            onPlanEditor = { activeSession.planId?.let(onPlanEditor) },
            onProgression = { onProgressionReview(activeSession.id) },
            onRetryProgression = viewModel::retryProgressionGeneration
        )
        return
    }

    ThrymScreenScaffold(
        topBar = {
            // Liquid Glass puts title, time and "Beenden" into GlassWorkoutHeader.
            if (!liquidGlass) TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                title = {
                    val name = activeSession?.name?.takeIf { it.isNotBlank() }
                        ?: stringResource(id = R.string.workout_title_default)
                    Text(name)
                },
                actions = {
                    TextButton(onClick = viewModel::showFinishDialog, colors = ThrymInteractiveColors.textButton()) {
                        Text(
                            text = stringResource(id = R.string.workout_finish_action),
                            color = MaterialTheme.accentText,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        when (state.sessionPhase) {
            ActiveWorkoutSessionPhase.Loading -> {
                LoadingScreen(modifier = Modifier.padding(padding))
                return@ThrymScreenScaffold
            }
            ActiveWorkoutSessionPhase.Missing -> {
                MissingSessionContent(
                    onBack = { onWorkoutFinished() },
                    modifier = Modifier.padding(padding)
                )
                return@ThrymScreenScaffold
            }
            is ActiveWorkoutSessionPhase.Active -> Unit
        }
        // Nothing for this moment, so the other workout view never flashes up.
        if (loadedPreferences == null) return@ThrymScreenScaffold

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Focus: the first exercise (and its superset group) with open plan sets is
                // expanded; finished and upcoming planned exercises are collapsed. Ad-hoc
                // exercises have no known end and stay expanded. A tap on the card header
                // overrides the default for that exercise, and so does adding an exercise
                // (expansionForAddedFocus).
                val focusGroupIndex = exerciseGroups.indexOfFirst { group ->
                    group.exercises.any { it.planTarget != null && it.openSlotCount() > 0 }
                }
                val focusGroupKey = exerciseGroups.getOrNull(focusGroupIndex)?.key
                // Head and rail mark the exercise just added, else the plan's focus. The simple
                // view has exactly this block open; a tap on another one moves the mark there.
                val currentGroupIndex = if (simpleView) {
                    exerciseGroups.simpleOpenGroupIndex(focusGroupIndex, addedFocusKey, state.lastAddedExerciseKey)
                } else {
                    exerciseGroups.currentGroupIndex(focusGroupIndex, addedFocusKey)
                }
                val isExpanded: (ExerciseWithSets, Int) -> Boolean = { exerciseWithSets, groupIndex ->
                    if (simpleView) {
                        groupIndex == currentGroupIndex
                    } else {
                        expansionOverrides[exerciseWithSets.key.stableListKey()]
                            ?: (exerciseWithSets.planTarget == null || groupIndex == focusGroupIndex)
                    }
                }
                val currentIsExpanded by rememberUpdatedState(isExpanded)
                val currentGroups by rememberUpdatedState(exerciseGroups)
                val listState = rememberLazyListState()
                // The list holds its first visible block in place when the data changes. A block
                // moved past that one would jump away from the finger, and a quick second tap
                // would hit another control. So the moved block goes back to where it sat.
                val moveAnchor = remember { arrayOfNulls<MoveAnchor>(1) }
                moveAnchor[0]?.let { anchor ->
                    val index = exerciseGroups.indexOfFirst { it.key == anchor.key }
                    if (index < 0) {
                        moveAnchor[0] = null
                    } else if (index != anchor.fromIndex) {
                        moveAnchor[0] = anchor.copy(fromIndex = index)
                        listState.requestScrollToItem(index, -anchor.offset)
                    }
                }
                // How far the list has to move so the set entry of [target] ends just above the
                // dock (Liquid Glass; its measured height includes its own padding) or the list's
                // bottom edge. Null while the entry or the list is not laid out.
                fun entryDistance(target: String): Float? {
                    val list = listCoordinates[0]?.takeIf { it.isAttached } ?: return null
                    val entry = entryCoordinates[target]?.takeIf { it.isAttached } ?: return null
                    val bounds = list.localBoundingBoxOf(entry, clipBounds = false)
                    val padding = with(density) { dims.spacingMd.toPx() }
                    val bottomInset = if (liquidGlass && currentRestTimers.isNotEmpty() && !keyboardOpen) {
                        with(density) { dockHeight.toPx() }
                    } else {
                        padding
                    }
                    return supersetEntryScrollDistance(
                        entryTop = bounds.top,
                        entryBottom = bounds.bottom,
                        viewportTop = padding,
                        viewportBottom = list.size.height - bottomInset
                    )
                }
                suspend fun glide(distance: Float, millis: Int) {
                    if (abs(distance) < 1f) return
                    if (reducedMotion) {
                        listState.scrollBy(distance)
                    } else {
                        listState.animateScrollBy(distance, tween(millis, easing = FastOutSlowInEasing))
                    }
                }
                LaunchedEffect(supersetJump) {
                    val target = supersetJump?.first ?: return@LaunchedEffect
                    // Wait for the stored set (the logged card gets its new row), then for the
                    // rest timers, which the ViewModel updates after the record check: in Liquid
                    // Glass that adds the dock row. The dock height settles a frame later.
                    val setsBefore = supersetJumpSetCount[0]
                    val timersBefore = supersetJumpRestTimers[0]
                    withTimeoutOrNull(2_000) {
                        snapshotFlow { currentExercises.sumOf { it.sets.size } }.first { it > setsBefore }
                    }
                    if (liquidGlass) {
                        withTimeoutOrNull(500) {
                            snapshotFlow { currentRestTimers }.first { it !== timersBefore }
                        }
                    }
                    var settledDock = dockHeight
                    for (frame in 0 until 6) {
                        withFrameNanos { }
                        if (frame > 0 && dockHeight == settledDock) break
                        settledDock = dockHeight
                    }
                    val distance = entryDistance(target)
                    if (distance == null) {
                        cardRequesters[target]?.bringIntoView()
                        return@LaunchedEffect
                    }
                    glide(distance, SUPERSET_SCROLL_MILLIS)
                    // A row above that changed during the glide shifts the entry; settle it once.
                    withFrameNanos { }
                    withFrameNanos { }
                    entryDistance(target)?.let { glide(it, SUPERSET_CORRECTION_MILLIS) }
                }
                LaunchedEffect(addFocusRequest) {
                    val event = addFocusRequest?.first ?: return@LaunchedEffect
                    val target = event.key.stableListKey()
                    // The new card arrives with the next list; then it becomes the active one.
                    withTimeoutOrNull(2_000) {
                        snapshotFlow { currentGroups.indexOfExercise(target) }.first { it >= 0 }
                    } ?: return@LaunchedEffect
                    addedFocusKey = target
                    if (!simpleView) {
                        expansionOverrides = currentGroups.expansionForAddedFocus(target, expansionOverrides, currentIsExpanded)
                    }
                    // Let the closed cards and the opened set entry lay out first.
                    withFrameNanos { }
                    withFrameNanos { }
                    val index = currentGroups.indexOfExercise(target)
                    if (index < 0) return@LaunchedEffect
                    // A card outside the composed items has no entry yet: bring it in first.
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == index } ||
                        entryCoordinates[target]?.isAttached != true
                    ) {
                        if (reducedMotion) listState.scrollToItem(index) else listState.animateScrollToItem(index)
                        withFrameNanos { }
                        withFrameNanos { }
                    }
                    entryDistance(target)?.let { glide(it, SUPERSET_SCROLL_MILLIS) }
                    withFrameNanos { }
                    withFrameNanos { }
                    entryDistance(target)?.let { glide(it, SUPERSET_CORRECTION_MILLIS) }
                    // TalkBack hears once which exercise is now active.
                    view.announce(
                        if (event.added) {
                            context.getString(WorkoutR.string.workout_exercise_added, event.exerciseName)
                        } else {
                            event.exerciseName
                        }
                    )
                }
                val previousFocusGroupKey = remember { arrayOfNulls<String>(1) }
                // Keyed by the focus block, not its index: moving another block above it shifts
                // the index but must not scroll the list. The list also stays put when a move
                // makes another block the focus while the previous one still has open sets; it
                // scrolls on first load and once the previous focus block is done.
                LaunchedEffect(focusGroupKey) {
                    val previousKey = previousFocusGroupKey[0]
                    previousFocusGroupKey[0] = focusGroupKey
                    val previousStillOpen = exerciseGroups.any { group ->
                        group.key == previousKey &&
                            group.exercises.any { it.planTarget != null && it.openSlotCount() > 0 }
                    }
                    if (previousStillOpen) return@LaunchedEffect
                    // The plan moved on: the exercise added earlier is no longer the current one.
                    if (previousKey != null) addedFocusKey = null
                    // On first load, also after a rotation, the simple view shows its open block,
                    // which a tap may have moved away from the plan's focus.
                    val index = if (simpleView && previousKey == null) {
                        currentGroupIndex
                    } else {
                        exerciseGroups.indexOfFirst { it.key == focusGroupKey }
                    }
                    if (index > 0) listState.animateScrollToItem(index)
                }
                val listScope = rememberCoroutineScope()
                // Simple view: once the block opened by a tap has its last planned set, the
                // workout goes back to the plan's focus, the same as after the focus block itself.
                val markedBlockOpen = exerciseGroups.getOrNull(exerciseGroups.indexOfExercise(addedFocusKey))
                    ?.let { group -> group.exercises.any { it.openSlotCount() > 0 } } == true
                val previousMark = remember { arrayOfNulls<Pair<String?, Boolean>>(1) }
                LaunchedEffect(addedFocusKey, markedBlockOpen) {
                    val finished = !markedBlockOpen && previousMark[0] == addedFocusKey to true
                    previousMark[0] = addedFocusKey to markedBlockOpen
                    if (!simpleView || addedFocusKey == null || !finished) return@LaunchedEffect
                    addedFocusKey = null
                    if (focusGroupIndex >= 0) listScope.launch {
                        if (reducedMotion) listState.scrollToItem(focusGroupIndex) else listState.animateScrollToItem(focusGroupIndex)
                    }
                }
                // Simple view: opens the tapped block and closes the other one. The tapped line
                // stays under the finger, then the list moves on only as far as its active row
                // needs to be seen.
                val openBlock: (Int) -> Unit = openBlock@{ groupIndex ->
                    // The second tap of a double tap on the check may land on a line that moved up.
                    if (!simpleTapGuard.isSettled(SystemClock.uptimeMillis())) return@openBlock
                    val group = exerciseGroups[groupIndex]
                    val groupKey = group.key
                    val exerciseKey = (group.exercises.firstOrNull { it.openSlotCount() > 0 } ?: group.exercises.first())
                        .key.stableListKey()
                    val offset = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == groupKey }?.offset
                    addedFocusKey = exerciseKey
                    offset?.let { listState.requestScrollToItem(groupIndex, -it) }
                    listScope.launch {
                        withFrameNanos { }
                        withFrameNanos { }
                        entryDistance(exerciseKey)?.takeIf { it > 0f }?.let { glide(it, SUPERSET_CORRECTION_MILLIS) }
                    }
                }
                val plannedSetCount = state.exercisesWithSets.sumOf { it.plannedSlotCount() }
                val openPlannedSetCount = state.exercisesWithSets.sumOf { it.openSlotCount() }
                val allPlannedDone = state.exercisesWithSets.allPlannedSetsDone()
                // Reopening a finished plan, undo or a deload switch leave the list where it is.
                val allPlannedDoneNow by rememberUpdatedState(allPlannedDone)
                val currentExercisesWithSets by rememberUpdatedState(state.exercisesWithSets)
                val armFinishScroll = {
                    if (!allPlannedDoneNow) {
                        finishScrollArmed[0] = true
                        finishScrollArmedFor[0] = currentExercisesWithSets
                    }
                }
                // A new list that leaves a slot open ends the arming: that log or edit did not
                // complete the plan.
                LaunchedEffect(state.exercisesWithSets) {
                    if (!allPlannedDone && finishScrollArmedFor[0] != state.exercisesWithSets) {
                        finishScrollArmed[0] = false
                    }
                }
                // Keyed on the result alone, so the scroll waits for the new set from the
                // database rather than for the tap.
                LaunchedEffect(allPlannedDone) {
                    if (!allPlannedDone || !finishScrollArmed[0]) return@LaunchedEffect
                    finishScrollArmed[0] = false
                    // The blocks, "Übung hinzufügen", then the card.
                    val index = exerciseGroups.size + 1
                    withTimeoutOrNull(1_000) {
                        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
                    } ?: return@LaunchedEffect
                    // TalkBack hears once, with the scroll, that the plan is done.
                    view.announce(
                        uiStrings.getQuantity(WorkoutR.plurals.workout_finish_card_title, plannedSetCount, plannedSetCount)
                    )
                    if (reducedMotion) listState.scrollToItem(index) else listState.animateScrollToItem(index)
                }
                val moveControls: (Int) -> ExerciseMoveControls = { groupIndex ->
                    val group = exerciseGroups[groupIndex]
                    val move: (SessionOrderMove) -> Unit = { direction ->
                        // A move never collapses an open card: the moved block and the focus
                        // block keep their expanded cards, even if the focus moves elsewhere.
                        val pinned = listOfNotNull(groupIndex, focusGroupIndex.takeIf { it >= 0 })
                            .flatMap { index ->
                                exerciseGroups[index].exercises.filter { isExpanded(it, index) }
                            }
                            .map { it.key.stableListKey() }
                        if (simpleView) {
                            // The open block stays the open one, also if another becomes the focus.
                            addedFocusKey = exerciseGroups.getOrNull(currentGroupIndex)
                                ?.exercises?.first()?.key?.stableListKey()
                        } else {
                            expansionOverrides = expansionOverrides + pinned.associateWith { true }
                        }
                        // A block that is the first visible one already stays put, and keeps
                        // the slide animation that a requested scroll would reset.
                        val visibleItems = listState.layoutInfo.visibleItemsInfo
                        moveAnchor[0] = visibleItems
                            .firstOrNull { it.key == group.key }
                            ?.takeIf { it.index != visibleItems.first().index }
                            ?.let { MoveAnchor(group.key, groupIndex, it.offset) }
                        viewModel.moveExercise(group.exercises.first().key, direction)
                    }
                    ExerciseMoveControls(
                        canMoveUp = groupIndex > 0,
                        canMoveDown = groupIndex < exerciseGroups.lastIndex,
                        onMoveUp = { move(SessionOrderMove.UP) },
                        onMoveDown = { move(SessionOrderMove.DOWN) }
                    )
                }
                val railScope = rememberCoroutineScope()
                activeSession?.let { session ->
                    val loggedSetCount = state.exercisesWithSets.loggedSetCount()
                    val loggedVolumeKg = state.exercisesWithSets.loggedVolumeKg()
                    // A replaced slot counts A and B, like the summary.
                    val summaryRows = state.exercisesWithSets.forSummary()
                    val hasOnlyCardio = summaryRows.isNotEmpty() && summaryRows.all { it.exercise.category.isCardio }
                    // Time and distance take the place of "0 kg" while only cardio was logged, and
                    // nothing as long as a workout of cardio only has no block yet.
                    val loggedFigures = if (simpleView || (hasOnlyCardio && loggedSetCount == 0)) {
                        null
                    } else {
                        cardioSummary(state.exercisesWithSets.cardioLogged(), preferences.unitSystem)
                            ?.takeIf { it.isOnlyCardio }
                            ?.let(uiStrings::cardioLine)
                            ?: WeightFormatting.formatVolume(loggedVolumeKg, preferences.unitSystem).let { volume ->
                                val text = if (liquidGlass) volume else stringResource(R.string.workout_header_volume, volume)
                                PlannedSetsLine(text, text)
                            }
                    }
                    if (liquidGlass) {
                        val sessionName = session.name.takeIf { it.isNotBlank() }
                            ?: stringResource(id = R.string.workout_title_default)
                        val currentIndex = currentGroupIndex.takeIf { it >= 0 }
                        GlassWorkoutHeader(
                            label = if (!simpleView && currentIndex != null && exerciseGroups.isNotEmpty()) {
                                stringResource(
                                    WorkoutR.string.workout_glass_exercise_position,
                                    sessionName,
                                    currentIndex + 1,
                                    exerciseGroups.size
                                )
                            } else {
                                sessionName
                            },
                            startTime = session.startTime,
                            progress = listOfNotNull(
                                if (plannedSetCount > 0) {
                                    pluralStringResource(
                                        R.plurals.workout_header_progress_planned,
                                        plannedSetCount,
                                        plannedSetCount - openPlannedSetCount,
                                        plannedSetCount
                                    )
                                } else {
                                    pluralStringResource(R.plurals.workout_header_progress_free, loggedSetCount, loggedSetCount)
                                }.let { PlannedSetsLine(it, it) },
                                loggedFigures
                            ).let { parts ->
                                // Not joinCardio: this line has to wrap next to the clock.
                                PlannedSetsLine(parts.joinToString(" · ") { it.text }, parts.joinToString(", ") { it.description })
                            },
                            finishLabel = stringResource(id = R.string.workout_finish_action),
                            onFinish = viewModel::showFinishDialog
                        )
                        if (exerciseGroups.isNotEmpty() && !simpleView) {
                            GlassExerciseRail(
                                items = exerciseGroups.mapIndexed { index, group ->
                                    val done = group.exercises.all {
                                        it.planTarget != null && it.openSlotCount() == 0 && it.sets.any { set -> set.isLogged }
                                    }
                                    RailItem(
                                        key = group.key,
                                        name = group.exercises.map { it.exercise.localizedName() }.joinToString(" + "),
                                        status = when {
                                            index == currentGroupIndex -> RailStatus.CURRENT
                                            done -> RailStatus.DONE
                                            else -> RailStatus.UPCOMING
                                        }
                                    )
                                },
                                doneLabel = stringResource(WorkoutR.string.workout_glass_rail_done),
                                currentLabel = stringResource(WorkoutR.string.workout_glass_rail_current),
                                onSelect = { index ->
                                    val group = exerciseGroups[index]
                                    expansionOverrides = expansionOverrides +
                                        group.exercises.map { it.key.stableListKey() to true }
                                    railScope.launch { listState.animateScrollToItem(index) }
                                }
                            )
                        }
                        // Rest timers live in the dock and the pause screen below.
                        state.restTimers.forEach { (exerciseKey, timer) ->
                            key(exerciseKey) {
                                RestTimerCompletionWatcher(timer) { viewModel.dismissRestTimer(exerciseKey) }
                            }
                        }
                    } else WorkoutHeader(
                        startTime = session.startTime,
                        loggedSetCount = loggedSetCount,
                        plannedSetCount = plannedSetCount,
                        completedPlannedSetCount = plannedSetCount - openPlannedSetCount,
                        figures = loggedFigures
                    ) {
                        state.restTimers.forEach { (exerciseKey, timer) ->
                            val exerciseWithSets = state.exercisesWithSets.find { it.key == exerciseKey }
                            val group = exerciseGroups.find { it.exercises.any { ex -> ex.key == exerciseKey } }
                            val indexInSuperset = group?.exercises?.indexOfFirst { it.key == exerciseKey } ?: -1

                            RestTimer(
                                startTime = timer.startTime,
                                durationSeconds = timer.durationSeconds.toLong(),
                                onDismiss = { viewModel.dismissRestTimer(exerciseKey) },
                                onComplete = { viewModel.dismissRestTimer(exerciseKey) },
                                titleText = exerciseWithSets?.exercise?.localizedName(),
                                baseColor = supersetTintColor(group?.supersetGroupId, indexInSuperset),
                                textColor = supersetTintTextColor(group?.supersetGroupId, indexInSuperset)
                            )
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .onSizeChanged { size -> listHeight = with(density) { size.height.toDp() } }
                        .onGloballyPositioned { listCoordinates[0] = it },
                    verticalArrangement = Arrangement.spacedBy(dims.spacingSm),
                    contentPadding = PaddingValues(
                        start = dims.spacingMd,
                        end = dims.spacingMd,
                        top = dims.spacingMd,
                        bottom = if (liquidGlass && state.restTimers.isNotEmpty() && !keyboardOpen) {
                            dims.spacingMd + dockHeight
                        } else {
                            dims.spacingMd
                        }
                    )
                ) {
                    itemsIndexed(exerciseGroups, key = { _, group -> group.key }) { groupIndex, group ->
                        Column(
                            modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                            verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
                        ) {
                            if (simpleView && groupIndex != currentGroupIndex) {
                                SimpleClosedBlock(group.exercises) { openBlock(groupIndex) }
                                return@Column
                            }
                            group.supersetGroupId?.let { supersetGroupId ->
                                SupersetHeader(
                                    groupId = supersetGroupId,
                                    exerciseCount = group.exercises.size,
                                    exerciseNames = group.exercises
                                        .map { it.exercise.localizedName() }
                                        .joinToString(separator = " • "),
                                    moveControls = moveControls(groupIndex).takeIf {
                                        group.exercises.any { isExpanded(it, groupIndex) }
                                    }
                                )
                            }
                            group.exercises.forEachIndexed { indexInSuperset, exerciseWithSets ->
                                val expansionKey = exerciseWithSets.key.stableListKey()
                                val expanded = isExpanded(exerciseWithSets, groupIndex)
                                // The key keeps each card's input state with its exercise when
                                // the block moves.
                                key(expansionKey) {
                                    val planSlot = exerciseWithSets.key as? WorkoutExerciseKey.Planned
                                    val requester = remember { BringIntoViewRequester() }
                                    DisposableEffect(requester) {
                                        cardRequesters[expansionKey] = requester
                                        onDispose {
                                            cardRequesters.remove(expansionKey)
                                            entryCoordinates.remove(expansionKey)
                                        }
                                    }
                                    // In a superset the work goes on with the next member.
                                    val jumpToNextMember = {
                                        exerciseGroups.nextSupersetMember(exerciseWithSets.key)?.let { next ->
                                            val nextKey = next.stableListKey()
                                            if (!simpleView) expansionOverrides = expansionOverrides + (nextKey to true)
                                            supersetJumpSetCount[0] = state.exercisesWithSets.sumOf { it.sets.size }
                                            supersetJumpRestTimers[0] = state.restTimers
                                            supersetJump = nextKey to ((supersetJump?.second ?: 0) + 1)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .bringIntoViewRequester(requester)
                                            .supersetStripe(supersetTintColor(group.supersetGroupId, indexInSuperset))
                                    ) {
                                        // A swap gives the card new input state: values typed for A
                                        // stay behind, while expansion and rest timer stay with the slot.
                                        key(exerciseWithSets.exercise.id) {
                                            ExerciseCard(
                                                entries = setEntries,
                                                exerciseWithSets = exerciseWithSets,
                                                expanded = expanded,
                                                onToggleExpanded = {
                                                    expansionOverrides = expansionOverrides + (expansionKey to !expanded)
                                                },
                                                nextSetRecommendation = state.nextSetRecommendations[exerciseWithSets.key],
                                                defaultWarmupFlag = preferences.defaultWarmupFlag,
                                                intensitySystem = preferences.intensitySystem,
                                                unitSystem = preferences.unitSystem,
                                                plateCalculatorEnabled = preferences.plateCalculatorEnabled,
                                                availablePlates = preferences.availablePlates,
                                                barbellWeightKg = preferences.barbellWeightKg,
                                                isLogging = (state.logInFlightByExercise[exerciseWithSets.key] ?: 0) > 0,
                                                logSuccessSubmissions = state.logSuccessSubmissions,
                                                updateInFlightBySet = state.updateInFlightBySet,
                                                updateSuccessCountBySet = state.updateSuccessCountBySet,
                                                setIntentions = state.setIntentions,
                                                setBadges = setBadges,
                                                setIntentionsLoaded = state.setIntentionsLoaded,
                                                setIntentionsFailed = state.setIntentionsFailed,
                                                onLogSet = { reps, weight, setType, intensity, submissionId, intention, loadParts ->
                                                    armFinishScroll()
                                                    if (setType != SetType.WARMUP && jumpToNextMember() != null) {
                                                        supersetPauseSkip[0] = exerciseWithSets.key
                                                    }
                                                    viewModel.logSet(
                                                        key = exerciseWithSets.key,
                                                        exerciseId = exerciseWithSets.exercise.id,
                                                        reps = reps,
                                                        weightKg = weight,
                                                        setType = setType,
                                                        intensity = intensity,
                                                        submissionId = submissionId,
                                                        // A brand-new set has no stored answer to preserve:
                                                        // "no deliberate choice" becomes the explicit UNKNOWN,
                                                        // which stores no record.
                                                        intention = intention ?: SetIntention.UNKNOWN,
                                                        loadParts = loadParts
                                                    )
                                                },
                                                onUpdateSet = { setId, reps, weight, intensity, intention, loadParts ->
                                                    armFinishScroll()
                                                    viewModel.updateSet(setId, reps, weight, intensity, intention, loadParts)
                                                },
                                                onDeleteSet = viewModel::deleteSet,
                                                haptic = haptic,
                                                // Superset members move with their block from the header.
                                                moveControls = if (group.supersetGroupId == null) {
                                                    moveControls(groupIndex)
                                                } else {
                                                    null
                                                },
                                                nextSetEntryModifier = Modifier.onGloballyPositioned {
                                                    entryCoordinates[expansionKey] = it
                                                },
                                                simpleTapGuard = simpleTapGuard.takeIf { simpleView },
                                                cardio = CardioCardInput(
                                                    entries = cardioEntries,
                                                    tapGuard = simpleTapGuard,
                                                    deloadActive = preferences.deloadMode != null,
                                                    onLog = { block, rpe, submissionId ->
                                                        armFinishScroll()
                                                        // No rest starts after a block, so there is no pause to skip.
                                                        jumpToNextMember()
                                                        viewModel.logCardio(
                                                            exerciseId = exerciseWithSets.exercise.id,
                                                            block = block,
                                                            rpe = rpe,
                                                            submissionId = submissionId,
                                                            key = exerciseWithSets.key
                                                        )
                                                    },
                                                    onUpdate = { setId, block, rpe ->
                                                        armFinishScroll()
                                                        viewModel.updateCardio(setId, block, rpe)
                                                    }
                                                ),
                                                swap = planSlot?.let { slot ->
                                                    ExerciseSwapCardInput(
                                                        onReplace = { viewModel.openReplacePicker(slot) },
                                                        onSwapTo = { viewModel.swapToChip(slot, it) }
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                TextButton(
                    onClick = viewModel::showExercisePicker,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dims.spacingMd, vertical = dims.spacingXs),
                    colors = ThrymInteractiveColors.textButton()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(
                        text = stringResource(id = R.string.workout_add_exercise),
                        modifier = Modifier.padding(start = dims.spacingXs)
                    )
                }

                    }
                    // Last, so it never sits between the exercises; the bottom padding keeps it
                    // above the rest dock.
                    if (allPlannedDone) {
                        item(key = "finish-workout", contentType = "finish") {
                            WorkoutFinishCard(
                                plannedSetCount = plannedSetCount,
                                onFinish = viewModel::showFinishDialog,
                                modifier = (if (reducedMotion) Modifier else Modifier.animateItem())
                                    .testTag("workout_finish_card")
                            )
                        }
                    }
                }
            }
            val timerStarts = state.restTimers.map { (key, timer) ->
                key.stableListKey() to timer.startTime.toEpochMilli()
            }.sortedBy { it.first }
            LaunchedEffect(timerStarts, liquidGlass) {
                if (!liquidGlass) {
                    pauseOpen = false
                    pauseRowKey = null
                }
                // A restored ViewModel can briefly expose an empty timer map before its saved
                // timers load. Keep the saved starts through that first empty snapshot.
                if (!restStartsInitialized && timerStarts.isEmpty() && seenRestStarts.isNotEmpty()) {
                    restStartsInitialized = true
                    return@LaunchedEffect
                }
                restStartsInitialized = true
                // Two timer changes within one frame arrive as one snapshot. If B starts just before
                // A ends, B can open as if it had started alone; the window is a single frame.
                val decision = decideRestDockStart(seenRestStarts, state.restTimers)
                seenRestStarts = decision.seenStarts
                val skipPauseFor = supersetPauseSkip[0]
                supersetPauseSkip[0] = null
                if (resolvePinnedRestRow(pauseRowKey, state.restTimers, System.currentTimeMillis()) == null) {
                    pauseOpen = false
                    pauseRowKey = null
                }
                // The simple view never opens the full-screen pause by itself; the dock does on a tap.
                if (liquidGlass && !simpleView) decision.openKey?.takeIf { it != skipPauseFor }?.let { key ->
                    pauseRowKey = key.stableListKey()
                    pauseOpen = true
                }
            }
            val nowMillis = System.currentTimeMillis()
            val dockRows = if (liquidGlass) buildRestDockRows(state.restTimers, nowMillis) else emptyList()
            val pinnedRow = resolvePinnedRestRow(pauseRowKey, state.restTimers, nowMillis)
            val pauseShown = liquidGlass && dockRows.isNotEmpty() && pauseOpen && pinnedRow != null
            if (liquidGlass && dockRows.isNotEmpty()) {
                if (!keyboardOpen) {
                    GlassRestDockStack(
                        rows = dockRows.map { it.stableKey to it.glassPauseInfo(state.exercisesWithSets, simpleView) },
                        pauseLabel = stringResource(WorkoutR.string.workout_glass_pause),
                        skipLabel = stringResource(WorkoutR.string.workout_glass_pause_skip_short),
                        openLabel = stringResource(WorkoutR.string.workout_glass_pause_open),
                        onOpen = { stableKey ->
                            val row = dockRows.firstOrNull { it.stableKey == stableKey }
                            if (row != null && currentRestTimers[row.exerciseKey]?.startTime == row.timer.startTime) {
                                pauseRowKey = stableKey
                                pauseOpen = true
                            }
                        },
                        onSkip = { stableKey ->
                            val row = dockRows.firstOrNull { it.stableKey == stableKey }
                            if (row != null && currentRestTimers[row.exerciseKey]?.startTime == row.timer.startTime) {
                                viewModel.dismissRestTimer(row.exerciseKey)
                            }
                        },
                        visibleRows = visibleRestDockRows(listHeight.value, dims.spacingMd.value),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { size -> dockHeight = with(density) { size.height.toDp() } }
                            .padding(horizontal = dims.spacingMd, vertical = dims.spacingMd)
                    )
                }
                if (pauseShown) {
                    val pinnedKey = pinnedRow.exerciseKey
                    val pinnedStart = pinnedRow.timer.startTime
                    val plannedSetCount = state.exercisesWithSets.sumOf { it.plannedSlotCount() }
                    val openPlannedSetCount = state.exercisesWithSets.sumOf { it.openSlotCount() }
                    val loggedSetCount = state.exercisesWithSets.loggedSetCount()
                    val context = LocalContext.current
                    val resources = LocalResources.current
                    GlassPauseScreen(
                        info = pinnedRow.glassPauseInfo(state.exercisesWithSets, simpleView),
                        progressText = if (plannedSetCount > 0) {
                            pluralStringResource(
                                R.plurals.workout_header_progress_planned,
                                plannedSetCount,
                                plannedSetCount - openPlannedSetCount,
                                plannedSetCount
                            )
                        } else {
                            pluralStringResource(R.plurals.workout_header_progress_free, loggedSetCount, loggedSetCount)
                        },
                        texts = GlassPauseTexts(
                            pause = stringResource(WorkoutR.string.workout_glass_pause),
                            close = stringResource(WorkoutR.string.workout_glass_pause_close),
                            minus = stringResource(WorkoutR.string.workout_glass_pause_minus),
                            plus = stringResource(WorkoutR.string.workout_glass_pause_plus),
                            minusDescription = stringResource(WorkoutR.string.workout_glass_pause_minus_cd),
                            plusDescription = stringResource(WorkoutR.string.workout_glass_pause_plus_cd),
                            next = stringResource(WorkoutR.string.workout_glass_pause_next),
                            skip = stringResource(WorkoutR.string.workout_glass_pause_skip),
                            ofTotal = { total -> context.getString(WorkoutR.string.workout_glass_pause_of_total, total) },
                            nextSet = { name, number -> context.getString(WorkoutR.string.workout_glass_pause_next_set, name, number) },
                            remainingDescription = { seconds ->
                                val minutes = (seconds / 60).toInt()
                                val rest = (seconds % 60).toInt()
                                context.getString(
                                    WorkoutR.string.workout_glass_pause_remaining_cd,
                                    resources.getQuantityString(WorkoutR.plurals.workout_glass_pause_minutes, minutes, minutes),
                                    resources.getQuantityString(WorkoutR.plurals.workout_glass_pause_seconds, rest, rest)
                                )
                            }
                        ),
                        onMinus = {
                            if (currentRestTimers[pinnedKey]?.startTime == pinnedStart) {
                                viewModel.adjustRestTimer(pinnedKey, -15)
                            }
                        },
                        onPlus = {
                            if (currentRestTimers[pinnedKey]?.startTime == pinnedStart) {
                                viewModel.adjustRestTimer(pinnedKey, 30)
                            }
                        },
                        onSkip = {
                            if (currentRestTimers[pinnedKey]?.startTime == pinnedStart) {
                                pauseOpen = false
                                pauseRowKey = null
                                viewModel.dismissRestTimer(pinnedKey)
                            }
                        },
                        onClose = { pauseOpen = false },
                        topNotice = { topNotices(Modifier) }
                    )
                }
            }
            // The open pause shows them below its top row instead, see GlassPauseScreen.
            if (!pauseShown) topNotices(Modifier.align(Alignment.TopCenter))
        }

        if (state.showExercisePicker) {
            val replacementIds = state.exercisesWithSets.activeReplacementIds()
            ExercisePickerSheet(
                onDismiss = viewModel::dismissExercisePicker,
                onExerciseSelected = { exercise ->
                    viewModel.addExercise(exercise)
                    viewModel.dismissExercisePicker()
                },
                // All picked exercises in one go, so the first of them becomes the active one.
                onExercisesSelected = { exercises ->
                    viewModel.addExercises(exercises)
                    viewModel.dismissExercisePicker()
                },
                onCreationError = viewModel::reportPickerError,
                allowCreateCustomExercise = true,
                // An exercise that does another slot right now cannot be added a second time.
                isOffered = { it.id !in replacementIds }
            )
        }

        state.swap.pickerFor?.let { slot ->
            val offer = state.exercisesWithSets.swapPickerOffer(slot)
            if (offer == null) {
                // The slot is gone (e.g. the plan changed): nothing to replace.
                LaunchedEffect(slot) { viewModel.dismissReplacePicker() }
            } else {
                // Its own saved search and form per slot.
                key(slot) {
                    ExercisePickerSheet(
                        onDismiss = viewModel::dismissReplacePicker,
                        onExerciseSelected = { viewModel.pickReplacement(slot, it) },
                        allowCreateCustomExercise = true,
                        onCreationError = viewModel::reportPickerError,
                        singleSelection = true,
                        isOffered = offer.isOffered,
                        pinnedExerciseIds = offer.pinnedIds,
                        // A new exercise starts as the kind of exercise the slot plans.
                        newExerciseForm = { name ->
                            ExerciseForm.new(name).copy(
                                category = offer.original.category,
                                primaryMuscleGroup = offer.original.primaryMuscleGroup
                            )
                        }
                    )
                }
            }
        }

        state.swap.historyQuestion?.let { question ->
            HistoryQuestionDialog(
                exerciseName = question.exercise.localizedName(),
                onAnswer = viewModel::answerHistoryQuestion,
                onDismiss = viewModel::dismissHistoryQuestion
            )
        }

        if (state.showFinishDialog) {
            WorkoutFinishSheet(
                rows = state.exercisesWithSets,
                planId = activeSession?.planId,
                busy = state.finishState != WorkoutFinishState.Idle || state.logInFlightByExercise.values.any { it > 0 } || state.updateInFlightBySet.values.any { it > 0 },
                error = state.error?.message,
                onContinue = viewModel::dismissFinishDialog,
                onFinish = viewModel::finishWorkout
            )
        }

        if (state.finishState is WorkoutFinishState.GenerationFailed) {
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                ),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                title = { Text(stringResource(id = R.string.progression_review_title)) },
                text = {
                    Text(stringResource(id = R.string.progression_review_message_action_failed))
                },
                confirmButton = {
                    TextButton(onClick = viewModel::retryProgressionGeneration, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(id = R.string.common_retry))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onWorkoutFinished, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(id = R.string.common_later))
                    }
                }
            )
        }
    }
}

/** The undo message at the top of the workout. */
@Composable
private fun WorkoutTopNotices(
    undoHostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SnackbarHost(hostState = undoHostState)
    }
}

/**
 * Has TalkBack say [text] once. Deprecated from API 36 in favour of live regions, but the
 * finish card is a lazy item that is composed only once the list scrolls to it, and a live
 * region on it would speak again whenever it scrolls back into view.
 */
@Suppress("DEPRECATION")
private fun View.announce(text: String) = announceForAccessibility(text)

@Composable
private fun MissingSessionContent(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(dims.spacingLg),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(id = R.string.workout_missing_session_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(id = R.string.workout_missing_session_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = dims.spacingSm)
        )
        TextButton(
            onClick = onBack,
            modifier = Modifier.padding(top = dims.spacingMd),
            colors = ThrymInteractiveColors.textButton()
        ) {
            Text(stringResource(id = R.string.nav_back))
        }
    }
}
