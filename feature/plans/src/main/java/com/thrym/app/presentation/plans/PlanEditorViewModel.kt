package com.thrym.app.presentation.plans

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.progression.ProgressionConfigValidator
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.domain.util.catchAndLog
import com.thrym.app.domain.util.toMetaPlanMembers
import com.thrym.app.presentation.cardio.cardioDraft
import com.thrym.app.presentation.cardio.hasDifferentBlocks
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.exerciseName
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.presentation.workout.parseDecimal
import com.thrym.feature.plans.R as UxR
import com.thrym.shared.backup.PlanCategory
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioReading
import com.thrym.shared.cardio.CardioTime
import com.thrym.shared.plans.MetaPlanMembership
import com.thrym.shared.plans.PlanCategories
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.ProgressionSchemes
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.SetLoad
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class ProgressionField {
    STEP,
    MIN_REPS,
    MAX_REPS,
    TOTAL_REPS,
    TARGET_RPE,
    RPE_TOLERANCE,
    STALL_THRESHOLD,
    SUCCESS_THRESHOLD,
    BACKOFF_PERCENT
}

fun progressionFieldForValidationPath(path: String): ProgressionField? = when (path) {
    "config.step.originalValue", "config.step.kilograms" -> ProgressionField.STEP
    "config.successThreshold" -> ProgressionField.SUCCESS_THRESHOLD
    "config.minReps" -> ProgressionField.MIN_REPS
    "config.maxReps" -> ProgressionField.MAX_REPS
    "config.targetTotalReps" -> ProgressionField.TOTAL_REPS
    "config.targetRpe" -> ProgressionField.TARGET_RPE
    "config.tolerance" -> ProgressionField.RPE_TOLERANCE
    "config.failurePolicy.stallThreshold" -> ProgressionField.STALL_THRESHOLD
    "config.failurePolicy.backoffPercent" -> ProgressionField.BACKOFF_PERCENT
    else -> null
}

@Serializable
data class ProgressionEditorUi(
    val exerciseIndex: Int,
    val scheme: ProgressionScheme,
    val step: String,
    val minReps: String,
    val maxReps: String,
    val totalReps: String,
    val targetRpe: String,
    val rpeTolerance: String,
    val stallThreshold: String,
    val backoffPercent: String,
    val unitSystem: UnitSystem,
    val successThreshold: String = "1",
    /** Individual sets in percent: only "manual" and the training max schemes fit. */
    val isForPercentTargets: Boolean = false,
    /** See [PlanExerciseUi.allowsTrainingMaxSchemes]. */
    val allowsTrainingMaxSchemes: Boolean = false,
    @Serializable(with = WeightStepSerializer::class)
    val originalStep: WeightStep? = null,
    val stepWasEdited: Boolean = false,
    @Transient
    val errors: Map<ProgressionField, String> = emptyMap()
)

/** Whether the chooser offers [scheme] for these targets. */
internal fun ProgressionEditorUi.offers(scheme: ProgressionScheme): Boolean = when {
    scheme == ProgressionScheme.MANUAL -> true
    ProgressionSchemes.isTrainingMax(scheme.name) -> allowsTrainingMaxSchemes
    else -> !isForPercentTargets
}

data class PlanExerciseUi(
    val planExercise: PlanExercise,
    val exercise: Exercise,
    /**
     * Keep editable numeric values as text until the user commits the plan.
     * This lets a user clear a field or type an intermediate value such as
     * `.`/`2,` without the controlled field snapping back to the last number.
     */
    val targetSetsInput: String = planExercise.targetSets.takeIf { it > 0 }?.toString() ?: "",
    val targetRepsInput: String = planExercise.targetReps.takeIf { it > 0 }?.toString() ?: "",
    val targetWeightInput: String = "",
    /**
     * [targetWeightInput] is the support, stored as a negative target weight ([SetLoad]). Set
     * together with the prefill, so the meaning of the field does not change while typing.
     */
    val targetWeightIsAssistance: Boolean = SetLoad.entersAssistance(exercise.category.name, planExercise.targetWeightKg),
    val targetWeightInputUnit: UnitSystem = UnitSystem.METRIC,
    val targetWeightInputDirty: Boolean = false,
    /** The target of a cardio exercise; null for every other one. Its blocks are the [targetSetsInput]. */
    val cardio: CardioTargetUi? = null
) {
    /** The training max schemes raise the own training max, so a set has to use it. */
    val allowsTrainingMaxSchemes: Boolean
        get() = exercise.hasExternalLoad && PlannedSets.usesOwnTrainingMax(planExercise.setTargets)

    /** Individual sets leave no choice but "manual", unless percentages bring in the training max. */
    val canChooseProgression: Boolean
        get() = cardio == null &&
            (planExercise.setTargets.isEmpty() || (exercise.hasExternalLoad && planExercise.setTargets.any { it.percent != null }))
}

/** Whether [candidate] can be added as an alternative of this row. There is no upper limit. */
fun PlanExerciseUi.offersAsAlternative(candidate: Exercise): Boolean =
    !candidate.isArchived &&
        candidate.id != planExercise.exerciseId &&
        candidate.category.isCardio == exercise.category.isCardio &&
        candidate.id !in planExercise.alternativeExerciseIds

/** One alternative of a plan row; [exercise] is null for an id the database no longer knows. */
data class PlanAlternativeUi(val exerciseId: Long, val exercise: Exercise?) {
    val isArchived: Boolean get() = exercise?.isArchived == true
}

/** The alternatives of [row] in their stored order. */
fun PlanEditorUiState.alternativesOf(row: PlanExerciseUi): List<PlanAlternativeUi> =
    row.planExercise.alternativeExerciseIds.map { PlanAlternativeUi(it, alternativeExercises[it]) }

/** What the editor holds for the target of one cardio exercise until the plan is saved. */
data class CardioTargetUi(
    val hasTarget: Boolean,
    /** Stays while the target is switched off, so that switching it on again brings it back. */
    val draft: CardioDraft,
    val unitSystem: UnitSystem,
    /** The block being edited; values that do not change keep their exact stored value. */
    val stored: CardioBlock? = null,
    /** The blocks have different targets, which only a backup can bring in. A change applies to all. */
    val isMixed: Boolean = false,
    /** Without a change the stored blocks stay as they are. */
    val isEdited: Boolean = false,
    /** What was wrong at the last attempt to save. */
    val problem: CardioReading? = null
)

data class PlanEditorUiState(
    val planName: String = "",
    val category: String? = null,
    /** The categories the plans have so far, for the choice. */
    val categories: List<String> = emptyList(),
    /** Listed with its meta plan, where no category shows. A stored one is kept. */
    val isInMetaPlan: Boolean = false,
    val exercises: List<PlanExerciseUi> = emptyList(),
    val isLoading: Boolean = false,
    val isSaved: Boolean = false,
    val showExercisePicker: Boolean = false,
    /** The row whose alternatives the picker is open for. */
    val alternativePickerFor: Int? = null,
    val notFound: Boolean = false,
    val error: String? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val progressionEditor: ProgressionEditorUi? = null,
    val setTargetsEditor: SetTargetsEditorUi? = null,
    val isSaving: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val targetInputErrors: Map<Int, Set<PlanExerciseNumericField>> = emptyMap(),
    /** The exercises that percentages of other exercises refer to, for their names. */
    val referenceExercises: Map<Long, Exercise> = emptyMap(),
    /** Names and archived state of the alternatives of all rows. */
    val alternativeExercises: Map<Long, Exercise> = emptyMap(),
    /** Global rest setting, shown for exercises that use "Default". */
    val globalRest: GlobalRestUi = GlobalRestUi()
)

