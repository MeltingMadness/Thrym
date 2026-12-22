package com.thrym.app.presentation.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.SetLoad

/** Most secondary muscle groups a custom exercise can have; the repository enforces the same limit. */
const val EXERCISE_MAX_SECONDARY_MUSCLE_GROUPS = 3

/**
 * Input of the exercise editor. Values are kept as typed; the caller trims name and notes
 * when it saves.
 */
data class ExerciseForm(
    val name: String = "",
    val primaryMuscleGroup: MuscleGroup = MuscleGroup.BRUST,
    val secondaryMuscleGroups: Set<MuscleGroup> = emptySet(),
    val category: ExerciseCategory = ExerciseCategory.LANGHANTEL,
    val notes: String = "",
    /**
     * Groups of the edited exercise that are no longer offered for a new choice (the legacy
     * BEINE). The editor keeps listing them for this exercise, so opening and saving it changes
     * nothing unless the user picks another group.
     */
    val legacyGroups: Set<MuscleGroup> = emptySet(),
    /**
     * Switch "Load distribution": the set input asks for three weights (top, mid,
     * bottom). Off by default; labels in `load_distribution_title` / `load_distribution_hint`.
     */
    val loadDistribution: Boolean = false
) {
    val canSave: Boolean get() = name.isNotBlank()

    /** Assisted and cardio exercises have no load to distribute: the switch is neither shown nor saved. */
    val offersLoadDistribution: Boolean get() = !SetLoad.isAssisted(category.name) && !category.isCardio

    /** Groups the editor lists: every selectable group plus [legacyGroups], in display order. */
    val offeredGroups: List<MuscleGroup>
        get() = MuscleGroup.displayOrder.filter { it.isSelectable || it in legacyGroups }

    /** Whether the exercise still uses a group that is no longer offered for a new choice. */
    val usesLegacyGroup: Boolean
        get() = !primaryMuscleGroup.isSelectable || secondaryMuscleGroups.any { !it.isSelectable }

    /** Picks [group] as primary and drops it from the secondary groups. */
    fun withPrimary(group: MuscleGroup): ExerciseForm =
        copy(primaryMuscleGroup = group, secondaryMuscleGroups = secondaryMuscleGroups - group)

    /** Toggles a secondary group; a fourth one and the primary group are ignored. */
    fun toggleSecondary(group: MuscleGroup): ExerciseForm = when {
        group == primaryMuscleGroup -> this
        group in secondaryMuscleGroups -> copy(secondaryMuscleGroups = secondaryMuscleGroups - group)
        secondaryMuscleGroups.size < EXERCISE_MAX_SECONDARY_MUSCLE_GROUPS ->
            copy(secondaryMuscleGroups = secondaryMuscleGroups + group)
        else -> this
    }

    /** A new custom exercise from this input, with name and notes trimmed. */
    fun toCustomExercise(id: Long = 0L): Exercise = Exercise(
        id = id,
        name = name.trim(),
        primaryMuscleGroup = primaryMuscleGroup,
        secondaryMuscleGroups = secondaryMuscleGroups.filter { it != primaryMuscleGroup },
        category = category,
        isCustom = true,
        notes = notes.trim(),
        loadDistribution = loadDistribution && offersLoadDistribution
    )

    companion object {
        /** Keeps the typed values over rotation and process death. */
        val Saver: Saver<ExerciseForm, Any> = listSaver(
            save = { form ->
                listOf(
                    form.name,
                    form.primaryMuscleGroup.name,
                    ArrayList(form.secondaryMuscleGroups.map { it.name }),
                    form.category.name,
                    form.notes,
                    ArrayList(form.legacyGroups.map { it.name }),
                    form.loadDistribution
                )
            },
            restore = { saved ->
                ExerciseForm(
                    name = saved[0] as String,
                    primaryMuscleGroup = MuscleGroup.valueOf(saved[1] as String),
                    secondaryMuscleGroups = (saved[2] as List<*>).mapTo(LinkedHashSet()) { MuscleGroup.valueOf(it as String) },
                    category = ExerciseCategory.valueOf(saved[3] as String),
                    notes = saved[4] as String,
                    legacyGroups = (saved[5] as List<*>).mapTo(LinkedHashSet()) { MuscleGroup.valueOf(it as String) },
                    loadDistribution = saved[6] as Boolean
                )
            }
        )

        /** A blank form; [name] prefills the name, e.g. with a search term that found nothing. */
        fun new(name: String = ""): ExerciseForm = ExerciseForm(name = name.trim())

        fun fromExercise(exercise: Exercise): ExerciseForm = ExerciseForm(
            name = exercise.name,
            primaryMuscleGroup = exercise.primaryMuscleGroup,
            secondaryMuscleGroups = exercise.secondaryMuscleGroups.toSet() - exercise.primaryMuscleGroup,
            category = exercise.category,
            notes = exercise.notes,
            legacyGroups = (exercise.secondaryMuscleGroups + exercise.primaryMuscleGroup)
                .filterNot { it.isSelectable }
                .toSet(),
            loadDistribution = exercise.loadDistribution
        )
    }
}

