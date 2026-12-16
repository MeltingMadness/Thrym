package com.thrym.app.presentation.workout

import androidx.compose.ui.semantics.clearAndSetSemantics
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.trainingmax.formatPercent
import com.thrym.app.presentation.trainingmax.minimumRepsText
import com.thrym.shared.workout.SessionSetBadge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.DateFormatting
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.HapticFeedbackHelper
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.setLoadText
import com.thrym.app.presentation.common.setLoadTextWithDistribution
import com.thrym.app.presentation.common.setLoadContentDescription
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.presentation.common.currentLocale
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPrefillSource
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Surface
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import com.thrym.app.presentation.theme.AthleticLabel
import com.thrym.app.presentation.theme.IconSize
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText

@Composable
internal fun ExerciseCard(
    exerciseWithSets: ExerciseWithSets,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    nextSetRecommendation: NextSetRecommendationUi?,
    defaultWarmupFlag: Boolean,
    intensitySystem: IntensitySystem,
    unitSystem: UnitSystem,
    plateCalculatorEnabled: Boolean,
    availablePlates: List<Double>,
    barbellWeightKg: Double,
    isLogging: Boolean,
    logSuccessSubmissions: Set<Long>,
    updateInFlightBySet: Map<Long, Int>,
    updateSuccessCountBySet: Map<Long, Int>,
    setIntentions: Map<Long, SetIntention>,
    setIntentionsLoaded: Boolean,
    setIntentionsFailed: Boolean,
    /** Record markers of this workout's sets by set id, see `SessionSetBadges`. */
    setBadges: Map<Long, SessionSetBadge> = emptyMap(),
    onLogSet: (Int, Double, SetType, String, Long, SetIntention?, LoadParts?) -> Unit,
    onUpdateSet: (Long, Int, Double, String, SetIntention?, LoadParts?) -> Unit,
    onDeleteSet: (Long) -> Unit,
    haptic: HapticFeedbackHelper,
    moveControls: ExerciseMoveControls? = null,
    /** Applied to the input of the next planned set, the target of the superset jump. */
    nextSetEntryModifier: Modifier = Modifier,
    /** Set in the simple workout view, which draws the open exercise as [SimpleExerciseCard]. */
    simpleTapGuard: LogTapGuard? = null,
    simpleDrafts: SimpleSetDrafts = SimpleSetDrafts(),
    /** What a cardio exercise needs instead of the set input, see [CardioExerciseCard]. */
    cardio: CardioCardInput,
    /** Set on plan slots: the menu entry "Replace exercise" and the alternative chips. */
    swap: ExerciseSwapCardInput? = null
) {
    if (exerciseWithSets.exercise.category.isCardio) {
        CardioExerciseCard(
            exerciseWithSets = exerciseWithSets,
            simple = simpleTapGuard != null,
            expanded = expanded,
            onToggleExpanded = onToggleExpanded,
            tracksIntensity = intensitySystem != IntensitySystem.OFF,
            unitSystem = unitSystem,
            isLogging = isLogging,
            updateInFlightBySet = updateInFlightBySet,
            updateSuccessCountBySet = updateSuccessCountBySet,
            input = cardio,
            onDeleteSet = onDeleteSet,
            haptic = haptic,
            moveControls = moveControls,
            openBlockModifier = nextSetEntryModifier,
            swap = swap
        )
        return
    }
    if (simpleTapGuard != null) {
        // Its own place in the composition: switching the view drops every value not yet logged.
        SimpleExerciseCard(
            exerciseWithSets = exerciseWithSets,
            intensitySystem = intensitySystem,
            unitSystem = unitSystem,
            isLogging = isLogging,
            logSuccessSubmissions = logSuccessSubmissions,
            updateInFlightBySet = updateInFlightBySet,
            updateSuccessCountBySet = updateSuccessCountBySet,
            setIntentions = setIntentions,
            setBadges = setBadges,
            tapGuard = simpleTapGuard,
            drafts = simpleDrafts,
            onLogSet = onLogSet,
            onUpdateSet = onUpdateSet,
            onDeleteSet = onDeleteSet,
            haptic = haptic,
            moveControls = moveControls,
            activeRowModifier = nextSetEntryModifier,
            swap = swap
        )
        return
    }
    val dims = thrymDimens
    val planTarget = exerciseWithSets.planTarget
    val previousSession = exerciseWithSets.previousSession
    val rowIntensitySystem = exerciseWithSets.rowIntensitySystem(intensitySystem)
    val addedLoad = exerciseWithSets.exercise.tracksAddedLoad
    val category = exerciseWithSets.exercise.category.name
    val loadDistribution = exerciseWithSets.usesLoadDistribution
    // RPE_RIR plan targets show what to enter into the intensity field; the
    // stored RPE is 10 - RIR when the RIR scale is active, so the hint mirrors
    // the displayed scale. A missing value would otherwise surface as
    // RPE_MISSING with no indication that the field needs input.
    val intensityPlaceholder = (planTarget?.config as? ProgressionConfig.RpeRir)?.let { config ->
        val hint = when (rowIntensitySystem) {
            IntensitySystem.RIR -> 10.0 - config.targetRpe
            else -> config.targetRpe
        }
        formatRpeValue(hint)
    }
    var showPreviousSession by remember(exerciseWithSets.key) { mutableStateOf(false) }
    val loggedSets = exerciseWithSets.loggedSets
    val completedWorkSets = loggedSets.count { (it.setType == SetType.NORMAL || it.setType == SetType.FAILURE) }
    val slots = planTarget?.loggingSlots().orEmpty()
    val targetSetCount = slots.size

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        // Liquid Glass lifts the open exercise to the strong glass level.
        tone = if (expanded && isLiquidGlass()) ThrymSurfaceTone.ELEVATED else ThrymSurfaceTone.MUTED,
        alpha = 1f
    ) {
        Column(modifier = Modifier.padding(dims.spacingMd)) {
            val exerciseName = exerciseWithSets.exercise.localizedName()
            val openSlots = exerciseWithSets.openSlotCount()
            val isDone = planTarget != null && targetSetCount > 0 && openSlots == 0
            ExerciseCardHead(
                name = exerciseName,
                expanded = expanded,
                onToggleExpanded = onToggleExpanded,
                plannedCount = targetSetCount,
                openCount = openSlots,
                loggedCount = loggedSets.size,
                moveControls = moveControls,
                replacedName = exerciseWithSets.replaced?.original?.localizedName(),
                menuItems = swapMenuItems(swap, isLogging)
            ) {
                // The exercise carries the strongest marker of its sets: a mark before "PR".
                // It sits under the name so that a long name does not break inside a word.
                val exerciseBadges = loggedSets.mapNotNull { setBadges[it.id] }
                (exerciseBadges.firstOrNull { it.mark != null } ?: exerciseBadges.firstOrNull())?.let {
                    RecordMarker(it, Modifier.padding(top = 2.dp))
                }
            }

            val usesPercent = exerciseWithSets.usesPercent
            if (planTarget != null) {
                if (usesPercent && isDone && !expanded) {
                    Text(
                        text = stringResource(R.string.workout_exercise_done),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.semanticText.success
                    )
                }
                ProgramLines(exerciseWithSets, unitSystem, details = expanded)
                val targetText = if (
                    planTarget.target.weightKg != 0.0 ||
                    planTarget.isBodyweightTarget(previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg))
                ) {
                    stringResource(
                        id = WorkoutR.string.workout_audit_plan_target_with_weight,
                        planTarget.target.sets,
                        planTarget.target.reps,
                        setLoadText(planTarget.target.weightKg, unitSystem, addedLoad)
                    )
                } else {
                    stringResource(
                        id = WorkoutR.string.workout_audit_plan_target_no_weight,
                        planTarget.target.sets,
                        planTarget.target.reps
                    )
                }
                // With percentages every set has its own weight and reps, so there is no one target.
                if (!usesPercent) Text(
                    text = if (isDone && !expanded) {
                        "${stringResource(R.string.workout_exercise_done)} · $targetText"
                    } else {
                        targetText
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDone) MaterialTheme.semanticText.success else MaterialTheme.accentText
                )
                if (expanded) Text(
                    text = stringResource(
                        id = R.string.workout_progression_scheme,
                        progressionSchemeLabel(planTarget.config)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (expanded && previousSession?.lastWorkSetReachedTarget == true) {
                    Text(
                        text = stringResource(id = R.string.workout_previous_last_set_target_reached),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.semanticText.success
                    )
                }
                if (expanded && !usesPercent && completedWorkSets >= planTarget.target.sets) {
                    Text(
                        text = stringResource(id = R.string.workout_target_completed),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.semanticText.success
                    )
                }
                // Under target and scheme, open or closed like on iOS: one tap swaps also from a closed card.
                ReplacedSlotNotes(exerciseWithSets)
                swap?.let { SwapChipsRow(exerciseWithSets.swapChips, enabled = !isLogging, onSwap = it.onSwapTo) }
            } else {
                // B's sets left behind after "back to A" keep saying that they do not count.
                ReplacedSlotNotes(exerciseWithSets)
            }

            if (expanded) {
                if (previousSession != null) {
                    PreviousSessionDisclosure(
                        previousSession = previousSession,
                        atPlanPosition = usesPercent,
                        expanded = showPreviousSession,
                        onToggle = { showPreviousSession = !showPreviousSession },
                        addedLoad = addedLoad,
                        intensitySystem = rowIntensitySystem,
                        unitSystem = unitSystem
                    )
                }
                Spacer(modifier = Modifier.height(dims.spacingXs))

                if (planTarget != null && targetSetCount > 0) {
                    val matched = com.thrym.shared.plans.PlannedSets.matchedIndices(slots, loggedSets.map { it.setType.name })
                    val nextSlotIndex = matched.indexOfFirst { it == null }

                    for (setIndex in 1..targetSetCount) {
                        val slot = slots[setIndex - 1]
                        val matchingSet = matched[setIndex - 1]?.let { loggedSets[it] }
                        if (matchingSet != null) {
                            LoggedSetRow(
                                set = matchingSet,
                                badge = setBadges[matchingSet.id],
                                displayNumber = setIndex,
                                intention = setIntentions[matchingSet.id],
                                intentionFailed = setIntentionsFailed,
                                intensitySystem = rowIntensitySystem,
                                unitSystem = unitSystem,
                                addedLoad = addedLoad,
                                category = category,
                                loadDistribution = loadDistribution,
                                plateCalculatorEnabled = plateCalculatorEnabled,
                                availablePlates = availablePlates,
                                barbellWeightKg = barbellWeightKg,
                                isUpdating = (updateInFlightBySet[matchingSet.id] ?: 0) > 0,
                                updateSuccessCount = updateSuccessCountBySet[matchingSet.id] ?: 0,
                                onUpdateSet = onUpdateSet,
                                onDeleteSet = onDeleteSet,
                                haptic = haptic
                            )
                        } else {
                            val isNextToLog = setIndex - 1 == nextSlotIndex
                            if (isNextToLog) {
                                val draft = exerciseWithSets.planSlotDraft(slot, unitSystem)
                                val entry = draft.entry
                                val coachHint = nextSetRecommendation?.recommendedWeightKg?.let {
                                    stringResource(
                                        WorkoutR.string.workout_audit_coach_suggestion,
                                        "${formatWeightValue(it, unitSystem)} ${WeightFormatting.unitLabel(unitSystem)}"
                                    )
                                }
                                ActiveSetCockpitCard(
                                    setNumber = setIndex,
                                    setType = slot.slotSetType(),
                                    isExtraOrAdHoc = false,
                                    isEditMode = false,
                                    coachHint = coachHint,
                                    valueSource = stringResource(
                                        when (draft.loadPrefill?.source) {
                                            LoadPrefillSource.PREVIOUS_SAME_SET,
                                            LoadPrefillSource.PREVIOUS_LAST_SET -> R.string.workout_value_source_last_workout
                                            LoadPrefillSource.THIS_WORKOUT -> R.string.workout_value_source_last_set
                                            LoadPrefillSource.FALLBACK, null -> when (draft.weightSource) {
                                                PlanSlotWeightSource.LAST_SET -> R.string.workout_value_source_last_set
                                                PlanSlotWeightSource.LAST_WORKOUT -> R.string.workout_value_source_last_workout
                                                PlanSlotWeightSource.PLAN, null -> R.string.workout_value_source_plan
                                            }
                                        }
                                    ),
                                    coachRecommendation = nextSetRecommendation,
                                    defaultWeight = entry.text,
                                    weightPlaceholder = entry.placeholder,
                                    defaultReps = draft.reps,
                                    repsPlaceholder = draft.repsPlaceholder,
                                    goal = draft.goal,
                                    defaultIntensity = "",
                                    intensityPlaceholder = intensityPlaceholder,
                                    intensitySystem = rowIntensitySystem,
                                    unitSystem = unitSystem,
                                    addedLoad = addedLoad,
                                    assistance = entry.assistance,
                                    loadDistribution = loadDistribution && !entry.assistance,
                                    defaultLoadParts = draft.loadPrefill?.parts,
                                    locked = isLogging,
                                    completedSubmissions = logSuccessSubmissions,
                                    plateCalculatorEnabled = plateCalculatorEnabled,
                                    availablePlates = availablePlates,
                                    barbellWeightKg = barbellWeightKg,
                                    haptic = haptic,
                                    intentionFailed = setIntentionsFailed,
                                    onLog = onLogSet,
                                    modifier = nextSetEntryModifier
                                )
                            } else {
                                PlannedSetPreviewRow(
                                    setNumber = setIndex,
                                    targetWeightKg = slot.weightKg,
                                    targetReps = slot.reps.toString(),
                                    unitSystem = unitSystem,
                                    addedLoad = addedLoad,
                                    goal = slot.goal()
                                )
                            }
                        }
                    }

                    loggedSets.filterIndexed { index, _ -> index !in matched.filterNotNull() }.forEach { set ->
                        LoggedSetRow(
                            set = set,
                            badge = setBadges[set.id],
                            intention = setIntentions[set.id],
                            intentionFailed = setIntentionsFailed,
                            intensitySystem = rowIntensitySystem,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad,
                            category = category,
                            loadDistribution = loadDistribution,
                            plateCalculatorEnabled = plateCalculatorEnabled,
                            availablePlates = availablePlates,
                            barbellWeightKg = barbellWeightKg,
                            isUpdating = (updateInFlightBySet[set.id] ?: 0) > 0,
                            updateSuccessCount = updateSuccessCountBySet[set.id] ?: 0,
                            onUpdateSet = onUpdateSet,
                            onDeleteSet = onDeleteSet,
                            haptic = haptic
                        )
                    }

                    Spacer(modifier = Modifier.height(dims.spacingXs))

                    var showExtraInput by remember { mutableStateOf(false) }
                    AnimatedVisibility(visible = showExtraInput) {
                        val nextExtraSetNumber = loggedSets.size + 1
                        val draft = exerciseWithSets.extraSetDraft(unitSystem)
                        val entry = draft.entry
                        ActiveSetCockpitCard(
                            setNumber = nextExtraSetNumber,
                            setType = if (defaultWarmupFlag) SetType.WARMUP else SetType.NORMAL,
                            isExtraOrAdHoc = true,
                            isEditMode = false,
                            coachHint = null,
                            defaultWeight = entry.text,
                            weightPlaceholder = entry.placeholder,
                            defaultReps = draft.reps,
                            repsPlaceholder = draft.repsPlaceholder,
                            defaultIntensity = "",
                            intensityPlaceholder = intensityPlaceholder,
                            intensitySystem = rowIntensitySystem,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad,
                            assistance = entry.assistance,
                            loadDistribution = loadDistribution && !entry.assistance,
                            defaultLoadParts = draft.loadPrefill?.parts,
                            locked = isLogging,
                            completedSubmissions = logSuccessSubmissions,
                            plateCalculatorEnabled = plateCalculatorEnabled,
                            availablePlates = availablePlates,
                            barbellWeightKg = barbellWeightKg,
                            haptic = haptic,
                            intentionFailed = setIntentionsFailed,
                            onLog = onLogSet,
                            onCancelEdit = { showExtraInput = false }
                        )
                    }
                    if (!showExtraInput) {
                        TextButton(onClick = { showExtraInput = true }, colors = ThrymInteractiveColors.textButton()) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(id = R.string.workout_add_extra_set))
                        }
                    }
                } else {
                    loggedSets.forEach { set ->
                        LoggedSetRow(
                            set = set,
                            badge = setBadges[set.id],
                            intention = setIntentions[set.id],
                            intentionFailed = setIntentionsFailed,
                            intensitySystem = rowIntensitySystem,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad,
                            category = category,
                            loadDistribution = loadDistribution,
                            plateCalculatorEnabled = plateCalculatorEnabled,
                            availablePlates = availablePlates,
                            barbellWeightKg = barbellWeightKg,
                            isUpdating = (updateInFlightBySet[set.id] ?: 0) > 0,
                            updateSuccessCount = updateSuccessCountBySet[set.id] ?: 0,
                            onUpdateSet = onUpdateSet,
                            onDeleteSet = onDeleteSet,
                            haptic = haptic
                        )
                    }

                    Spacer(modifier = Modifier.height(dims.spacingXs))

                    val nextSetNumber = loggedSets.size + 1
                    val draft = exerciseWithSets.freeSetDraft(unitSystem)
                    val entry = draft.entry
                    ActiveSetCockpitCard(
                        setNumber = nextSetNumber,
                        setType = if (defaultWarmupFlag) SetType.WARMUP else SetType.NORMAL,
                        isExtraOrAdHoc = true,
                        isEditMode = false,
                        coachHint = null,
                        defaultWeight = entry.text,
                        weightPlaceholder = entry.placeholder,
                        defaultReps = draft.reps,
                        repsPlaceholder = draft.repsPlaceholder,
                        defaultIntensity = "",
                        intensityPlaceholder = intensityPlaceholder,
                        intensitySystem = rowIntensitySystem,
                        unitSystem = unitSystem,
                        addedLoad = addedLoad,
                        assistance = entry.assistance,
                        loadDistribution = loadDistribution && !entry.assistance,
                        defaultLoadParts = draft.loadPrefill?.parts,
                        locked = isLogging,
                        completedSubmissions = logSuccessSubmissions,
                        plateCalculatorEnabled = plateCalculatorEnabled,
                        availablePlates = availablePlates,
                        barbellWeightKg = barbellWeightKg,
                        haptic = haptic,
                        intentionFailed = setIntentionsFailed,
                        onLog = onLogSet
                    )
                    if (loggedSets.isEmpty() && previousSession?.sets?.let(::previousWorkoutWorkSet) != null) {
                        Text(stringResource(WorkoutR.string.workout_previous_values_editable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                nextSetRecommendation?.let { recommendation ->
                    NextSetRecommendationChips(
                        recommendation = recommendation,
                        unitSystem = unitSystem,
                        modifier = Modifier.padding(top = dims.spacingXs)
                    )
                }
            }
        }
    }
}

/** The head of a detailed exercise card: name, progress, moving, and a tap to open or close it. */
@Composable
internal fun ExerciseCardHead(
    name: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    /** Sets the plan asks for, 0 without a plan; then only the logged sets count. */
    plannedCount: Int,
    openCount: Int,
    loggedCount: Int,
    moveControls: ExerciseMoveControls?,
    /** The planned exercise when the slot is replaced; shown as "instead of A" under [name]. */
    replacedName: String? = null,
    /** The card menu, such as "Replace exercise"; shown open or closed, also in a superset. */
    menuItems: List<ExerciseMenuItem> = emptyList(),
    marker: @Composable () -> Unit = {}
) {
    val dims = thrymDimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(
                    if (expanded) R.string.workout_exercise_collapse_cd else R.string.workout_exercise_expand_cd,
                    name
                ),
                onClick = onToggleExpanded
            )
            .padding(vertical = dims.spacingXs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val spokenName = replacedName?.let { stringResource(WorkoutR.string.workout_swap_replaces_cd, name, it) }
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = spokenName?.let { Modifier.semantics { contentDescription = it } } ?: Modifier
            )
            replacedName?.let { ReplacedInsteadOfLine(it) }
            marker()
        }
        val progressText = when {
            plannedCount > 0 -> stringResource(R.string.workout_exercise_progress, plannedCount - openCount, plannedCount)
            loggedCount > 0 -> loggedCount.toString()
            else -> null
        }
        progressText?.let {
            Text(
                text = it,
                style = AthleticLabel,
                color = if (plannedCount > 0 && openCount == 0) {
                    MaterialTheme.semanticText.success
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = dims.spacingXs)
            )
        }
        if (expanded && moveControls != null) {
            ExerciseMoveButtons(
                controls = moveControls,
                moveUpDescription = stringResource(WorkoutR.string.workout_exercise_move_up_cd, name),
                moveDownDescription = stringResource(WorkoutR.string.workout_exercise_move_down_cd, name)
            )
        }
        if (menuItems.isNotEmpty()) {
            ExerciseMenu(exerciseName = name, moveControls = null, items = menuItems)
        }
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(IconSize.sm)
        )
    }
}

