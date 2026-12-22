package com.thrym.app.presentation.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import com.thrym.app.presentation.common.ExerciseEditorDialog
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.workout.ExercisePickerSheet
import com.thrym.feature.settings.R
import com.thrym.shared.importing.ForeignImportPreview
import com.thrym.shared.importing.ForeignImportSkipReason
import com.thrym.shared.importing.NewExerciseNameProblem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.thrym.core.designsystem.R as CoreR

/**
 * Review of an import from another app, shown in place of the settings: what would be added,
 * what is skipped and why, and the exercise assignment, which the user can change before
 * [onConfirm] merges it into the existing data. A screen and not a dialog: the exercise picker
 * is a bottom sheet with a search field, and a sheet opened from a dialog window fights it for
 * the keyboard focus until the app stops responding.
 */
@Composable
fun ForeignImportReviewScreen(
    state: ForeignImportUiState,
    viewModel: ForeignImportViewModel,
    snackbarHostState: SnackbarHostState,
    onConfirm: () -> Unit
) {
    val review = state.review ?: return
    val dims = thrymDimens
    var pickerForKey by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = !state.isBusy) { viewModel.cancel() }

    ThrymScreenScaffold(
        modifier = Modifier.testTag("foreign_import_review"),
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(R.string.foreign_import_title, review.format.appName)) },
                navigationIcon = {
                    IconButton(onClick = viewModel::cancel, enabled = !state.isBusy) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(CoreR.string.settings_import_dialog_cancel))
                    }
                }
            )
        },
        bottomBar = {
            Button(
                onClick = onConfirm,
                enabled = !state.isBusy && review.preview.workoutCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(dims.spacingMd)
                    .testTag("foreign_import_confirm")
            ) {
                Text(
                    if (review.preview.workoutCount > 0) {
                        stringResource(R.string.foreign_import_confirm)
                    } else {
                        stringResource(R.string.foreign_import_nothing_new)
                    }
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isBusy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(dims.spacingSm),
                contentPadding = PaddingValues(dims.spacingMd)
            ) {
                item { SummaryCard(review.preview) }
                if (review.preview.skipped.isNotEmpty()) {
                    item { SkippedCard(review.preview) }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
                        Text(
                            text = stringResource(R.string.foreign_import_section_exercises),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.foreign_import_exercises_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(review.rows, key = { it.key }) { row ->
                    MappingRow(
                        row = row,
                        enabled = !state.isBusy,
                        onChoose = { pickerForKey = row.key },
                        onNew = { viewModel.startNewExercise(row.key) },
                        onKeep = { viewModel.confirmSuggestion(row.key) }
                    )
                }
            }
        }
    }

    ExerciseAssignmentOverlays(
        state = state,
        viewModel = viewModel,
        pickerForKey = pickerForKey,
        onPickerDismiss = { pickerForKey = null }
    )
}

/**
 * The exercise picker for the row [pickerForKey] and the "new custom exercise" dialog of the open
 * review, shared by the workout and the plan review.
 */
@Composable
internal fun ExerciseAssignmentOverlays(
    state: ForeignImportUiState,
    viewModel: ForeignImportViewModel,
    pickerForKey: String?,
    onPickerDismiss: () -> Unit
) {
    // Imported sets have repetitions and weight, so they never go to a cardio exercise; plans may.
    val offersCardio = state.review == null
    pickerForKey?.let { key ->
        ExercisePickerSheet(
            onDismiss = onPickerDismiss,
            onExerciseSelected = { exercise -> viewModel.chooseExisting(key, exercise.id) },
            singleSelection = true,
            offersCardio = offersCardio
        )
    }

    state.draft?.let { draft ->
        ExerciseEditorDialog(
            form = draft.form,
            onFormChange = viewModel::updateDraft,
            onDismiss = viewModel::dismissDraft,
            onConfirm = viewModel::confirmDraft,
            // The import creates its exercises without a load distribution (as on iOS).
            showLoadDistribution = false,
            offersCardio = offersCardio,
            errorMessage = when (draft.nameProblem) {
                NewExerciseNameProblem.EMPTY -> stringResource(R.string.foreign_import_name_empty)
                NewExerciseNameProblem.TAKEN -> stringResource(R.string.foreign_import_name_taken)
                null -> null
            }
        )
    }
}

@Composable
private fun SummaryCard(preview: ForeignImportPreview) {
    val dims = thrymDimens
    val locale = currentLocale()
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    fun date(millis: Long) = formatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.ELEVATED) {
        Column(Modifier.padding(dims.spacingMd), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            Text(stringResource(R.string.foreign_import_section_summary), style = MaterialTheme.typography.titleMedium)
            val first = preview.firstWorkoutStartMillis
            val last = preview.lastWorkoutStartMillis
            if (first != null && last != null) {
                SummaryLine(stringResource(R.string.foreign_import_label_range), "${date(first)} – ${date(last)}")
            }
            SummaryLine(stringResource(R.string.foreign_import_label_workouts), preview.workoutCount.toString())
            SummaryLine(stringResource(R.string.foreign_import_label_sets), preview.setCount.toString())
            SummaryLine(stringResource(R.string.foreign_import_label_new_exercises), preview.newExerciseCount.toString())
            if (preview.duplicateWorkoutCount > 0) {
                Text(
                    text = pluralStringResource(R.plurals.foreign_import_duplicates, preview.duplicateWorkoutCount, preview.duplicateWorkoutCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.foreign_import_recovery_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun SummaryLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SkippedCard(preview: ForeignImportPreview) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        Column(Modifier.padding(dims.spacingMd), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            Text(stringResource(R.string.foreign_import_section_skipped), style = MaterialTheme.typography.titleMedium)
            preview.skipped.forEach { skip ->
                Text(
                    text = pluralStringResource(skip.reason.pluralRes(), skip.count, skip.count),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
internal fun MappingRow(
    row: ForeignImportRow,
    enabled: Boolean,
    onChoose: () -> Unit,
    onNew: () -> Unit,
    onKeep: () -> Unit
) {
    val dims = thrymDimens
    var menuOpen by remember { mutableStateOf(false) }
    val tone = if (row.needsCheck) ThrymSurfaceTone.COLORED else ThrymSurfaceTone.MUTED
    Box {
        ThrymSurfaceCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.foreign_import_action_change)
                ) { menuOpen = true }
                .testTag("foreign_import_row_${row.key}"),
            tone = tone,
            semanticColor = if (row.needsCheck) MaterialTheme.semanticText.warning else null
        ) {
            Column(Modifier.padding(dims.spacingSm), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = row.sourceName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = pluralStringResource(R.plurals.foreign_import_row_sets, row.setCount, row.setCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = stringResource(R.string.foreign_import_row_target, localizedExerciseName(row.targetName, row.targetIsCustom)),
                    style = MaterialTheme.typography.bodyMedium
                )
                val badge = when {
                    row.createsExercise -> stringResource(R.string.foreign_import_badge_new)
                    row.needsCheck -> stringResource(R.string.foreign_import_badge_check)
                    else -> null
                }
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (row.needsCheck) MaterialTheme.semanticText.warning else MaterialTheme.colorScheme.primary
                    )
                }
                if (row.isAssisted) {
                    Text(
                        text = stringResource(R.string.foreign_import_badge_assisted),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.foreign_import_action_choose)) },
                onClick = { menuOpen = false; onChoose() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (row.createsExercise) R.string.foreign_import_action_edit_new else R.string.foreign_import_action_new
                        )
                    )
                },
                onClick = { menuOpen = false; onNew() }
            )
            if (row.needsCheck) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.foreign_import_action_keep)) },
                    onClick = { menuOpen = false; onKeep() }
                )
            }
        }
    }
}

private fun ForeignImportSkipReason.pluralRes(): Int = when (this) {
    ForeignImportSkipReason.NOT_COMPLETED -> R.plurals.foreign_import_skip_not_completed
    ForeignImportSkipReason.TIMED_SET -> R.plurals.foreign_import_skip_timed
    ForeignImportSkipReason.INVALID_DATE -> R.plurals.foreign_import_skip_invalid_date
    ForeignImportSkipReason.INVALID_WEIGHT -> R.plurals.foreign_import_skip_invalid_weight
    ForeignImportSkipReason.INVALID_REPS -> R.plurals.foreign_import_skip_invalid_reps
    ForeignImportSkipReason.IMPLAUSIBLE_VALUE -> R.plurals.foreign_import_skip_implausible
    ForeignImportSkipReason.MISSING_EXERCISE -> R.plurals.foreign_import_skip_missing_exercise
    ForeignImportSkipReason.UNREADABLE_LINE -> R.plurals.foreign_import_skip_unreadable
    ForeignImportSkipReason.EMPTY_WORKOUT -> R.plurals.foreign_import_skip_empty_workout
}
