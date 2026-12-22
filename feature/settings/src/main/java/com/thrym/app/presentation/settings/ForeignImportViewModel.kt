package com.thrym.app.presentation.settings

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.data.backup.BackupConcurrentModificationException
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.presentation.common.ExerciseForm
import com.thrym.feature.settings.R
import com.thrym.shared.importing.ExerciseImportTarget
import com.thrym.shared.importing.ForeignImport
import com.thrym.shared.importing.ForeignImportFailureReason
import com.thrym.shared.importing.ForeignImportFormat
import com.thrym.shared.importing.ForeignImportPreview
import com.thrym.shared.importing.ForeignImportReview
import com.thrym.shared.importing.ForeignImportReviewRow
import com.thrym.shared.importing.ForeignImportResult
import com.thrym.shared.importing.ForeignImportSession
import com.thrym.shared.importing.ForeignImportTexts
import com.thrym.shared.importing.ForeignPlanImportPlanRow
import com.thrym.shared.importing.ForeignPlanImportPreview
import com.thrym.shared.importing.ForeignPlanImportReview
import com.thrym.shared.importing.ForeignPlanImportSession
import com.thrym.shared.importing.ForeignPlanImportTexts
import com.thrym.shared.importing.NewExerciseNameProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

/** The row type of the review list; the rules for it live in :shared. */
typealias ForeignImportRow = ForeignImportReviewRow

data class ForeignImportReviewUi(
    val format: ForeignImportFormat,
    val preview: ForeignImportPreview,
    val rows: List<ForeignImportRow>
)

/**
 * The review of a plan export (Alpha Progression's plans): [plans] is every importable plan of
 * the file in file order with its selection (at first only the newest), [preview] what the
 * selected plans create and leave out, [rows] the exercise assignment of the selected plans only.
 */
data class ForeignPlanImportReviewUi(
    val format: ForeignImportFormat,
    val plans: List<ForeignPlanImportPlanRow>,
    val preview: ForeignPlanImportPreview,
    val rows: List<ForeignImportRow>
)

/** The "create as custom exercise" dialog for the row [key]. */
data class ForeignImportExerciseDraft(
    val key: String,
    val form: ExerciseForm,
    val nameProblem: NewExerciseNameProblem? = null
)

/**
 * At most one of [review] (workouts) and [planReview] (plans) is open. [pickerForKey] is the row
 * the exercise picker is open for; like the review it survives a rotation and ends with it.
 */
data class ForeignImportUiState(
    val isBusy: Boolean = false,
    val review: ForeignImportReviewUi? = null,
    val planReview: ForeignPlanImportReviewUi? = null,
    val draft: ForeignImportExerciseDraft? = null,
    val pickerForKey: String? = null
)

sealed interface ForeignImportEvent {
    data class Message(@StringRes val textRes: Int, val args: List<Any> = emptyList()) : ForeignImportEvent
    data class Imported(val workouts: Int, val sets: Int, val createdExercises: Int) : ForeignImportEvent

    /** Plans were imported: [trainingPlans] plans, [metaPlans] meta-plans, [createdExercises] new exercises. */
    data class ImportedPlans(val trainingPlans: Int, val metaPlans: Int, val createdExercises: Int) : ForeignImportEvent
}

/**
 * Import from other apps (Liftin, Alpha Progression, Boostcamp): reads the picked file, shows
 * what it would add and which Thrym exercise each foreign exercise goes to, and merges it into
 * the existing data. Recognising the format, matching, duplicates and merging live in :shared
 * ([ForeignImport], [ForeignImportSession], [ForeignImportReview]); this class holds the review and saves via
 * [BackupRepository.importMerged], which first writes a recovery point and then replaces the data
 * in one Room transaction.
 *
 * A plan export (Alpha Progression's plans) opens a plan review instead
 * ([ForeignImportUiState.planReview], [ForeignPlanImportReview]): [togglePlan] picks the plans,
 * the exercise actions work on whichever review is open, and [confirmPlans] saves the new plans
 * and meta-plans the same way, all or nothing.
 */