/**
 * What was logged for the exercise in the previous matching workout: one line with its last work
 * set ("Last workout: 60 kg × 8 reps") that opens to the list of all its sets. Same on iOS
 * (`IOSWorkoutLastSets`). With percentages ([atPlanPosition]) the last set says little, so the line
 * names what the list holds: the sets of this very card.
 */
@Composable
internal fun PreviousSessionDisclosure(
    previousSession: PreviousExerciseSessionUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    addedLoad: Boolean,
    intensitySystem: IntensitySystem,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
    atPlanPosition: Boolean = false
) {
    val dims = thrymDimens
    val lastSet = previousWorkoutWorkSet(previousSession.sets)
    val summary = if (atPlanPosition) stringResource(WorkoutR.string.training_max_recent_sets_position) else lastSet?.let {
        stringResource(
            WorkoutR.string.workout_previous_session_summary,
            previousSetValueText(it, unitSystem, addedLoad)
        )
    } ?: stringResource(WorkoutR.string.workout_previous_session)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(
                        if (expanded) R.string.workout_previous_hide_cd else R.string.workout_previous_show_cd
                    ),
                    onClick = onToggle
                )
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(IconSize.sm)
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(IconSize.sm)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(animationSpec = spring()),
            exit = fadeOut() + shrinkVertically(animationSpec = spring())
        ) {
            PreviousSessionSets(
                previousSession = previousSession,
                addedLoad = addedLoad,
                intensitySystem = intensitySystem,
                unitSystem = unitSystem,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PreviousSessionSets(
    previousSession: PreviousExerciseSessionUi,
    addedLoad: Boolean,
    intensitySystem: IntensitySystem,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    Column(
        modifier = modifier
            .background(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                shape = MaterialTheme.shapes.small
            )
            .padding(dims.spacingSm),
        verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
    ) {
        Text(
            text = previousSession.sessionStart.format(DateFormatting.weekdayDayMonth(currentLocale())),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        previousSession.sets.forEach { set ->
            PreviousSessionSetRow(set, addedLoad, intensitySystem, unitSystem)
        }
    }
}

/** "2   60 kg × 8 reps   RPE 8"; the set type only shows when it is not a normal work set. */
@Composable
private fun PreviousSessionSetRow(
    set: WorkoutSet,
    addedLoad: Boolean,
    intensitySystem: IntensitySystem,
    unitSystem: UnitSystem
) {
    val type = if (set.setType == SetType.NORMAL) null else stringResource(set.setType.labelRes())
    val intensity = formatIntensity(set.rpe, intensitySystem, currentLocale())
        .takeIf { it.isNotEmpty() }
        ?.let { "${intensitySystem.label()} $it" }
    val value = previousSetValueText(set, unitSystem, addedLoad)
    val spokenLoad = setLoadContentDescription(set, unitSystem, addedLoad)
    val spokenValue = spokenLoad?.let { setValueText(it, set.reps) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)
    ) {
        Text(
            text = set.setNumber.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 20.dp).alignByBaseline()
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline()
                .then(if (spokenValue != null) Modifier.semantics { contentDescription = spokenValue } else Modifier)
        )
        val detail = listOfNotNull(type, intensity).joinToString(" · ")
        if (detail.isNotEmpty()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline()
            )
        }
    }
}

