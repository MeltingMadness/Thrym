package com.thrym.app.presentation.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.thrym.app.domain.repository.FolderBackupFailure
import com.thrym.app.domain.repository.FolderBackupState
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.core.designsystem.R

/** Content of the "Automatic backup" card in the settings. */
@Composable
internal fun FolderBackupSection(state: FolderBackupState, onChooseFolder: () -> Unit, onTurnOff: () -> Unit) {
    if (!state.folderChosen) {
        Text(stringResource(R.string.folder_backup_intro), style = MaterialTheme.typography.bodyMedium)
        Note(stringResource(R.string.folder_backup_location))
        Button(onClick = onChooseFolder, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.folder_backup_choose))
        }
        return
    }

    Text(
        text = state.folderName?.let { stringResource(R.string.folder_backup_folder, it) }
            ?: stringResource(R.string.folder_backup_folder_unnamed),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = state.lastSuccessMillis?.let { stringResource(R.string.folder_backup_last_success, formatEpochMillis(it)) }
            ?: stringResource(R.string.folder_backup_no_success),
        style = MaterialTheme.typography.bodyMedium
    )
    val failure = state.failure
    if (failure != null) {
        Text(
            text = stringResource(R.string.folder_backup_failed_title),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.semanticText.danger
        )
        Text(stringResource(failure.reasonRes()), style = MaterialTheme.typography.bodyMedium)
        if (failure.mayPass()) Note(stringResource(R.string.folder_backup_retry))
        Button(onClick = onChooseFolder, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.folder_backup_choose_again))
        }
    } else {
        OutlinedButton(onClick = onChooseFolder, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.folder_backup_change))
        }
    }
    Note(stringResource(R.string.folder_backup_location))
    TextButton(onClick = onTurnOff, colors = ThrymInteractiveColors.textButton()) {
        Text(stringResource(R.string.folder_backup_turn_off))
    }
    Note(stringResource(R.string.folder_backup_turn_off_note))
}

@Composable
private fun Note(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

private fun FolderBackupFailure.reasonRes(): Int = when (this) {
    FolderBackupFailure.NO_PERMISSION -> R.string.folder_backup_failed_permission
    FolderBackupFailure.FOLDER_UNAVAILABLE -> R.string.folder_backup_failed_unavailable
    FolderBackupFailure.NO_SPACE -> R.string.folder_backup_failed_space
    FolderBackupFailure.NO_RESPONSE -> R.string.folder_backup_failed_no_response
    FolderBackupFailure.OTHER -> R.string.folder_backup_failed_other
}

/** Whether another try may work without the user choosing a folder. */
private fun FolderBackupFailure.mayPass(): Boolean = when (this) {
    FolderBackupFailure.NO_PERMISSION, FolderBackupFailure.FOLDER_UNAVAILABLE -> false
    FolderBackupFailure.NO_SPACE, FolderBackupFailure.NO_RESPONSE, FolderBackupFailure.OTHER -> true
}
