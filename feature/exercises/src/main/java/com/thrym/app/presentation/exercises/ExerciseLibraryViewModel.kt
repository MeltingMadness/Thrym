package com.thrym.app.presentation.exercises

import com.thrym.app.presentation.common.ExerciseFilter
import com.thrym.app.presentation.common.ExerciseForm
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.exerciseName
import com.thrym.app.presentation.common.filterAndSortByDisplayName
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.feature.exercises.R as UxR
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.ExerciseTrainingSummary
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * The open exercise dialog: [id] is null for a new exercise. A failed save stays in
 * [errorMessage] so the dialog can show it; a snackbar would sit behind the modal.
 *
 * [isBuiltIn]: the dialog edits a built-in exercise. Name, muscle groups, category and notes of a
 * built-in stay read-only on Android; only [ExerciseForm.loadDistribution] is saved (through
 * `ExerciseRepository.setLoadDistribution`).
 */
data class ExerciseEditorState(
    val id: Long? = null,
    val form: ExerciseForm = ExerciseForm(),
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
    val isBuiltIn: Boolean = false
) {
    val isEditMode: Boolean get() = id != null

    companion object {
        fun fromExercise(exercise: Exercise): ExerciseEditorState = ExerciseEditorState(
            id = exercise.id,
            form = ExerciseForm.fromExercise(exercise),
            isBuiltIn = !exercise.isCustom
        )
    }
}

/** Which exercises the library lists by their archive state, as the picker on iOS. */
enum class ExerciseArchiveFilter {
    ACTIVE, ARCHIVED, ALL;

    fun matches(exercise: Exercise): Boolean = when (this) {
        ACTIVE -> !exercise.isArchived
        ARCHIVED -> exercise.isArchived
        ALL -> true
    }
}

data class ExerciseLibraryUiState(
    val exercises: List<Exercise> = emptyList(),
    val searchQuery: String = "",
    val filter: ExerciseFilter = ExerciseFilter.All,
    val archiveFilter: ExerciseArchiveFilter = ExerciseArchiveFilter.ACTIVE,
    /** The filter that has hits for a search without any under [archiveFilter]; null if there are none. */
    val otherFilterWithMatches: ExerciseArchiveFilter? = null,
    /** Training counts per exercise id; exercises never trained are missing. */
    val trainingSummaries: Map<Long, ExerciseTrainingSummary> = emptyMap(),
    val editor: ExerciseEditorState? = null,
    val error: String? = null,
    val isLoading: Boolean = true
) {
    val showExerciseDialog: Boolean get() = editor != null
}

/** The listed exercises; [otherFilter] as in [ExerciseLibraryUiState.otherFilterWithMatches]. */
private data class ExerciseMatches(val shown: List<Exercise>, val otherFilter: ExerciseArchiveFilter? = null)

