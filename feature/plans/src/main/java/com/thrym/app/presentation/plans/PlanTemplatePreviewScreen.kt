package com.thrym.app.presentation.plans

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.plans.templates.PlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateCatalog
import com.thrym.shared.plans.templates.PlanTemplateExercise
import com.thrym.shared.plans.templates.PlanTemplateWorkout
import org.koin.androidx.compose.koinViewModel

/** Everything a template consists of, and the button that copies it into the user's plans. */
@Composable
fun PlanTemplatePreviewScreen(
    templateId: String,
    onBack: () -> Unit,
    onAdded: (InstalledPlanTemplate) -> Unit,
    viewModel: PlanTemplatePreviewViewModel = koinViewModel()
) {
    val template = remember(templateId) { PlanTemplateCatalog.find(templateId) }
    if (template == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val names = template.localizedNames()
    val snackbarHostState = remember { SnackbarHostState() }
    val failedText = stringResource(PlansR.string.plan_template_add_failed)
    val dims = thrymDimens

    // Leaving now would drop the result: no message, and the new plans would just be there.
    BackHandler(enabled = state.isAdding) {}

    LaunchedEffect(state.installed) { state.installed?.let(onAdded) }

    LaunchedEffect(state.hasFailed) {
        if (state.hasFailed) {
            snackbarHostState.showSnackbar(failedText)
            viewModel.clearFailure()
        }
    }

    ThrymScreenScaffold(
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(PlansR.string.plan_template_preview_title)) },
                navigationIcon = { PlanTemplateBackButton(onBack, enabled = !state.isAdding) }
            )
        },
        bottomBar = {
            AddButton(
                isAdding = state.isAdding,
                enabled = !state.isAdding && state.installed == null,
                onClick = { viewModel.add(template, names) }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("plan_template_preview"),
            contentPadding = PaddingValues(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingMd)
        ) {
            item(key = "intro") { PreviewIntro(template, names.title) }
            items(template.workouts, key = { "workout_${it.dayCode}" }) { workout ->
                WorkoutCard(workout, title = names.days.getValue(workout.dayCode))
            }
            item(key = "progress") {
                PreviewCard {
                    SectionTitle(stringResource(PlansR.string.plan_template_preview_progress_title))
                    Text(stringResource(template.texts.progress), style = MaterialTheme.typography.bodyMedium)
                }
            }
            item(key = "notes") {
                Column(
                    modifier = Modifier.padding(horizontal = dims.spacingXs),
                    verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
                ) {
                    template.texts.credit?.let { NoteText(stringResource(it)) }
                    if (template.usesTrainingMax) {
                        NoteText(stringResource(PlansR.string.training_max_preview_first_start))
                        NoteText(stringResource(PlansR.string.training_max_copy_note_tm))
                    } else {
                        NoteText(stringResource(PlansR.string.plan_template_copy_note))
                    }
                }
            }
        }
    }

    if (state.confirmsDuplicate) {
        DuplicateDialog(
            title = names.title,
            onConfirm = { viewModel.add(template, names, confirmed = true) },
            onDismiss = viewModel::dismissDuplicate
        )
    }
}

@Composable
private fun AddButton(isAdding: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val dims = thrymDimens
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(dims.spacingMd)
            .heightIn(min = 48.dp)
            .testTag("plan_template_add")
    ) {
        if (isAdding) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = LocalContentColor.current,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(dims.spacingSm))
        }
        Text(stringResource(if (isAdding) PlansR.string.plan_template_adding else PlansR.string.plan_template_add_button))
    }
}

