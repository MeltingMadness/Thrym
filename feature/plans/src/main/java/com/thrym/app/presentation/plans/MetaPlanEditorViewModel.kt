package com.thrym.app.presentation.plans

import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.feature.plans.R as UxR
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.thrym.app.domain.util.catchAndLog
import com.thrym.shared.backup.PlanCategory
import com.thrym.shared.plans.PlanCategories

data class MetaPlanEditorUiState(
    val metaPlanId: Long? = null,
    val name: String = "",
    val category: String? = null,
    /** The categories the meta plans have so far, for the choice. */
    val categories: List<String> = emptyList(),
    val availablePlans: List<TrainingPlan> = emptyList(),
    val selectedPlanIds: List<Long> = emptyList(),
    val isLoading: Boolean = true,
    val isSaved: Boolean = false,
    val error: String? = null,
    val isSaving: Boolean = false,
    val hasUnsavedChanges: Boolean = false
)

class MetaPlanEditorViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val trainingPlanRepository: TrainingPlanRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    private val strings: UiStrings
) : ViewModel() {

    private val _uiState = MutableStateFlow(MetaPlanEditorUiState())
    val uiState: StateFlow<MetaPlanEditorUiState> = _uiState

    private var initializedForMetaPlanId: Long? = null

    private val draftJob: Job

    init {
        restoreDraft()
        draftJob = keepDraft()
        observeAvailablePlans()
        observeCategories()
    }

    /** Input the end of the process interrupted. [initialize] then must not load over it. */
    private fun restoreDraft() {
        val draft = savedStateHandle.readEditorDraft<MetaPlanEditorDraft>(DRAFT_KEY) ?: return
        initializedForMetaPlanId = draft.metaPlanId
        _uiState.update {
            it.copy(
                metaPlanId = draft.metaPlanId,
                name = draft.name,
                category = draft.category,
                selectedPlanIds = draft.selectedPlanIds,
                hasUnsavedChanges = true
            )
        }
    }

    private fun keepDraft(): Job = viewModelScope.launch {
        _uiState.map { it.toDraft() }
            .distinctUntilChanged()
            .collect { savedStateHandle.writeEditorDraft(DRAFT_KEY, it) }
    }

    /** The user leaves without saving: nothing may bring the input back. */
    fun discardChanges() {
        draftJob.cancel()
        savedStateHandle.remove<ByteArray>(DRAFT_KEY)
    }

    fun initialize(metaPlanId: Long?) {
        if (initializedForMetaPlanId == metaPlanId) return
        initializedForMetaPlanId = metaPlanId

        if (metaPlanId == null || metaPlanId <= 0L) {
            _uiState.update {
                it.copy(
                    metaPlanId = null,
                    name = "",
                    category = null,
                    selectedPlanIds = emptyList(),
                    isLoading = false,
                    isSaved = false,
                    isSaving = false,
                    hasUnsavedChanges = false,
                    error = null
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                metaPlanId = metaPlanId,
                isLoading = true,
                isSaved = false,
                isSaving = false,
                hasUnsavedChanges = false,
                error = null
            )
        }
        viewModelScope.launch {
            try {
                val metaPlan = metaTrainingPlanRepository.getMetaPlanById(metaPlanId)
                if (metaPlan == null) {
                    _uiState.update {
                        it.copy(
                            metaPlanId = null,
                            isLoading = false,
                            error = strings.get(UxR.string.meta_plan_load_failed)
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        metaPlanId = metaPlan.id,
                        name = metaPlan.name,
                        category = metaPlan.category,
                        selectedPlanIds = metaPlan.items.sortedBy { item -> item.orderIndex }
                            .map { item -> item.trainingPlanId },
                        isLoading = false,
                        isSaved = false,
                        isSaving = false,
                        hasUnsavedChanges = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = strings.get(UxR.string.meta_plan_load_failed_detail, e.toUserDetail(strings))
                    )
                }
            }
        }
    }

    private fun observeCategories() {
        viewModelScope.launch {
            metaTrainingPlanRepository.getAllMetaPlans()
                .map { metaPlans -> PlanCategories.names(metaPlans.map { it.category }) }
                .distinctUntilChanged()
                // Only the list of suggestions is missing then; a new name can still be typed.
                .catchAndLog("MetaPlanEditorVM")
                .collect { categories -> _uiState.update { it.copy(categories = categories) } }
        }
    }

    private fun observeAvailablePlans() {
        viewModelScope.launch {
            trainingPlanRepository.getAllPlans()
                .catch { error ->
                    _uiState.update { current ->
                        current.copy(
                            isLoading = false,
                            error = strings.get(UxR.string.meta_plan_children_load_failed, error.toUserDetail(strings))
                        )
                    }
                }
                .collect { plans ->
                    _uiState.update { current ->
                        val availableIds = plans.map { it.id }.toSet()
                        current.copy(
                            availablePlans = plans,
                            selectedPlanIds = current.selectedPlanIds
                                .filter { it in availableIds },
                            isLoading = false
                        )
                    }
                }
        }
    }

    /** [category] as chosen or typed; a name the meta plans already have keeps their spelling. */
    fun updateCategory(category: String?) {
        if (!PlanCategory.isValid(PlanCategory.normalized(category))) return
        _uiState.update { current ->
            val resolved = PlanCategories.resolve(category, current.categories)
            if (current.isSaving || current.isSaved || current.category == resolved) current
            else current.copy(category = resolved, hasUnsavedChanges = true)
        }
    }

    fun updateName(name: String) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved || current.name == name) current else current.copy(
                name = name,
                hasUnsavedChanges = true
            )
        }
    }

    /** Adds one rotation entry.  The same plan may occur more than once. */
    fun addPlan(planId: Long) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved) return@update current
            current.copy(
                selectedPlanIds = current.selectedPlanIds + planId,
                hasUnsavedChanges = true
            )
        }
    }

    /**
     * Keeps the old toggle API for callers that use it as a checkbox action.
     * Removing a selected plan removes one occurrence only, so duplicate
     * rotation entries remain independently addressable.
     */
    fun togglePlan(planId: Long) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved) return@update current
            val selectedIndex = current.selectedPlanIds.indexOf(planId)
            val updated = if (selectedIndex >= 0) {
                current.selectedPlanIds.toMutableList().also { it.removeAt(selectedIndex) }
            } else {
                current.selectedPlanIds + planId
            }
            current.copy(
                selectedPlanIds = updated,
                hasUnsavedChanges = current.hasUnsavedChanges || updated != current.selectedPlanIds
            )
        }
    }

    fun moveSelectedPlanUp(index: Int) {
        if (index <= 0) return
        _uiState.update { current ->
            if (current.isSaving || current.isSaved) return@update current
            if (index !in current.selectedPlanIds.indices) return@update current
            val mutable = current.selectedPlanIds.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index - 1, item)
            current.copy(
                selectedPlanIds = mutable,
                hasUnsavedChanges = current.hasUnsavedChanges || mutable != current.selectedPlanIds
            )
        }
    }

    fun moveSelectedPlanDown(index: Int) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved) return@update current
            if (index < 0 || index >= current.selectedPlanIds.lastIndex) return@update current
            val mutable = current.selectedPlanIds.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index + 1, item)
            current.copy(
                selectedPlanIds = mutable,
                hasUnsavedChanges = current.hasUnsavedChanges || mutable != current.selectedPlanIds
            )
        }
    }

    fun removeSelectedPlanAt(index: Int) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved || index !in current.selectedPlanIds.indices) {
                return@update current
            }
            current.copy(
                selectedPlanIds = current.selectedPlanIds.toMutableList().also { it.removeAt(index) },
                hasUnsavedChanges = true
            )
        }
    }

    /** Removes the first occurrence for compatibility with older callers. */
    fun removeSelectedPlan(planId: Long) {
        _uiState.update { current ->
            if (current.isSaving || current.isSaved) return@update current
            val selectedIndex = current.selectedPlanIds.indexOf(planId)
            if (selectedIndex < 0) return@update current
            val updated = current.selectedPlanIds.toMutableList().also { it.removeAt(selectedIndex) }
            current.copy(
                selectedPlanIds = updated,
                hasUnsavedChanges = true
            )
        }
    }

    fun saveMetaPlan() {
        if (_uiState.value.isSaving || _uiState.value.isSaved) return

        val name = _uiState.value.name.trim()
        val selectedPlans = _uiState.value.selectedPlanIds

        if (name.isBlank()) {
            _uiState.update { it.copy(error = strings.get(UxR.string.meta_plan_name_required)) }
            return
        }
        if (selectedPlans.isEmpty()) {
            _uiState.update { it.copy(error = strings.get(UxR.string.meta_plan_children_required)) }
            return
        }

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val metaPlan = MetaTrainingPlan(
                    id = _uiState.value.metaPlanId ?: 0L,
                    name = name,
                    category = _uiState.value.category,
                    items = selectedPlans.mapIndexed { index, trainingPlanId ->
                        MetaTrainingPlanItem(
                            trainingPlanId = trainingPlanId,
                            orderIndex = index
                        )
                    }
                )
                val savedId = metaTrainingPlanRepository.saveMetaPlan(metaPlan)
                _uiState.update {
                    it.copy(
                        metaPlanId = savedId,
                        isSaved = true,
                        isSaving = false,
                        hasUnsavedChanges = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = strings.get(UxR.string.meta_plan_save_failed, e.toUserDetail(strings)),
                        isSaving = false
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private companion object {
        const val DRAFT_KEY = "metaPlanEditorDraft"
    }
}
