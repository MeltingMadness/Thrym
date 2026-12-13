package com.thrym.app.presentation.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.PlanTemplateRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.plans.templates.PlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateInstaller
import com.thrym.shared.plans.templates.PlanTemplateNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class PlanTemplatePreviewUiState(
    /** True from the tap on; a second tap does nothing until it failed or the user said no. */
    val isAdding: Boolean = false,
    /** There are plans of that title already; the user decides about another copy. */
    val confirmsDuplicate: Boolean = false,
    val hasFailed: Boolean = false,
    val installed: InstalledPlanTemplate? = null
)

class PlanTemplatePreviewViewModel(
    private val planTemplateRepository: PlanTemplateRepository,
    private val trainingPlanRepository: TrainingPlanRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    private val preferencesRepository: AppPreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlanTemplatePreviewUiState())
    val uiState: StateFlow<PlanTemplatePreviewUiState> = _uiState

    /**
     * Adds [template] with [names], the texts of the preview in the current app language. Asks
     * first if its title is taken, unless the user [confirmed] another copy.
     */
    fun add(template: PlanTemplate, names: PlanTemplateNames, confirmed: Boolean = false) {
        if (_uiState.value.isAdding || _uiState.value.installed != null) return
        _uiState.value = PlanTemplatePreviewUiState(isAdding = true)
        viewModelScope.launch {
            _uiState.value = try {
                if (!confirmed && PlanTemplateInstaller.isTitleTaken(template, names, existingNames())) {
                    PlanTemplatePreviewUiState(confirmsDuplicate = true)
                } else {
                    val unitSystem = preferencesRepository.preferences.first().unitSystem
                    PlanTemplatePreviewUiState(
                        installed = planTemplateRepository.installTemplate(template.id, names, unitSystem)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("PlanTemplatePreviewVM", "Adding ${template.id} failed: ${e.message}", e)
                PlanTemplatePreviewUiState(hasFailed = true)
            }
        }
    }

    private suspend fun existingNames(): List<String> =
        trainingPlanRepository.getAllPlans().first().map { it.name } +
            metaTrainingPlanRepository.getAllMetaPlans().first().map { it.name }

    fun dismissDuplicate() {
        _uiState.value = _uiState.value.copy(confirmsDuplicate = false)
    }

    fun clearFailure() {
        _uiState.value = _uiState.value.copy(hasFailed = false)
    }
}