/** The global rest setting a plan exercise without its own rest time falls back to. */
data class GlobalRestUi(
    val autoRestTimerEnabled: Boolean = false,
    val defaultRestSeconds: Int = 120
)

enum class PlanExerciseNumericField {
    SETS,
    REPS,
    WEIGHT
}

class PlanEditorViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val planRepository: TrainingPlanRepository,
    private val exerciseRepository: ExerciseRepository,
    private val metaPlanRepository: MetaTrainingPlanRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    private val strings: UiStrings
) : ViewModel() {

    private val planId: Long = savedStateHandle["planId"] ?: 0L
    val isEditMode: Boolean = planId > 0L

    private val _uiState = MutableStateFlow(PlanEditorUiState())
    val uiState: StateFlow<PlanEditorUiState> = _uiState

    private var draftJob: Job? = null

    init {
        observeUnitSystem()
        observeGlobalRest()
        observeCategories()
        val draft = savedStateHandle.readEditorDraft<PlanEditorDraft>(DRAFT_KEY)
        if (draft != null) {
            restoreDraft(draft)
        } else {
            keepDraft()
            if (isEditMode) loadPlan()
        }
    }

    /** From now on unsaved input survives the end of the process. */
    private fun keepDraft() {
        draftJob = viewModelScope.launch {
            _uiState.map { it.toDraft() }
                .distinctUntilChanged()
                .collect { savedStateHandle.writeEditorDraft(DRAFT_KEY, it) }
        }
    }

    /** The user leaves without saving: nothing may bring the input back. */
    fun discardChanges() {
        draftJob?.cancel()
        savedStateHandle.remove<ByteArray>(DRAFT_KEY)
    }

    /** The stored draft stays untouched until it is back on the screen, see [keepDraft]. */
    private fun restoreDraft(draft: PlanEditorDraft) {
        _uiState.value = _uiState.value.copy(isLoading = true, planName = draft.name, category = draft.category)
        viewModelScope.launch {
            try {
                if (isEditMode && planRepository.getPlanById(planId) == null) {
                    _uiState.value = _uiState.value.copy(isLoading = false, notFound = true)
                    keepDraft()
                    return@launch
                }
                val exercises = draft.exercises.map { resolveExercise(it.exerciseId) }
                val references = exerciseRepository.getExercisesByIds(
                    (draft.exercises.flatMap { PlannedSets.referencedExerciseIds(it.setTargets) } +
                        draft.setTargetsEditor?.draft?.referenceIds.orEmpty()).distinct()
                )
                val alternatives = exerciseRepository.getExercisesByIds(
                    draft.exercises.flatMap { it.alternativeExerciseIds }.distinct()
                )
                val isInMetaPlan = isEditMode && isInMetaPlan()
                val current = _uiState.value
                _uiState.value = current.copy(
                    referenceExercises = references.associateBy { it.id },
                    alternativeExercises = alternatives.associateBy { it.id },
                    isInMetaPlan = isInMetaPlan,
                    exercises = normalizeExercises(
                        draft.exercises.mapIndexed { index, row -> restoredExerciseUi(row, exercises[index], index, current.unitSystem) }
                    ),
                    progressionEditor = draft.progressionEditor,
                    setTargetsEditor = draft.setTargetsEditor,
                    hasUnsavedChanges = draft.hasUnsavedChanges,
                    isLoading = false
                )
                keepDraft()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = strings.get(UxR.string.plan_load_failed, e.toUserDetail(strings))
                )
            }
        }
    }

    private fun restoredExerciseUi(
        row: PlanExerciseDraft,
        exercise: Exercise,
        index: Int,
        unitSystem: UnitSystem
    ): PlanExerciseUi {
        val planExercise = row.toPlanExercise(exercise, index)
        if (row.cardio != null) {
            return PlanExerciseUi(
                planExercise = planExercise,
                exercise = exercise,
                targetSetsInput = row.setsInput,
                targetRepsInput = row.repsInput,
                targetWeightInputUnit = row.cardio.unitSystem,
                cardio = row.cardio.toUi()
            )
        }
        val restored = createPlanExerciseUi(planExercise, exercise, unitSystem)
            .copy(targetSetsInput = row.setsInput, targetRepsInput = row.repsInput)
        val typed = row.typedWeight ?: return restored
        return restored.copy(
            targetWeightInput = typed.text,
            targetWeightInputUnit = typed.unitSystem,
            targetWeightIsAssistance = typed.isAssistance,
            targetWeightInputDirty = true
        )
    }

    private fun observeUnitSystem() {
        viewModelScope.launch {
            appPreferencesRepository.preferences
                .map { it.unitSystem }
                .distinctUntilChanged()
                .collect { unitSystem ->
                    val current = _uiState.value
                    if (current.unitSystem == unitSystem) return@collect
                    val exercises = current.exercises.map { item ->
                        if (item.cardio != null) {
                            // A distance that was typed keeps its unit, as a typed weight does.
                            if (item.cardio.isEdited) item
                            else createPlanExerciseUi(item.planExercise, item.exercise, unitSystem)
                        } else if (item.targetWeightInputDirty) {
                            item
                        } else {
                            item.copy(
                                targetWeightInput = targetWeightInputFor(item.planExercise, unitSystem),
                                targetWeightInputUnit = unitSystem
                            )
                        }
                    }
                    // A preference change only changes the display unit. It is
                    // not an edit to the plan itself.
                    _uiState.value = current.copy(
                        unitSystem = unitSystem,
                        exercises = exercises
                    )
                }
        }
    }

    private fun observeGlobalRest() {
        viewModelScope.launch {
            appPreferencesRepository.preferences
                .map { GlobalRestUi(it.autoRestTimerEnabled, it.defaultRestTimeSeconds) }
                .distinctUntilChanged()
                .collect { globalRest ->
                    // Display only: a settings change is not an edit to the plan.
                    _uiState.value = _uiState.value.copy(globalRest = globalRest)
                }
        }
    }

    private fun observeCategories() {
        viewModelScope.launch {
            planRepository.getAllPlans()
                .map { plans -> PlanCategories.names(plans.map { it.category }) }
                .distinctUntilChanged()
                // Only the list of suggestions is missing then; a new name can still be typed.
                .catchAndLog("PlanEditorVM")
                .collect { categories -> _uiState.value = _uiState.value.copy(categories = categories) }
        }
    }

    private fun loadPlan() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, notFound = false)
            try {
                val plan = planRepository.getPlanById(planId)
                if (plan != null) {
                    val exerciseUis = plan.exercises.map { pe ->
                        val resolvedExercise = resolveExercise(pe.exerciseId)
                        createPlanExerciseUi(
                            planExercise = pe.copy(exerciseName = resolvedExercise.name),
                            exercise = resolvedExercise,
                            unitSystem = _uiState.value.unitSystem
                        )
                    }
                    val normalizedExercises = normalizeExercises(exerciseUis)
                    val references = exerciseRepository.getExercisesByIds(
                        plan.exercises.flatMap { PlannedSets.referencedExerciseIds(it.setTargets) }.distinct()
                    )
                    // Archived exercises come along: they stay visible until removed.
                    val alternatives = exerciseRepository.getExercisesByIds(
                        plan.exercises.flatMap { it.alternativeExerciseIds }.distinct()
                    )
                    val isInMetaPlan = isInMetaPlan()
                    _uiState.value = _uiState.value.copy(
                        referenceExercises = references.associateBy { it.id },
                        alternativeExercises = alternatives.associateBy { it.id },
                        planName = plan.name,
                        category = plan.category,
                        isInMetaPlan = isInMetaPlan,
                        exercises = normalizedExercises,
                        isLoading = false,
                        notFound = false,
                        error = null,
                        hasUnsavedChanges = false,
                        targetInputErrors = emptyMap()
                    )
                } else {
                    // Plan was deleted (e.g. from another screen) or the id is invalid —
                    // surface an explicit not-found state instead of spinning forever.
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        notFound = true
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = strings.get(UxR.string.plan_load_failed, e.toUserDetail(strings))
                )
            }
        }
    }

    private suspend fun resolveExercise(id: Long): Exercise =
        exerciseRepository.getExerciseById(id) ?: Exercise(
            id = id,
            name = strings.get(UxR.string.plan_unknown_exercise),
            primaryMuscleGroup = com.thrym.app.domain.model.MuscleGroup.BRUST,
            category = com.thrym.app.domain.model.ExerciseCategory.LANGHANTEL
        )

    private suspend fun isInMetaPlan(): Boolean = planId in MetaPlanMembership.memberPlanIds(
        metaPlanRepository.getAllMetaPlans().first().toMetaPlanMembers(setOf(planId))
    )

    fun updatePlanName(name: String) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved || current.planName == name) return
        _uiState.value = current.copy(
            planName = name,
            hasUnsavedChanges = true
        )
    }

    /** [category] as chosen or typed; a name the plans already have keeps their spelling. */
    fun updateCategory(category: String?) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved || !PlanCategory.isValid(PlanCategory.normalized(category))) return
        val resolved = PlanCategories.resolve(category, current.categories)
        if (current.category == resolved) return
        _uiState.value = current.copy(category = resolved, hasUnsavedChanges = true)
    }

    fun showExercisePicker() {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        _uiState.value = _uiState.value.copy(showExercisePicker = true)
    }

    fun dismissExercisePicker() {
        _uiState.value = _uiState.value.copy(showExercisePicker = false)
    }

    /**
     * Appends the [exercises] ticked in the picker in their order and closes it. The picker stays
     * on screen until the next frame, so a double tap on its button arrives twice: only the call
     * that finds it open counts. The same exercise may be added again with a new selection.
     */
    fun addExercises(exercises: List<Exercise>) {
        if (!_uiState.value.showExercisePicker) return
        exercises.forEach(::addExercise)
    }

    fun addExercise(exercise: Exercise) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val current = _uiState.value.exercises
        val newIndex = current.size
        val planExercise = PlanExercise(
            exerciseId = exercise.id,
            exerciseName = exercise.name,
            orderIndex = newIndex,
            supersetGroupId = null,
            targetSets = if (exercise.category.isCardio) 1 else DEFAULT_SETS,
            targetReps = DEFAULT_REPS,
            targetWeightKg = 0.0
        )
        _uiState.value = _uiState.value.copy(showExercisePicker = false)
        setExercises(current + createPlanExerciseUi(
            planExercise = planExercise,
            exercise = exercise,
            unitSystem = _uiState.value.unitSystem
        ))
    }

    fun showAlternativePicker(index: Int) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved || index !in current.exercises.indices) return
        _uiState.value = current.copy(alternativePickerFor = index)
    }

    fun dismissAlternativePicker() {
        _uiState.value = _uiState.value.copy(alternativePickerFor = null)
    }

    /** Appends the usable [exercises] in picking order; the picker closes in any case. */
    fun addAlternatives(index: Int, exercises: List<Exercise>) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        _uiState.value = _uiState.value.copy(alternativePickerFor = null)
        val row = _uiState.value.exercises.getOrNull(index) ?: return
        val added = exercises.distinctBy { it.id }.filter(row::offersAsAlternative)
        if (added.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            alternativeExercises = _uiState.value.alternativeExercises + added.associateBy { it.id }
        )
        updateExercise(index) { it.copy(alternativeExerciseIds = it.alternativeExerciseIds + added.map { e -> e.id }) }
    }

    fun removeAlternative(index: Int, exerciseId: Long) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved) return
        val row = current.exercises.getOrNull(index) ?: return
        if (exerciseId !in row.planExercise.alternativeExerciseIds) return
        updateExercise(index) { it.copy(alternativeExerciseIds = it.alternativeExerciseIds - exerciseId) }
    }

    fun removeExercise(index: Int) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val current = _uiState.value.exercises.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            setExercises(current)
        }
    }

    fun moveUp(index: Int) {
        if (_uiState.value.isSaving || _uiState.value.isSaved || index <= 0) return
        val current = _uiState.value.exercises.toMutableList()
        val item = current.removeAt(index)
        current.add(index - 1, item)
        setExercises(current)
    }

    fun moveDown(index: Int) {
        val current = _uiState.value.exercises.toMutableList()
        if (_uiState.value.isSaving || _uiState.value.isSaved || index >= current.size - 1) return
        val item = current.removeAt(index)
        current.add(index + 1, item)
        setExercises(current)
    }

    fun groupWithPrevious(index: Int) {
        val current = _uiState.value.exercises
        if (_uiState.value.isSaving || _uiState.value.isSaved || index <= 0 || index >= current.size) return

        val previousGroup = current[index - 1].planExercise.supersetGroupId
        val currentGroup = current[index].planExercise.supersetGroupId
        val nextGroupId = (current.maxOfOrNull { it.planExercise.supersetGroupId ?: 0 } ?: 0) + 1
        val targetGroupId = previousGroup ?: currentGroup ?: nextGroupId

        val grouped = current.mapIndexed { itemIndex, item ->
            val belongsToPreviousGroup = previousGroup != null && item.planExercise.supersetGroupId == previousGroup
            val belongsToCurrentGroup = currentGroup != null && item.planExercise.supersetGroupId == currentGroup
            val shouldGroup = itemIndex == index - 1 ||
                itemIndex == index ||
                belongsToPreviousGroup ||
                belongsToCurrentGroup

            if (shouldGroup) {
                item.copy(planExercise = item.planExercise.copy(supersetGroupId = targetGroupId))
            } else {
                item
            }
        }

        setExercises(grouped)
    }

    fun ungroup(index: Int) {
        val current = _uiState.value.exercises
        if (_uiState.value.isSaving || _uiState.value.isSaved || index !in current.indices) return

        val ungrouped = current.mapIndexed { itemIndex, item ->
            if (itemIndex == index) {
                item.copy(planExercise = item.planExercise.copy(supersetGroupId = null))
            } else {
                item
            }
        }
        setExercises(ungrouped)
    }

    fun updateTargetSets(index: Int, sets: Int) {
        updateTargetSetsInput(index, sets.toString())
    }

    fun updateTargetReps(index: Int, reps: Int) {
        updateTargetRepsInput(index, reps.toString())
    }

    fun updateTargetWeightDisplay(index: Int, displayWeight: Double) {
        val unit = _uiState.value.exercises.getOrNull(index)?.targetWeightInputUnit ?: _uiState.value.unitSystem
        updateTargetWeightInput(index, editableWeight(displayWeight, unit))
    }

    fun updateTargetSetsInput(index: Int, value: String) {
        updateTargetInput(index, PlanExerciseNumericField.SETS, value) { item ->
            parsePositiveTargetInt(value)?.let { sets ->
                item.copy(planExercise = item.planExercise.copy(targetSets = sets))
            } ?: item
        }
    }

    fun updateTargetRepsInput(index: Int, value: String) {
        updateTargetInput(index, PlanExerciseNumericField.REPS, value) { item ->
            parsePositiveTargetInt(value)?.let { reps ->
                item.copy(planExercise = item.planExercise.copy(targetReps = reps))
            } ?: item
        }
    }

    fun updateTargetWeightInput(index: Int, value: String) {
        updateTargetInput(index, PlanExerciseNumericField.WEIGHT, value) { item ->
            val weightKg = if (value.isBlank()) {
                0.0
            } else {
                parseNonNegativeDecimal(value)
                    ?.let { item.targetWeightKgFor(it) }
            }
            weightKg?.let { parsed ->
                item.copy(planExercise = item.planExercise.copy(targetWeightKg = parsed))
            } ?: item
        }
    }

    fun validateTargetInput(index: Int, field: PlanExerciseNumericField) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved) return
        val item = current.exercises.getOrNull(index) ?: return
        val valid = when (field) {
            PlanExerciseNumericField.SETS -> item.parsedSets() != null
            PlanExerciseNumericField.REPS -> parsePositiveTargetInt(item.targetRepsInput) != null
            PlanExerciseNumericField.WEIGHT -> item.targetWeightInput.isBlank() ||
                parseNonNegativeDecimal(item.targetWeightInput)
                    ?.let { item.targetWeightKgFor(it) }
                    ?.let(SetLoad::isValidWeightKg) == true
        }
        val fields = if (valid) {
            current.targetInputErrors[index].orEmpty() - field
        } else {
            current.targetInputErrors[index].orEmpty() + field
        }
        _uiState.value = current.copy(
            targetInputErrors = if (fields.isEmpty()) {
                current.targetInputErrors - index
            } else {
                current.targetInputErrors + (index to fields)
            }
        )
    }

    fun openProgressionEditor(index: Int) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val item = _uiState.value.exercises.getOrNull(index)?.takeIf { it.canChooseProgression } ?: return
        val unitSystem = _uiState.value.unitSystem
        _uiState.value = _uiState.value.copy(
            progressionEditor = draftFor(
                exerciseIndex = index,
                planExercise = item.planExercise,
                unitSystem = unitSystem
            ).copy(
                isForPercentTargets = item.planExercise.setTargets.isNotEmpty(),
                allowsTrainingMaxSchemes = item.allowsTrainingMaxSchemes
            )
        )
    }

    fun dismissProgressionEditor() {
        _uiState.value = _uiState.value.copy(progressionEditor = null)
    }

    /** A tap in the compact chooser commits to the plan draft and closes the sheet. */
    fun chooseProgressionScheme(scheme: ProgressionScheme) {
        selectProgressionScheme(scheme)
        saveProgressionEditor()
    }

    fun selectProgressionScheme(scheme: ProgressionScheme) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val current = _uiState.value.progressionEditor ?: return
        if (!current.offers(scheme)) return
        val exercise = _uiState.value.exercises.getOrNull(current.exerciseIndex)?.planExercise ?: return
        val next = when {
            scheme == ProgressionScheme.MANUAL -> manualDraft(
                exerciseIndex = current.exerciseIndex,
                unitSystem = current.unitSystem
            )
            current.scheme == ProgressionScheme.MANUAL -> defaultActiveDraft(
                exerciseIndex = current.exerciseIndex,
                planExercise = exercise,
                unitSystem = current.unitSystem,
                scheme = scheme
            )
            else -> current.copy(scheme = scheme, errors = emptyMap())
        }
        _uiState.value = _uiState.value.copy(
            progressionEditor = next.copy(
                isForPercentTargets = current.isForPercentTargets,
                allowsTrainingMaxSchemes = current.allowsTrainingMaxSchemes
            )
        )
    }

    fun updateProgressionField(field: ProgressionField, value: String) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val current = _uiState.value.progressionEditor ?: return
        val updated = when (field) {
            ProgressionField.STEP -> current.copy(
                step = value,
                stepWasEdited = true
            )
            ProgressionField.MIN_REPS -> current.copy(minReps = value)
            ProgressionField.MAX_REPS -> current.copy(maxReps = value)
            ProgressionField.TOTAL_REPS -> current.copy(totalReps = value)
            ProgressionField.TARGET_RPE -> current.copy(targetRpe = value)
            ProgressionField.RPE_TOLERANCE -> current.copy(rpeTolerance = value)
            ProgressionField.STALL_THRESHOLD -> current.copy(stallThreshold = value)
            ProgressionField.BACKOFF_PERCENT -> current.copy(backoffPercent = value)
            ProgressionField.SUCCESS_THRESHOLD -> current.copy(successThreshold = value)
        }
        _uiState.value = _uiState.value.copy(
            progressionEditor = updated.copy(errors = updated.errors - field)
        )
    }

    fun saveProgressionEditor() {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        val draft = _uiState.value.progressionEditor ?: return
        val item = _uiState.value.exercises.getOrNull(draft.exerciseIndex) ?: return
        val parsed = parseProgressionConfig(draft)
        val config = parsed.config
        if (config == null) {
            _uiState.value = _uiState.value.copy(
                progressionEditor = draft.copy(errors = parsed.errors)
            )
            return
        }

        val validationPaths = ProgressionConfigValidator.validationErrors(
            target = item.planExercise.toProgressionTarget(),
            config = config
        )
        if (validationPaths.isNotEmpty()) {
            val fieldErrors = parsed.errors + validationPaths.mapNotNull { path ->
                progressionFieldForValidationPath(path)?.let { it to path }
            }.toMap()
            _uiState.value = _uiState.value.copy(
                progressionEditor = draft.copy(errors = fieldErrors),
                error = if (fieldErrors.isEmpty()) {
                    strings.get(UxR.string.plan_progression_incomplete, strings.exerciseName(item.exercise))
                } else {
                    _uiState.value.error
                }
            )
            return
        }

        updateExercise(draft.exerciseIndex) { exercise ->
            exercise.copy(progressionConfig = config)
        }
        _uiState.value = _uiState.value.copy(progressionEditor = null)
    }

    private fun updateExercise(index: Int, transform: (PlanExercise) -> PlanExercise) {
        val current = _uiState.value.exercises.toMutableList()
        if (index in current.indices) {
            val item = current[index]
            current[index] = item.copy(planExercise = transform(item.planExercise))
            setExercises(current)
        }
    }

    private fun updateTargetInput(
        index: Int,
        field: PlanExerciseNumericField,
        value: String,
        transform: (PlanExerciseUi) -> PlanExerciseUi
    ) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved || index !in current.exercises.indices) return
        val exercises = current.exercises.toMutableList()
        val item = exercises[index]
        if (item.cardio == null && item.planExercise.setTargets.isNotEmpty()) return
        val updated = transform(
            when (field) {
                PlanExerciseNumericField.SETS -> item.copy(
                    targetSetsInput = value,
                    cardio = item.cardio?.copy(isEdited = true)
                )
                PlanExerciseNumericField.REPS -> item.copy(targetRepsInput = value)
                PlanExerciseNumericField.WEIGHT -> item.copy(
                    targetWeightInput = value,
                    targetWeightInputDirty = true
                )
            }
        )
        exercises[index] = updated
        _uiState.value = current.copy(
            exercises = exercises,
            hasUnsavedChanges = true,
            targetInputErrors = current.targetInputErrors
                .mapValues { (errorIndex, fields) ->
                    if (errorIndex == index) fields - field else fields
                }
                .filterValues { it.isNotEmpty() }
        )
    }

    /** Switches the target of a cardio exercise on, with a suggestion if it has none, or off. */
    fun setCardioHasTarget(index: Int, hasTarget: Boolean) = updateCardio(index) { item, cardio ->
        val profile = CardioProfile.forExercise(item.exercise.name)
        val draft = if (hasTarget && cardio.draft == CardioDraft()) {
            strings.cardioDraft(CardioPlan.defaultBlock(profile), profile, cardio.unitSystem)
        } else {
            cardio.draft
        }
        cardio.copy(hasTarget = hasTarget, draft = draft)
    }

    /** A way to train that is chosen for the first time starts with its suggestion. */
    fun updateCardioDraft(index: Int, draft: CardioDraft) = updateCardio(index) { _, cardio ->
        val changesMode = draft.isInterval != cardio.draft.isInterval
        cardio.copy(
            draft = when {
                changesMode && draft.isInterval && draft.rounds.isBlank() && draft.work.isBlank() && draft.rest.isBlank() ->
                    CardioPlan.DEFAULT_INTERVALS.let {
                        draft.copy(
                            rounds = it.rounds.toString(),
                            work = CardioTime.format(it.workSeconds ?: 0),
                            rest = CardioTime.format(it.restSeconds ?: 0)
                        )
                    }
                changesMode && !draft.isInterval && draft.time.isBlank() && draft.distance.isBlank() ->
                    draft.copy(time = CardioTime.format(CardioPlan.DEFAULT_STEADY.durationSeconds ?: 0))
                else -> draft
            }
        )
    }

    private fun updateCardio(index: Int, transform: (PlanExerciseUi, CardioTargetUi) -> CardioTargetUi) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved) return
        val item = current.exercises.getOrNull(index) ?: return
        val cardio = item.cardio ?: return
        val updated = transform(item, cardio)
        if (updated == cardio) return
        _uiState.value = current.copy(
            exercises = current.exercises.mapIndexed { i, other ->
                if (i == index) item.copy(cardio = updated.copy(isEdited = true, problem = null)) else other
            },
            hasUnsavedChanges = true
        )
    }

    /**
     * Sets the rest time for all work sets of one exercise. `null` returns it to the global
     * setting; any other value must be one of [com.thrym.shared.plans.PlanRestTime.OPTIONS].
     */
    fun updateRestSeconds(index: Int, seconds: Int?) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved) return
        if (!com.thrym.shared.plans.PlanRestTime.isValidOrDefault(seconds)) return
        val row = current.exercises.getOrNull(index) ?: return
        if (row.planExercise.restSeconds == seconds) return
        updateExercise(index) { it.copy(restSeconds = seconds) }
    }

    /** Keeps the exercise a percentage was just pointed to, so that its name can be shown. */
    fun rememberReference(exercise: Exercise) {
        _uiState.value = _uiState.value.copy(
            referenceExercises = _uiState.value.referenceExercises + (exercise.id to exercise)
        )
    }

    /** Opens the form for the individual sets. It lives here, so that turning the device keeps every entry. */
    fun openSetTargets(index: Int) {
        val current = _uiState.value
        if (current.isSaving || current.isSaved) return
        val row = current.exercises.getOrNull(index)?.takeIf { it.cardio == null } ?: return
        _uiState.value = current.copy(
            setTargetsEditor = SetTargetsEditorUi(index, row.setTargetsDraft(strings.locale), row.targetWeightInputUnit)
        )
    }

    fun updateSetTargetsDraft(change: (SetTargetsDraft) -> SetTargetsDraft) =
        updateSetTargetsEditor { it.copy(draft = change(it.draft), problem = null) }

    /** Another week is no change to the sets, so a problem stays named. */
    fun selectSetTargetsWeek(week: Int) = updateSetTargetsEditor { it.copy(draft = it.draft.copy(selectedWeek = week)) }

    fun dismissSetTargets() {
        _uiState.value = _uiState.value.copy(setTargetsEditor = null)
    }

    /** Takes the sets over into the plan draft, or names the first problem and shows its week. */
    fun applySetTargets() {
        val editor = _uiState.value.setTargetsEditor ?: return
        val row = _uiState.value.exercises.getOrNull(editor.exerciseIndex) ?: return
        when (val result = editor.draft.toTargets(row.exercise.id, editor.unitSystem)) {
            is SetTargetsResult.Valid -> {
                updateSetTargets(editor.exerciseIndex, result.sets)
                dismissSetTargets()
            }
            is SetTargetsResult.Invalid -> updateSetTargetsEditor {
                val week = result.week?.takeIf { _ -> it.draft.weekCount > 1 } ?: it.draft.selectedWeek
                it.copy(draft = it.draft.copy(selectedWeek = week), problem = result)
            }
        }
    }

    private fun updateSetTargetsEditor(change: (SetTargetsEditorUi) -> SetTargetsEditorUi) {
        val current = _uiState.value
        _uiState.value = current.copy(setTargetsEditor = change(current.setTargetsEditor ?: return))
    }

    fun updateSetTargets(index: Int, targets: List<com.thrym.shared.plans.PlannedSet>) {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return
        if (!com.thrym.shared.plans.PlannedSets.valid(targets)) return
        val current = _uiState.value
        val row = current.exercises.getOrNull(index)?.takeIf { it.cardio == null } ?: return
        val allowsAssistance = row.exercise.tracksAddedLoad || row.planExercise.targetWeightKg < 0.0 ||
            row.planExercise.setTargets.any { it.weightKg < 0.0 }
        if (!allowsAssistance && targets.any { it.weightKg < 0.0 }) return
        val first = PlannedSets.forWeek(targets, week = 1).firstOrNull { it.isWorkSet }
        val keepsScheme = if (targets.isEmpty()) {
            !ProgressionSchemes.isTrainingMax(row.planExercise.progressionConfig.scheme.name)
        } else {
            ProgressionSchemes.isTrainingMax(row.planExercise.progressionConfig.scheme.name) &&
                row.exercise.hasExternalLoad && PlannedSets.usesOwnTrainingMax(targets)
        }
        val plan = row.planExercise.copy(
            setTargets = targets,
            targetSets = if (targets.isEmpty()) row.planExercise.targetSets else PlannedSets.planSetCount(targets),
            targetReps = first?.reps ?: row.planExercise.targetReps,
            targetWeightKg = first?.weightKg ?: row.planExercise.targetWeightKg,
            progressionConfig = if (keepsScheme) row.planExercise.progressionConfig else ProgressionConfig.Manual()
        )
        setExercises(current.exercises.mapIndexed { i, item ->
            if (i == index) createPlanExerciseUi(plan, row.exercise, current.unitSystem) else item
        })
    }

    fun savePlan() {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return

        val name = _uiState.value.planName.trim()
        if (name.isBlank()) {
            _uiState.value = _uiState.value.copy(error = strings.get(UxR.string.plan_name_required))
            return
        }

        val normalizedExercises = normalizeExercises(_uiState.value.exercises)
        if (normalizedExercises.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                error = strings.get(UxR.string.plan_exercise_required)
            )
            return
        }

        val parsedExercises = parseTargetInputs(normalizedExercises)
        if (parsedExercises.errors.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(
                targetInputErrors = parsedExercises.errors,
                error = strings.get(UxR.string.plan_targets_fix_required)
            )
            return
        }
        val unreadable = parsedExercises.exercises.firstOrNull { it.cardio?.problem != null }
        if (unreadable != null) {
            _uiState.value = _uiState.value.copy(
                exercises = parsedExercises.exercises,
                error = strings.get(UxR.string.cardio_target_check, strings.exerciseName(unreadable.exercise))
            )
            return
        }

        val exercisesWithTargets = parsedExercises.exercises
        val invalidExercise = exercisesWithTargets.firstOrNull { item ->
            ProgressionConfigValidator.validationErrors(
                target = item.planExercise.toProgressionTarget(),
                config = item.planExercise.progressionConfig
            ).isNotEmpty()
        }
        if (invalidExercise != null) {
            _uiState.value = _uiState.value.copy(
                error = strings.get(UxR.string.plan_progression_incomplete, strings.exerciseName(invalidExercise.exercise))
            )
            return
        }

        _uiState.value = _uiState.value.copy(isSaving = true)
        viewModelScope.launch {
            try {
                val exercises = exercisesWithTargets.map { it.planExercise }
                val plan = TrainingPlan(
                    id = planId,
                    name = name,
                    exercises = exercises,
                    category = _uiState.value.category
                )
                planRepository.savePlan(plan)
                val cleanExercises = exercisesWithTargets.map { item ->
                    if (item.cardio != null) createPlanExerciseUi(item.planExercise, item.exercise, _uiState.value.unitSystem)
                    else item.copy(
                        targetWeightInput = targetWeightInputFor(
                            item.planExercise,
                            _uiState.value.unitSystem
                        ),
                        targetWeightInputUnit = _uiState.value.unitSystem,
                        targetWeightInputDirty = false
                    )
                }
                _uiState.value = _uiState.value.copy(
                    exercises = cleanExercises,
                    isSaved = true,
                    isSaving = false,
                    hasUnsavedChanges = false,
                    targetInputErrors = emptyMap()
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    error = strings.get(UxR.string.plan_save_failed, e.toUserDetail(strings)),
                    isSaving = false
                )
            }
        }
    }

    private fun setExercises(exercises: List<PlanExerciseUi>) {
        _uiState.value = _uiState.value.copy(
            exercises = normalizeExercises(exercises),
            hasUnsavedChanges = true,
            targetInputErrors = emptyMap()
        )
    }

    private fun normalizeExercises(exercises: List<PlanExerciseUi>): List<PlanExerciseUi> {
        if (exercises.isEmpty()) return emptyList()

        val reindexed = exercises
            .mapIndexed { index, item ->
                item.copy(planExercise = item.planExercise.copy(orderIndex = index))
            }
            .toMutableList()

        // Collapse singleton runs and split reused non-contiguous IDs into independent runs.
        var cursor = 0
        while (cursor < reindexed.size) {
            val runGroupId = reindexed[cursor].planExercise.supersetGroupId
            if (runGroupId == null) {
                cursor++
                continue
            }
            var endExclusive = cursor + 1
            while (
                endExclusive < reindexed.size &&
                reindexed[endExclusive].planExercise.supersetGroupId == runGroupId
            ) {
                endExclusive++
            }
            if (endExclusive - cursor < 2) {
                for (index in cursor until endExclusive) {
                    val item = reindexed[index]
                    reindexed[index] = item.copy(
                        planExercise = item.planExercise.copy(supersetGroupId = null)
                    )
                }
            }
            cursor = endExclusive
        }

        // Reassign visible runs to compact IDs (S1..Sn).
        var nextGroupId = 1
        cursor = 0
        while (cursor < reindexed.size) {
            val runGroupId = reindexed[cursor].planExercise.supersetGroupId
            if (runGroupId == null) {
                cursor++
                continue
            }
            var endExclusive = cursor + 1
            while (
                endExclusive < reindexed.size &&
                reindexed[endExclusive].planExercise.supersetGroupId == runGroupId
            ) {
                endExclusive++
            }
            val normalizedGroupId = nextGroupId++
            for (index in cursor until endExclusive) {
                val item = reindexed[index]
                reindexed[index] = item.copy(
                    planExercise = item.planExercise.copy(supersetGroupId = normalizedGroupId)
                )
            }
            cursor = endExclusive
        }

        return reindexed
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun onPickerError(message: String) {
        _uiState.value = _uiState.value.copy(error = message)
    }

    private fun draftFor(
        exerciseIndex: Int,
        planExercise: PlanExercise,
        unitSystem: UnitSystem
    ): ProgressionEditorUi {
        val config = planExercise.progressionConfig
        if (config is ProgressionConfig.Manual) {
            return manualDraft(exerciseIndex, unitSystem)
        }
        if (config is ProgressionConfig.Invalid) {
            return if (config.scheme == ProgressionScheme.MANUAL) {
                manualDraft(exerciseIndex, unitSystem)
            } else {
                defaultActiveDraft(exerciseIndex, planExercise, unitSystem, config.scheme)
            }
        }

        val step = when (config) {
            is ProgressionConfig.Linear -> config.step
            is ProgressionConfig.DoubleProgression -> config.step
            is ProgressionConfig.TotalReps -> config.step
            is ProgressionConfig.RpeRir -> config.step
            is ProgressionConfig.TrainingMax -> config.step
            is ProgressionConfig.Invalid,
            is ProgressionConfig.Manual -> error("Handled above")
        }
        val failurePolicy = when (config) {
            is ProgressionConfig.Linear -> config.failurePolicy
            is ProgressionConfig.DoubleProgression -> config.failurePolicy
            is ProgressionConfig.TotalReps -> config.failurePolicy
            is ProgressionConfig.RpeRir -> config.failurePolicy
            is ProgressionConfig.TrainingMax -> config.failurePolicy
            is ProgressionConfig.Invalid,
            is ProgressionConfig.Manual -> error("Handled above")
        }
        val base = defaultActiveDraft(
            exerciseIndex = exerciseIndex,
            planExercise = planExercise,
            unitSystem = unitSystem,
            scheme = config.scheme
        )
        return base.copy(
            step = editableWeight(WeightFormatting.convertToDisplay(step.kilograms, unitSystem), unitSystem),
            minReps = if (config is ProgressionConfig.DoubleProgression) {
                config.minReps.toString()
            } else {
                base.minReps
            },
            maxReps = if (config is ProgressionConfig.DoubleProgression) {
                config.maxReps.toString()
            } else {
                base.maxReps
            },
            totalReps = if (config is ProgressionConfig.TotalReps) {
                config.targetTotalReps.toString()
            } else {
                base.totalReps
            },
            targetRpe = if (config is ProgressionConfig.RpeRir) {
                editableNumber(config.targetRpe, 2)
            } else {
                base.targetRpe
            },
            rpeTolerance = if (config is ProgressionConfig.RpeRir) {
                editableNumber(config.tolerance, 2)
            } else {
                base.rpeTolerance
            },
            successThreshold = if (config is ProgressionConfig.Linear) config.successThreshold.toString() else "1",
            stallThreshold = failurePolicy.stallThreshold.toString(),
            backoffPercent = editableNumber(failurePolicy.backoffPercent, 1),
            originalStep = step,
            stepWasEdited = false
        )
    }

    private fun manualDraft(
        exerciseIndex: Int,
        unitSystem: UnitSystem
    ) = ProgressionEditorUi(
        exerciseIndex = exerciseIndex,
        scheme = ProgressionScheme.MANUAL,
        step = "",
        minReps = "",
        maxReps = "",
        totalReps = "",
        targetRpe = "",
        rpeTolerance = "",
        stallThreshold = "",
        backoffPercent = "",
        unitSystem = unitSystem
    )

    private fun defaultActiveDraft(
        exerciseIndex: Int,
        planExercise: PlanExercise,
        unitSystem: UnitSystem,
        scheme: ProgressionScheme
    ) = ProgressionEditorUi(
        exerciseIndex = exerciseIndex,
        scheme = scheme,
        step = if (unitSystem == UnitSystem.IMPERIAL) "5" else editableNumber(2.5, 1),
        minReps = planExercise.targetReps.toString(),
        maxReps = (planExercise.targetReps + 2).toString(),
        totalReps = planExercise.targetSets.toLong().times(planExercise.targetReps).toString(),
        targetRpe = "8",
        rpeTolerance = editableNumber(0.5, 2),
        stallThreshold = "2",
        backoffPercent = "10",
        unitSystem = unitSystem,
        originalStep = null,
        stepWasEdited = true
    )

    private fun parseProgressionConfig(draft: ProgressionEditorUi): ParsedProgressionConfig {
        if (draft.scheme == ProgressionScheme.MANUAL) {
            return ParsedProgressionConfig(ProgressionConfig.Manual(), emptyMap())
        }

        val errors = linkedMapOf<ProgressionField, String>()
        val step = if (!draft.stepWasEdited && draft.originalStep != null) {
            draft.originalStep
        } else {
            parseDecimal(draft.step)?.takeIf { it.isFinite() }?.let { originalValue ->
                WeightStep(
                    originalValue = originalValue,
                    originalUnit = draft.unitSystem,
                    kilograms = WeightFormatting.convertToKg(originalValue, draft.unitSystem)
                )
            } ?: run {
                errors[ProgressionField.STEP] = "config.step.originalValue"
                null
            }
        }
        val stallThreshold = parseInteger(draft.stallThreshold) ?: run {
            errors[ProgressionField.STALL_THRESHOLD] = "config.failurePolicy.stallThreshold"
            null
        }
        val backoffPercent = parseDecimal(draft.backoffPercent)?.takeIf { it.isFinite() } ?: run {
            errors[ProgressionField.BACKOFF_PERCENT] = "config.failurePolicy.backoffPercent"
            null
        }

        val successThreshold = if (draft.scheme == ProgressionScheme.LINEAR) {
            parseInteger(draft.successThreshold)?.takeIf { it in 1..6 } ?: run {
                errors[ProgressionField.SUCCESS_THRESHOLD] = "config.successThreshold"
                null
            }
        } else 1
        var minReps: Int? = null
        var maxReps: Int? = null
        var totalReps: Long? = null
        var targetRpe: Double? = null
        var tolerance: Double? = null
        when (draft.scheme) {
            ProgressionScheme.MANUAL,
            ProgressionScheme.LINEAR,
            ProgressionScheme.TM_CYCLE,
            ProgressionScheme.TM_AMRAP -> Unit
            ProgressionScheme.DOUBLE -> {
                minReps = parseInteger(draft.minReps) ?: run {
                    errors[ProgressionField.MIN_REPS] = "config.minReps"
                    null
                }
                maxReps = parseInteger(draft.maxReps) ?: run {
                    errors[ProgressionField.MAX_REPS] = "config.maxReps"
                    null
                }
            }
            ProgressionScheme.TOTAL_REPS -> {
                totalReps = parseLongInteger(draft.totalReps) ?: run {
                    errors[ProgressionField.TOTAL_REPS] = "config.targetTotalReps"
                    null
                }
            }
            ProgressionScheme.RPE_RIR -> {
                targetRpe = parseDecimal(draft.targetRpe)?.takeIf { it.isFinite() } ?: run {
                    errors[ProgressionField.TARGET_RPE] = "config.targetRpe"
                    null
                }
                tolerance = parseDecimal(draft.rpeTolerance)?.takeIf { it.isFinite() } ?: run {
                    errors[ProgressionField.RPE_TOLERANCE] = "config.tolerance"
                    null
                }
            }
        }

        if (errors.isNotEmpty()) {
            return ParsedProgressionConfig(null, errors)
        }

        val validStep = requireNotNull(step)
        val failurePolicy = FailurePolicy(
            stallThreshold = requireNotNull(stallThreshold),
            backoffPercent = requireNotNull(backoffPercent)
        )
        val config = when (draft.scheme) {
            ProgressionScheme.MANUAL -> ProgressionConfig.Manual()
            ProgressionScheme.LINEAR -> ProgressionConfig.Linear(validStep, failurePolicy, successThreshold = requireNotNull(successThreshold))
            ProgressionScheme.DOUBLE -> ProgressionConfig.DoubleProgression(
                minReps = requireNotNull(minReps),
                maxReps = requireNotNull(maxReps),
                step = validStep,
                failurePolicy = failurePolicy
            )
            ProgressionScheme.TOTAL_REPS -> ProgressionConfig.TotalReps(
                targetTotalReps = requireNotNull(totalReps),
                step = validStep,
                failurePolicy = failurePolicy
            )
            ProgressionScheme.RPE_RIR -> ProgressionConfig.RpeRir(
                targetRpe = requireNotNull(targetRpe),
                tolerance = requireNotNull(tolerance),
                step = validStep,
                failurePolicy = failurePolicy
            )
            ProgressionScheme.TM_CYCLE,
            ProgressionScheme.TM_AMRAP -> ProgressionConfig.TrainingMax(draft.scheme, validStep, failurePolicy)
        }
        return ParsedProgressionConfig(config, errors)
    }

    private fun parseInteger(value: String): Int? {
        val parsed = parseDecimal(value) ?: return null
        if (!parsed.isFinite() || parsed % 1.0 != 0.0 || parsed !in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) {
            return null
        }
        return parsed.toInt()
    }

    private fun parseLongInteger(value: String): Long? {
        val parsed = parseDecimal(value) ?: return null
        if (!parsed.isFinite() || parsed % 1.0 != 0.0 || parsed !in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
            return null
        }
        return parsed.toLong()
    }

    private fun parsePositiveInt(value: String): Int? =
        parseInteger(value)?.takeIf { it > 0 }

    /** The weight to store for [entered], the number typed in the unit of this row. */
    private fun PlanExerciseUi.targetWeightKgFor(entered: Double): Double =
        SetLoad.signedWeightKg(WeightFormatting.convertToKg(entered, targetWeightInputUnit), targetWeightIsAssistance)

    private fun parseNonNegativeDecimal(value: String): Double? =
        parseDecimal(value)?.takeIf { it.isFinite() && it >= 0.0 }

    private fun parseTargetInputs(
        exercises: List<PlanExerciseUi>
    ): ParsedTargetInputs {
        val errors = linkedMapOf<Int, Set<PlanExerciseNumericField>>()
        val parsed = exercises.mapIndexed { index, item ->
            if (item.cardio != null) {
                val blocks = item.parsedSets()
                if (blocks == null) errors[index] = setOf(PlanExerciseNumericField.SETS)
                return@mapIndexed if (blocks == null) item else item.withCardioTarget(item.cardio, blocks)
            }
            // Individual sets carry the target themselves.
            if (item.planExercise.setTargets.isNotEmpty()) return@mapIndexed item
            val sets = parsePositiveTargetInt(item.targetSetsInput)
            val reps = parsePositiveTargetInt(item.targetRepsInput)
            val weight = if (!item.targetWeightInputDirty) {
                // The prefill is rounded for display. Reading it back would change an untouched target.
                item.planExercise.targetWeightKg
            } else if (item.targetWeightInput.isBlank()) {
                0.0
            } else {
                parseNonNegativeDecimal(item.targetWeightInput)?.let { item.targetWeightKgFor(it) }
            }

            val invalidFields = buildSet {
                if (sets == null) add(PlanExerciseNumericField.SETS)
                if (reps == null) add(PlanExerciseNumericField.REPS)
                if (weight == null || !SetLoad.isValidWeightKg(weight)) {
                    add(PlanExerciseNumericField.WEIGHT)
                }
            }
            if (invalidFields.isNotEmpty()) {
                errors[index] = invalidFields
            }

            item.copy(
                planExercise = item.planExercise.copy(
                    targetSets = sets ?: item.planExercise.targetSets,
                    targetReps = reps ?: item.planExercise.targetReps,
                    targetWeightKg = weight ?: item.planExercise.targetWeightKg
                )
            )
        }
        return ParsedTargetInputs(parsed, errors)
    }

    /** The target as it is saved: an untouched one exactly as stored, otherwise the same for all [blocks]. */
    private fun PlanExerciseUi.withCardioTarget(cardio: CardioTargetUi, blocks: Int): PlanExerciseUi {
        if (!cardio.isEdited) return this
        val reading = if (cardio.hasTarget) {
            CardioInput.read(
                cardio.draft, CardioProfile.forExercise(exercise.name), cardio.unitSystem.toSharedUnit(), cardio.stored
            )
        } else {
            CardioReading()
        }
        if (reading.problem != null) return copy(cardio = cardio.copy(problem = reading))
        return copy(
            planExercise = planExercise.copy(
                targetSets = blocks,
                setTargets = CardioPlan.setTargets(CardioPlanTarget(blocks, reading.block))
            )
        )
    }

    private fun PlanExerciseUi.parsedSets(): Int? =
        parsePositiveTargetInt(targetSetsInput)?.takeIf { cardio == null || it <= CardioPlan.MAX_BLOCKS }

    private fun parsePositiveTargetInt(value: String): Int? {
        val normalized = value.trim()
        if (normalized.contains('.') || normalized.contains(',')) return null
        return parsePositiveInt(normalized)
    }

    private fun createPlanExerciseUi(
        planExercise: PlanExercise,
        exercise: Exercise,
        unitSystem: UnitSystem
    ): PlanExerciseUi = if (exercise.category.isCardio) {
        createCardioExerciseUi(planExercise, exercise, unitSystem)
    } else {
        createStrengthExerciseUi(
            // The exercise used to be cardio: its blocks say nothing about repetitions.
            if (planExercise.setTargets.none { it.cardio != null }) planExercise
            else planExercise.copy(setTargets = emptyList(), targetSets = DEFAULT_SETS, targetReps = DEFAULT_REPS),
            exercise,
            unitSystem
        )
    }

    private fun createCardioExerciseUi(
        planExercise: PlanExercise,
        exercise: Exercise,
        unitSystem: UnitSystem
    ): PlanExerciseUi {
        val setTargets = CardioPlan.fittingSetTargets(isCardio = true, planExercise.setTargets)
        val target = CardioPlan.read(planExercise.targetSets, setTargets)
        return PlanExerciseUi(
            planExercise = planExercise.copy(
                targetSets = target.blockCount,
                targetReps = CardioPlan.PLACEHOLDER_REPS,
                targetWeightKg = 0.0,
                setTargets = setTargets,
                progressionConfig = ProgressionConfig.Manual()
            ),
            exercise = exercise,
            targetSetsInput = target.blockCount.toString(),
            targetWeightInputUnit = unitSystem,
            cardio = CardioTargetUi(
                hasTarget = target.block != null,
                draft = target.block?.let { strings.cardioDraft(it, CardioProfile.forExercise(exercise.name), unitSystem) } ?: CardioDraft(),
                unitSystem = unitSystem,
                stored = target.block,
                isMixed = setTargets.hasDifferentBlocks
            )
        )
    }

    private fun createStrengthExerciseUi(
        planExercise: PlanExercise,
        exercise: Exercise,
        unitSystem: UnitSystem
    ): PlanExerciseUi = PlanExerciseUi(
        planExercise = planExercise,
        exercise = exercise,
        targetSetsInput = planExercise.targetSets.takeIf { it > 0 }?.toString() ?: "",
        targetRepsInput = planExercise.targetReps.takeIf { it > 0 }?.toString() ?: "",
        targetWeightInput = targetWeightInputFor(planExercise, unitSystem),
        targetWeightInputUnit = unitSystem,
        targetWeightInputDirty = false
    )

    private fun targetWeightInputFor(planExercise: PlanExercise, unitSystem: UnitSystem): String =
        if (planExercise.targetWeightKg == 0.0) {
            ""
        } else if (planExercise.targetWeightKg.isFinite()) {
            editableWeight(
                WeightFormatting.convertToDisplay(SetLoad.enteredKg(planExercise.targetWeightKg), unitSystem),
                unitSystem
            )
        } else {
            planExercise.targetWeightKg.toString()
        }

    /**
     * Prefill text for a weight field: rounded like every other weight ("220.5" lb, not
     * "220.46226218") with the UI decimal separator, so an unchanged value reads back the same.
     */
    private fun editableWeight(displayValue: Double, unitSystem: UnitSystem): String =
        editableNumber(displayValue, WeightFormatting.weightDecimals(displayValue, unitSystem))

    private fun editableNumber(value: Double, maxFractionDigits: Int): String =
        WeightFormatting.formatInputNumber(value, maxFractionDigits, strings.locale)

    private fun PlanExercise.toProgressionTarget() = ProgressionTarget(
        sets = targetSets,
        reps = targetReps,
        weightKg = targetWeightKg
    )

    private data class ParsedProgressionConfig(
        val config: ProgressionConfig?,
        val errors: Map<ProgressionField, String>
    )

    private data class ParsedTargetInputs(
        val exercises: List<PlanExerciseUi>,
        val errors: Map<Int, Set<PlanExerciseNumericField>>
    )

    private companion object {
        const val DEFAULT_SETS = 3
        const val DEFAULT_REPS = 10
        const val DRAFT_KEY = "planEditorDraft"
    }
}
