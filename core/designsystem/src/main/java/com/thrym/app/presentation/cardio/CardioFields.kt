package com.thrym.app.presentation.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.ThrymTextField
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.trainingmax.QuietText
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioField
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlainNumber
import com.thrym.shared.cardio.CardioProblem
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioReading
import com.thrym.shared.cardio.CardioTime
import com.thrym.shared.workout.CardioBlock

/** Keeps typed cardio values over rotation and process death. */
val CardioDraftSaver: Saver<CardioDraft, Any> = listSaver(
    save = { listOf(it.isInterval, it.time, it.distance, it.rounds, it.work, it.rest) },
    restore = { saved ->
        CardioDraft(
            isInterval = saved[0] as Boolean,
            time = saved[1] as String,
            distance = saved[2] as String,
            rounds = saved[3] as String,
            work = saved[4] as String,
            rest = saved[5] as String
        )
    }
)

/**
 * The entry of one cardio block: steady with time and distance, or intervals. A typed time is
 * written out as soon as its field loses the focus ("30" becomes "30:00"), so that everybody sees
 * what the app understood.
 *
 * [problem] is the failed reading of the last attempt to save; its message stands below the field
 * it is about. [distanceHintMeters] is only the grey hint in the empty distance field, from the
 * plan if [isDistanceHintPlanned], else from last time. [focus] lets the caller put the cursor into
 * that field, see [rememberCardioFocus].
 */
@Composable
fun CardioFields(
    draft: CardioDraft,
    profile: CardioProfile,
    unitSystem: UnitSystem,
    onChange: (CardioDraft) -> Unit,
    modifier: Modifier = Modifier,
    problem: CardioReading? = null,
    distanceHintMeters: Double? = null,
    isDistanceHintPlanned: Boolean = false,
    focus: Map<CardioField, FocusRequester> = emptyMap()
) {
    val dims = thrymDimens
    fun Modifier.focusFor(field: CardioField) = focus[field]?.let { focusRequester(it) } ?: this
    val strings = rememberUiStrings()
    val unit = profile.distanceUnit(unitSystem.toSharedUnit())
    val unitLabel = strings.cardioDistanceUnit(unit)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dims.spacingSm)) {
        CardioModeChoice(draft.isInterval, onChange = { onChange(draft.copy(isInterval = it)) })
        val distance: @Composable (Modifier, Int) -> Unit = { fieldModifier, label ->
            val hint = distanceHintMeters?.let { strings.cardioDistance(it, unit) }
            CardioTextField(
                value = draft.distance,
                label = stringResource(label, unitLabel),
                onChange = { onChange(draft.copy(distance = it)) },
                keyboardType = KeyboardType.Decimal,
                // The last field of both modes.
                imeAction = ImeAction.Done,
                tag = "cardio_distance",
                modifier = fieldModifier.focusFor(CardioField.DISTANCE),
                description = listOfNotNull(
                    stringResource(label, unitLabel),
                    hint?.let {
                        stringResource(
                            if (isDistanceHintPlanned) R.string.cardio_distance_target_cd else R.string.cardio_distance_last_cd,
                            it.description
                        )
                    }
                ).joinToString(", "),
                placeholder = hint?.text,
                error = strings.cardioProblem(problem, CardioField.DISTANCE, profile, unitSystem)
            )
        }
        if (draft.isInterval) {
            IntervalFields(
                { fieldModifier ->
                    CardioTextField(
                        value = draft.rounds,
                        label = stringResource(R.string.cardio_rounds_label),
                        onChange = { onChange(draft.copy(rounds = it)) },
                        keyboardType = KeyboardType.Number,
                        tag = "cardio_rounds",
                        modifier = fieldModifier.focusFor(CardioField.ROUNDS),
                        error = strings.cardioProblem(problem, CardioField.ROUNDS, profile, unitSystem)
                    )
                },
                { fieldModifier ->
                    CardioTimeField(
                        value = draft.work,
                        label = stringResource(R.string.cardio_work_label),
                        description = stringResource(R.string.cardio_work_field_cd),
                        onChange = { onChange(draft.copy(work = it)) },
                        plainNumber = CardioPlainNumber.SECONDS,
                        tag = "cardio_work",
                        modifier = fieldModifier.focusFor(CardioField.WORK),
                        error = strings.cardioProblem(problem, CardioField.WORK, profile, unitSystem)
                    )
                },
                { fieldModifier ->
                    CardioTimeField(
                        value = draft.rest,
                        label = stringResource(R.string.workout_rest_timer_prefix),
                        description = stringResource(R.string.cardio_rest_field_cd),
                        onChange = { onChange(draft.copy(rest = it)) },
                        plainNumber = CardioPlainNumber.SECONDS,
                        tag = "cardio_rest",
                        modifier = fieldModifier.focusFor(CardioField.REST),
                        error = strings.cardioProblem(problem, CardioField.REST, profile, unitSystem)
                    )
                },
                hasError = problem != null
            )
            CardioInput.read(draft.copy(distance = ""), profile, unitSystem.toSharedUnit()).block
                ?.let(CardioFigures::seconds)
                ?.let { seconds ->
                    val spoken = stringResource(R.string.cardio_total_time, strings.spokenCardioTime(seconds))
                    Text(
                        text = stringResource(R.string.cardio_total_time, CardioTime.format(seconds)),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { contentDescription = spoken }
                    )
                }
            distance(Modifier.fillMaxWidth(), R.string.cardio_distance_total_optional)
        } else {
            FieldRow(
                { fieldModifier ->
                    CardioTimeField(
                        value = draft.time,
                        label = stringResource(R.string.cardio_time_label),
                        description = stringResource(R.string.cardio_time_field_cd),
                        onChange = { onChange(draft.copy(time = it)) },
                        plainNumber = CardioPlainNumber.MINUTES,
                        tag = "cardio_time",
                        modifier = fieldModifier.focusFor(CardioField.TIME),
                        error = strings.cardioProblem(problem, CardioField.TIME, profile, unitSystem)
                    )
                },
                { fieldModifier -> distance(fieldModifier, R.string.cardio_distance_optional) },
                hasError = problem != null
            )
        }
        QuietText(
            stringResource(if (draft.isInterval) R.string.cardio_interval_hint else R.string.cardio_time_hint) +
                strings.sentenceGap + stringResource(R.string.cardio_separator_hint)
        )
    }
}

