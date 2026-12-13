package com.thrym.app.presentation.workout

import androidx.compose.ui.semantics.stateDescription
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.trainingmax.minimumRepsText
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.app.presentation.common.LoadPartsInputFields
import com.thrym.app.presentation.common.setLoadContentDescription
import com.thrym.app.presentation.common.setLoadText
import com.thrym.app.presentation.theme.AthleticNumber
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.workout.SessionSetBadge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * The set table of the simple workout view: column head, logged, active and upcoming rows. The
 * active row and a correction are drawn by SimpleSetInputRow, while ActiveSetCockpitCard holds
 * their values and saves them.
 */

/** What [ActiveSetCockpitCard] and [LoggedSetRow] need to draw themselves as table rows. */
internal class SimpleSetInput(
    /** Identity of the row in the whole workout, for [tapGuard]. */
    val rowKey: String,
    val tapGuard: LogTapGuard,
    /** The column head says "assistance", so the numbers below it carry no sign. */
    val assistanceColumn: Boolean,
    /** Shows the RPE/RIR bar. A hidden value is kept as it is. */
    val showIntensity: Boolean,
    /** An exercise with equipment, see [untouchedZeroNeedsWeight]. */
    val needsWeight: Boolean,
    /** Keeps what was typed while another exercise is open; null for a correction. */
    val draft: SimpleSetDraft? = null
)

/** Test tag of the reps field of the simple view; the weight field has [SET_WEIGHT_INPUT_TAG]. */
const val SIMPLE_REPS_INPUT_TAG = "simple_reps_input"

private val RowInset = 6.dp
private val ColumnGap = 8.dp
private val CheckSize = 52.dp
private const val WEIGHT_COLUMN = 1.25f

/** Between two changes of the keyboard height while it slides in. */
private const val KEYBOARD_SETTLE_MILLIS = 100L

/** From this font scale on the fields are stacked instead of side by side, as the load fields are. */
private const val STACKED_FONT_SCALE = 1.3f

@Composable
private fun isStacked(): Boolean = LocalDensity.current.fontScale >= STACKED_FONT_SCALE

/** Wide enough for "Подход" in the head; grows with the text. */
@Composable
private fun numberColumnWidth(): Dp = 44.dp * LocalDensity.current.fontScale.coerceIn(1f, STACKED_FONT_SCALE)

@Composable
private fun weightColumnLabel(assistance: Boolean, addedLoad: Boolean, unitSystem: UnitSystem): String =
    stringResource(
        when {
            assistance -> R.string.weight_assistance_field_label
            addedLoad -> R.string.weight_added_load_field_label
            else -> R.string.workout_detail_weight_label
        },
        WeightFormatting.unitLabel(unitSystem)
    )

/** The type of a set that is no plain work set, as a small word in its row; null for one. */
@Composable
private fun setTypeWord(setType: SetType): String? = when (setType) {
    SetType.NORMAL -> null
    SetType.WARMUP -> stringResource(WorkoutR.string.workout_simple_warmup_set)
    SetType.DROP_SET -> stringResource(WorkoutR.string.workout_simple_drop_set)
    SetType.BACKOFF -> stringResource(WorkoutR.string.workout_simple_backoff)
    SetType.FAILURE -> stringResource(setType.labelRes())
}

@Composable
private fun SmallWord(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier
    )
}

/** One table row with its four columns; [below] follows under the weight and reps columns. */
@Composable
private fun TableRow(
    modifier: Modifier = Modifier,
    number: @Composable () -> Unit,
    weight: @Composable () -> Unit,
    reps: @Composable () -> Unit,
    check: @Composable () -> Unit,
    below: (@Composable () -> Unit)? = null
) {
    val numberWidth = numberColumnWidth()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RowInset),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ColumnGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(numberWidth), contentAlignment = Alignment.Center) { number() }
            Box(Modifier.weight(WEIGHT_COLUMN), contentAlignment = Alignment.Center) { weight() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { reps() }
            Box(Modifier.width(CheckSize), contentAlignment = Alignment.Center) { check() }
        }
        if (below != null) {
            Box(Modifier.padding(start = numberWidth + ColumnGap, end = CheckSize + ColumnGap)) { below() }
        }
    }
}