class ForeignImportViewModel(
    private val backupRepository: BackupRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    private val progressionRepository: ProgressionRepository,
    /**
     * Names of the built-in exercises in every app language with their stored names: such an
     * exercise is matched to the built-in one, and no new exercise may take the name.
     */
    private val localizedBuiltInNames: () -> Map<String, String> = { emptyMap() },
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(ForeignImportUiState())
    val uiState: StateFlow<ForeignImportUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ForeignImportEvent>()
    val events = _events.asSharedFlow()

    private var review: ForeignImportReview? = null
    private var planReview: ForeignPlanImportReview? = null

    /**
     * Reads the file at [uri] and opens the review. [assistedNameSuffix] marks the assisted variant
     * in the name of a new exercise ("assistiert"), in the app language.
     */
    fun onFilePicked(uri: Uri, assistedNameSuffix: String) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            setBusy(true)
            val result = runCatching {
                val bytes = backupRepository.readImportDocument(uri)
                val current = backupRepository.currentPayload()
                val zone = timeZone()
                withContext(computeDispatcher) {
                    when (val parsed = ForeignImport.parse(bytes, zone)) {
                        is ForeignImportResult.Failure -> parsed
                        is ForeignImportResult.Success ->
                            ForeignImportSession(current, parsed.import, zone, assistedNameSuffix, localizedBuiltInNames())
                        is ForeignImportResult.PlansSuccess ->
                            ForeignPlanImportSession(current, parsed.import, assistedNameSuffix, localizedBuiltInNames())
                    }
                }
            }
            setBusy(false)
            result
                .onSuccess { outcome ->
                    when (outcome) {
                        is ForeignImportSession -> {
                            planReview = null
                            review = ForeignImportReview(outcome)
                            refresh()
                        }
                        is ForeignPlanImportSession -> {
                            review = null
                            planReview = ForeignPlanImportReview(outcome)
                            refresh()
                        }
                        is ForeignImportResult.Failure -> _events.emit(failureMessage(outcome.failure.reason, outcome.failure.supportedApps))
                    }
                }
                .onFailure { error -> emitError(error) }
        }
    }

    /**
     * Selects or deselects the plan [index] of the open plan review. The exercise rows follow the
     * selection; choices made for an exercise stay when its plan is deselected and selected again.
     */
    fun togglePlan(index: Int) {
        if (_uiState.value.isBusy) return
        if (planReview?.togglePlan(index) == true) refresh()
    }

    /** Opens the exercise picker for the row [key]. */
    fun openPicker(key: String) {
        _uiState.update { it.copy(pickerForKey = key) }
    }

    fun dismissPicker() {
        _uiState.update { it.copy(pickerForKey = null) }
    }

    /** Assigns an existing exercise (from the exercise picker) to the row [key]. */
    fun chooseExisting(key: String, exerciseId: Long) {
        val changed = review?.chooseExisting(key, exerciseId) ?: planReview?.chooseExisting(key, exerciseId) ?: false
        if (changed) refresh()
    }

    /** Accepts the proposal of the row [key] as it is, which removes its "check" marker. */
    fun confirmSuggestion(key: String) {
        review?.confirmSuggestion(key) ?: planReview?.confirmSuggestion(key) ?: return
        refresh()
    }

    /** Opens the editor for a new custom exercise, prefilled with the current or guessed values. */
    fun startNewExercise(key: String) {
        val proposal = review?.newExerciseDraft(key) ?: planReview?.newExerciseDraft(key) ?: return
        _uiState.update { it.copy(draft = ForeignImportExerciseDraft(key, proposal.toForm())) }
    }

    fun updateDraft(form: ExerciseForm) {
        _uiState.update { state ->
            val draft = state.draft ?: return@update state
            // A new name may well be free: the old error no longer applies.
            state.copy(draft = draft.copy(form = form, nameProblem = draft.nameProblem.takeIf { form.name == draft.form.name }))
        }
    }

    fun dismissDraft() {
        _uiState.update { it.copy(draft = null) }
    }

    fun confirmDraft() {
        val draft = _uiState.value.draft ?: return
        val target = draft.form.toTarget()
        val workouts = review
        val plans = planReview
        val problem = when {
            workouts != null -> workouts.setNewExercise(draft.key, target)
            plans != null -> plans.setNewExercise(draft.key, target)
            else -> return
        }
        if (problem != null) {
            _uiState.update { it.copy(draft = draft.copy(nameProblem = problem)) }
            return
        }
        _uiState.update { it.copy(draft = null) }
        refresh()
    }

    fun cancel() {
        review = null
        planReview = null
        _uiState.value = ForeignImportUiState()
    }

    /**
     * Creates the selected plans of the plan review with their meta-plans and new exercises, all
     * or nothing, after a recovery point. [texts] are the name texts in the app language
     * ("Tag", "Day"). Emits [ForeignImportEvent.ImportedPlans]; if the data changed since the
     * review was built, the review is built again on the current data with the user's choices.
     */
    fun confirmPlans(texts: ForeignPlanImportTexts) {
        val current = planReview ?: return
        if (_uiState.value.isBusy || current.selection.isEmpty()) return
        viewModelScope.launch {
            setBusy(true)
            val result = runCatching {
                val now = clock()
                val merged = withContext(computeDispatcher) { current.merge(texts, now) }
                backupRepository.importMerged(current.session.current, merged.payload)
                merged
            }
            val rebased = (result.exceptionOrNull() as? BackupConcurrentModificationException)?.let { rebasePlans(current) } ?: false
            setBusy(false)
            result
                .onSuccess { merged ->
                    cancel()
                    _events.emit(ForeignImportEvent.ImportedPlans(merged.trainingPlanCount, merged.metaPlanCount, merged.createdExerciseCount))
                }
                .onFailure { error ->
                    if (rebased) {
                        _events.emit(ForeignImportEvent.Message(R.string.foreign_import_error_data_changed))
                    } else {
                        emitError(error)
                    }
                }
        }
    }

    /** Merges and saves. [texts] are the note texts in the app language. */
    fun confirm(texts: ForeignImportTexts) {
        val current = review ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            setBusy(true)
            val result = runCatching {
                val merged = withContext(computeDispatcher) { current.merge(texts) }
                backupRepository.importMerged(current.session.current, merged.payload)
                merged
            }
            if (result.isSuccess) {
                // Like after a backup import: no celebration for the imported history, and the
                // progression evidence catches up. A failure here does not undo the import.
                runCatching { appPreferencesRepository.writeCelebratedXp(null) }
                recoverProgressions()
            }
            val rebased = (result.exceptionOrNull() as? BackupConcurrentModificationException)?.let { rebase(current) } ?: false
            setBusy(false)
            result
                .onSuccess { merged ->
                    cancel()
                    _events.emit(ForeignImportEvent.Imported(merged.workoutCount, merged.setCount, merged.createdExerciseCount))
                }
                .onFailure { error ->
                    if (rebased) {
                        _events.emit(ForeignImportEvent.Message(R.string.foreign_import_error_data_changed))
                    } else {
                        emitError(error)
                    }
                }
        }
    }

    /**
     * The data changed since the review was built: builds it again on the current data and keeps
     * the user's choices where they still work, so "Import" does not fail again. False if that
     * fails too.
     */
    private suspend fun rebase(stale: ForeignImportReview): Boolean {
        if (review !== stale) return false
        val rebased = runCatching {
            val fresh = backupRepository.currentPayload()
            withContext(computeDispatcher) { stale.rebasedOn(fresh) }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            return false
        }
        if (review !== stale) return false
        review = rebased
        _uiState.update { it.copy(draft = null) }
        refresh()
        return true
    }

    /** Like [rebase], for the plan review. */
    private suspend fun rebasePlans(stale: ForeignPlanImportReview): Boolean {
        if (planReview !== stale) return false
        val rebased = runCatching {
            val fresh = backupRepository.currentPayload()
            withContext(computeDispatcher) { stale.rebasedOn(fresh) }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            return false
        }
        if (planReview !== stale) return false
        planReview = rebased
        _uiState.update { it.copy(draft = null) }
        refresh()
        return true
    }

    private fun refresh() {
        review?.let { current ->
            _uiState.update {
                it.copy(
                    review = ForeignImportReviewUi(current.session.format, current.preview(), current.rows()),
                    planReview = null
                )
            }
        }
        planReview?.let { current ->
            _uiState.update {
                it.copy(
                    review = null,
                    planReview = ForeignPlanImportReviewUi(current.session.format, current.plans(), current.preview(), current.rows())
                )
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        _uiState.update { it.copy(isBusy = busy) }
    }

    private suspend fun recoverProgressions() {
        try {
            progressionRepository.generateMissingOutcomes()
            progressionRepository.reconcileOutstandingSuggestions()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _events.emit(ForeignImportEvent.Message(com.thrym.core.designsystem.R.string.settings_msg_progression_recovery_failed))
        }
    }

    private suspend fun emitError(error: Throwable) {
        if (error is CancellationException) throw error
        val message = when (error) {
            is BackupConcurrentModificationException -> ForeignImportEvent.Message(R.string.settings_error_backup_data_changed)
            else -> {
                runCatching { AppLogger.w(TAG, "Foreign import failed: ${error.message}", error) }
                ForeignImportEvent.Message(R.string.foreign_import_error_failed)
            }
        }
        _events.emit(message)
    }

    private companion object {
        const val TAG = "ForeignImportViewModel"

        fun failureMessage(reason: ForeignImportFailureReason, supportedApps: List<String>): ForeignImportEvent.Message {
            val apps = supportedApps.joinToString(", ")
            return when (reason) {
                ForeignImportFailureReason.EMPTY_FILE -> ForeignImportEvent.Message(R.string.foreign_import_error_empty)
                ForeignImportFailureReason.FILE_TOO_LARGE -> ForeignImportEvent.Message(R.string.foreign_import_error_too_large)
                ForeignImportFailureReason.THRYM_BACKUP -> ForeignImportEvent.Message(R.string.foreign_import_error_thrym_backup)
                ForeignImportFailureReason.UNSUPPORTED_FORMAT -> ForeignImportEvent.Message(R.string.foreign_import_error_unsupported, listOf(apps))
                ForeignImportFailureReason.NO_WORKOUTS -> ForeignImportEvent.Message(R.string.foreign_import_error_no_workouts)
                ForeignImportFailureReason.NO_PLANS -> ForeignImportEvent.Message(R.string.foreign_import_error_no_plans)
            }
        }

        fun ExerciseImportTarget.NewExercise.toForm(): ExerciseForm = ExerciseForm(
            name = name,
            primaryMuscleGroup = MuscleGroup.safeValueOf(primaryMuscleGroup),
            secondaryMuscleGroups = secondaryMuscleGroups.mapNotNull { group -> MuscleGroup.entries.firstOrNull { it.name == group } }.toSet(),
            category = ExerciseCategory.safeValueOf(category),
            notes = notes
        )

        fun ExerciseForm.toTarget(): ExerciseImportTarget.NewExercise = ExerciseImportTarget.NewExercise(
            name = name.trim(),
            primaryMuscleGroup = primaryMuscleGroup.name,
            category = category.name,
            secondaryMuscleGroups = secondaryMuscleGroups.filter { it != primaryMuscleGroup }.map { it.name },
            notes = notes.trim()
        )
    }
}