/** "60 kg × 8 reps", with a stored distribution "50 kg (20 · 20 · 10) × 8 reps". */
@Composable
private fun previousSetValueText(set: WorkoutSet, unitSystem: UnitSystem, addedLoad: Boolean): String =
    setValueText(setLoadTextWithDistribution(set, unitSystem, addedLoad), set.reps)

@Composable
private fun setValueText(load: String, reps: Int): String = stringResource(
    WorkoutR.string.workout_bodyweight_set_value,
    load,
    reps,
    pluralStringResource(R.plurals.common_reps_unit, reps)
)

@Composable
internal fun NextSetRecommendationChips(
    recommendation: NextSetRecommendationUi,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    val weightText = formatWeightValue(recommendation.recommendedWeightKg, unitSystem)
    val delta = recommendation.recommendedWeightKg - recommendation.lastWeightKg
    val loadText = if (kotlin.math.abs(delta) < 0.05) {
        stringResource(id = R.string.workout_autoregulation_next_set, weightText)
    } else {
        stringResource(
            id = R.string.workout_autoregulation_next_set_delta,
            weightText,
            WeightFormatting.formatWeightDelta(delta, unitSystem)
        )
    }
    val accent = if (recommendation.isOvershoot) {
        MaterialTheme.semantic.danger
    } else {
        MaterialTheme.semantic.sky
    }
    val accentText = if (recommendation.isOvershoot) {
        MaterialTheme.semanticText.danger
    } else {
        MaterialTheme.semanticText.sky
    }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dims.spacingXs),
        verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
    ) {
        recommendation.targetRpe?.let { target ->
            RecommendationPill(
                text = stringResource(id = R.string.workout_autoregulation_target_rpe, formatRpeValue(target)),
                color = MaterialTheme.semantic.sky,
                textColor = MaterialTheme.semanticText.sky
            )
        }
        if (recommendation.isOvershoot) {
            RecommendationPill(
                text = stringResource(
                    id = R.string.workout_autoregulation_overshoot,
                    formatRpeValue(recommendation.lastRpe)
                ),
                color = MaterialTheme.semantic.danger,
                textColor = MaterialTheme.semanticText.danger
            )
        }
        RecommendationPill(
            text = stringResource(WorkoutR.string.workout_audit_coach_suggestion, loadText),
            color = accent,
            textColor = accentText
        )
        recommendation.backoffWeightKg?.let { backoff ->
            RecommendationPill(
                text = stringResource(
                    id = R.string.workout_autoregulation_backoff_set,
                    formatWeightValue(backoff, unitSystem)
                ),
                color = MaterialTheme.semantic.danger,
                textColor = MaterialTheme.semanticText.danger
            )
        }
    }
}