/**
 * The one dialog to create or edit a custom exercise: name, primary muscle group, up to
 * [EXERCISE_MAX_SECONDARY_MUSCLE_GROUPS] secondary groups, category and an optional note.
 * Used by the exercise library and the exercise picker (plan editor, running workout).
 *
 * [builtInName]: the dialog edits a built-in exercise (its displayed name). Name, muscle groups,
 * category and note of a built-in are not editable, so the dialog then shows only the name and
 * the load distribution switch.
 *
 * [showLoadDistribution]: false hides the load distribution switch, for callers that do not save
 * it (the import from other apps creates its exercises without a distribution, as on iOS).
 *
 * [offersCardio]: false leaves out the category Cardio, for sets with repetitions and weight.
 *
 * The state is hoisted: the caller owns [form] and decides what a confirm does. A failed
 * save belongs in [errorMessage], shown inside the dialog, because anything behind a modal
 * is hidden. While [isSaving] is true both buttons are locked, so a second tap can't
 * create the same exercise twice.
 */
@Composable
fun ExerciseEditorDialog(
    form: ExerciseForm,
    onFormChange: (ExerciseForm) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    isEditMode: Boolean = false,
    errorMessage: String? = null,
    isSaving: Boolean = false,
    builtInName: String? = null,
    showLoadDistribution: Boolean = true,
    offersCardio: Boolean = true
) {
    val dims = thrymDimens
    var groupExpanded by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = {
            Text(
                stringResource(id = if (isEditMode) R.string.exercises_edit_title else R.string.exercises_new_title)
            )
        },
        text = {
            Column(
                // The switch with its hint makes the dialog taller than small screens.
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
            ) {
                if (builtInName != null) {
                    Text(text = builtInName, style = MaterialTheme.typography.titleMedium)
                    errorMessage?.let { message -> EditorError(message) }
                    if (form.offersLoadDistribution) {
                        LoadDistributionSwitch(
                            checked = form.loadDistribution,
                            onCheckedChange = { onFormChange(form.copy(loadDistribution = it)) }
                        )
                    }
                    return@Column
                }
                val name = rememberTypedText(form.name) { onFormChange(form.copy(name = it)) }
                ThrymTextField(
                    value = name.text,
                    onValueChange = name::type,
                    label = { Text(stringResource(id = R.string.exercises_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMessage?.let { message -> EditorError(message) }

                Box {
                    DropdownField(
                        label = stringResource(id = R.string.exercises_muscle_group_label),
                        value = form.primaryMuscleGroup.label(),
                        onClick = { groupExpanded = true }
                    )
                    DropdownMenu(expanded = groupExpanded, onDismissRequest = { groupExpanded = false }) {
                        form.offeredGroups.forEach { group ->
                            DropdownMenuItem(
                                text = { Text(group.label()) },
                                onClick = {
                                    onFormChange(form.withPrimary(group))
                                    groupExpanded = false
                                }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(dims.spacingXs)) {
                    Text(
                        text = stringResource(id = R.string.exercises_secondary_muscle_groups_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(dims.spacingXs)
                    ) {
                        form.offeredGroups
                            .filter { it != form.primaryMuscleGroup }
                            .forEach { group ->
                                FilterChip(
                                    selected = group in form.secondaryMuscleGroups,
                                    onClick = { onFormChange(form.toggleSecondary(group)) },
                                    label = { Text(group.label()) },
                                    colors = ThrymInteractiveColors.filterChip()
                                )
                            }
                    }
                    Text(
                        text = stringResource(id = R.string.exercises_secondary_muscle_groups_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (form.usesLegacyGroup) {
                        Text(
                            text = stringResource(id = R.string.exercises_legacy_legs_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box {
                    DropdownField(
                        label = stringResource(id = R.string.exercises_category_label),
                        value = form.category.label(),
                        onClick = { categoryExpanded = true }
                    )
                    DropdownMenu(expanded = categoryExpanded, onDismissRequest = { categoryExpanded = false }) {
                        ExerciseCategory.entries.filter { offersCardio || !it.isCardio || it == form.category }.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(category.label()) },
                                onClick = {
                                    onFormChange(form.copy(category = category))
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
                if (form.category.isCardio) {
                    Text(
                        text = stringResource(id = R.string.cardio_exercise_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val notes = rememberTypedText(form.notes) { onFormChange(form.copy(notes = it)) }
                ThrymTextField(
                    value = notes.text,
                    onValueChange = notes::type,
                    label = { Text(stringResource(id = R.string.exercises_notes_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )

                if (showLoadDistribution && form.offersLoadDistribution) {
                    LoadDistributionSwitch(
                        checked = form.loadDistribution,
                        onCheckedChange = { onFormChange(form.copy(loadDistribution = it)) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = form.canSave && !isSaving,
                colors = ThrymInteractiveColors.textButton()
            ) {
                Text(stringResource(id = if (isEditMode) R.string.exercises_save_cd else R.string.common_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving, colors = ThrymInteractiveColors.textButton()) {
                Text(stringResource(id = R.string.common_cancel))
            }
        }
    )
}

@Composable
private fun EditorError(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

/**
 * Switch "Load distribution" with its hint. The whole row toggles, and TalkBack reads title,
 * hint and state as one switch.
 */
@Composable
private fun LoadDistributionSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .testTag(LOAD_DISTRIBUTION_SWITCH_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(id = R.string.load_distribution_title),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = stringResource(id = R.string.load_distribution_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Test tag of the load distribution switch in [ExerciseEditorDialog]. */
const val LOAD_DISTRIBUTION_SWITCH_TAG = "exercise_load_distribution_switch"

/**
 * Read-only field that opens a menu. A layer on top takes every tap (the read-only text field
 * would only take focus) and carries the semantics: one node with label, value and the
 * drop-down role, so TalkBack reads the field and a double tap opens the menu.
 */
@Composable
fun DropdownField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        ThrymTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {}
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(role = Role.DropdownList, onClick = onClick)
                .semantics {
                    contentDescription = label
                    stateDescription = value
                }
        )
    }
}
