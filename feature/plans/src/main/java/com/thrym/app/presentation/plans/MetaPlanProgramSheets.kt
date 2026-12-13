package com.thrym.app.presentation.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.trainingmax.ChangeWeekSheet
import com.thrym.app.presentation.trainingmax.QuietText
import com.thrym.app.presentation.trainingmax.SheetTitle
import com.thrym.app.presentation.trainingmax.TrainingMaxModalSheet
import com.thrym.app.presentation.trainingmax.TrainingMaxReviewCard
import com.thrym.app.presentation.trainingmax.TrainingMaxSheet
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.backup.BackupTrainingMax
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** How many values of a training max the list shows, the newest first. */
private const val SHOWN_HISTORY = 5

/** The sheet [programs] has open for one of [items], or nothing. */
@Composable
internal fun MetaPlanProgramSheets(programs: MetaPlanPrograms, items: List<MetaPlanListItemUi>) {
    val sheet by programs.sheet.collectAsStateWithLifecycle()
    val unitSystem by programs.unitSystem.collectAsStateWithLifecycle(initialValue = null)
    val current = sheet ?: return
    val unit = unitSystem ?: return
    // Gone when the meta plan was changed meanwhile.
    val program = items.find { it.metaPlan.id == current.metaPlanId }?.program
    if (program == null) {
        LaunchedEffect(current) { programs.dismiss() }
        return
    }

    when (current) {
        is ProgramSheet.TrainingMaxes -> {
            val request = current.request
            if (request == null) {
                TrainingMaxModalSheet(onDismiss = programs::dismiss) {
                    TrainingMaxList(program.trainingMaxes, unit, current, onEdit = programs::editTrainingMax)
                }
            } else {
                TrainingMaxSheet(
                    requests = listOf(request),
                    unitSystem = unit,
                    confirmLabel = stringResource(R.string.common_save),
                    onConfirm = programs::saveTrainingMax,
                    onDismiss = programs::dismiss,
                    isBusy = current.isBusy,
                    saveFailed = current.saveFailed
                )
            }
        }

        is ProgramSheet.ChangeWeek -> program.week?.let { week ->
            ChangeWeekSheet(
                title = stringResource(PlansR.string.training_max_menu_change_week),
                text = stringResource(PlansR.string.training_max_change_week_text),
                weekCount = week.weekCount,
                currentWeek = week.week,
                isBusy = current.isBusy,
                error = if (current.hasFailed) stringResource(PlansR.string.training_max_change_week_failed) else null,
                onConfirm = programs::changeWeek,
                onDismiss = programs::dismiss
            )
        }

        is ProgramSheet.Suggestions -> {
            val review by programs.review.state.collectAsStateWithLifecycle()
            // "Später" here means: back to the meta plan, where they are still waiting.
            LaunchedEffect(review.isPostponed) { if (review.isPostponed) programs.dismiss() }
            TrainingMaxModalSheet(onDismiss = programs::dismiss) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) { TrainingMaxReviewCard(programs.review, unit) }
            }
        }
    }
}

@Composable
private fun ColumnScope.TrainingMaxList(
    trainingMaxes: List<ProgramTrainingMaxUi>,
    unitSystem: UnitSystem,
    sheet: ProgramSheet.TrainingMaxes,
    onEdit: (ProgramTrainingMaxUi) -> Unit
) {
    val dims = thrymDimens
    SheetTitle(stringResource(R.string.training_max_plural))
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .testTag("program_training_maxes"),
        verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
    ) {
        if (sheet.hasSaved) {
            Text(
                text = stringResource(R.string.training_max_saved),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        if (trainingMaxes.all { it.currentKg == null }) {
            Text(
                text = stringResource(PlansR.string.training_max_maxes_empty_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            QuietText(stringResource(PlansR.string.training_max_maxes_empty_text))
        }
        trainingMaxes.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TrainingMaxRow(item, unitSystem, enabled = !sheet.isBusy, onEdit = { onEdit(item) })
        }
        QuietText(stringResource(R.string.training_max_explanation))
        QuietText(stringResource(PlansR.string.training_max_shared_note))
    }
}

@Composable
private fun TrainingMaxRow(item: ProgramTrainingMaxUi, unitSystem: UnitSystem, enabled: Boolean, onEdit: () -> Unit) {
    val dims = thrymDimens
    val locale = currentLocale()
    val name = localizedExerciseName(item.exercise.name, item.exercise.isCustom)
    Column(verticalArrangement = Arrangement.spacedBy(dims.spacing2)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = item.currentKg?.let { WeightFormatting.formatWeight(it, unitSystem, locale) }
                        ?: stringResource(PlansR.string.training_max_not_set),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("program_training_max_${item.exerciseId}")
                )
            }
            IconButton(
                onClick = onEdit,
                enabled = enabled,
                modifier = Modifier.testTag("program_training_max_edit_${item.exerciseId}")
            ) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(PlansR.string.training_max_edit_cd, name))
            }
        }
        item.usedBy.forEach { user ->
            QuietText(stringResource(R.string.training_max_uses_tm_of, localizedExerciseName(user.name, user.isCustom), name))
        }
        if (item.history.isNotEmpty()) {
            Text(
                text = stringResource(R.string.stats_progress_title),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = dims.spacingXs)
            )
            item.history.take(SHOWN_HISTORY).forEach { HistoryRow(it, unitSystem) }
        }
    }
}

@Composable
private fun HistoryRow(entry: BackupTrainingMax, unitSystem: UnitSystem) {
    val locale = currentLocale()
    val date = Instant.ofEpochMilli(entry.recordedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val weight = WeightFormatting.formatWeight(entry.valueKg, unitSystem, locale)
    val description = stringResource(PlansR.string.training_max_history_entry_cd, date, weight)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        QuietText(date)
        QuietText(weight)
    }
}