class ExerciseLibraryViewModel(
    private val exerciseRepository: ExerciseRepository,
    private val statisticsRepository: StatisticsRepository,
    private val strings: UiStrings
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val filter = MutableStateFlow<ExerciseFilter>(ExerciseFilter.All)
    private val archiveFilter = MutableStateFlow(ExerciseArchiveFilter.ACTIVE)
    private val editor = MutableStateFlow<ExerciseEditorState?>(null)
    private val error = MutableStateFlow<String?>(null)
    // UI locale; a runtime language switch keeps this ViewModel, so the screen reports it
    // and the list is sorted again by the names in the new language.
    private val locale = MutableStateFlow(strings.locale)

    // Filtering and sorting run in memory on the localized display name: the database
    // only knows the stored (German canonical) names of the built-in exercises.
    private val exercises = combine(
        exerciseRepository.getAllExercises(),
        searchQuery,
        filter,
        archiveFilter,
        locale
    ) { list, query, chosen, archive, uiLocale ->
        val matches = list.filter { query.isNotBlank() || chosen.matches(it) }
            .filterAndSortByDisplayName(query, displayName = { strings.exerciseName(it) }, locale = uiLocale)
        val shown = matches.filter(archive::matches)
        ExerciseMatches(
            shown = shown,
            otherFilter = when {
                query.isBlank() || shown.isNotEmpty() || matches.isEmpty() -> null
                archive == ExerciseArchiveFilter.ACTIVE -> ExerciseArchiveFilter.ARCHIVED
                else -> ExerciseArchiveFilter.ACTIVE
            }
        )
    }.catch { e ->
        // Unlike catchAndLog, this must keep the combine() below alive with a value so
        // isLoading doesn't stay stuck at its initial `true` forever (see History pattern).
        // Logging is best-effort: it must never prevent the error/isLoading state below
        // from being applied (e.g. android.util.Log is unavailable in plain JVM unit tests).
        runCatching { AppLogger.e("ExerciseLibraryVM", "Flow-Fehler: ${e.message}", e) }
        error.value = strings.get(UxR.string.exercises_load_failed, e.toUserDetail(strings))
        emit(ExerciseMatches(emptyList()))
    }

    // Counts are optional decoration: a failure must not hide the exercise list.
    private val trainingSummaries = statisticsRepository.observeExerciseTrainingSummaries()
        .map { list -> list.associateBy { it.exerciseId } }
        .catch { e ->
            runCatching { AppLogger.w("ExerciseLibraryVM", "Trainingszahlen nicht geladen: ${e.message}", e) }
            emit(emptyMap())
        }

    val uiState: StateFlow<ExerciseLibraryUiState> = combine(
        exercises,
        searchQuery,
        filter,
        editor,
        error,
        trainingSummaries,
        archiveFilter
    ) { args ->
        val matches = args[0] as ExerciseMatches
        @Suppress("UNCHECKED_CAST")
        ExerciseLibraryUiState(
            exercises = matches.shown,
            searchQuery = args[1] as String,
            filter = args[2] as ExerciseFilter,
            editor = args[3] as ExerciseEditorState?,
            error = args[4] as String?,
            trainingSummaries = args[5] as Map<Long, ExerciseTrainingSummary>,
            archiveFilter = args[6] as ExerciseArchiveFilter,
            otherFilterWithMatches = matches.otherFilter,
            isLoading = false
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ExerciseLibraryUiState())

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    /** Called by the screen with the current UI locale; a change re-sorts the list. */
    fun onLocaleChanged(locale: Locale) {
        this.locale.value = locale
    }

    fun onFilterSelected(filter: ExerciseFilter) {
        this.filter.value = filter
    }

    fun onArchiveFilterSelected(filter: ExerciseArchiveFilter) {
        archiveFilter.value = filter
    }

    /** Opens the dialog for a new exercise; [name] prefills it, e.g. with a search term that found nothing. */
    fun onShowAddDialog(name: String = "") {
        editor.value = ExerciseEditorState(form = ExerciseForm.new(name))
    }

    /**
     * Opens the dialog for [exercise]. A custom exercise is fully editable; a built-in opens with
     * [ExerciseEditorState.isBuiltIn] and only its load distribution switch can be saved.
     */
    fun onShowEditDialog(exercise: Exercise) {
        editor.value = ExerciseEditorState.fromExercise(exercise)
    }

    /** Switch "Load distribution" in the open dialog. */
    fun onLoadDistributionChange(enabled: Boolean) {
        editor.update { current -> current?.copy(form = current.form.copy(loadDistribution = enabled)) }
    }

    fun onEditorFormChange(form: ExerciseForm) {
        editor.update { current ->
            // A new name may well be free: the old error no longer applies.
            current?.copy(form = form, errorMessage = current.errorMessage.takeIf { form.name == current.form.name })
        }
    }

    fun onDismissExerciseDialog() {
        // While a save runs the dialog stays: its result belongs to it.
        if (editor.value?.isSaving == true) return
        editor.value = null
    }

    /** Saves the open dialog. */
    fun onConfirmExerciseDialog() {
        val current = editor.value ?: return
        if (current.isSaving || !current.form.canSave) return
        val form = current.form
        if (current.isBuiltIn) {
            saveBuiltInLoadDistribution(requireNotNull(current.id), form.loadDistribution)
            return
        }
        saveCustomExercise(
            id = current.id,
            name = form.name.trim(),
            primaryMuscleGroup = form.primaryMuscleGroup,
            secondaryMuscleGroups = form.secondaryMuscleGroups.filter { it != form.primaryMuscleGroup },
            category = form.category,
            notes = form.notes.trim(),
            loadDistribution = form.loadDistribution && form.offersLoadDistribution
        )
    }

    private fun saveBuiltInLoadDistribution(id: Long, enabled: Boolean) {
        if (editor.value?.isSaving == true) return
        editor.update { it?.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                exerciseRepository.setLoadDistribution(id, enabled)
                editor.value = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val message = strings.get(UxR.string.exercises_save_failed, e.toUserDetail(strings))
                editor.update { it?.copy(isSaving = false, errorMessage = message) }
            }
        }
    }

    fun saveCustomExercise(
        id: Long?,
        name: String,
        primaryMuscleGroup: MuscleGroup,
        secondaryMuscleGroups: List<MuscleGroup>,
        category: ExerciseCategory,
        notes: String,
        loadDistribution: Boolean = false
    ) {
        // The name check runs in the repository, so a second tap while the first insert is
        // still running could create the same exercise twice.
        if (editor.value?.isSaving == true) return
        editor.update { it?.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val payload = Exercise(
                    id = id ?: 0L,
                    name = name,
                    primaryMuscleGroup = primaryMuscleGroup,
                    secondaryMuscleGroups = secondaryMuscleGroups,
                    category = category,
                    isCustom = true,
                    notes = notes,
                    loadDistribution = loadDistribution
                )
                if (id == null) {
                    exerciseRepository.addCustomExercise(payload)
                } else {
                    exerciseRepository.updateCustomExercise(payload)
                }
                editor.value = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val message = strings.get(UxR.string.exercises_save_failed, e.toUserDetail(strings))
                if (editor.value != null) {
                    editor.update { it?.copy(isSaving = false, errorMessage = message) }
                } else {
                    error.value = message
                }
            }
        }
    }

    fun deleteCustomExercise(id: Long) {
        viewModelScope.launch {
            try {
                exerciseRepository.deleteCustomExercise(id)
            } catch (e: Exception) {
                error.value = strings.get(UxR.string.exercises_delete_failed, e.toUserDetail(strings))
            }
        }
    }

    /** Brings an archived exercise back into the library and the exercise picker. */
    fun reactivateExercise(id: Long) {
        viewModelScope.launch {
            try {
                exerciseRepository.reactivateExercise(id)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error.value = strings.get(UxR.string.exercises_reactivate_failed, e.toUserDetail(strings))
            }
        }
    }

    fun clearError() {
        error.value = null
    }
}
