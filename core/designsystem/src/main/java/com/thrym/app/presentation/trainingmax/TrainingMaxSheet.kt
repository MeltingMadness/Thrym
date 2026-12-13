package com.thrym.app.presentation.trainingmax

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.shared.trainingmax.TrainingMaxWeights

/** Test tags of the sheet; the field of an exercise ends with its id. */
const val TRAINING_MAX_FIELD_TAG = "training_max_field_"
const val TRAINING_MAX_CONFIRM_TAG = "training_max_confirm"

/** From this font scale on, fields that share a row are placed below each other. */
private const val STACKED_FONT_SCALE = 1.3f

/**
 * Asks for the training max of one or more exercises. [onConfirm] gets a valid value in kg for
 * every one of them; dismissing the sheet changes nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingMaxSheet(
    requests: List<TrainingMaxRequest>,
    unitSystem: UnitSystem,
    confirmLabel: String,
    onConfirm: (valuesKg: Map<Long, Double>) -> Unit,
    onDismiss: () -> Unit,
    isBusy: Boolean = false,
    saveFailed: Boolean = false
) {
    TrainingMaxModalSheet(onDismiss) {
        TrainingMaxForm(requests, unitSystem, confirmLabel, onConfirm, onDismiss, isBusy, saveFailed)
    }
}

/** The frame all sheets around the training max share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingMaxModalSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val dims = thrymDimens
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
                .imePadding()
                .padding(horizontal = dims.spacingMd)
                .padding(bottom = dims.spacingSm),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm),
            content = content
        )
    }
}

@Composable
fun SheetTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
internal fun ColumnScope.TrainingMaxForm(
    requests: List<TrainingMaxRequest>,
    unitSystem: UnitSystem,
    confirmLabel: String,
    onConfirm: (valuesKg: Map<Long, Double>) -> Unit,
    onDismiss: () -> Unit,
    isBusy: Boolean,
    saveFailed: Boolean
) {
    val dims = thrymDimens
    var sharePercent by rememberSaveable { mutableStateOf(TrainingMaxWeights.DEFAULT_SHARE_PERCENT) }
    var inputs by rememberSaveable(stateSaver = InputsSaver) { mutableStateOf(emptyMap()) }
    var showsMissing by rememberSaveable { mutableStateOf(false) }
    val valuesKg = requests.associate { request ->
        val input = inputs[request.exerciseId] ?: TrainingMaxInput()
        request.exerciseId to input.valueKg(request.prefillKg(sharePercent), sharePercent, unitSystem)
    }
    // Without a suggestion and without a set the share changes nothing, so it is not asked for.
    val usesShare = requests.any { it.suggestedKgByShare.isNotEmpty() || inputs[it.exerciseId]?.fromSet == true }

    SheetTitle(stringResource(R.string.progression_scheme_training_max))
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(dims.spacingMd)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            Text(stringResource(R.string.training_max_explanation), style = MaterialTheme.typography.bodyMedium)
            QuietText(stringResource(R.string.training_max_start_hint))
        }
        if (usesShare) SharePicker(sharePercent, onSelect = { sharePercent = it })
        requests.forEachIndexed { index, request ->
            TrainingMaxFields(
                request = request,
                input = inputs[request.exerciseId] ?: TrainingMaxInput(),
                onInputChange = { inputs = inputs + (request.exerciseId to it) },
                sharePercent = sharePercent,
                unitSystem = unitSystem,
                enabled = !isBusy,
                showsMissing = showsMissing,
                imeAction = if (index == requests.lastIndex) ImeAction.Done else ImeAction.Next
            )
        }
    }
    val message = when {
        saveFailed -> stringResource(R.string.training_max_save_failed)
        showsMissing && valuesKg.values.any { it == null } && requests.size > 1 ->
            stringResource(R.string.training_max_start_incomplete)
        else -> null
    }
    message?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
    SheetActions(
        confirmLabel = confirmLabel,
        enabled = !isBusy,
        onConfirm = {
            val complete = valuesKg.mapNotNull { (id, valueKg) -> valueKg?.let { id to it } }.toMap()
            if (complete.size == requests.size) onConfirm(complete) else showsMissing = true
        },
        onDismiss = onDismiss
    )
}

/** Both actions next to each other, or below each other where they do not fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SheetActions(confirmLabel: String, enabled: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
    ) {
        TextButton(
            onClick = onDismiss,
            enabled = enabled,
            colors = ThrymInteractiveColors.textButton(),
            modifier = Modifier.heightIn(min = 48.dp)
        ) { Text(stringResource(R.string.common_cancel)) }
        Button(
            onClick = onConfirm,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag(TRAINING_MAX_CONFIRM_TAG)
        ) { Text(confirmLabel, textAlign = TextAlign.Center) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharePicker(selected: Double, onSelect: (Double) -> Unit) {
    val dims = thrymDimens
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
        Text(
            text = stringResource(R.string.training_max_share_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            TRAINING_MAX_SHARES.forEach { share ->
                ChoiceChip(formatPercent(share, locale), selected = share == selected, onClick = { onSelect(share) })
            }
        }
        QuietText(stringResource(R.string.training_max_share_hint))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainingMaxFields(
    request: TrainingMaxRequest,
    input: TrainingMaxInput,
    onInputChange: (TrainingMaxInput) -> Unit,
    sharePercent: Double,
    unitSystem: UnitSystem,
    enabled: Boolean,
    showsMissing: Boolean,
    imeAction: ImeAction
) {
    val dims = thrymDimens
    val name = localizedExerciseName(request.exerciseName, request.isCustom)
    val unit = WeightFormatting.unitLabel(unitSystem)
    val prefillKg = request.prefillKg(sharePercent)
    val valueKg = input.valueKg(prefillKg, sharePercent, unitSystem)
    val isInvalid = input.isInvalid(prefillKg, sharePercent, unitSystem)
    val isError = isInvalid || (showsMissing && valueKg == null)
    Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        request.usedBy.forEach { other ->
            QuietText(stringResource(R.string.training_max_uses_tm_of, localizedExerciseName(other.name, other.isCustom), name))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            ChoiceChip(
                label = stringResource(R.string.training_max_input_direct),
                selected = !input.fromSet,
                onClick = { onInputChange(input.copy(fromSet = false)) }
            )
            ChoiceChip(
                label = stringResource(R.string.training_max_input_from_set),
                selected = input.fromSet,
                onClick = { onInputChange(input.copy(fromSet = true)) }
            )
        }
        if (input.fromSet) {
            QuietText(stringResource(R.string.training_max_from_set_hint))
            SetFields(input, onInputChange, name, unit, enabled, isError, imeAction)
            if (valueKg != null) {
                Text(
                    text = stringResource(R.string.training_max_from_set_result, weightText(valueKg, unitSystem)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        } else {
            val fieldDescription = stringResource(R.string.training_max_field_cd, name, unit)
            NumberField(
                text = input.shownDirectText(prefillKg, unitSystem, currentLocale()),
                onTextChange = { onInputChange(input.copy(directText = it)) },
                unit = unit,
                isError = isError,
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = imeAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TRAINING_MAX_FIELD_TAG + request.exerciseId)
                    .semantics { contentDescription = fieldDescription }
            )
            val hint = when {
                request.initialKg != null -> null
                prefillKg == null -> stringResource(R.string.training_max_start_no_suggestion)
                input.directText == null -> stringResource(R.string.training_max_start_suggested)
                else -> null
            }
            hint?.let { QuietText(it) }
        }
        if (isInvalid) {
            Text(
                text = stringResource(R.string.error_program_invalid_training_max),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun SetFields(
    input: TrainingMaxInput,
    onInputChange: (TrainingMaxInput) -> Unit,
    name: String,
    unit: String,
    enabled: Boolean,
    isError: Boolean,
    imeAction: ImeAction
) {
    val dims = thrymDimens
    val weightLabel = stringResource(R.string.workout_weight_label)
    val repsLabel = stringResource(R.string.workout_reps_label)
    @Composable
    fun weightField(modifier: Modifier) = NumberField(
        text = input.setWeightText,
        onTextChange = { onInputChange(input.copy(setWeightText = it)) },
        label = weightLabel,
        unit = unit,
        isError = isError,
        enabled = enabled,
        keyboardType = KeyboardType.Decimal,
        imeAction = ImeAction.Next,
        modifier = modifier.semantics { contentDescription = "$name, $weightLabel, $unit" }
    )
    @Composable
    fun repsField(modifier: Modifier) = NumberField(
        text = input.setRepsText,
        onTextChange = { onInputChange(input.copy(setRepsText = it)) },
        label = repsLabel,
        unit = null,
        isError = isError,
        enabled = enabled,
        keyboardType = KeyboardType.Number,
        imeAction = imeAction,
        modifier = modifier.semantics { contentDescription = "$name, $repsLabel" }
    )
    if (LocalDensity.current.fontScale >= STACKED_FONT_SCALE) {
        weightField(Modifier.fillMaxWidth())
        repsField(Modifier.fillMaxWidth())
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(dims.spacingSm)) {
            weightField(Modifier.weight(1f))
            repsField(Modifier.weight(1f))
        }
    }
}

@Composable
private fun NumberField(
    text: String,
    onTextChange: (String) -> Unit,
    unit: String?,
    isError: Boolean,
    enabled: Boolean,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
    label: String? = null
) {
    OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        label = label?.let { { Text(it, maxLines = 1) } },
        suffix = unit?.let { { Text(it) } },
        isError = isError,
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        modifier = modifier
    )
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = ThrymInteractiveColors.filterChip()
    )
}

@Composable
fun QuietText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

private val InputsSaver = listSaver<Map<Long, TrainingMaxInput>, Any?>(
    save = { inputs ->
        inputs.flatMap { (id, input) -> listOf(id, input.directText, input.fromSet, input.setWeightText, input.setRepsText) }
    },
    restore = { values ->
        values.chunked(5).associate { (id, direct, fromSet, weight, reps) ->
            id as Long to TrainingMaxInput(direct as String?, fromSet as Boolean, weight as String, reps as String)
        }
    }
)
