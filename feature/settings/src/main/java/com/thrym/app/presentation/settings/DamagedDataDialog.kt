package com.thrym.app.presentation.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.domain.repository.DatabaseCondition
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.feature.settings.R
import org.koin.androidx.compose.koinViewModel

/**
 * Over the whole app: the database is damaged, or was at this start. Only the buttons close it,
 * so the news cannot be missed.
 */
@Composable
fun DamagedDataDialog(viewModel: DamagedDataViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    when (state.condition) {
        DatabaseCondition.OK -> Unit
        DatabaseCondition.RESTART_NEEDED -> RestartDialog()
        DatabaseCondition.DAMAGED_FILE_SET_ASIDE -> RestoreDialog(
            state = state,
            onRestore = viewModel::restore,
            onContinueWithoutData = { viewModel.continueWithoutData() }
        )
    }
}

@Composable
private fun RestartDialog() {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(R.string.damaged_data_restart_title)) },
        text = { Text(stringResource(R.string.damaged_data_restart_text)) },
        confirmButton = {
            TextButton(onClick = { restartApp(context) }, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.damaged_data_restart_confirm))
            }
        }
    )
}

@Composable
private fun RestoreDialog(state: DamagedDataUiState, onRestore: () -> Unit, onContinueWithoutData: () -> Unit) {
    val copy = state.copy
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.testTag("damaged_data_dialog"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(R.string.damaged_data_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)) {
                Text(stringResource(R.string.damaged_data_text))
                Text(
                    if (copy != null) {
                        stringResource(
                            R.string.damaged_data_copy,
                            formatEpochMillis(copy.timestampMillis),
                            workoutCountText(copy)
                        )
                    } else {
                        stringResource(R.string.damaged_data_no_copy)
                    }
                )
                if (state.restoreFailed) {
                    Text(
                        text = stringResource(R.string.damaged_data_failed),
                        color = MaterialTheme.semanticText.danger
                    )
                }
            }
        },
        confirmButton = {
            if (copy != null) {
                TextButton(onClick = onRestore, enabled = !state.isBusy, colors = ThrymInteractiveColors.textButton()) {
                    Text(stringResource(R.string.safety_copy_restore))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onContinueWithoutData, enabled = !state.isBusy, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.damaged_data_continue))
            }
        }
    )
}

/** A new process, so no connection to the damaged database is left. */
private fun restartApp(context: Context) {
    val component = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component
    if (component != null) context.startActivity(Intent.makeRestartActivityTask(component))
    Runtime.getRuntime().exit(0)
}
