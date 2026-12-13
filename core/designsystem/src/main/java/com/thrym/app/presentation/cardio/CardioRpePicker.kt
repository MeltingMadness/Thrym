package com.thrym.app.presentation.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.domain.util.WorkoutNumericValidation
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.core.designsystem.R

/**
 * Effort of a cardio block on the RPE scale, also for those who rate sets by RIR: there are no
 * repetitions to have in reserve.
 */
@Composable
fun CardioRpePicker(rpe: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier) {
    var isOpen by remember { mutableStateOf(false) }
    val locale = currentLocale()
    val label = stringResource(R.string.workout_detail_rpe_label)
    val none = stringResource(R.string.workout_set_intention_unknown)
    val whole = (WorkoutNumericValidation.MIN_RPE.toInt()..WorkoutNumericValidation.MAX_RPE.toInt()).map { it.toDouble() }
    val value = rpe?.let { WeightFormatting.formatNumber(it, locale = locale) } ?: none
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {}
        )
        Box {
            TextButton(
                onClick = { isOpen = true },
                colors = ThrymInteractiveColors.textButton(),
                modifier = Modifier.testTag("cardio_rpe").semantics {
                    contentDescription = label
                    stateDescription = value
                }
            ) {
                Text(value, Modifier.clearAndSetSemantics {})
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                // A stored half point stays selectable.
                (listOf(null) + (whole + listOfNotNull(rpe)).distinct().sorted()).forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option?.let { WeightFormatting.formatNumber(it, locale = locale) } ?: none) },
                        onClick = {
                            isOpen = false
                            onChange(option)
                        }
                    )
                }
            }
        }
    }
}
