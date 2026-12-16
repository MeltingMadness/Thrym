package com.thrym.app.presentation.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.common.HapticFeedbackHelper
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.setLoadText
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.presentation.theme.AthleticLabel
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.SessionSetBadge
import com.thrym.shared.workout.SetLoad

/**
 * The open exercise in the simple workout view: its name, the plan target, the last workout and
 * the set table; a closed block is a [SimpleClosedBlock]. What the detailed card explains beyond
 * that stays out; the rarer actions are in the menu next to the name. Values come from the same
 * drafts and sets are saved by the same [ActiveSetCockpitCard] as there.
 */
@Composable
internal fun SimpleExerciseCard(
    exerciseWithSets: ExerciseWithSets,
    intensitySystem: IntensitySystem,
    unitSystem: UnitSystem,
    isLogging: Boolean,
    logSuccessSubmissions: Set<Long>,
    updateInFlightBySet: Map<Long, Int>,
    updateSuccessCountBySet: Map<Long, Int>,
    setIntentions: Map<Long, SetIntention>,
    setBadges: Map<Long, SessionSetBadge>,
    tapGuard: LogTapGuard,
    drafts: SimpleSetDrafts,
    onLogSet: (Int, Double, SetType, String, Long, SetIntention?, LoadParts?) -> Unit,
    onUpdateSet: (Long, Int, Double, String, SetIntention?, LoadParts?) -> Unit,
    onDeleteSet: (Long) -> Unit,
    haptic: HapticFeedbackHelper,
    moveControls: ExerciseMoveControls?,
    /** Applied to the active row, the target of the jump to this exercise. */
    activeRowModifier: Modifier,
    /** Set on plan slots: the menu entry "Replace exercise" and the alternative chips. */
    swap: ExerciseSwapCardInput? = null
) {
    val dims = thrymDimens
    val exercise = exerciseWithSets.exercise
    val category = exercise.category.name
    val addedLoad = exercise.tracksAddedLoad
    val rowIntensitySystem = exerciseWithSets.rowIntensitySystem(intensitySystem)
    val previousSession = exerciseWithSets.previousSession
    var showPreviousSession by remember { mutableStateOf(false) }
    // The type picked from the menu for one set. It goes once that set is stored: the row turns
    // as soon as the set is in the list, the state once the submission is confirmed.
    var chosenType by remember { mutableStateOf<SetType?>(null) }
    var chosenSubmission by remember { mutableStateOf<Long?>(null) }
    var setCountAtSubmission by remember { mutableIntStateOf(0) }
    // A type chosen or cancelled now has nothing to do with an earlier submission that failed.
    val chooseType = { type: SetType? ->
        chosenType = type
        chosenSubmission = null
    }
    val setCount = exerciseWithSets.loggedSets.size
    val chosenIsStored = chosenSubmission != null && setCount > setCountAtSubmission
    LaunchedEffect(chosenSubmission, logSuccessSubmissions) {
        if (chosenSubmission != null && chosenSubmission in logSuccessSubmissions) {
            chosenType = null
            chosenSubmission = null
        }
    }

    val rows = simpleSetRows(exerciseWithSets, chosenType.takeUnless { chosenIsStored }, unitSystem)
    val activeRow = rows.firstNotNullOfOrNull { it as? SimpleSetRow.Active }
    val assistanceColumn = activeRow?.draft?.entry?.assistance ?: SetLoad.isAssisted(category)
    // With the exercise in it, values typed for A do not show up when B takes the slot.
    val exerciseKey = "${exerciseWithSets.key.stableListKey()}-${exercise.id}"
    val needsWeight = exerciseWithSets.untouchedZeroNeedsWeight()

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = if (isLiquidGlass()) ThrymSurfaceTone.ELEVATED else ThrymSurfaceTone.MUTED,
        alpha = 1f
    ) {
        Column(modifier = Modifier.padding(dims.spacingMd)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    SwapAwareTitle(exerciseWithSets, exercise.localizedName(), MaterialTheme.typography.titleLarge)
                    ProgramLines(exerciseWithSets, unitSystem, details = true)
                    simpleTargetText(exerciseWithSets, unitSystem)?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.accentText
                        )
                    }
                    ReplacedSlotNotes(exerciseWithSets)
                }
                ExerciseMenu(
                    exerciseName = exercise.localizedName(),
                    moveControls = moveControls,
                    items = listOf(
                        // "Another set" is pointless while the row to log it in is already there.
                        ExerciseMenuItem(
                            stringResource(WorkoutR.string.workout_simple_add_set),
                            enabled = !isLogging && rows.offersAnotherSet()
                        ) { chooseType(SetType.NORMAL) },
                        ExerciseMenuItem(stringResource(WorkoutR.string.workout_simple_warmup_set), !isLogging) { chooseType(SetType.WARMUP) },
                        ExerciseMenuItem(stringResource(WorkoutR.string.workout_simple_drop_set), !isLogging) { chooseType(SetType.DROP_SET) }
                    ) + swapMenuItems(swap, isLogging)
                )
            }
            swap?.let { SwapChipsRow(exerciseWithSets.swapChips, enabled = !isLogging, onSwap = it.onSwapTo) }
            if (previousSession != null) {
                PreviousSessionDisclosure(
                    previousSession = previousSession,
                    atPlanPosition = exerciseWithSets.usesPercent,
                    expanded = showPreviousSession,
                    onToggle = { showPreviousSession = !showPreviousSession },
                    addedLoad = addedLoad,
                    intensitySystem = rowIntensitySystem,
                    unitSystem = unitSystem
                )
            }

            SimpleTableHead(assistance = assistanceColumn, addedLoad = addedLoad, unitSystem = unitSystem)
            rows.forEach { row ->
                when (row) {
                    is SimpleSetRow.Logged -> key("set-${row.set.id}") {
                        val set = row.set
                        LoggedSetRow(
                            set = set,
                            badge = setBadges[set.id],
                            displayNumber = row.number,
                            intention = setIntentions[set.id],
                            intensitySystem = rowIntensitySystem,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad,
                            category = category,
                            loadDistribution = exerciseWithSets.usesLoadDistribution,
                            plateCalculatorEnabled = false,
                            availablePlates = emptyList(),
                            barbellWeightKg = 0.0,
                            isUpdating = (updateInFlightBySet[set.id] ?: 0) > 0,
                            updateSuccessCount = updateSuccessCountBySet[set.id] ?: 0,
                            onUpdateSet = onUpdateSet,
                            onDeleteSet = onDeleteSet,
                            haptic = haptic,
                            simple = SimpleSetInput(
                                rowKey = "$exerciseKey-set-${set.id}",
                                tapGuard = tapGuard,
                                assistanceColumn = assistanceColumn,
                                showIntensity = exerciseWithSets.simpleViewEditsIntensity(set, rowIntensitySystem),
                                needsWeight = needsWeight
                            )
                        )
                    }
                    // The type is part of the key, so an effort entered for a work set never
                    // sticks to a warm-up, whose row does not show it.
                    is SimpleSetRow.Active -> key("active-${row.number}-${row.setType}") {
                        val entry = row.draft.entry
                        val rowKey = "$exerciseKey-active-${row.number}-${row.setType}"
                        val typed = drafts.of(rowKey, unitSystem)
                        ActiveSetCockpitCard(
                            setNumber = row.number,
                            setType = row.setType,
                            defaultWeight = entry.text,
                            weightPlaceholder = entry.placeholder,
                            defaultReps = row.draft.reps,
                            repsPlaceholder = row.draft.repsPlaceholder,
                            goal = row.draft.goal,
                            intensitySystem = rowIntensitySystem,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad,
                            assistance = entry.assistance,
                            loadDistribution = row.draft.loadPrefill != null,
                            defaultLoadParts = row.draft.loadPrefill?.parts,
                            locked = isLogging,
                            completedSubmissions = logSuccessSubmissions,
                            plateCalculatorEnabled = false,
                            availablePlates = emptyList(),
                            barbellWeightKg = 0.0,
                            haptic = haptic,
                            onLog = { reps, weightKg, setType, intensity, submissionId, intention, loadParts ->
                                if (chosenType != null) {
                                    chosenSubmission = submissionId
                                    setCountAtSubmission = setCount
                                }
                                typed.clear()
                                onLogSet(reps, weightKg, setType, intensity, submissionId, intention, loadParts)
                            },
                            onCancelEdit = if (row.chosen && !isLogging) {
                                { chooseType(null) }
                            } else {
                                null
                            },
                            simple = SimpleSetInput(
                                rowKey = rowKey,
                                tapGuard = tapGuard,
                                assistanceColumn = assistanceColumn,
                                showIntensity = exerciseWithSets.simpleViewAsksIntensity(row.setType),
                                needsWeight = needsWeight,
                                draft = typed
                            ),
                            modifier = activeRowModifier
                        )
                    }
                    is SimpleSetRow.Upcoming -> key("upcoming-${row.number}") {
                        SimpleUpcomingSetRow(
                            row = row,
                            assistanceColumn = assistanceColumn,
                            unitSystem = unitSystem,
                            addedLoad = addedLoad
                        )
                    }
                }
            }
            if (exerciseWithSets.isPlanDone()) {
                Text(
                    text = stringResource(
                        if (exerciseWithSets.usesPercent) R.string.workout_exercise_done else R.string.workout_target_completed
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.semanticText.success,
                    modifier = Modifier.padding(top = dims.spacingXs)
                )
            }
        }
    }
}

