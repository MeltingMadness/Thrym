package com.thrym.app.presentation.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.LoadPosition

/** Test tag of the input field for [position]; UI tests find the three fields by it. */
fun loadPartFieldTag(position: LoadPosition): String = "load_part_${position.name.lowercase()}"

/** Test tag of the total line under the three fields. */
const val LOAD_PARTS_TOTAL_TAG = "load_parts_total"

/**
 * The three weight fields of the load distribution, side by side in the order top · mid ·
 * bottom, each labelled above its field. Built to stay usable on 320 dp wide screens: the
 * labels wrap to two lines instead of being cut, the fields share the width evenly and the unit
 * sits inside each field next to the number. From a font scale of 1.3 the three are stacked,
 * so large text does not cut the numbers.
 *
 * An empty field counts as 0 (placeholder "0"). The keyboard's "next" key moves from field to
 * field and on to whatever follows (the reps field); the last field uses [lastImeAction].
 *
 * [glass] gives the fields the rounded, filled look of the Liquid Glass set input; without it
 * they are outlined like the other text fields of the set input.
 */
@Composable
fun LoadPartsInputFields(
    input: LoadPartsInput,
    onInputChange: (LoadPartsInput) -> Unit,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glass: Boolean = false,
    lastImeAction: ImeAction = ImeAction.Next
) {
    val unit = WeightFormatting.unitLabel(unitSystem)
    @Composable
    fun field(position: LoadPosition, label: String, fieldModifier: Modifier) = LoadPartField(
        text = input[position],
        onTextChange = { onInputChange(input.with(position, it)) },
        contentDescription = stringResource(R.string.load_distribution_field_cd, label, unit),
        unit = unit,
        isError = input.isInvalid(position),
        enabled = enabled,
        glass = glass,
        imeAction = if (position == LoadPosition.entries.last()) lastImeAction else ImeAction.Next,
        testTag = loadPartFieldTag(position),
        modifier = fieldModifier
    )

    // With large text a third of a 320 dp card no longer fits "220.46 lb": the three positions
    // are then stacked, each with its label to the left of a wide field.
    if (LocalDensity.current.fontScale >= STACKED_FONT_SCALE) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LoadPosition.entries.forEach { position ->
                val label = stringResource(position.labelRes)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    field(position, label, Modifier.weight(1.4f))
                }
            }
        }
        return
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        // Labels that wrap must not push their field out of line with the others.
        verticalAlignment = Alignment.Bottom
    ) {
        LoadPosition.entries.forEach { position ->
            val label = stringResource(position.labelRes)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
                field(position, label, Modifier.fillMaxWidth())
            }
        }
    }
}

/** From this font scale on the three fields are stacked instead of side by side. */
private const val STACKED_FONT_SCALE = 1.3f

/**
 * "Total 50 kg" for the current [input], or the weight error while a field holds no valid
 * number. Announced politely so the total follows the typing for TalkBack users.
 */
@Composable
fun LoadPartsTotal(
    input: LoadPartsInput,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier
) {
    val totalKg = input.totalKg(unitSystem)
    val strings = rememberUiStrings()
    Text(
        text = if (totalKg == null) {
            stringResource(R.string.workout_detail_invalid_weight)
        } else {
            strings.loadDistributionTotalText(totalKg, unitSystem)
        },
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = if (totalKg == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .testTag(LOAD_PARTS_TOTAL_TAG)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun LoadPartField(
    text: String,
    onTextChange: (String) -> Unit,
    contentDescription: String,
    unit: String,
    isError: Boolean,
    enabled: Boolean,
    glass: Boolean,
    imeAction: ImeAction,
    testTag: String,
    modifier: Modifier = Modifier
) {
    // The cursor starts behind a prefilled value, as in the other set fields.
    var fieldValue by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val shown = if (fieldValue.text == text) fieldValue else TextFieldValue(text, TextRange(text.length))
    val errorText = stringResource(R.string.workout_detail_invalid_weight)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (glass) 18.dp else 8.dp)
    val borderColor = when {
        isError -> colors.error
        focused -> colors.primary
        glass -> colors.onSurface.copy(alpha = 0.10f)
        else -> colors.outline
    }
    val numberStyle = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.End,
        fontFeatureSettings = "tnum",
        color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (glass) colors.onSurface.copy(alpha = 0.07f) else Color.Transparent)
            .border(if (focused || isError) 2.dp else 1.dp, borderColor, shape)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = shown,
            onValueChange = {
                fieldValue = it
                if (it.text != text) onTextChange(it.text)
            },
            enabled = enabled,
            singleLine = true,
            textStyle = numberStyle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier
                .weight(1f)
                .testTag(testTag)
                .semantics {
                    this.contentDescription = contentDescription
                    if (isError) error(errorText)
                },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (shown.text.isEmpty()) {
                        Text(text = "0", style = numberStyle.copy(color = colors.onSurfaceVariant.copy(alpha = 0.5f)))
                    }
                    inner()
                }
            }
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}
