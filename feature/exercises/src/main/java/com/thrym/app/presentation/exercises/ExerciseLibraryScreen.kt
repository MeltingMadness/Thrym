package com.thrym.app.presentation.exercises

import com.thrym.app.presentation.common.rememberTypedText
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.accentText
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.common.GlassSearchField
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thrym.app.domain.model.Exercise
import androidx.compose.ui.res.pluralStringResource
import com.thrym.app.domain.util.DateFormatting
import com.thrym.app.domain.model.ExerciseTrainingSummary
import com.thrym.app.presentation.common.EmptyStateScreen
import com.thrym.app.presentation.common.ExerciseEditorDialog
import com.thrym.app.presentation.common.ExerciseFilterChips
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.LoadingScreen
import com.thrym.app.presentation.common.label
import com.thrym.app.presentation.common.localizedName
import com.thrym.app.presentation.common.localizedExerciseName
import com.thrym.app.presentation.common.currentLocale
import com.thrym.app.presentation.common.usesLoadDistribution
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.app.presentation.theme.semantic
import com.thrym.app.presentation.theme.semanticText
import com.thrym.core.designsystem.R
import com.thrym.feature.exercises.R as UxR
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExerciseLibraryScreen(
    onExerciseClick: (Long) -> Unit,
    viewModel: ExerciseLibraryViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dims = thrymDimens
    val glass = isLiquidGlass()
    val snackbarHostState = remember { SnackbarHostState() }
    // The ViewModel outlives a language switch; re-sort by the names in the new language.
    val locale = currentLocale()
    LaunchedEffect(locale) { viewModel.onLocaleChanged(locale) }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    ThrymScreenScaffold(
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(id = R.string.exercises_title)) })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.onShowAddDialog() },
                // The button hides its text from accessibility services, so the icon names it.
                icon = { Icon(Icons.Default.Add, contentDescription = stringResource(id = R.string.exercises_add_custom)) },
                text = { Text(stringResource(id = R.string.exercises_add_custom)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (state.isLoading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@ThrymScreenScaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (glass) {
                GlassSearchField(
                    query = state.searchQuery,
                    onQueryChange = viewModel::onSearchQueryChange,
                    placeholder = stringResource(id = R.string.exercises_search_placeholder),
                    clearLabel = stringResource(id = R.string.exercises_search_clear)
                )
            } else {
                val search = rememberTypedText(state.searchQuery, viewModel::onSearchQueryChange)
                com.thrym.app.presentation.common.ThrymTextField(
                    value = search.text,
                    onValueChange = search::type,
                    label = { Text(stringResource(id = R.string.exercises_search_label)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dims.spacingMd, vertical = dims.spacingXs),
                    singleLine = true
                )
            }

            ArchiveFilterChips(
                selected = state.archiveFilter,
                onSelect = viewModel::onArchiveFilterSelected,
                modifier = Modifier.padding(horizontal = dims.spacingMd)
            )

            ExerciseFilterChips(
                selected = state.filter,
                onSelect = viewModel::onFilterSelected,
                modifier = Modifier.padding(horizontal = dims.spacingMd)
            )

            Spacer(modifier = Modifier.height(dims.spacingXs))

            if (state.exercises.isEmpty()) {
                val searchTerm = state.searchQuery.trim()
                EmptyStateScreen(
                    title = stringResource(id = R.string.exercises_empty),
                    subtitle = "",
                    icon = Icons.Default.SearchOff,
                    // A search that finds nothing is the moment an exercise is missing:
                    // offer to create it under the name just typed. If only the archive (or only
                    // the active list) has it, lead there: its name may not be free.
                    action = if (searchTerm.isEmpty()) null else {
                        {
                            val otherFilter = state.otherFilterWithMatches
                            if (otherFilter != null) {
                                Button(
                                    onClick = { viewModel.onArchiveFilterSelected(otherFilter) },
                                    modifier = Modifier.testTag("exercise_show_other_filter")
                                ) {
                                    Text(
                                        stringResource(
                                            if (otherFilter == ExerciseArchiveFilter.ARCHIVED) UxR.string.exercises_show_archived
                                            else UxR.string.exercises_show_active
                                        )
                                    )
                                }
                                TextButton(
                                    onClick = { viewModel.onShowAddDialog(searchTerm) },
                                    colors = ThrymInteractiveColors.textButton()
                                ) {
                                    Text(stringResource(id = R.string.exercise_create_from_search, searchTerm))
                                }
                            } else {
                                Button(onClick = { viewModel.onShowAddDialog(searchTerm) }) {
                                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                                    Text(
                                        text = stringResource(id = R.string.exercise_create_from_search, searchTerm),
                                        modifier = Modifier.padding(start = dims.spacingXs)
                                    )
                                }
                            }
                        }
                    }
                )
            } else {
                var deleteExerciseId by remember { mutableStateOf<Long?>(null) }
                var deleteExerciseName by remember { mutableStateOf("") }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = if (glass) PaddingValues(horizontal = 16.dp, vertical = 8.dp) else PaddingValues(0.dp),
                    verticalArrangement = Arrangement.spacedBy(if (glass) 8.dp else 0.dp)
                ) {
                    items(state.exercises, key = { it.id }) { exercise ->
                        val summary = state.trainingSummaries[exercise.id]
                        if (exercise.isCustom) {
                            SwipeToDeleteExerciseItem(
                                exercise = exercise,
                                summary = summary,
                                onClick = { onExerciseClick(exercise.id) },
                                onEdit = { viewModel.onShowEditDialog(exercise) },
                                onReactivate = { viewModel.reactivateExercise(exercise.id) },
                                onDelete = {
                                    deleteExerciseId = exercise.id
                                    deleteExerciseName = exercise.name
                                }
                            )
                        } else {
                            ListItem(
                                headlineContent = { ExerciseName(exercise.localizedName()) },
                                supportingContent = {
                                    ExerciseSupportingText(exercise, summary) { viewModel.reactivateExercise(exercise.id) }
                                },
                                colors = exerciseRowColors(),
                                // A built-in can't be renamed or deleted; the editor only offers
                                // its load distribution switch.
                                trailingContent = {
                                    IconButton(onClick = { viewModel.onShowEditDialog(exercise) }) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = stringResource(id = R.string.exercises_edit_cd)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .exerciseRowSurface()
                                    .combinedClickable(
                                        onClick = { onExerciseClick(exercise.id) }
                                    )
                            )
                        }
                    }
                }

                deleteExerciseId?.let { id ->
                    AlertDialog(
                        onDismissRequest = { deleteExerciseId = null },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        title = { Text(stringResource(id = R.string.exercises_delete_title)) },
                        text = {
                            Text(
                                text = stringResource(
                                    id = R.string.exercises_delete_text,
                                    deleteExerciseName
                                )
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                viewModel.deleteCustomExercise(id)
                                deleteExerciseId = null
                            },
                                colors = ThrymInteractiveColors.textButton()
                            ) {
                                Text(
                                    text = stringResource(id = R.string.common_delete),
                                    color = MaterialTheme.semanticText.danger
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { deleteExerciseId = null }, colors = ThrymInteractiveColors.textButton()) {
                                Text(stringResource(id = R.string.common_cancel))
                            }
                        }
                    )
                }
            }
        }

        state.editor?.let { editor ->
            ExerciseEditorDialog(
                form = editor.form,
                onFormChange = viewModel::onEditorFormChange,
                onDismiss = viewModel::onDismissExerciseDialog,
                onConfirm = viewModel::onConfirmExerciseDialog,
                isEditMode = editor.isEditMode,
                errorMessage = editor.errorMessage,
                isSaving = editor.isSaving,
                builtInName = if (editor.isBuiltIn) localizedExerciseName(editor.form.name) else null
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun SwipeToDeleteExerciseItem(
    exercise: Exercise,
    summary: ExerciseTrainingSummary?,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onReactivate: () -> Unit,
    onDelete: () -> Unit
) {
    val dims = thrymDimens
    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            val progress = dismissState.progress
            if (dismissState.targetValue == SwipeToDismissBoxValue.Settled && dismissState.currentValue == SwipeToDismissBoxValue.Settled) {
                Box(modifier = Modifier.fillMaxSize())
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = progress))
                        .padding(end = dims.spacingLg),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(id = R.string.common_delete),
                        tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = progress)
                    )
                }
            }
        }
    ) {
        ListItem(
            headlineContent = { ExerciseName(exercise.localizedName()) },
            supportingContent = { ExerciseSupportingText(exercise, summary, onReactivate) },
            colors = exerciseRowColors(),
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(id = R.string.exercises_custom_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.semanticText.violet
                    )
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(id = R.string.exercises_edit_cd)
                        )
                    }
                }
            },
            modifier = Modifier
                .exerciseRowSurface()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onDelete
                )
        )
    }
}

