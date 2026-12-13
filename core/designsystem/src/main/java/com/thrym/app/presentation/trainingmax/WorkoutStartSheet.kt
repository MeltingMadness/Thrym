package com.thrym.app.presentation.trainingmax

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R

/**
 * Shows what [flow] has to ask for before a workout starts, or nothing. [onStarted] opens the
 * workout; put this once on every screen that starts plans through the flow.
 */
@Composable
fun WorkoutStartSheet(flow: WorkoutStartFlow, onStarted: (sessionId: Long, planId: Long) -> Unit) {
    val current by flow.state.collectAsStateWithLifecycle()
    val state = current ?: return
    TrainingMaxModalSheet(onDismiss = flow::cancel) {
        when (val step = state.step) {
            is WorkoutStartStep.ChooseProgram -> ChoiceForm(
                title = stringResource(R.string.training_max_program_choice_title),
                text = stringResource(R.string.training_max_program_choice_text),
                choices = step.programs.map { program ->
                    val week = program.week?.let { stringResource(R.string.training_max_week_n, it) }
                    Choice(program.metaPlanId, program.name, week)
                },
                preselected = step.programs.first().metaPlanId,
                isBusy = state.isBusy,
                onConfirm = { flow.chooseProgram(it, onStarted) },
                onDismiss = flow::cancel
            )
            is WorkoutStartStep.ChooseWeek -> ChoiceForm(
                title = stringResource(R.string.training_max_week_choice_title),
                text = stringResource(R.string.training_max_week_choice_text),
                choices = (1..step.weekCount).map { week ->
                    Choice(week.toLong(), stringResource(R.string.training_max_week_n, week))
                },
                preselected = step.preselected.toLong(),
                isBusy = state.isBusy,
                onConfirm = { flow.chooseWeek(it.toInt(), onStarted) },
                onDismiss = flow::cancel
            )
            is WorkoutStartStep.EnterTrainingMaxes -> TrainingMaxForm(
                requests = step.requests,
                unitSystem = step.unitSystem,
                confirmLabel = stringResource(R.string.dashboard_start_workout),
                onConfirm = { flow.enterTrainingMaxes(it, onStarted) },
                onDismiss = flow::cancel,
                isBusy = state.isBusy,
                saveFailed = state.saveFailed
            )
        }
    }
}

/** "Woche ändern" of a program: [onConfirm] gets the chosen week, dismissing the sheet changes nothing. */
@Composable
fun ChangeWeekSheet(
    title: String,
    text: String,
    weekCount: Int,
    currentWeek: Int,
    isBusy: Boolean,
    /** Why the last attempt failed. */
    error: String?,
    onConfirm: (week: Int) -> Unit,
    onDismiss: () -> Unit
) {
    TrainingMaxModalSheet(onDismiss) {
        ChoiceForm(
            title = title,
            text = text,
            choices = (1..weekCount).map { week -> Choice(week.toLong(), stringResource(R.string.training_max_week_n, week)) },
            preselected = currentWeek.toLong(),
            isBusy = isBusy,
            onConfirm = { onConfirm(it.toInt()) },
            onDismiss = onDismiss,
            confirmLabel = title,
            error = error
        )
    }
}

private data class Choice(val id: Long, val title: String, val subtitle: String? = null)

@Composable
private fun ColumnScope.ChoiceForm(
    title: String,
    text: String,
    choices: List<Choice>,
    preselected: Long,
    isBusy: Boolean,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.training_max_continue),
    error: String? = null
) {
    val dims = thrymDimens
    // The program and the week come one after the other in the same place.
    var selected by rememberSaveable(title) { mutableStateOf(preselected) }
    SheetTitle(title)
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
    ) {
        QuietText(text)
        Column(Modifier.selectableGroup()) {
            choices.forEach { choice ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .selectable(
                            selected = choice.id == selected,
                            enabled = !isBusy,
                            role = Role.RadioButton,
                            onClick = { selected = choice.id }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dims.spacingSm)
                ) {
                    RadioButton(selected = choice.id == selected, onClick = null)
                    Column {
                        Text(choice.title, style = MaterialTheme.typography.bodyLarge)
                        choice.subtitle?.let { QuietText(it) }
                    }
                }
            }
        }
    }
    error?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
    SheetActions(
        confirmLabel = confirmLabel,
        enabled = !isBusy,
        onConfirm = { onConfirm(selected) },
        onDismiss = onDismiss
    )
}