/** One focus target per field, for [CardioFields]. The field of a failed reading is always shown. */
@Composable
fun rememberCardioFocus(): Map<CardioField, FocusRequester> =
    remember { CardioField.entries.associateWith { FocusRequester() } }

/** What has to change in [field] before [reading] can be saved, or null if it is not about it. */
fun UiStrings.cardioProblem(
    reading: CardioReading?,
    field: CardioField,
    profile: CardioProfile,
    unitSystem: UnitSystem
): String? {
    if (reading == null || reading.field != field) return null
    val isMissing = reading.problem == CardioProblem.MISSING
    return when (field) {
        CardioField.TIME -> get(if (isMissing) R.string.cardio_missing_time_or_distance else R.string.cardio_invalid_time)
        CardioField.DISTANCE -> get(
            R.string.cardio_invalid_distance,
            cardioDistance(CardioBlock.MAX_DISTANCE_METERS, profile.distanceUnit(unitSystem.toSharedUnit())).text
        )
        CardioField.ROUNDS ->
            if (isMissing) get(R.string.cardio_missing_rounds) else get(R.string.cardio_invalid_rounds, CardioBlock.MAX_ROUNDS)
        CardioField.WORK -> get(if (isMissing) R.string.cardio_missing_work else R.string.cardio_invalid_interval)
        CardioField.REST -> get(if (isMissing) R.string.cardio_missing_rest else R.string.cardio_invalid_interval)
    }
}

