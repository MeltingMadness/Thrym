package com.thrym.app.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.feature.settings.R
import com.thrym.shared.backup.SafetyCopyKind

/** One internal copy in the settings: date, occasion, number of workouts. */
@Composable
internal fun SafetyCopyRow(copy: RecoveryBackup, enabled: Boolean, onRestore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_safety_copy"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = formatEpochMillis(copy.timestampMillis),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(copy.kind.labelRes()) + " · " + workoutCountText(copy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onRestore, enabled = enabled, colors = ThrymInteractiveColors.textButton()) {
            Text(stringResource(R.string.safety_copy_restore))
        }
    }
}

@Composable
internal fun workoutCountText(copy: RecoveryBackup): String =
    pluralStringResource(R.plurals.safety_copy_workouts, copy.workoutCount, copy.workoutCount)

private fun SafetyCopyKind.labelRes(): Int = when (this) {
    SafetyCopyKind.BEFORE_CHANGE -> R.string.safety_copy_before_change
    SafetyCopyKind.BEFORE_UPGRADE -> R.string.safety_copy_before_upgrade
    SafetyCopyKind.DAILY -> R.string.safety_copy_daily
}