@Composable
private fun PreviewIntro(template: PlanTemplate, title: String) {
    val dims = thrymDimens
    val workoutCount = template.workouts.size
    Column(
        modifier = Modifier.padding(horizontal = dims.spacingXs),
        verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = listOf(
                template.daysPerWeekText(),
                template.levelText(),
                template.goalText(),
                template.equipmentText(),
                pluralStringResource(R.plurals.meta_plans_workout_count, workoutCount, workoutCount)
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = stringResource(template.texts.about), style = MaterialTheme.typography.bodyLarge)
        // Before the workouts, whose lines are in percent of the training max.
        if (template.usesTrainingMax) {
            Text(stringResource(R.string.training_max_explanation), style = MaterialTheme.typography.bodyMedium)
            if (template.hasAmrapSets()) {
                Text(stringResource(PlansR.string.training_max_preview_plus_note), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PreviewCard(content: @Composable ColumnScope.() -> Unit) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.ELEVATED) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dims.spacingLg),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm),
            content = content
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
private fun NoteText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WorkoutCard(workout: PlanTemplateWorkout, title: String) {
    PreviewCard {
        SectionTitle(title)
        workout.supersetBlocks().forEach { block ->
            val group = block.first().supersetGroup
            if (group == null) {
                block.forEach { ExerciseRow(it, supersetLabel = null) }
            } else {
                SupersetBlock(block, label = stringResource(R.string.plan_editor_superset_label, group))
            }
        }
    }
}

/** Neighbours with the same superset number together; an exercise without one is alone. */
private fun PlanTemplateWorkout.supersetBlocks(): List<List<PlanTemplateExercise>> =
    exercises.fold(emptyList()) { blocks, exercise ->
        val last = blocks.lastOrNull()
        if (exercise.supersetGroup != null && last?.first()?.supersetGroup == exercise.supersetGroup) {
            blocks.dropLast(1) + listOf(last.orEmpty() + exercise)
        } else {
            blocks + listOf(listOf(exercise))
        }
    }

/** A label and a stripe in the card's margin, like the supersets of a running workout. */
@Composable
private fun SupersetBlock(exercises: List<PlanTemplateExercise>, label: String) {
    val dims = thrymDimens
    val stripeColor = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val width = 3.dp.toPx()
                drawRoundRect(
                    color = stripeColor,
                    topLeft = Offset(-(6.dp.toPx() + width), 0f),
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(width / 2)
                )
            },
        verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.accentText,
            // TalkBack hears it with every exercise of the block.
            modifier = Modifier.clearAndSetSemantics {}
        )
        exercises.forEach { ExerciseRow(it, supersetLabel = label) }
    }
}

private fun PlanTemplate.hasAmrapSets(): Boolean =
    workouts.any { workout -> workout.exercises.any { exercise -> exercise.setTargets.any { it.amrap } } }

@Composable
private fun ExerciseRow(exercise: PlanTemplateExercise, supersetLabel: String?) {
    if (exercise.weeks.isEmpty()) EqualSetsRow(exercise, supersetLabel) else PercentSetsRow(exercise, supersetLabel)
}

/** One line per week: "Woche 1: 5 × 65 %, 5 × 75 %, 5+ × 85 %". */
@Composable
private fun PercentSetsRow(exercise: PlanTemplateExercise, supersetLabel: String?) {
    val strings = rememberUiStrings()
    val name = localizedExerciseName(exercise.exerciseName)
    val weeks = exercise.weeks.map(strings::templateWeekLine)
    val reference = exercise.trainingMaxOf?.let {
        stringResource(PlansR.string.training_max_preview_reference, localizedExerciseName(it))
    }
    val description = (
        listOf(name) + weeks.map { it.description } +
            listOfNotNull(reference, restDescription(exercise.restSeconds), supersetLabel)
        ).joinToString(", ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description }
    ) {
        Text(text = name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        (weeks.map { it.text } + listOfNotNull(
            reference,
            stringResource(PlansR.string.plan_rest_label, formatPlanRestSeconds(exercise.restSeconds))
        )).forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EqualSetsRow(exercise: PlanTemplateExercise, supersetLabel: String?) {
    val name = localizedExerciseName(exercise.exerciseName)
    val totalReps = exercise.totalRepsTarget?.let {
        pluralStringResource(PlansR.plurals.plan_template_total_reps_target, it, it)
    }
    val repRange = exercise.minReps != exercise.maxReps
    val reps = if (repRange) {
        stringResource(PlansR.string.plan_template_reps_range, exercise.minReps, exercise.maxReps)
    } else {
        exercise.minReps.toString()
    }
    val target = listOfNotNull(
        stringResource(PlansR.string.plan_template_sets_reps, exercise.sets, reps),
        stringResource(PlansR.string.plan_rest_label, formatPlanRestSeconds(exercise.restSeconds)),
        totalReps
    ).joinToString(" · ")
    val description = listOfNotNull(
        name,
        pluralStringResource(R.plurals.workout_header_progress_free, exercise.sets, exercise.sets),
        if (repRange) {
            stringResource(PlansR.string.plan_template_reps_range_cd, exercise.minReps, exercise.maxReps)
        } else {
            pluralStringResource(PlansR.plurals.plan_template_reps, exercise.minReps, exercise.minReps)
        },
        totalReps,
        restDescription(exercise.restSeconds),
        supersetLabel
    ).joinToString(", ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description }
    ) {
        Text(text = name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            text = target,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun restDescription(seconds: Int): String =
    if (seconds % 60 == 0) {
        pluralStringResource(PlansR.plurals.plan_template_rest_minutes_cd, seconds / 60, seconds / 60)
    } else {
        pluralStringResource(PlansR.plurals.plan_template_rest_seconds_cd, seconds, seconds)
    }

@Composable
private fun DuplicateDialog(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(PlansR.string.plan_template_duplicate_title)) },
        text = {
            Text(
                text = stringResource(PlansR.string.plan_template_duplicate_text, title),
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(PlansR.string.plan_template_duplicate_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