/** Column head. Stacked rows name their values themselves, so large text has none. */
@Composable
internal fun SimpleTableHead(assistance: Boolean, addedLoad: Boolean, unitSystem: UnitSystem) {
    if (isStacked()) return
    TableRow(
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        number = { SmallWord(stringResource(WorkoutR.string.workout_simple_column_set)) },
        weight = { SmallWord(weightColumnLabel(assistance, addedLoad, unitSystem)) },
        reps = { SmallWord(stringResource(WorkoutR.string.workout_simple_column_reps)) },
        check = {}
    )
}

@Composable
private fun repsText(reps: String): String {
    val unit = reps.toIntOrNull()?.let { pluralStringResource(R.plurals.common_reps_unit, it) }
        ?: stringResource(R.string.common_reps_short)
    return "$reps $unit"
}

@Composable
private fun setValueText(load: String, reps: String): String = "$load × ${repsText(reps)}"

/** A logged set: its values, a green check and the record marker. A tap opens the correction. */
@Composable
internal fun SimpleLoggedSetRow(
    number: Int,
    set: WorkoutSet,
    badge: SessionSetBadge?,
    assistanceColumn: Boolean,
    unitSystem: UnitSystem,
    addedLoad: Boolean,
    onEdit: () -> Unit
) {
    val rowModifier = Modifier
        .clip(RoundedCornerShape(12.dp))
        .clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.workout_edit_set_action),
            onClick = onEdit
        )
        .heightIn(min = 48.dp)
        .padding(vertical = 6.dp)
    val setDescription = stringResource(R.string.workout_detail_set_work, number)
    val load = setLoadText(set.weightKg, unitSystem, addedLoad)
    val loadDescription = setLoadContentDescription(set, unitSystem, addedLoad) ?: load
    val repsDescription = "${set.reps} ${pluralStringResource(R.plurals.common_reps_unit, set.reps)}"
    val stacked = isStacked()
    val typeWord = setTypeWord(set.setType)
    val valueStyle = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurface
    )
    val numberText = @Composable {
        Text(
            text = number.toString(),
            style = valueStyle,
            modifier = Modifier.semantics { contentDescription = setDescription }
        )
    }
    val check = @Composable {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = stringResource(WorkoutR.string.workout_glass_rail_done),
            tint = MaterialTheme.semanticText.success,
            modifier = Modifier.size(24.dp)
        )
    }
    val details: (@Composable () -> Unit)? = if (typeWord == null && badge == null) {
        null
    } else {
        {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    6.dp,
                    if (stacked) Alignment.Start else Alignment.CenterHorizontally
                ),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                typeWord?.let { SmallWord(it) }
                badge?.let { RecordMarker(it) }
            }
        }
    }
    if (stacked) {
        StackedValueRow(rowModifier, numberText, check, details) {
            Text(
                text = setValueText(load, set.reps.toString()),
                style = valueStyle,
                modifier = Modifier.semantics { contentDescription = "$loadDescription, $repsDescription" }
            )
        }
        return
    }
    TableRow(
        modifier = rowModifier,
        number = numberText,
        weight = {
            Text(
                text = simpleWeightText(set.weightKg, assistanceColumn, unitSystem),
                style = valueStyle,
                modifier = Modifier.semantics { contentDescription = loadDescription }
            )
        },
        reps = {
            Text(
                text = set.reps.toString(),
                style = valueStyle,
                modifier = Modifier.semantics { contentDescription = repsDescription }
            )
        },
        check = check,
        below = details
    )
}

/** Number, one wrapping line with weight and reps, and the check, for large text. */
@Composable
private fun StackedValueRow(
    modifier: Modifier,
    number: @Composable () -> Unit,
    check: @Composable () -> Unit,
    below: (@Composable () -> Unit)?,
    value: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RowInset),
        horizontalArrangement = Arrangement.spacedBy(ColumnGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(numberColumnWidth()), contentAlignment = Alignment.Center) { number() }
        Column(Modifier.weight(1f)) {
            value()
            below?.invoke()
        }
        check()
    }
}

