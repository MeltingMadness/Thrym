package com.thrym.app.presentation.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.feature.plans.R as UxR
import com.thrym.shared.plans.PlanRestTime

/** Rest durations are shown as m:ss, as in the settings and the running timer. */
internal fun formatPlanRestSeconds(seconds: Int): String =
    String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)

/** "Default (2:00)" or "Default (counts up)", depending on the global rest setting. */
@Composable
internal fun planRestDefaultLabel(globalRest: GlobalRestUi): String =
    if (globalRest.autoRestTimerEnabled) {
        stringResource(UxR.string.plan_rest_default_countdown, formatPlanRestSeconds(globalRest.defaultRestSeconds))
    } else {
        stringResource(UxR.string.plan_rest_default_count_up)
    }

@Composable
internal fun planRestValueLabel(restSeconds: Int?, globalRest: GlobalRestUi): String =
    restSeconds?.let(::formatPlanRestSeconds) ?: planRestDefaultLabel(globalRest)

/** The always visible rest row on a plan exercise card. */
@Composable
internal fun PlanRestTimeRow(
    restSeconds: Int?,
    globalRest: GlobalRestUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dims = thrymDimens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = dims.spacingXs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Timer,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(dims.spacingXs))
        Text(
            text = stringResource(UxR.string.plan_rest_label, planRestValueLabel(restSeconds, globalRest)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.accentText
        )
    }
}

/** Picker with "Default" plus 0:15 ... 10:00 in 15-second steps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanRestTimeSheet(
    exerciseName: String,
    restSeconds: Int?,
    globalRest: GlobalRestUi,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val dims = thrymDimens
    val options: List<Int?> = listOf<Int?>(null) + PlanRestTime.OPTIONS
    val selectedIndex = options.indexOf(restSeconds).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = dims.spacingMd, vertical = dims.spacingSm),
            verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
        ) {
            Text(
                text = stringResource(UxR.string.plan_rest_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(text = exerciseName, style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(UxR.string.plan_rest_sheet_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .testTag("plan_rest_options")
            ) {
                items(options, key = { it ?: 0 }) { option ->
                    val selected = option == restSeconds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton) { onSelect(option) }
                            .padding(vertical = dims.spacing2),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(modifier = Modifier.width(dims.spacingXs))
                        Text(
                            text = option?.let(::formatPlanRestSeconds) ?: planRestDefaultLabel(globalRest),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}
