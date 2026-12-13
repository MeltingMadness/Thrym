package com.thrym.app.presentation.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.semanticText
import com.thrym.app.presentation.trainingmax.QuietText
import com.thrym.app.presentation.workout.ExercisePickerSheet
import com.thrym.app.presentation.workout.parseDecimal
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as UxR
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.SetLoad

@Composable
internal fun plannedSetLabel(kind: String): String = stringResource(
    when (kind) {
        "WARMUP" -> UxR.string.plan_set_warmup
        "BACKOFF" -> UxR.string.plan_set_backoff
        else -> UxR.string.plan_set_work
    }
)

/** Whether a percentage of a training max can be lifted in this exercise at all. */
internal val Exercise.hasExternalLoad: Boolean
    get() = !SetLoad.isRelativeToBody(category.name) && !SetLoad.isCardio(category.name)

/**
 * The single sets of one exercise. Percentages, "as many as possible" and weeks are behind
 * "Erweitert"; what the sets already use stays visible without it. [references] are the exercises
 * the stored percentages refer to. Dismissing the sheet changes nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IndividualSetTargetsSheet(
    item: PlanExerciseUi,
    references: Map<Long, Exercise>,
    onReferenceChosen: (Exercise) -> Unit,
    onDismiss: () -> Unit,
    onApply: (List<PlannedSet>) -> Unit
) {
    val unit = item.targetWeightInputUnit
    val locale = currentLocale()
    var draft by remember { mutableStateOf(SetTargetsDraft.of(item.startingTargets(), item.exercise.category.name, unit, locale)) }
    var problem by remember { mutableStateOf<SetTargetsResult.Invalid?>(null) }
    var isAdvancedOpen by remember { mutableStateOf(false) }
    var choosesReference by remember { mutableStateOf(false) }
    val change = { next: SetTargetsDraft ->
        draft = next
        problem = null
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(20.dp)) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("set_targets_form"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // The title scrolls too: large text and the keyboard leave little room on a small display.
                Column {
                    Text(
                        text = stringResource(UxR.string.plan_targets_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(item.exercise.localizedName(), style = MaterialTheme.typography.titleMedium)
                }
                AdvancedHeader(isAdvancedOpen, onToggle = { isAdvancedOpen = !isAdvancedOpen })
                if (isAdvancedOpen) {
                    AdvancedOptions(
                        draft = draft,
                        offersPercent = item.exercise.hasExternalLoad || draft.usesPercent,
                        references = references,
                        onChange = change,
                        onChooseReference = { choosesReference = true }
                    )
                } else if (draft.referenceIds.isNotEmpty()) {
                    QuietText(stringResource(UxR.string.training_max_preview_reference, referenceNames(draft, references)))
                }
                if (draft.weekCount > 1) WeekTabs(draft, onSelect = { draft = draft.copy(selectedWeek = it) })
                SetTargetsHeader(draft, WeightFormatting.unitLabel(unit))
                draft.visibleRows.forEachIndexed { position, index ->
                    SetTargetRow(
                        row = draft.rows[index],
                        number = position + 1,
                        unitLabel = WeightFormatting.unitLabel(unit),
                        showsAmrapChoice = isAdvancedOpen,
                        // Only worth saying next to sets that differ by week.
                        isEveryWeek = draft.weekCount > 1 && draft.rows[index].week == null,
                        onChange = { row -> change(draft.update(index) { row }) },
                        onKindChange = { change(draft.setKind(index, it)) },
                        onRemove = { change(draft.remove(index)) }
                    )
                }
                AddSetButtons(
                    enabled = draft.canAddSet,
                    onAddWorkSet = { change(draft.addWorkSet(item.exercise.category.name)) },
                    onAddWarmUp = { change(draft.addWarmUp(item.exercise.category.name)) }
                )
                if (!draft.usesPercent) {
                    Text(stringResource(UxR.string.plan_targets_progression_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
            problem?.let {
                Text(
                    text = problemText(it),
                    color = MaterialTheme.semanticText.danger,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .testTag("set_targets_problem")
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Button(
                onClick = {
                    when (val result = draft.toTargets(item.exercise.id, unit)) {
                        is SetTargetsResult.Valid -> onApply(result.sets)
                        is SetTargetsResult.Invalid -> {
                            result.week?.takeIf { draft.weekCount > 1 }?.let { draft = draft.copy(selectedWeek = it) }
                            problem = result
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp).testTag("set_targets_apply")
            ) { Text(stringResource(UxR.string.plan_targets_apply), textAlign = TextAlign.Center) }
        }
    }

    if (choosesReference) {
        ExercisePickerSheet(
            onDismiss = { choosesReference = false },
            onExerciseSelected = { exercise ->
                onReferenceChosen(exercise)
                change(draft.useReference(exercise.id.takeIf { it != item.exercise.id }))
            },
            singleSelection = true,
            isOffered = { it.hasExternalLoad }
        )
    }
}

/** The stored sets, or the simple target as equal sets. */
private fun PlanExerciseUi.startingTargets(): List<PlannedSet> = planExercise.setTargets.ifEmpty {
    List((targetSetsInput.toIntOrNull() ?: 3).coerceIn(1, 100)) {
        PlannedSet(
            reps = targetRepsInput.toIntOrNull() ?: 10,
            weightKg = parseDecimal(targetWeightInput)
                ?.let { SetLoad.signedWeightKg(WeightFormatting.convertToKg(it, targetWeightInputUnit), targetWeightIsAssistance) }
                ?: planExercise.targetWeightKg
        )
    }
}

