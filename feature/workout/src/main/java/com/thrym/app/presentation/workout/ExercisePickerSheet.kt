package com.thrym.app.presentation.workout

import com.thrym.feature.workout.R as UxR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.common.ExerciseEditorDialog
import com.thrym.app.presentation.common.ExerciseFilter
import com.thrym.app.presentation.common.ExerciseFilterChips
import com.thrym.app.presentation.common.ExerciseForm
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.exerciseName
import com.thrym.app.presentation.common.filterAndSortByDisplayName
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.rememberUiStrings
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.app.presentation.common.userMessageOrNull
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.semantic
import com.thrym.core.designsystem.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

internal data class ExerciseCreateState(
    val form: ExerciseForm = ExerciseForm(),
    // A failed creation is shown inside the dialog: the screen behind the modal sheet would hide it.
    val errorMessage: String? = null,
    val isSaving: Boolean = false
) {
    companion object {
        /** Without [isSaving]: the save ends with the screen it was started from. */
        val Saver: Saver<ExerciseCreateState, Any> = listSaver<ExerciseCreateState, Any?>(
            save = { state -> listOf(with(ExerciseForm.Saver) { save(state.form) }, state.errorMessage) },
            restore = { saved ->
                saved[0]?.let(ExerciseForm.Saver::restore)?.let { ExerciseCreateState(it, saved[1] as String?) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerSheet(
    onDismiss: () -> Unit,
    onExerciseSelected: (Exercise) -> Unit,
    allowCreateCustomExercise: Boolean = false,
    onCreationError: ((String) -> Unit)? = null,
    singleSelection: Boolean = false,
    // Leaves out exercises that make no sense for the purpose of the picker.
    isOffered: (Exercise) -> Boolean = { true },
    // False where only exercises with weight and repetitions fit, e.g. for imported sets.
    offersCardio: Boolean = true,
    // The button of the multi-selection hands over all picked exercises at once.
    onExercisesSelected: (List<Exercise>) -> Unit = { it.forEach(onExerciseSelected) },
    // Shown in their own section on top while nothing is searched or filtered, e.g. a plan
    // slot's alternatives when it is replaced. Only those that are offered appear.
    pinnedExerciseIds: List<Long> = emptyList(),
    // The form a new exercise starts from; the name comes from the search.
    newExerciseForm: (String) -> ExerciseForm = { ExerciseForm.new(it) },
    exerciseRepository: ExerciseRepository = koinInject(),
    workoutRepository: WorkoutRepository = koinInject()
) {
    val dims = thrymDimens
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // The caller keeps the picker open over a rotation, so everything entered here stays, too.
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(stateSaver = ExerciseFilter.Saver) { mutableStateOf(ExerciseFilter.All) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var createState by rememberSaveable(stateSaver = ExerciseCreateState.Saver) { mutableStateOf(ExerciseCreateState()) }
    // Just created here: ticked at once, even before the list of all exercises contains them.
    var createdExercises by remember { mutableStateOf(emptyList<Exercise>()) }
    val openCreateDialog: (String) -> Unit = { name ->
        createState = ExerciseCreateState(form = newExerciseForm(name))
        showCreateDialog = true
    }

    // With singleSelection a tap picks the exercise and closes the sheet (e.g. to assign one
    // exercise); otherwise taps collect a multi-selection that the button adds in one go.
    val toggle: (Exercise) -> Unit = { exercise ->
        if (singleSelection) {
            onExerciseSelected(exercise)
            onDismiss()
        } else {
            selectedIds = if (exercise.id in selectedIds) selectedIds - exercise.id else selectedIds + exercise.id
        }
    }

    val strings = rememberUiStrings()
    val locale = currentLocale()

    val activeExercisesFlow = remember(strings, exerciseRepository, onCreationError) {
        exerciseRepository.getAllExercises()
            .map { exercises -> exercises.filterNot { it.isArchived } }
            .catch { throwable ->
                if (throwable is CancellationException) throw throwable
                onCreationError?.invoke(
                    strings.get(UxR.string.workout_picker_load_failed, throwable.toUserDetail(strings))
                )
                emit(emptyList())
            }
    }
    val allActiveExercises by activeExercisesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeExercises = remember(allActiveExercises) {
        allActiveExercises.filter { isOffered(it) && (offersCardio || !it.category.isCardio) }
    }
    val selectedExercises = remember(selectedIds, activeExercises, createdExercises) {
        val byId = (createdExercises + activeExercises).associateBy { it.id }
        selectedIds.mapNotNull(byId::get)
    }
    val pinnedExercises = remember(pinnedExerciseIds, activeExercises) {
        val activeById = activeExercises.associateBy { it.id }
        pinnedExerciseIds.distinct().mapNotNull(activeById::get)
    }
    val recentIds by produceState(initialValue = emptyList<Long>(), workoutRepository) {
        try {
            workoutRepository.getAllCompletedSessions().collect { sessions ->
                val newest = sessions.sortedWith(compareByDescending<WorkoutSession> { it.endTime ?: it.startTime }.thenByDescending { it.id }).take(5)
                value = recentExerciseIds(newest, workoutRepository.getSetsForSessionsList(newest.map { it.id }))
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            value = emptyList()
        }
    }
    val recentExercises = remember(recentIds, activeExercises) {
        selectRecentExercises(recentIds, activeExercises)
    }
    // Search and sort on the localized name; the database only knows the stored
    // (German canonical) names of the built-in exercises.
    val exercises = remember(activeExercises, searchQuery, filter, strings, locale) {
        activeExercises
            .filter(filter::matches)
            .filterAndSortByDisplayName(searchQuery, displayName = { strings.exerciseName(it) }, locale = locale)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 0.dp
    ) {
        // Full height from the start: without animations the sheet is open before the exercises are
        // loaded, and it would stay as low as the empty list.
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .navigationBarsPadding()
                .padding(bottom = dims.spacingMd)
        ) {
            com.thrym.app.presentation.common.ThrymTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(stringResource(id = R.string.workout_picker_search)) },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = stringResource(id = R.string.workout_picker_search)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = dims.spacingMd),
                singleLine = true
            )

            ExerciseFilterChips(
                selected = filter,
                onSelect = { filter = it },
                offersCardio = offersCardio,
                modifier = Modifier.padding(horizontal = dims.spacingMd, vertical = dims.spacingXs)
            )

            if (!singleSelection) {
                Row(Modifier.fillMaxWidth().padding(horizontal = dims.spacingMd), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(UxR.string.workout_picker_selected_count, selectedExercises.size), color = MaterialTheme.accentText)
                    TextButton(onClick = { selectedIds = emptyList() }, colors = ThrymInteractiveColors.textButton()) { Text(stringResource(UxR.string.workout_picker_clear_selection)) }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = dims.spacingMd, vertical = dims.spacingXs),
                verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
            ) {
                if (allowCreateCustomExercise) {
                    // Always on top and as tall as an exercise row, so it reads as a target and
                    // not as a side link: a missing exercise is noticed right here.
                    item(key = "create_custom") {
                        CreateCustomExerciseRow(onClick = { openCreateDialog("") })
                    }
                }
                if (searchQuery.isBlank() && filter == ExerciseFilter.All) {
                    if (pinnedExercises.isNotEmpty()) {
                        item(key = "pinned_header") { PickerSectionTitle(stringResource(UxR.string.workout_swap_picker_alternatives)) }
                        items(pinnedExercises, key = { "pinned_${it.id}" }) { exercise ->
                            PickerExerciseRow(exercise, exercise.id in selectedIds, showCheckbox = !singleSelection) { toggle(exercise) }
                        }
                    }
                    if (recentExercises.isNotEmpty()) {
                        item(key = "recent_header") { PickerSectionTitle(stringResource(UxR.string.workout_picker_recent)) }
                        items(recentExercises, key = { "recent_${it.id}" }) { exercise ->
                            PickerExerciseRow(exercise, exercise.id in selectedIds, showCheckbox = !singleSelection) { toggle(exercise) }
                        }
                    }
                    item(key = "all_header") { PickerSectionTitle(stringResource(UxR.string.workout_picker_all)) }
                }
                items(exercises, key = { "all_${it.id}" }) { exercise ->
                    PickerExerciseRow(exercise, exercise.id in selectedIds, showCheckbox = !singleSelection) { toggle(exercise) }
                }
                val searchTerm = searchQuery.trim()
                if (exercises.isEmpty() && searchTerm.isNotEmpty()) {
                    item(key = "no_results") {
                        PickerNoResults(
                            searchTerm = searchTerm,
                            onCreate = if (allowCreateCustomExercise) {
                                { openCreateDialog(searchTerm) }
                            } else {
                                null
                            }
                        )
                    }
                }
            }
            if (!singleSelection) {
                androidx.compose.material3.Button(
                    onClick = { onExercisesSelected(selectedExercises); onDismiss() },
                    enabled = selectedExercises.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = dims.spacingMd)
                ) { Text(pluralStringResource(UxR.plurals.workout_picker_add_selected, selectedExercises.size, selectedExercises.size)) }
            }
        }
    }

    if (showCreateDialog) {
        ExerciseEditorDialog(
            form = createState.form,
            onFormChange = { form ->
                // A new name may well be free: the old error no longer applies.
                createState = createState.copy(
                    form = form,
                    errorMessage = createState.errorMessage.takeIf { form.name == createState.form.name }
                )
            },
            // While a save runs the dialog stays open: its result belongs to this dialog, and a
            // reopened one must not get the late error or lose its own double-tap guard.
            onDismiss = { if (!createState.isSaving) showCreateDialog = false },
            errorMessage = createState.errorMessage,
            isSaving = createState.isSaving,
            onConfirm = {
                // The name check runs in the repository, so a second tap while the first insert is
                // still running could create the same exercise twice.
                if (createState.isSaving || !createState.form.canSave) return@ExerciseEditorDialog
                val request = createState.form.toCustomExercise()
                createState = createState.copy(isSaving = true, errorMessage = null)
                scope.launch {
                    runCatching {
                        val exerciseId = exerciseRepository.addCustomExercise(request)
                        exerciseRepository.getExerciseById(exerciseId) ?: request.copy(id = exerciseId)
                    }.onSuccess { exercise ->
                        showCreateDialog = false
                        when (createdExerciseHandling(singleSelection, isOffered(exercise))) {
                            // A single choice is made by creating it: take it and close.
                            CreatedExerciseHandling.SELECT_AND_CLOSE -> {
                                onExerciseSelected(exercise)
                                onDismiss()
                            }
                            // Only ticked, not added yet: the picker is a multi-selection and the
                            // button below still adds everything chosen in one go.
                            CreatedExerciseHandling.TICK -> {
                                createdExercises = createdExercises + exercise
                                selectedIds = selectedIds + exercise.id
                            }
                            // Created, but it does not fit this purpose: it stays in the library only.
                            null -> Unit
                        }
                    }.onFailure { throwable ->
                        if (throwable is CancellationException) throw throwable
                        createState = createState.copy(
                            isSaving = false,
                            errorMessage = throwable.userMessageOrNull(strings)
                                ?: strings.get(UxR.string.workout_picker_create_failed)
                        )
                    }
                }
            }
        )
    }
}

internal fun recentExerciseIds(sessions: List<WorkoutSession>, sets: List<WorkoutSet>): List<Long> {
    val bySession = sets.groupBy { it.sessionId }
    return sessions.sortedWith(compareByDescending<WorkoutSession> { it.endTime ?: it.startTime }.thenByDescending { it.id })
        .take(5).flatMap { session -> bySession[session.id].orEmpty().sortedWith(compareByDescending<WorkoutSet> { it.completedAt }.thenByDescending { it.id }) }
        .map { it.exerciseId }.distinct()
}

internal fun selectRecentExercises(recentIds: List<Long>, exercises: List<Exercise>): List<Exercise> {
    val activeById = exercises.filterNot { it.isArchived }.associateBy { it.id }
    return recentIds.distinct().mapNotNull(activeById::get).take(8)
}

@Composable
private fun PickerSectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
}

