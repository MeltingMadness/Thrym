package com.thrym.app.presentation.plans

import com.thrym.app.presentation.common.UiStrings
import com.thrym.feature.plans.R as UxR
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.error.toAppError
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.toMetaPlanMembers
import com.thrym.app.presentation.common.toUserMessage
import com.thrym.app.presentation.common.userMessageOrNull
import com.thrym.app.presentation.trainingmax.WorkoutStartFlowFactory
import com.thrym.shared.plans.MetaPlanMembership
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.plans.PlanCategories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class PlanListItem(
    val plan: TrainingPlan,
    /**
     * The plan's exercises in order, `null` for one that no longer exists. Names are resolved
     * in the UI, so a runtime language switch shows at once.
     */
    val exercises: List<Exercise?>,
    /** Days since the last completed session of this plan, `null` if never trained. */
    val lastDoneDaysAgo: Long? = null
)

data class PlanListUiState(
    /** The plans that are in no meta plan; the others are listed with their meta plan. */
    val plans: List<PlanListItem> = emptyList(),
    val plansInMetaPlansCount: Int = 0,
    /** The categories of all plans, also of those listed with a meta plan. */
    val categories: List<String> = emptyList(),
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val isLoading: Boolean = true,
    val error: String? = null
)

class TrainingPlanListViewModel(
    private val planRepository: TrainingPlanRepository,
    private val exerciseRepository: ExerciseRepository,
    private val workoutRepository: WorkoutRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    workoutStartFlowFactory: WorkoutStartFlowFactory,
    private val strings: UiStrings
) : ViewModel() {

    /** Asks for what a plan with percentages needs before its start; see `WorkoutStartSheet`. */
    val workoutStart = workoutStartFlowFactory.create(viewModelScope)

    private val _uiState = MutableStateFlow(PlanListUiState())
    val uiState: StateFlow<PlanListUiState> = _uiState

    init {
        loadPlans()
        observeUnitSystem()
    }

    private fun observeUnitSystem() {
        viewModelScope.launch {
            appPreferencesRepository.preferences
                .map { it.unitSystem }
                .distinctUntilChanged()
                .collect { unitSystem -> _uiState.value = _uiState.value.copy(unitSystem = unitSystem) }
        }
    }

    private fun loadPlans() {
        viewModelScope.launch {
            combine(
                planRepository.getAllPlans(),
                exerciseRepository.getAllExercises(),
                workoutRepository.observeLastSessionPerPlan(),
                metaTrainingPlanRepository.getAllMetaPlans()
            ) { plans, exercises, lastSessions, metaPlans ->
                val exerciseById = exercises.associateBy { it.id }
                val lastStartByPlanId = lastSessions.associateBy({ it.planId }, { it.lastStartTime })
                val memberPlanIds = MetaPlanMembership.memberPlanIds(
                    metaPlans.toMetaPlanMembers(plans.mapTo(mutableSetOf()) { it.id })
                )
                val freePlans = plans.filterNot { it.id in memberPlanIds }.map { plan ->
                    PlanListItem(
                        plan = plan,
                        exercises = plan.exercises.map { exerciseById[it.exerciseId] },
                        lastDoneDaysAgo = lastStartByPlanId[plan.id]?.toDaysAgo()
                    )
                }
                Triple(freePlans, memberPlanIds.size, PlanCategories.names(plans.map { it.category }))
            }.collect { (freePlans, memberCount, categories) ->
                _uiState.value = _uiState.value.copy(
                    plans = freePlans,
                    plansInMetaPlansCount = memberCount,
                    categories = categories,
                    isLoading = false,
                    error = null
                )
            }
        }
    }

    fun deletePlan(planId: Long) {
        viewModelScope.launch {
            try {
                planRepository.deletePlan(planId)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    error = e.userMessageOrNull(strings)
                        ?: e.toAppError().toUserMessage(strings.get(UxR.string.plan_action_delete), strings)
                )
            }
        }
    }

    /** Saves only the category, nothing else of the plan. */
    fun setCategory(planId: Long, category: String?) = changeCategories { planRepository.setCategory(planId, category) }

    /** For all plans of the category [from]; the name of another category merges the two. */
    fun renameCategory(from: String, to: String) = changeCategories { planRepository.renameCategory(from, to) }

    private fun changeCategories(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                runCatching { AppLogger.e("PlanListVM", "Kategorie nicht gespeichert: ${e.message}", e) }
                _uiState.value = _uiState.value.copy(error = strings.get(UxR.string.plan_category_failed))
            }
        }
    }

    fun startPlanWorkout(plan: TrainingPlan, onSessionCreated: (Long, Long) -> Unit) {
        viewModelScope.launch {
            try {
                val activeSession = workoutRepository.getActiveSession()
                if (activeSession != null) {
                    if (activeSession.planId == plan.id) {
                        onSessionCreated(activeSession.id, plan.id)
                    } else {
                        _uiState.value = _uiState.value.copy(
                            error = strings.get(UxR.string.plan_workout_already_active)
                        )
                    }
                    return@launch
                }

                workoutStart.begin(plan, metaPlanId = null, onError = ::showStartError, onStarted = onSessionCreated)
            } catch (e: Exception) {
                showStartError(e)
            }
        }
    }

    private fun showStartError(e: Exception) {
        _uiState.value = _uiState.value.copy(
            error = e.toAppError().toUserMessage(strings.get(UxR.string.plan_action_start), strings)
        )
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

/** Calendar days from this point in time (epoch millis) until today. */
internal fun Long.toDaysAgo(): Long = ChronoUnit.DAYS.between(
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate(),
    LocalDate.now()
)
