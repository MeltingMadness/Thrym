package com.thrym.app.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.repository.FolderBackup
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.catchAndLog
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semantic
import com.thrym.core.designsystem.R
import com.thrym.shared.backup.FolderBackupPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the home screen says about the automatic backup, if anything. */
enum class FolderBackupNotice {
    /** The last backup failed. */
    FAILED,
    /** The workouts exist only on this device; asked once. */
    HINT
}

class FolderBackupCardViewModel(
    private val folderBackup: FolderBackup,
    private val workoutRepository: WorkoutRepository
) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    val notice: StateFlow<FolderBackupNotice?> = folderBackup.state
        .flatMapLatest { state ->
            when {
                state.failure != null -> flowOf(FolderBackupNotice.FAILED)
                // Once answered, nobody has to count workouts any more.
                state.folderChosen || state.hintAnswered -> flowOf(null)
                else -> hint()
            }
        }
        .catchAndLog("FolderBackupCardVM")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun hint(): Flow<FolderBackupNotice?> = combine(
        workoutRepository.getAllCompletedSessions().map { it.size }.distinctUntilChanged(),
        workoutRepository.observeActiveSession().map { it != null }.distinctUntilChanged()
    ) { finishedWorkouts, workoutRunning ->
        val due = FolderBackupPolicy.isHintDue(finishedWorkouts, folderChosen = false, hintDismissed = false)
        FolderBackupNotice.HINT.takeIf { due && !workoutRunning }
    }

    fun chooseFolder(folderUri: String) = folderBackup.chooseFolder(folderUri)

    fun dismissHint() = folderBackup.dismissHint()
}

@Composable
internal fun FolderBackupCard(
    notice: FolderBackupNotice,
    onChooseFolder: () -> Unit,
    onDismissHint: () -> Unit,
    onOpenBackupSettings: () -> Unit
) {
    val failed = notice == FolderBackupNotice.FAILED
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        tone = if (failed) ThrymSurfaceTone.COLORED else ThrymSurfaceTone.MUTED,
        semanticColor = if (failed) MaterialTheme.semantic.warning else null
    ) {
        when (notice) {
            FolderBackupNotice.FAILED -> Box(Modifier.padding(horizontal = 16.dp)) {
                HomeActionRow(
                    icon = Icons.Default.Warning,
                    title = stringResource(R.string.folder_backup_failed_card_title),
                    subtitle = stringResource(R.string.folder_backup_failed_card_text),
                    onClick = onOpenBackupSettings
                )
            }
            FolderBackupNotice.HINT -> Column(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.folder_backup_hint_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.folder_backup_hint_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onChooseFolder) { Text(stringResource(R.string.folder_backup_choose)) }
                    TextButton(onClick = onDismissHint, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(R.string.folder_backup_hint_dismiss))
                    }
                }
            }
        }
    }
}