@Composable
private fun problemText(problem: SetTargetsResult.Invalid): String = when (problem.problem) {
    SetTargetsProblem.VALUES -> stringResource(UxR.string.plan_targets_invalid)
    SetTargetsProblem.PERCENT -> stringResource(UxR.string.training_max_error_percent)
    SetTargetsProblem.WEEK_GAP -> stringResource(UxR.string.training_max_error_week_gap, problem.week ?: 1)
    SetTargetsProblem.WEEK_EMPTY -> stringResource(UxR.string.training_max_error_week_empty, problem.week ?: 1)
}

@Composable
private fun referenceNames(draft: SetTargetsDraft, references: Map<Long, Exercise>): String {
    val unknown = stringResource(UxR.string.plan_unknown_exercise)
    return draft.referenceIds.map { references[it]?.localizedName() ?: unknown }.joinToString(", ")
}

@Composable
private fun AdvancedHeader(isOpen: Boolean, onToggle: () -> Unit) {
    val stateLabel = stringResource(if (isOpen) R.string.common_expanded else R.string.common_collapsed)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("set_targets_advanced")
            .semantics { stateDescription = stateLabel }
            .clickable(role = Role.Button, onClick = onToggle)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(UxR.string.training_max_advanced),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Icon(if (isOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedOptions(
    draft: SetTargetsDraft,
    offersPercent: Boolean,
    references: Map<Long, Exercise>,
    onChange: (SetTargetsDraft) -> Unit,
    onChooseReference: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (offersPercent) {
            OptionTitle(stringResource(UxR.string.training_max_load_kind))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionChip(
                    label = stringResource(UxR.string.training_max_load_fixed),
                    selected = draft.rows.none { it.usesPercent },
                    onClick = { onChange(draft.usePercent(false)) }
                )
                OptionChip(
                    label = stringResource(UxR.string.training_max_load_percent),
                    selected = draft.usesPercent && draft.rows.all { it.usesPercent },
                    onClick = { onChange(draft.usePercent(true)) }
                )
            }
        }
        if (draft.usesPercent) {
            QuietText(stringResource(R.string.training_max_explanation))
            OptionTitle(stringResource(UxR.string.training_max_reference_label))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionChip(
                    label = stringResource(UxR.string.training_max_reference_own),
                    selected = draft.referenceIds.isEmpty(),
                    onClick = { onChange(draft.useReference(null)) }
                )
                OptionChip(
                    label = if (draft.referenceIds.isEmpty()) {
                        stringResource(UxR.string.training_max_reference_other)
                    } else {
                        referenceNames(draft, references)
                    },
                    selected = draft.referenceIds.isNotEmpty(),
                    onClick = onChooseReference,
                    modifier = Modifier.testTag("set_targets_reference")
                )
            }
            QuietText(stringResource(UxR.string.training_max_reference_hint))
        }
        OptionTitle(stringResource(UxR.string.training_max_weeks_title))
        if (draft.weekCount > 1) {
            QuietText(stringResource(UxR.string.training_max_weeks_meta_hint))
        } else {
            QuietText(stringResource(UxR.string.training_max_week_every))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onChange(draft.addWeek()) },
                enabled = draft.canAddWeek,
                colors = ThrymInteractiveColors.textButton(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("set_targets_add_week")
            ) { Text(stringResource(UxR.string.training_max_week_add)) }
            if (draft.weekCount > 1) {
                TextButton(
                    onClick = { onChange(draft.removeWeek(draft.selectedWeek)) },
                    colors = ThrymInteractiveColors.textButton(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("set_targets_remove_week")
                ) { Text(stringResource(UxR.string.training_max_week_remove, draft.selectedWeek)) }
            }
        }
        QuietText(stringResource(UxR.string.training_max_week_add_hint))
        OptionTitle(stringResource(UxR.string.training_max_amrap_toggle))
        QuietText(stringResource(UxR.string.training_max_amrap_toggle_hint))
    }
}