/** A plan slot still to come: dimmed, with the values it will start with. */
@Composable
internal fun SimpleUpcomingSetRow(
    row: SimpleSetRow.Upcoming,
    assistanceColumn: Boolean,
    unitSystem: UnitSystem,
    addedLoad: Boolean
) {
    val typeWord = setTypeWord(row.setType)
    val goal = row.draft.goal
    val reps = goal?.amrapMinimum?.let { rememberUiStrings().minimumRepsText(it) } ?: row.draft.reps.ifEmpty { "–" }
    val load = row.weightKg?.let { setLoadText(it, unitSystem, addedLoad) }
    val value = setValueText(load ?: "–", reps)
    val description = listOfNotNull(
        // An open weight is not spoken.
        stringResource(
            R.string.workout_planned_set_preview,
            row.number,
            when {
                goal != null -> setGoalSpokenText(goal, unitSystem, withReps = true)
                load != null -> value
                else -> repsText(reps)
            }
        ),
        typeWord
    ).joinToString(", ")
    // Opaque secondary ink: dimmed next to the other rows, but still readable on glass.
    val style = MaterialTheme.typography.bodyLarge.copy(
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val modifier = Modifier
        .heightIn(min = 44.dp)
        .padding(vertical = 4.dp)
        .clearAndSetSemantics { contentDescription = description }
    val details: (@Composable () -> Unit)? = typeWord?.let { { SmallWord(it, Modifier.fillMaxWidth()) } }
    if (isStacked()) {
        StackedValueRow(
            modifier = modifier,
            number = { Text(row.number.toString(), style = style) },
            check = {},
            below = typeWord?.let { { SmallWord(it) } }
        ) { Text(value, style = style) }
        return
    }
    TableRow(
        modifier = modifier,
        number = { Text(row.number.toString(), style = style) },
        weight = { Text(simpleWeightText(row.weightKg, assistanceColumn, unitSystem), style = style) },
        reps = { Text(reps, style = style) },
        check = {},
        below = details
    )
}

/**
 * The active row, and the correction of a logged set ([isEditMode]): large number fields and the
 * check that saves. The check never saves a set with a missing value, it moves the focus there
 * instead, see [simpleLogStep]. [onLog] is the one way of saving, in [ActiveSetCockpitCard].
 */
@Composable
internal fun SimpleSetInputRow(
    simple: SimpleSetInput,
    setNumber: Int,
    setType: SetType,
    isEditMode: Boolean,
    weightInput: TextFieldValue,
    onWeightChange: (TextFieldValue) -> Unit,
    weightPlaceholder: String?,
    assistance: Boolean,
    addedLoad: Boolean,
    /** The three load fields; null for a single weight. */
    loadParts: LoadPartsInput?,
    onLoadPartsChange: (LoadPartsInput) -> Unit,
    enteredWeight: Double?,
    repsInput: TextFieldValue,
    onRepsChange: (TextFieldValue) -> Unit,
    repsPlaceholder: String?,
    /** The goal of a set with a percentage or with as many reps as possible. */
    goal: SetGoal?,
    enteredReps: Int?,
    intensitySystem: IntensitySystem,
    intensity: String,
    onIntensityChange: (String) -> Unit,
    unitSystem: UnitSystem,
    locked: Boolean,
    onLog: () -> Unit,
    onCancel: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val weightFocus = remember { FocusRequester() }
    val repsFocus = remember { FocusRequester() }
    var weightTouched by remember { mutableStateOf(simple.draft?.weight != null || simple.draft?.loadParts != null) }
    val weight = enteredWeight.takeUnless {
        loadParts != null && clearedLoadNeedsWeight(loadParts, weightTouched, simple.needsWeight)
    }
    if (!isEditMode) {
        DisposableEffect(simple.rowKey) {
            simple.tapGuard.rowShown(simple.rowKey, SystemClock.uptimeMillis())
            onDispose { }
        }
    }
    var missesReps by remember { mutableStateOf(false) }
    val submit = submit@{
        if (locked) return@submit
        val step = simpleLogStep(
            weight = weight,
            reps = enteredReps,
            weightTouched = weightTouched,
            untouchedZeroNeedsWeight = simple.needsWeight && !isEditMode
        )
        when (step) {
            SimpleLogStep.ENTER_WEIGHT -> {
                // The prefilled 0 goes, so the typed number does not end up next to it.
                if (loadParts == null && enteredWeight == 0.0) onWeightChange(TextFieldValue(""))
                weightFocus.requestFocus()
            }
            SimpleLogStep.ENTER_REPS -> {
                missesReps = true
                repsFocus.requestFocus()
            }
            SimpleLogStep.LOG ->
                if (isEditMode || simple.tapGuard.tryLog(simple.rowKey, SystemClock.uptimeMillis())) onLog()
        }
    }

    val stacked = isStacked()
    val weightLabel = weightColumnLabel(assistance, addedLoad, unitSystem)
    val repsLabel = stringResource(WorkoutR.string.workout_glass_reps)
    val typeWord = setTypeWord(setType)
    val weightField = @Composable {
        if (loadParts != null) {
            val total = weight?.let { WeightFormatting.formatNumber(it, maxFractionDigits = 2) }
            FittedNumber(text = total ?: "–") { style -> Text(total ?: "–", style = style, maxLines = 1) }
        } else {
            SimpleNumberField(
                value = weightInput,
                onValueChange = {
                    if (it.text != weightInput.text) weightTouched = true
                    onWeightChange(it)
                },
                label = weightLabel,
                placeholder = weightPlaceholder,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                enabled = !locked,
                modifier = Modifier.focusRequester(weightFocus).testTag(SET_WEIGHT_INPUT_TAG)
            )
        }
    }
    val repsField = @Composable {
        SimpleNumberField(
            value = repsInput,
            onValueChange = onRepsChange,
            label = repsLabel,
            placeholder = repsPlaceholder,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            enabled = !locked,
            emptyDescription = goal?.amrapMinimum?.let { stringResource(WorkoutR.string.training_max_amrap_empty_cd, it) },
            modifier = Modifier.focusRequester(repsFocus).testTag(SIMPLE_REPS_INPUT_TAG)
        )
    }
    val checkButton = @Composable {
        CheckButton(
            description = stringResource(
                if (isEditMode) R.string.workout_update_set_button else R.string.workout_log_set_button_short,
                setNumber
            ),
            enabled = !locked,
            onClick = submit
        )
    }
    val numberStyle = AthleticNumber.copy(color = MaterialTheme.colorScheme.onSurface)
    // Above the field: the keyboard covers what is below it.
    val showsMissingReps = missesReps && goal?.amrap == true && (enteredReps ?: 0) <= 0

    // The text field keeps only its cursor in view. Above the keyboard there should also be the
    // check, the goal and the message about missing reps.
    val entryView = remember { BringIntoViewRequester() }
    var entryFocused by remember { mutableStateOf(false) }
    val entryModifier = Modifier
        .fillMaxWidth()
        .bringIntoViewRequester(entryView)
        .onFocusChanged { entryFocused = it.hasFocus }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(entryFocused, showsMissingReps) {
        if (!entryFocused) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) }.collectLatest { keyboardHeight ->
            if (keyboardHeight == 0) return@collectLatest
            // Once the keyboard stands still; before that the list still changes its height.
            delay(KEYBOARD_SETTLE_MILLIS)
            entryView.bringIntoView()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (stacked) {
            Column(
                modifier = Modifier.padding(horizontal = RowInset + 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.workout_detail_set_work, setNumber), style = numberStyle)
                        typeWord?.let { SmallWord(it) }
                    }
                    checkButton()
                }
                SmallWord(weightLabel)
                weightField()
                Column(entryModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallWord(repsLabel)
                    if (showsMissingReps) AmrapRepsMissingText()
                    repsField()
                }
                goal?.let { SimpleGoal(it, unitSystem) }
            }
        } else {
            // The head names one kind of weight; a set of the other kind says so itself.
            val ownLabel = weightLabel.takeIf { assistance != simple.assistanceColumn }
            val words = listOfNotNull(typeWord, ownLabel)
            Column(
                modifier = entryModifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (showsMissingReps) {
                    Box(Modifier.padding(horizontal = RowInset + 4.dp)) { AmrapRepsMissingText() }
                }
                TableRow(
                    number = { Text(setNumber.toString(), style = numberStyle) },
                    weight = weightField,
                    reps = repsField,
                    check = checkButton,
                    below = if (words.isEmpty()) {
                        null
                    } else {
                        { SmallWord(words.joinToString(" · "), Modifier.fillMaxWidth()) }
                    }
                )
                goal?.let { SimpleGoal(it, unitSystem, Modifier.padding(horizontal = RowInset + 4.dp), centered = true) }
            }
        }
        if (loadParts != null) {
            LoadPartsInputFields(
                input = loadParts,
                onInputChange = {
                    weightTouched = true
                    onLoadPartsChange(it)
                },
                unitSystem = unitSystem,
                enabled = !locked,
                glass = isLiquidGlass(),
                lastImeAction = ImeAction.Done,
                modifier = Modifier
                    .padding(horizontal = RowInset + 4.dp)
                    .focusRequester(weightFocus)
                    .focusGroup()
            )
        }
        if (simple.showIntensity) {
            Box(Modifier.padding(horizontal = RowInset + 4.dp)) {
                GlassIntensitySection(
                    intensitySystem = intensitySystem,
                    selected = intensity,
                    onSelect = { onIntensityChange(if (it == intensity) "" else it) }
                )
            }
        }
        if (onDelete != null || onCancel != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, enabled = !locked, colors = ThrymInteractiveColors.textButton()) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.workout_delete_set_cd),
                            color = MaterialTheme.semanticText.danger,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (onCancel != null) {
                    TextButton(onClick = onCancel, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
            }
        }
    }
}

