package com.thrym.app.presentation.plans

import com.thrym.feature.plans.R as UxR
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.SetLoad
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.common.localizedName
import com.thrym.core.designsystem.R
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.workout.parseDecimal

@Composable
internal fun plannedSetLabel(kind: String): String = stringResource(
    when (kind) {
        "WARMUP" -> UxR.string.plan_set_warmup
        "BACKOFF" -> UxR.string.plan_set_backoff
        else -> UxR.string.plan_set_work
    }
)
/** [assistance]: [weight] is the support, see [SetLoad]; it stays as prefilled while typing. */
private data class SetDraft(
    val kind: String,
    val weight: String,
    val reps: String,
    val assistance: Boolean,
    /** The stored set this row edits; everything the row does not show is copied from it. */
    val source: PlannedSet = PlannedSet()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IndividualSetTargetsSheet(item: PlanExerciseUi, onDismiss: () -> Unit, onApply: (List<PlannedSet>) -> Unit) {
    val unit = item.targetWeightInputUnit
    val category = item.exercise.category.name
    var rows by remember {
        val targets = item.planExercise.setTargets.ifEmpty {
            List((item.targetSetsInput.toIntOrNull() ?: 3).coerceIn(1, 100)) {
                PlannedSet(reps = item.targetRepsInput.toIntOrNull() ?: 10,
                    weightKg = parseDecimal(item.targetWeightInput)
                        ?.let { SetLoad.signedWeightKg(WeightFormatting.convertToKg(it, unit), item.targetWeightIsAssistance) } ?: item.planExercise.targetWeightKg)
            }
        }
        mutableStateOf(targets.map { SetDraft(
                kind = it.kind,
                weight = WeightFormatting.formatInputNumber(WeightFormatting.convertToDisplay(SetLoad.enteredKg(it.weightKg), unit)),
                reps = it.reps.toString(),
                assistance = SetLoad.entersAssistance(category, it.weightKg),
                source = it
            ) })
    }
    val invalidTargetsMessage = stringResource(UxR.string.plan_targets_invalid)
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(20.dp)) {
            Text(stringResource(UxR.string.plan_targets_title), style = MaterialTheme.typography.headlineSmall)
            Text(item.exercise.localizedName(), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(UxR.string.plan_targets_set_type), Modifier.weight(1.3f))
                if (rows.isNotEmpty() && rows.all { it.assistance }) {
                    Text(stringResource(R.string.weight_assistance_field_label, WeightFormatting.unitLabel(unit)), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                } else {
                    Text(WeightFormatting.unitLabel(unit), Modifier.weight(1f))
                }
                Text(stringResource(UxR.string.plan_targets_reps_header), Modifier.weight(1f))
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEachIndexed { index, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        var expanded by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1.3f)) {
                            TextButton(onClick = { expanded = true }, colors = ThrymInteractiveColors.textButton()) { Text(stringResource(UxR.string.plan_target_index_kind, index + 1, plannedSetLabel(row.kind))) }
                            DropdownMenu(expanded, { expanded = false }) {
                                listOf("NORMAL", "WARMUP", "BACKOFF").forEach { kind ->
                                    DropdownMenuItem(text = { Text(plannedSetLabel(kind)) }, onClick = { rows = rows.toMutableList().also { it[index] = row.copy(kind = kind) }; expanded = false })
                                }
                                DropdownMenuItem(text = { Text(stringResource(UxR.string.plan_targets_remove)) }, onClick = { rows = rows.filterIndexed { i, _ -> i != index }; expanded = false })
                            }
                        }
                        OutlinedTextField(row.weight, { value -> rows = rows.toMutableList().also { it[index] = row.copy(weight = value) } }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text(if (row.assistance) "\u2212 ${WeightFormatting.unitLabel(unit)}" else WeightFormatting.unitLabel(unit)) })
                        OutlinedTextField(row.reps, { value -> rows = rows.toMutableList().also { it[index] = row.copy(reps = value) } }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(UxR.string.plan_targets_reps_short)) })
                    }
                }
                Row {
                    TextButton(onClick = { rows = rows + SetDraft("NORMAL", rows.lastOrNull()?.weight ?: "0", rows.lastOrNull()?.reps ?: "10", rows.lastOrNull()?.assistance ?: SetLoad.isAssisted(category)) }, enabled = rows.size < 100, colors = ThrymInteractiveColors.textButton()) { Text(stringResource(UxR.string.plan_targets_add_work)) }
                    TextButton(onClick = { rows = listOf(SetDraft("WARMUP", "0", "10", SetLoad.warmUpEntersAssistance(category, rows.firstOrNull()?.assistance == true))) + rows }, enabled = rows.size < 100, colors = ThrymInteractiveColors.textButton()) { Text(stringResource(UxR.string.plan_targets_add_warmup)) }
                }
                Text(stringResource(UxR.string.plan_targets_progression_hint), style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.semanticText.danger) }
            }
            Button(onClick = {
                val parsed = rows.mapNotNull { row ->
                    val reps = row.reps.toIntOrNull()
                    val weight = parseDecimal(row.weight)?.takeIf { it.isFinite() && it >= 0.0 }
                    if (reps == null || weight == null) null else row.source.copy(
                        kind = row.kind,
                        reps = reps,
                        weightKg = SetLoad.signedWeightKg(WeightFormatting.convertToKg(weight, unit), row.assistance)
                    )
                }
                if (parsed.size != rows.size || parsed.isEmpty() || !PlannedSets.valid(parsed)) error = invalidTargetsMessage
                else onApply(parsed)
            }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(UxR.string.plan_targets_apply)) }
        }
    }
}