/**
 * Muscle group, category and optional note, plus how often the exercise was trained.
 * The training line doubles as the statistics overview for the exercise list. An archived exercise
 * says so and offers the way back.
 */
@Composable
private fun ExerciseSupportingText(
    exercise: Exercise,
    summary: ExerciseTrainingSummary?,
    onReactivate: () -> Unit
) {
    Column {
        Text(
            listOfNotNull(
                stringResource(id = UxR.string.exercises_archive_filter_archived).takeIf { exercise.isArchived },
                exercise.primaryMuscleGroup.label(),
                exercise.category.label(),
                exercise.notes.takeIf { exercise.isCustom && it.isNotBlank() },
                stringResource(id = R.string.load_distribution_title).takeIf { exercise.usesLoadDistribution }
            ).joinToString(" · ")
        )
        if (summary != null) {
            Text(
                text = pluralStringResource(
                    R.plurals.exercises_training_summary,
                    summary.sessionCount,
                    summary.sessionCount,
                    summary.lastCompletedAt.format(DateFormatting.dayMonth(currentLocale()))
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.accentText
            )
        }
        if (exercise.isArchived) {
            TextButton(
                onClick = onReactivate,
                colors = ThrymInteractiveColors.textButton(),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.testTag("exercise_reactivate_${exercise.id}")
            ) {
                Text(stringResource(id = UxR.string.exercises_reactivate))
            }
        }
    }
}

/** "Active", "Archived" and "All", as the picker above the library on iOS. */
@Composable
private fun ArchiveFilterChips(
    selected: ExerciseArchiveFilter,
    onSelect: (ExerciseArchiveFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).then(modifier),
        horizontalArrangement = Arrangement.spacedBy(thrymDimens.spacingXs)
    ) {
        ExerciseArchiveFilter.entries.forEach { filter ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = {
                    Text(
                        stringResource(
                            when (filter) {
                                ExerciseArchiveFilter.ACTIVE -> UxR.string.exercises_archive_filter_active
                                ExerciseArchiveFilter.ARCHIVED -> UxR.string.exercises_archive_filter_archived
                                ExerciseArchiveFilter.ALL -> R.string.common_all
                            }
                        )
                    )
                },
                colors = ThrymInteractiveColors.filterChip(),
                modifier = Modifier.testTag("exercise_archive_filter_${filter.name.lowercase()}")
            )
        }
    }
}