/** The goal of the active set and what its plus means. */
@Composable
private fun SimpleGoal(goal: SetGoal, unitSystem: UnitSystem, modifier: Modifier = Modifier, centered: Boolean = false) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        SetGoalText(goal, unitSystem)
        goal.amrapMinimum?.let { AmrapHintText(it, if (centered) TextAlign.Center else null) }
    }
}

/** The check that saves a set, in the accent color. */
@Composable
private fun CheckButton(description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(CheckSize)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) colors.primary else colors.primary.copy(alpha = 0.35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(30.dp))
    }
}

/** Gives [content] the large number style, smaller where [text] would not fit the width. */
@Composable
private fun FittedNumber(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable (TextStyle) -> Unit
) {
    val style = MaterialTheme.typography.displaySmall.copy(
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurface
    )
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // A little slack for the cursor.
        val available = constraints.maxWidth - with(LocalDensity.current) { 4.dp.toPx() }
        val needed = remember(text, style, measurer) { measurer.measure(text, style, maxLines = 1).size.width }
        val scale = if (needed > available && needed > 0) (available / needed).coerceIn(0.4f, 1f) else 1f
        content(style.copy(fontSize = style.fontSize * scale))
    }
}

/** A large number to type into; the whole surface takes the tap. */
@Composable
private fun SimpleNumberField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    placeholder: String?,
    keyboardOptions: KeyboardOptions,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    /** What TalkBack adds while the field is empty. */
    emptyDescription: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val shownPlaceholder = placeholder?.takeIf { it.isNotEmpty() } ?: "–"
    val inset = 6.dp
    FittedNumber(
        text = value.text.ifEmpty { shownPlaceholder },
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.onSurface.copy(alpha = 0.07f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) colors.primary else colors.onSurface.copy(alpha = 0.14f),
                shape = shape
            )
            .padding(horizontal = inset)
    ) { style ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = style,
            keyboardOptions = keyboardOptions,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.primary),
            modifier = modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    if (emptyDescription != null && value.text.isEmpty()) stateDescription = emptyDescription
                },
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (value.text.isEmpty()) {
                        Text(
                            text = shownPlaceholder,
                            style = style.copy(color = colors.onSurfaceVariant.copy(alpha = 0.6f)),
                            maxLines = 1
                        )
                    }
                    inner()
                }
            }
        )
    }
}
