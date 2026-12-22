package com.thrym.app.presentation.workout

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.cardio.CardioDraftSaver
import com.thrym.app.presentation.cardio.CardioFields
import com.thrym.app.presentation.cardio.CardioRpePicker
import com.thrym.app.presentation.cardio.cardioDraft
import com.thrym.app.presentation.cardio.cardioPlanTarget
import com.thrym.app.presentation.cardio.cardioResult
import com.thrym.app.presentation.cardio.cardioTarget
import com.thrym.app.presentation.cardio.rememberCardioFocus
import com.thrym.app.presentation.common.HapticFeedbackHelper
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioField
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioReading
import com.thrym.shared.workout.CardioBlock
import com.thrym.feature.workout.R as WorkoutR

/** What the cardio cards of a workout share, and how their blocks are stored. The RPE goes as typed. */
internal class CardioCardInput(
    val entries: CardioEntries,
    val tapGuard: LogTapGuard,
    val deloadActive: Boolean,
    val onLog: (block: CardioBlock, rpe: String, submissionId: Long) -> Unit,
    val onUpdate: (setId: Long, block: CardioBlock, rpe: String) -> Unit
)

/**
 * A cardio exercise in the running workout: its target, last time, the logged blocks, the open
 * one and those still to come. One block with time, distance or intervals takes the place of a
 * set with weight and reps. Both workout views use this card; the [simple] one asks for no effort
 * and puts the rarer actions into a menu.
 */
@Composable
internal fun CardioExerciseCard(
    exerciseWithSets: ExerciseWithSets,
    simple: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    /** The athlete rates sets by RPE or RIR. */
    tracksIntensity: Boolean,
    unitSystem: UnitSystem,
    isLogging: Boolean,
    updateInFlightBySet: Map<Long, Int>,
    updateSuccessCountBySet: Map<Long, Int>,
    input: CardioCardInput,
    onDeleteSet: (Long, Int) -> Unit,
    haptic: HapticFeedbackHelper,
    moveControls: ExerciseMoveControls?,
    /** Applied to the open block, the target of the jump to this exercise. */
    openBlockModifier: Modifier,
    /** Set on plan slots: the menu entry "Replace exercise" and the alternative chips. */
    swap: ExerciseSwapCardInput? = null
) {
    val dims = thrymDimens
    val name = exerciseWithSets.exercise.localizedName()
    val logged = exerciseWithSets.loggedSets
    val planTarget = exerciseWithSets.planTarget
    val plannedCount = planTarget?.loggingSlots()?.size ?: 0
    // The number of logged blocks a further block was asked for at; it goes once that is logged.
    var extraAt by rememberSaveable { mutableIntStateOf(-1) }
    val isPlannedOpen = plannedCount == 0 || logged.size < plannedCount
    val isExtraOpen = !isPlannedOpen && extraAt == logged.size
    val addBlock = { extraAt = logged.size }

    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = if ((simple || expanded) && isLiquidGlass()) ThrymSurfaceTone.ELEVATED else ThrymSurfaceTone.MUTED,
        alpha = 1f
    ) {
        Column(Modifier.padding(dims.spacingMd), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            if (simple) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SwapAwareTitle(exerciseWithSets, name, MaterialTheme.typography.titleLarge, Modifier.weight(1f))
                    ExerciseMenu(
                        exerciseName = name,
                        moveControls = moveControls,
                        // While a block is open, that block is the further one.
                        items = listOf(
                            ExerciseMenuItem(
                                stringResource(R.string.cardio_block_add),
                                enabled = !isPlannedOpen && !isExtraOpen,
                                onClick = addBlock
                            )
                        ) + swapMenuItems(swap, isLogging)
                    )
                }
            } else {
                ExerciseCardHead(
                    name = name,
                    expanded = expanded,
                    onToggleExpanded = onToggleExpanded,
                    plannedCount = plannedCount,
                    openCount = (plannedCount - logged.size).coerceAtLeast(0),
                    loggedCount = logged.size,
                    moveControls = moveControls,
                    replacedName = exerciseWithSets.replaced?.original?.localizedName(),
                    menuItems = swapMenuItems(swap, isLogging)
                )
            }
            CardioTargetLines(exerciseWithSets, unitSystem, isPlannedOpen, expanded = simple || expanded, input.deloadActive)
            // Open or closed, like on iOS: one tap swaps also from a closed card.
            ReplacedSlotNotes(exerciseWithSets)
            swap?.let { SwapChipsRow(exerciseWithSets.swapChips, enabled = !isLogging, onSwap = it.onSwapTo) }
            if (!simple && !expanded) return@Column

            LastCardioLine(exerciseWithSets, unitSystem)
            logged.forEachIndexed { index, set ->
                key(set.id) {
                    LoggedCardioBlock(
                        number = index + 1,
                        set = set,
                        row = exerciseWithSets,
                        unitSystem = unitSystem,
                        showsRpe = tracksIntensity,
                        editsRpe = tracksIntensity && (!simple || set.rpe != null),
                        isUpdating = (updateInFlightBySet[set.id] ?: 0) > 0,
                        updateSuccessCount = updateSuccessCountBySet[set.id] ?: 0,
                        input = input,
                        onDelete = { onDeleteSet(set.id, index + 1) },
                        haptic = haptic
                    )
                }
            }
            if (isPlannedOpen || isExtraOpen) {
                OpenCardioBlock(
                    row = exerciseWithSets,
                    number = logged.size + 1,
                    unitSystem = unitSystem,
                    showsRpe = tracksIntensity && !simple,
                    isLogging = isLogging,
                    input = input,
                    onCancel = if (isExtraOpen) ({ extraAt = -1 }) else null,
                    haptic = haptic,
                    modifier = openBlockModifier
                )
                for (index in logged.size + 1 until plannedCount) {
                    UpcomingCardioBlock(
                        number = index + 1,
                        target = CardioPlan.blockAt(planTarget?.setTargets.orEmpty(), index),
                        row = exerciseWithSets,
                        unitSystem = unitSystem
                    )
                }
            } else {
                Text(
                    // Not "target reached": nothing compares the blocks with the target.
                    text = stringResource(R.string.workout_exercise_done),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.semanticText.success
                )
                if (!simple) {
                    TextButton(onClick = addBlock, colors = ThrymInteractiveColors.textButton()) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.cardio_block_add))
                    }
                }
            }
        }
    }
}

