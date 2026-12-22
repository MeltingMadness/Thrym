package com.thrym.app.presentation.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.cardio.CardioDraftSaver
import com.thrym.app.presentation.cardio.CardioFields
import com.thrym.app.presentation.cardio.CardioRpePicker
import com.thrym.app.presentation.cardio.CardioSummary
import com.thrym.app.presentation.cardio.cardioDraft
import com.thrym.app.presentation.cardio.cardioLine
import com.thrym.app.presentation.cardio.cardioResult
import com.thrym.app.presentation.cardio.cardioSumUnit
import com.thrym.app.presentation.cardio.cardioSummary
import com.thrym.app.presentation.cardio.joinCardio
import com.thrym.app.presentation.cardio.rememberCardioFocus
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.labelRes
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioReading
import com.thrym.shared.workout.CardioBlock

/**
 * The volume and the cardio of a workout in the list, or only one of them: cardio moves no
 * weight, and "0 kg" would say nothing. The list knows no exercises, so distances are in
 * kilometers or miles.
 */
internal fun UiStrings.historyFigures(item: WorkoutHistoryItem, unitSystem: UnitSystem): List<PlannedSetsLine> = listOfNotNull(
    item.totalVolume.takeIf { it > 0 }?.let { WeightFormatting.formatVolume(it, unitSystem) }?.let { PlannedSetsLine(it, it) },
    item.cardio?.let { cardioLine(CardioSummary(it, cardioSumUnit(emptyList(), unitSystem), isOnlyCardio = item.totalVolume <= 0)) }
)

/** "Duration: 45 min · Volume: 5,000 kg", for a workout of cardio only with its time and distance. */
internal fun UiStrings.historyMeta(state: WorkoutDetailUiState, unitSystem: UnitSystem): PlannedSetsLine {
    val minutes = (state.session?.durationSeconds ?: 0) / 60
    val cardio = cardioSummary(state.exercises.map { it.exercise to it.sets }, unitSystem)
    val head = if (cardio?.isOnlyCardio == true) {
        get(R.string.workout_detail_duration, minutes)
    } else {
        get(R.string.workout_detail_meta, minutes, WeightFormatting.formatVolume(state.totalVolume, unitSystem))
    }
    val line = cardio?.let(::cardioLine) ?: return PlannedSetsLine(head, head)
    return PlannedSetsLine("$head · ${line.text}", "$head, ${line.description}")
}

/** "30:00 · 5 km · 6:00 min/km · RPE 7". */
internal fun UiStrings.historyCardioValue(
    set: WorkoutSet,
    block: CardioBlock,
    profile: CardioProfile,
    unitSystem: UnitSystem,
    showsRpe: Boolean
): PlannedSetsLine {
    val effort = set.rpe?.takeIf { showsRpe }
        ?.let { "${get(IntensitySystem.RPE.labelRes())} ${WeightFormatting.formatNumber(it, locale = locale)}" }
    return joinCardio(listOfNotNull(cardioResult(block, profile, unitSystem), effort?.let { PlannedSetsLine(it, it) }))
}

/** Corrects or deletes a recorded cardio block. */
@Composable
internal fun HistoryCardioEditDialog(
    number: Int,
    set: WorkoutSet,
    block: CardioBlock,
    profile: CardioProfile,
    unitSystem: UnitSystem,
    showsRpe: Boolean,
    isSaving: Boolean,
    saveError: String?,
    onSave: (CardioBlock, Double?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = rememberUiStrings()
    var draft by rememberSaveable(set.id, unitSystem, stateSaver = CardioDraftSaver) {
        mutableStateOf(strings.cardioDraft(block, profile, unitSystem))
    }
    var rpe by rememberSaveable(set.id) { mutableStateOf(set.rpe) }
    var problem by remember(set.id) { mutableStateOf<CardioReading?>(null) }
    var confirmDelete by rememberSaveable(set.id) { mutableStateOf(false) }
    val focus = rememberCardioFocus()

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!isSaving) confirmDelete = false },
            title = { Text(stringResource(R.string.cardio_block_delete)) },
            text = { Text(stringResource(R.string.cardio_block_delete_text)) },
            confirmButton = {
                TextButton(onClick = onDelete, enabled = !isSaving, colors = ThrymInteractiveColors.textButton()) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.semanticText.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, enabled = !isSaving, colors = ThrymInteractiveColors.textButton()) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(stringResource(R.string.cardio_block_n, number)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CardioFields(
                    draft = draft,
                    profile = profile,
                    unitSystem = unitSystem,
                    onChange = {
                        draft = it
                        problem = null
                    },
                    problem = problem,
                    focus = focus
                )
                if (showsRpe) CardioRpePicker(rpe, onChange = { rpe = it })
                saveError?.let { Text(it, color = MaterialTheme.semanticText.danger, style = MaterialTheme.typography.bodySmall) }
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !isSaving,
                    modifier = Modifier.heightIn(min = 48.dp).offset(x = (-12).dp)
                ) {
                    Text(stringResource(R.string.cardio_block_delete), color = MaterialTheme.semanticText.danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSaving,
                colors = ThrymInteractiveColors.textButton(),
                modifier = Modifier.testTag("cardio_save"),
                onClick = {
                    val reading = CardioInput.read(draft, profile, unitSystem.toSharedUnit(), stored = block)
                    val edited = reading.block
                    problem = reading.takeIf { edited == null }
                    if (edited != null) onSave(edited, rpe) else reading.field?.let { focus[it]?.requestFocus() }
                }
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