private val UiStrings.sentenceGap: String get() = if (locale.language == "zh" || locale.language == "ja") "" else " "

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardioModeChoice(isInterval: Boolean, onChange: (Boolean) -> Unit) {
    val description = stringResource(R.string.cardio_mode_cd)
    FlowRow(
        modifier = Modifier.selectableGroup().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
    ) {
        listOf(
            Triple(false, R.string.cardio_mode_steady, "cardio_mode_steady"),
            Triple(true, R.string.cardio_mode_intervals, "cardio_mode_intervals")
        ).forEach { (value, label, tag) ->
            FilterChip(
                selected = isInterval == value,
                onClick = { if (isInterval != value) onChange(value) },
                label = { Text(stringResource(label)) },
                colors = ThrymInteractiveColors.filterChip(),
                modifier = Modifier.testTag(tag).semantics { role = Role.RadioButton }
            )
        }
    }
}

/** Rounds, work and rest in one row; without the room for that, the rounds stand above the times. */
@Composable
private fun IntervalFields(
    rounds: @Composable (Modifier) -> Unit,
    work: @Composable (Modifier) -> Unit,
    rest: @Composable (Modifier) -> Unit,
    hasError: Boolean
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= minFieldWidth() * 3) {
            FieldRow(rounds, work, rest, hasError = hasError)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)) {
                rounds(Modifier.fillMaxWidth())
                FieldRow(work, rest, hasError = hasError)
            }
        }
    }
}

/** Fields next to each other, or below each other if a value with its unit would be cut off. */
@Composable
private fun FieldRow(vararg fields: @Composable (Modifier) -> Unit, hasError: Boolean = false) {
    val gap = Arrangement.spacedBy(thrymDimens.spacingXs)
    // A label of two lines must not push its field below the other one, nor an error above it.
    val alignment = if (hasError) Alignment.Top else Alignment.Bottom
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= minFieldWidth() * fields.size) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = gap, verticalAlignment = alignment) {
                fields.forEach { it(Modifier.weight(1f)) }
            }
        } else {
            Column(verticalArrangement = gap) { fields.forEach { it(Modifier.fillMaxWidth()) } }
        }
    }
}

/** Enough for "1:15:00 min" inside the field. */
@Composable
private fun minFieldWidth(): Dp = 108.dp * LocalDensity.current.fontScale

@Composable
private fun CardioTimeField(
    value: String,
    label: String,
    description: String,
    onChange: (String) -> Unit,
    plainNumber: CardioPlainNumber,
    tag: String,
    modifier: Modifier,
    error: String?
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    var hadFocus by remember { mutableStateOf(false) }
    val spoken = CardioTime.parse(value, plainNumber)?.let { rememberUiStrings().spokenCardioTime(it) }
    val separators = value.count { !it.isDigit() && !it.isWhitespace() }
    CardioTextField(
        value = value,
        label = label,
        onChange = onChange,
        keyboardType = KeyboardType.Decimal,
        tag = tag,
        modifier = modifier.onFocusChanged { focus ->
            if (hadFocus && !focus.hasFocus) {
                CardioTime.parse(current, plainNumber)?.let(CardioTime::format)?.takeIf { it != current }?.let { change(it) }
            }
            hadFocus = focus.hasFocus
        },
        description = description,
        spokenValue = spoken,
        // A number alone in a seconds field has no unit yet, the hint below explains it.
        suffix = when {
            separators >= 2 -> stringResource(R.string.cardio_value_hours, "").trim()
            separators == 1 || plainNumber == CardioPlainNumber.MINUTES -> stringResource(R.string.cardio_value_minutes, "").trim()
            else -> null
        },
        error = error
    )
}

@Composable
private fun CardioTextField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    keyboardType: KeyboardType,
    tag: String,
    modifier: Modifier,
    error: String?,
    description: String = label,
    imeAction: ImeAction = ImeAction.Next,
    placeholder: String? = null,
    spokenValue: String? = null,
    /** Unit behind the value, only to be seen: [description] and [spokenValue] name it. */
    suffix: String? = null
) {
    Column(modifier) {
        ThrymTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            singleLine = true,
            placeholder = placeholder,
            description = description,
            spokenValue = spokenValue,
            selectAllOnFocus = true,
            trailingIcon = suffix?.let {
                {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().testTag(tag)
        )
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.semanticText.danger,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}