/**
 * "Target 3 × 8 · 80 kg"; without a plan null, without a plan weight only sets and reps. With
 * percentages every set has its own target, so there is none for the exercise.
 */
@Composable
private fun simpleTargetText(row: ExerciseWithSets, unitSystem: UnitSystem): String? {
    val planTarget = row.planTarget?.takeUnless { row.usesPercent } ?: return null
    val target = planTarget.target
    val previousKg = row.previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg)
    val load = if (target.weightKg != 0.0 || planTarget.isBodyweightTarget(previousKg)) {
        " · " + setLoadText(target.weightKg, unitSystem, row.exercise.tracksAddedLoad)
    } else {
        ""
    }
    return stringResource(WorkoutR.string.workout_simple_target, "${target.sets} × ${target.reps}$load")
}

/**
 * A closed block: the name, "1/3" or the number of logged sets, and a check once it is done. A
 * superset is one line too, because it opens as a whole.
 */
@Composable
internal fun SimpleClosedBlock(rows: List<ExerciseWithSets>, onOpen: () -> Unit) {
    val dims = thrymDimens
    val name = rows.map { it.exercise.localizedName() }.joinToString(" + ")
    val progress = rows.simpleBlockProgress()
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED, alpha = 1f) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(R.string.workout_exercise_expand_cd, name),
                    onClick = onOpen
                )
                .heightIn(min = 52.dp)
                .padding(horizontal = dims.spacingMd, vertical = dims.spacingSm),
            horizontalArrangement = Arrangement.spacedBy(dims.spacingSm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                rows.singleOrNull()?.part?.let {
                    Text(
                        text = cardPartText(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = if (progress.planned > 0) {
                    stringResource(R.string.workout_exercise_progress, progress.logged, progress.planned)
                } else {
                    pluralStringResource(R.plurals.workout_header_progress_free, progress.logged, progress.logged)
                },
                style = AthleticLabel,
                color = if (progress.done) MaterialTheme.semanticText.success else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (progress.done) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(WorkoutR.string.workout_glass_rail_done),
                    tint = MaterialTheme.semanticText.success,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

internal class ExerciseMenuItem(val text: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** The rarer actions of the open exercise: [items], such as a further set, and moving the exercise. */
@Composable
internal fun ExerciseMenu(exerciseName: String, moveControls: ExerciseMoveControls?, items: List<ExerciseMenuItem>) {
    var menuOpen by remember { mutableStateOf(false) }
    val moves = if (moveControls != null && (moveControls.canMoveUp || moveControls.canMoveDown)) {
        listOf(
            ExerciseMenuItem(stringResource(WorkoutR.string.workout_simple_move_up), moveControls.canMoveUp, moveControls.onMoveUp),
            ExerciseMenuItem(stringResource(WorkoutR.string.workout_simple_move_down), moveControls.canMoveDown, moveControls.onMoveDown)
        )
    } else {
        emptyList()
    }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(WorkoutR.string.workout_simple_more_cd, exerciseName),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            (items + moves).forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.text) },
                    enabled = item.enabled,
                    onClick = {
                        menuOpen = false
                        item.onClick()
                    }
                )
            }
        }
    }
}