@Composable
internal fun RecommendationPill(
    text: String,
    color: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun PlannedSetPreviewRow(
    setNumber: Int,
    targetWeightKg: Double?,
    targetReps: String?,
    unitSystem: UnitSystem,
    addedLoad: Boolean = false,
    modifier: Modifier = Modifier,
    goal: SetGoal? = null
) {
    val dims = thrymDimens
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = dims.spacingXs),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(6.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = setNumber.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val loadLabel = targetWeightKg?.let { setLoadText(it, unitSystem, addedLoad) }
            val strings = rememberUiStrings()
            val targetDesc = buildString {
                if (loadLabel != null) append(loadLabel)
                val minimum = goal?.amrapMinimum
                if (minimum != null) {
                    append(" × ")
                    append(strings.minimumRepsText(minimum))
                } else if (targetReps != null) {
                    if (isNotEmpty()) append(" × ")
                    append(targetReps)
                    append(" ")
                    append(
                        targetReps.toIntOrNull()?.let { pluralStringResource(R.plurals.common_reps_unit, it) }
                            ?: stringResource(R.string.common_reps_short)
                    )
                }
                goal?.percent?.let { append(" · ${formatPercent(it, strings.locale)}") }
            }
            val spoken = goal?.let { stringResource(R.string.workout_planned_set_preview, setNumber, setGoalSpokenText(it, unitSystem, withReps = true)) }

            Text(
                modifier = if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken } else Modifier,
                text = stringResource(R.string.workout_planned_set_preview, setNumber, targetDesc.ifEmpty { "-" }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                fontWeight = FontWeight.Medium
            )
        }
    }
}
