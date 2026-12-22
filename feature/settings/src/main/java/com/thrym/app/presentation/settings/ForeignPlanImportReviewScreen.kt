package com.thrym.app.presentation.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.feature.settings.R
import com.thrym.shared.importing.ForeignPlanImportNoteReason
import com.thrym.shared.importing.ForeignPlanImportPlanRow
import com.thrym.shared.importing.ForeignPlanImportPreview
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.thrym.core.designsystem.R as CoreR

/**
 * Review of a plan export (Alpha Progression's plans), shown in place of the settings like the
 * workout review: the plans of the file to choose from (at first only the newest), what the
 * selected plans create and leave out, and the exercise assignment of the selected plans, which
 * the user can change before [onConfirm] creates the plans.
 */
@Composable
fun ForeignPlanImportReviewScreen(
    state: ForeignImportUiState,
    viewModel: ForeignImportViewModel,
    snackbarHostState: SnackbarHostState,
    onConfirm: () -> Unit
) {
    val review = state.planReview ?: return
    val dims = thrymDimens
    var pickerForKey by rememberSaveable { mutableStateOf<String?>(null) }
    val canImport = !state.isBusy && review.preview.selectedPlanCount > 0 && review.preview.trainingPlanCount > 0

    BackHandler(enabled = !state.isBusy) { viewModel.cancel() }

    ThrymScreenScaffold(
        modifier = Modifier.testTag("foreign_plan_import_review"),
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
                enabled = canImport,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(dims.spacingMd)
                    .testTag("foreign_import_confirm")
            ) {
                Text(
                    if (review.preview.selectedPlanCount > 0) {
                        stringResource(R.string.foreign_import_confirm)
                    } else {
                        stringResource(R.string.foreign_import_plans_none_selected)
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
                item {
                    SectionHeader(
                        title = stringResource(R.string.foreign_import_plans_section),
                        hint = stringResource(R.string.foreign_import_plans_hint)
                    )
                }
                items(review.plans, key = { "plan_${it.index}" }) { plan ->
                    PlanRow(plan = plan, enabled = !state.isBusy, onToggle = { viewModel.togglePlan(plan.index) })
                }
                item { PlanSummaryCard(review.preview) }
                if (review.preview.notes.isNotEmpty()) {
                    item { PlanNotesCard(review.preview) }
                }
                if (review.rows.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = stringResource(R.string.foreign_import_section_exercises),
                            hint = stringResource(R.string.foreign_import_plans_exercises_hint)
                        )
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
    }

    ExerciseAssignmentOverlays(
        state = state,
        viewModel = viewModel,
        pickerForKey = pickerForKey,
        onPickerDismiss = { pickerForKey = null }
    )
}

@Composable
private fun SectionHeader(title: String, hint: String) {
    Column(verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * One plan of the file as a checkbox row. The whole card toggles, and screen readers read it as
 * one checkbox with the plan's name and details.
 */
@Composable
private fun PlanRow(plan: ForeignPlanImportPlanRow, enabled: Boolean, onToggle: () -> Unit) {
    val dims = thrymDimens
    ThrymSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = plan.isSelected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .testTag("foreign_import_plan_${plan.index}"),
        tone = if (plan.isSelected) ThrymSurfaceTone.ELEVATED else ThrymSurfaceTone.MUTED
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = dims.spacingXs, vertical = dims.spacingSm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The row carries the toggle; the box only shows the state.
            Checkbox(checked = plan.isSelected, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(dims.spacingSm))
            Column(Modifier.weight(1f).padding(end = dims.spacingSm), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
                Text(
                    text = plan.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = planDetails(plan),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** "Start 10 Sep 2026 · 25 weeks · 3 days · 24 exercises", leaving out what the file does not say. */
@Composable
private fun planDetails(plan: ForeignPlanImportPlanRow): String {
    val locale = currentLocale()
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val parts = buildList {
        plan.startDate?.let { date ->
            add(stringResource(R.string.foreign_import_plan_row_start, formatter.format(java.time.LocalDate.parse(date.toString()))))
        }
        plan.durationWeeks?.let { weeks ->
            add(pluralStringResource(R.plurals.foreign_import_plan_row_weeks, weeks, weeks))
        }
        add(pluralStringResource(R.plurals.foreign_import_plan_row_days, plan.dayCount, plan.dayCount))
        add(pluralStringResource(R.plurals.foreign_import_plan_row_exercises, plan.exerciseCount, plan.exerciseCount))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun PlanSummaryCard(preview: ForeignPlanImportPreview) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.ELEVATED) {
        Column(Modifier.padding(dims.spacingMd), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            Text(
                text = stringResource(R.string.foreign_import_section_summary),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            SummaryLine(stringResource(R.string.foreign_import_label_day_plans), preview.trainingPlanCount.toString())
            SummaryLine(stringResource(R.string.foreign_import_label_meta_plans), preview.metaPlanCount.toString())
            SummaryLine(stringResource(R.string.foreign_import_label_plan_exercises), preview.planExerciseCount.toString())
            SummaryLine(stringResource(R.string.foreign_import_label_new_exercises), preview.newExerciseCount.toString())
            Text(
                text = stringResource(R.string.foreign_import_plans_mapping_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.foreign_import_recovery_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlanNotesCard(preview: ForeignPlanImportPreview) {
    val dims = thrymDimens
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth().testTag("foreign_import_plan_notes"),
        tone = ThrymSurfaceTone.MUTED
    ) {
        Column(Modifier.padding(dims.spacingMd), verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
            Text(
                text = stringResource(R.string.foreign_import_plans_notes_section),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            preview.notes.forEach { note ->
                Text(
                    text = pluralStringResource(note.reason.pluralRes(), note.count, note.count),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun ForeignPlanImportNoteReason.pluralRes(): Int = when (this) {
    ForeignPlanImportNoteReason.ZERO_SET_EXERCISES -> R.plurals.foreign_import_plan_note_zero_sets
    ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED -> R.plurals.foreign_import_plan_note_drop_sets
    ForeignPlanImportNoteReason.TIME_GOALS_NOT_IMPORTED -> R.plurals.foreign_import_plan_note_time_goals
    ForeignPlanImportNoteReason.MISSING_GOAL -> R.plurals.foreign_import_plan_note_missing_goal
    ForeignPlanImportNoteReason.EMPTY_DAYS -> R.plurals.foreign_import_plan_note_empty_days
    ForeignPlanImportNoteReason.EMPTY_PLANS -> R.plurals.foreign_import_plan_note_empty_plans
    ForeignPlanImportNoteReason.UNREADABLE_LINES -> R.plurals.foreign_import_skip_unreadable
}