/**
 * "Create custom exercise" as the first row of the list: same card and height as an exercise
 * row, with a plus in an accent circle instead of the checkbox.
 */
@Composable
private fun CreateCustomExerciseRow(onClick: () -> Unit) {
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { role = Role.Button },
        tone = ThrymSurfaceTone.ACCENT,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    ) {
        ListItem(
            leadingContent = {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                }
            },
            headlineContent = {
                Text(
                    stringResource(R.string.workout_picker_create_custom),
                    color = MaterialTheme.accentText,
                    fontWeight = FontWeight.SemiBold
                )
            },
            supportingContent = { Text(stringResource(R.string.exercise_create_custom_hint)) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

/** A search without hits; offers to create the exercise under the name just typed. */
@Composable
private fun PickerNoResults(searchTerm: String, onCreate: (() -> Unit)?) {
    val dims = thrymDimens
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = dims.spacingMd),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dims.spacingSm)
    ) {
        Text(
            stringResource(R.string.exercises_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (onCreate != null) {
            androidx.compose.material3.Button(onClick = onCreate) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text(
                    stringResource(R.string.exercise_create_from_search, searchTerm),
                    modifier = Modifier.padding(start = dims.spacingXs),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun PickerExerciseRow(exercise: Exercise, selected: Boolean, showCheckbox: Boolean = true, onClick: () -> Unit) {
    ThrymSurfaceCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { role = Role.Button },
        tone = ThrymSurfaceTone.ACCENT,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    ) {
        ListItem(
            headlineContent = { Text(exercise.localizedName()) },
            trailingContent = if (showCheckbox) {
                { androidx.compose.material3.Checkbox(checked = selected, onCheckedChange = null) }
            } else {
                null
            },
            supportingContent = { Text(stringResource(UxR.string.workout_picker_exercise_details, exercise.primaryMuscleGroup.label(), exercise.category.label())) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}