/** "Target 8 × 1:00 / 1:00"; during a deload also that nothing changes here. */
@Composable
private fun CardioTargetLines(
    row: ExerciseWithSets,
    unitSystem: UnitSystem,
    isOpen: Boolean,
    expanded: Boolean,
    deloadActive: Boolean
) {
    val planTarget = row.planTarget ?: return
    val target = rememberUiStrings().cardioPlanTarget(planTarget.target.sets, planTarget.setTargets, row.cardioProfile, unitSystem)
    val text = stringResource(WorkoutR.string.workout_simple_target, target.text)
    val spoken = stringResource(WorkoutR.string.workout_simple_target, target.description)
    val done = stringResource(R.string.workout_exercise_done).takeIf { !isOpen && !expanded }
    Text(
        text = listOfNotNull(done, text).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = if (isOpen) MaterialTheme.accentText else MaterialTheme.semanticText.success,
        modifier = Modifier.semantics { contentDescription = listOfNotNull(done, spoken).joinToString(", ") }
    )
    if (deloadActive && expanded) {
        Text(
            text = stringResource(R.string.cardio_deload_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** "Last time: 30:00 · 5 km · 6:00 min/km", the blocks of one workout with a semicolon between them. */
@Composable
private fun LastCardioLine(row: ExerciseWithSets, unitSystem: UnitSystem) {
    val strings = rememberUiStrings()
    val blocks = row.previousCardioBlocks.map { strings.cardioResult(it, row.cardioProfile, unitSystem) }
    if (blocks.isEmpty()) return
    val spoken = stringResource(R.string.cardio_last_time, blocks.joinToString("; ") { it.description })
    Text(
        text = stringResource(R.string.cardio_last_time, blocks.joinToString("; ") { it.text }),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { contentDescription = spoken }
    )
}

/** A logged block; a tap corrects it in place. */
@Composable
private fun LoggedCardioBlock(
    number: Int,
    set: WorkoutSet,
    row: ExerciseWithSets,
    unitSystem: UnitSystem,
    showsRpe: Boolean,
    editsRpe: Boolean,
    isUpdating: Boolean,
    updateSuccessCount: Int,
    input: CardioCardInput,
    onDelete: () -> Unit,
    haptic: HapticFeedbackHelper
) {
    val block = set.cardio ?: return
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var correctionsBefore by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(updateSuccessCount) {
        if (isEditing && isCorrectionStored(correctionsBefore, updateSuccessCount)) {
            isEditing = false
            haptic.confirm()
        }
    }
    if (isEditing) {
        EditCardioBlock(
            number = number,
            set = set,
            block = block,
            row = row,
            unitSystem = unitSystem,
            showsRpe = editsRpe,
            isUpdating = isUpdating,
            onSave = { edited, rpe ->
                correctionsBefore = updateSuccessCount
                input.onUpdate(set.id, edited, formatIntensityInput(rpe, IntensitySystem.RPE))
            },
            onCancel = { isEditing = false },
            onDelete = {
                haptic.reject()
                isEditing = false
                onDelete()
            }
        )
        return
    }
    val result = rememberUiStrings().cardioResult(block, row.cardioProfile, unitSystem)
    val effort = formatIntensity(set.rpe, IntensitySystem.RPE).takeIf { showsRpe && it.isNotEmpty() }
        ?.let { stringResource(WorkoutR.string.workout_intensity_value, IntensitySystem.RPE.label(), it) }
    val description = stringResource(
        R.string.cardio_block_done_cd, number, listOfNotNull(result.description, effort).joinToString(", ")
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.cardio_block_edit)) {
                // The second tap of a double tap on the log button lands here.
                if (input.tapGuard.isSettled(SystemClock.uptimeMillis())) {
                    correctionsBefore = null
                    isEditing = true
                    haptic.confirm()
                }
            }
            .testTag("cardio_logged_$number"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f))
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clearAndSetSemantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.semanticText.success,
                modifier = Modifier.size(20.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = listOfNotNull(stringResource(R.string.cardio_block_n, number), effort).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = result.text,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold
                )
            }
            Icon(
                Icons.Default.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditCardioBlock(
    number: Int,
    set: WorkoutSet,
    block: CardioBlock,
    row: ExerciseWithSets,
    unitSystem: UnitSystem,
    showsRpe: Boolean,
    isUpdating: Boolean,
    onSave: (CardioBlock, Double?) -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val strings = rememberUiStrings()
    var draft by rememberSaveable(unitSystem, stateSaver = CardioDraftSaver) {
        mutableStateOf(strings.cardioDraft(block, row.cardioProfile, unitSystem))
    }
    var rpe by rememberSaveable { mutableStateOf(set.rpe) }
    var problem by remember { mutableStateOf<CardioReading?>(null) }
    val focus = rememberCardioFocus()
    CardioBlockSurface {
        CardioBlockTitle(number)
        CardioFields(
            draft = draft,
            profile = row.cardioProfile,
            unitSystem = unitSystem,
            onChange = {
                draft = it
                problem = null
            },
            problem = problem,
            focus = focus
        )
        if (showsRpe) CardioRpePicker(rpe, onChange = { rpe = it })
        CardioButton(
            text = stringResource(R.string.common_save),
            description = null,
            enabled = !isUpdating,
            modifier = Modifier.testTag("cardio_save")
        ) {
            val reading = CardioInput.read(draft, row.cardioProfile, unitSystem.toSharedUnit(), stored = block)
            problem = reading.takeIf { it.block == null }
            reading.block?.let { onSave(it, rpe) } ?: focus.request(reading.field)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onDelete, enabled = !isUpdating, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.cardio_block_delete), color = MaterialTheme.semanticText.danger)
            }
            TextButton(onClick = onCancel, enabled = !isUpdating, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    }
}

/** The one block that can be logged: its fields and the button. */
@Composable
private fun OpenCardioBlock(
    row: ExerciseWithSets,
    number: Int,
    unitSystem: UnitSystem,
    showsRpe: Boolean,
    isLogging: Boolean,
    input: CardioCardInput,
    onCancel: (() -> Unit)?,
    haptic: HapticFeedbackHelper,
    modifier: Modifier
) {
    val strings = rememberUiStrings()
    val profile = row.cardioProfile
    val prefill = row.cardioPrefill()
    val entry = input.entries.of(row, unitSystem)
    val draft = entry.draft ?: prefill.draft
    val reading = CardioInput.read(draft, profile, unitSystem.toSharedUnit())
    var problem by remember(number) { mutableStateOf<CardioReading?>(null) }
    val focus = rememberCardioFocus()
    val focusManager = LocalFocusManager.current
    val rowKey = "${row.key.stableListKey()}-cardio-$number"
    DisposableEffect(rowKey) {
        input.tapGuard.rowShown(rowKey, SystemClock.uptimeMillis())
        onDispose { }
    }
    CardioBlockSurface(modifier) {
        CardioBlockTitle(number)
        // The next block gets new fields: none of them should still hold the cursor.
        key(number) {
            CardioFields(
                draft = draft,
                profile = profile,
                unitSystem = unitSystem,
                onChange = {
                    problem = null
                    input.entries.update(row, unitSystem) { typed -> typed.copy(draft = it) }
                },
                problem = problem,
                distanceHintMeters = prefill.distanceHintMeters,
                isDistanceHintPlanned = prefill.isDistanceHintPlanned,
                focus = focus
            )
        }
        if (showsRpe) {
            CardioRpePicker(entry.rpe, onChange = { input.entries.update(row, unitSystem) { typed -> typed.copy(rpe = it) } })
        }
        CardioButton(
            text = stringResource(R.string.cardio_block_log, number),
            description = reading.block?.let {
                stringResource(R.string.cardio_block_log_cd, number, strings.cardioResult(it, profile, unitSystem).description)
            } ?: stringResource(R.string.cardio_block_enter_cd, number),
            enabled = !isLogging,
            modifier = Modifier.testTag("cardio_log")
        ) {
            val block = reading.block
            if (block == null) {
                problem = reading
                haptic.reject()
                focus.request(reading.field)
            } else if (input.tapGuard.tryLog(rowKey, SystemClock.uptimeMillis())) {
                focusManager.clearFocus()
                val submissionId = nextSubmissionId()
                // Typed or prefilled: if storing fails, exactly this is still there.
                input.entries.update(row, unitSystem) {
                    CardioEntry(draft, entry.rpe, submissionId, blocksBefore = number - 1)
                }
                input.onLog(block, formatIntensityInput(entry.rpe.takeIf { showsRpe }, IntensitySystem.RPE), submissionId)
            }
        }
        onCancel?.let {
            TextButton(onClick = it, enabled = !isLogging, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    }
}

@Composable
private fun UpcomingCardioBlock(number: Int, target: CardioBlock?, row: ExerciseWithSets, unitSystem: UnitSystem) {
    val title = stringResource(R.string.cardio_block_n, number)
    val line = target?.let { rememberUiStrings().cardioTarget(it, row.cardioProfile, unitSystem) } ?: PlannedSetsLine("", "")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = listOf(title, line.description).filter { it.isNotEmpty() }.joinToString(", ") },
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        listOf(title, line.text).filter { it.isNotEmpty() }.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CardioBlockSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.10f), shape)
            .border(1.dp, accent.copy(alpha = 0.35f), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)
    ) { content() }
}

@Composable
private fun CardioBlockTitle(number: Int) = Text(
    text = stringResource(R.string.cardio_block_n, number),
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.semantics { heading() }
)

@Composable
private fun CardioButton(text: String, description: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val spoken = if (description == null) modifier else modifier.semantics { contentDescription = description }
    if (isLiquidGlass()) {
        GlassPrimaryButton(text = text, enabled = enabled, onClick = onClick, modifier = spoken, icon = Icons.Default.Check)
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(16.dp),
            modifier = spoken.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
    }
}

private fun Map<CardioField, FocusRequester>.request(field: CardioField?) {
    field?.let(::get)?.requestFocus()
}