@Composable
private fun OptionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun OptionChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = ThrymInteractiveColors.filterChip(),
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekTabs(draft: SetTargetsDraft, onSelect: (Int) -> Unit) {
    PrimaryScrollableTabRow(
        selectedTabIndex = draft.selectedWeek - 1,
        containerColor = Color.Transparent,
        edgePadding = 0.dp
    ) {
        (1..draft.weekCount).forEach { week ->
            Tab(
                selected = week == draft.selectedWeek,
                onClick = { onSelect(week) },
                text = { Text(stringResource(R.string.training_max_week_n, week)) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("set_targets_week_$week")
            )
        }
    }
}

@Composable
private fun SetTargetsHeader(draft: SetTargetsDraft, unitLabel: String) {
    val rows = draft.visibleRows.map(draft.rows::get)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(UxR.string.plan_targets_set_type), Modifier.weight(1.3f))
        when {
            rows.isNotEmpty() && rows.all { it.usesPercent } -> Text(PERCENT_SIGN, Modifier.weight(1f))
            rows.isNotEmpty() && rows.all { it.assistance && !it.usesPercent } ->
                Text(stringResource(R.string.weight_assistance_field_label, unitLabel), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            else -> Text(unitLabel, Modifier.weight(1f))
        }
        Text(stringResource(UxR.string.plan_targets_reps_header), Modifier.weight(1f))
    }
}

@Composable
private fun SetTargetRow(
    row: SetDraft,
    number: Int,
    unitLabel: String,
    showsAmrapChoice: Boolean,
    isEveryWeek: Boolean,
    onChange: (SetDraft) -> Unit,
    onKindChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            var expanded by remember { mutableStateOf(false) }
            Column(Modifier.weight(1.3f)) {
                Box {
                    TextButton(onClick = { expanded = true }, colors = ThrymInteractiveColors.textButton()) {
                        Text(stringResource(UxR.string.plan_target_index_kind, number, plannedSetLabel(row.kind)))
                    }
                    DropdownMenu(expanded, { expanded = false }) {
                        listOf("NORMAL", "WARMUP", "BACKOFF").forEach { kind ->
                            DropdownMenuItem(
                                text = { Text(plannedSetLabel(kind)) },
                                onClick = { expanded = false; onKindChange(kind) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(UxR.string.plan_targets_remove)) },
                            onClick = { expanded = false; onRemove() }
                        )
                    }
                }
                if (isEveryWeek) QuietText(stringResource(UxR.string.training_max_week_every), Modifier.padding(start = 12.dp))
            }
            OutlinedTextField(
                value = if (row.usesPercent) row.percent else row.weight,
                onValueChange = { onChange(if (row.usesPercent) row.copy(percent = it) else row.copy(weight = it)) },
                modifier = Modifier.weight(1f).testTag("set_targets_load_$number"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = {
                    Text(
                        when {
                            row.usesPercent -> PERCENT_SIGN
                            row.assistance -> "− $unitLabel"
                            else -> unitLabel
                        }
                    )
                }
            )
            OutlinedTextField(
                value = row.reps,
                onValueChange = { onChange(row.copy(reps = it)) },
                modifier = Modifier.weight(1f).testTag("set_targets_reps_$number"),
                singleLine = true,
                suffix = if (row.amrap) { { Text("+") } } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(UxR.string.plan_targets_reps_short)) }
            )
        }
        if (showsAmrapChoice && row.isWorkSet) {
            OptionChip(
                label = stringResource(UxR.string.training_max_amrap_toggle),
                selected = row.amrap,
                onClick = { onChange(row.copy(amrap = !row.amrap)) },
                modifier = Modifier.testTag("set_targets_amrap_$number")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddSetButtons(enabled: Boolean, onAddWorkSet: () -> Unit, onAddWarmUp: () -> Unit) {
    FlowRow {
        TextButton(onClick = onAddWorkSet, enabled = enabled, colors = ThrymInteractiveColors.textButton()) {
            Text(stringResource(UxR.string.plan_targets_add_work))
        }
        TextButton(onClick = onAddWarmUp, enabled = enabled, colors = ThrymInteractiveColors.textButton()) {
            Text(stringResource(UxR.string.plan_targets_add_warmup))
        }
    }
}

/** A symbol like the units, the same in every language of the app. */
private const val PERCENT_SIGN = "%"
