package com.thrym.app.presentation.plans

import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.app.presentation.common.toUserMessage
import com.thrym.app.presentation.trainingmax.WorkoutStartFlowFactory
import com.thrym.feature.plans.R as UxR
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.error.toAppError
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.domain.util.CurrentDay
import com.thrym.app.domain.util.daysAgo
import com.thrym.app.domain.util.resolveMetaPlanRotation
import com.thrym.app.domain.util.toMetaPlanMembers
import com.thrym.shared.plans.MetaPlanMembership
import com.thrym.shared.plans.MetaPlanNames
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/** Where a workout stands in the week of its program. */
enum class ProgramWorkoutState { OPEN, DONE, SKIPPED }

/** A workout of a meta plan, i.e. one of its plans. */
data class MetaPlanWorkoutUi(
    val plan: TrainingPlan,
    /** Name without the meta plan's name in front, which the card already shows. */
    val title: String,
    val isNext: Boolean,
    /** Days since the plan was last trained, in any context like in the plan list. */
    val lastDoneDaysAgo: Long?,
    /** Null outside of a program with weeks. */
    val weekState: ProgramWorkoutState? = null
)

data class MetaPlanListItemUi(
    val metaPlan: MetaTrainingPlan,
    /** In the order of the meta plan, a repeated plan once. */
    val workouts: List<MetaPlanWorkoutUi>,
    /** How many of the [workouts] no other meta plan uses; "delete with plans" takes these. */
    val exclusivePlanCount: Int,
    /** Null for a meta plan that is no program. */
    val program: MetaPlanProgramUi? = null
) {
    val nextWorkout: MetaPlanWorkoutUi? get() = workouts.firstOrNull { it.isNext }
}

data class MetaPlanListUiState(
    val items: List<MetaPlanListItemUi> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null
)

class MetaPlanListViewModel(
    private val trainingPlanRepository: TrainingPlanRepository,
    private val workoutRepository: WorkoutRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    workoutStartFlowFactory: WorkoutStartFlowFactory,
    trainingMaxRepository: TrainingMaxRepository,
    progressionRepository: ProgressionRepository,
    exerciseRepository: ExerciseRepository,
    appPreferencesRepository: AppPreferencesRepository,
    private val strings: UiStrings
) : ViewModel() {

    /** The day "3 days ago" counts from; the screen refreshes it. */
    val currentDay = CurrentDay()

    /** Asks for what a program needs before its start; see `WorkoutStartSheet`. */
    val workoutStart = workoutStartFlowFactory.create(viewModelScope)

    /** Training maxes, weeks and suggestions of the programs; see `MetaPlanProgramSheets`. */
    val programs = MetaPlanPrograms(
        trainingMaxRepository, progressionRepository, exerciseRepository, appPreferencesRepository, viewModelScope
    )

    private val _uiState = MutableStateFlow(MetaPlanListUiState())
    val uiState: StateFlow<MetaPlanListUiState> = _uiState

    init {
        observeMetaPlans()
    }

    private fun observeMetaPlans() {
        viewModelScope.launch {
            combine(
                trainingPlanRepository.getAllPlans(),
                combine(workoutRepository.observeLastSessionPerPlan(), currentDay.today, ::Pair),
                metaTrainingPlanRepository.observeLastRotationEventPerMetaPlanSubPlan(),
                metaTrainingPlanRepository.getAllMetaPlans(),
                programs.observeData()
            ) { plans, (lastSessions, today), rotationEvents, metaPlans, programData ->
                val plansById = plans.associateBy { it.id }
                val lastStartByPlanId = lastSessions.associateBy({ it.planId }, { it.lastStartTime })
                val members = metaPlans.toMetaPlanMembers(plansById.keys)
                metaPlans.map { metaPlan ->
                    val planIds = MetaPlanMembership.planIdsOf(metaPlan.id, members)
                    val lastEventAtByPlanId = rotationEvents
                        .filter { it.metaPlanId == metaPlan.id }
                        .associate { it.trainingPlanId to it.lastEventAt }
                    val nextPlanId = resolveMetaPlanRotation(planIds, lastEventAtByPlanId).firstOrNull()
                    val memberPlans = planIds.mapNotNull(plansById::get)
                    val program = programData.programOf(metaPlan.id, memberPlans)
                    val donePlanIds = programData.statuses.find { it.metaPlanId == metaPlan.id }?.donePlanIds.orEmpty()

                    MetaPlanListItemUi(
                        metaPlan = metaPlan,
                        workouts = memberPlans.map { plan ->
                            val lastStart = lastStartByPlanId[plan.id]
                            MetaPlanWorkoutUi(
                                plan = plan,
                                title = MetaPlanNames.subPlanTitle(plan.name, metaPlan.name),
                                isNext = plan.id == nextPlanId,
                                lastDoneDaysAgo = lastStart?.daysAgo(today),
                                weekState = when {
                                    program?.week == null -> null
                                    plan.id !in donePlanIds -> ProgramWorkoutState.OPEN
                                    // Skipping is an event of the rotation, but no workout.
                                    (lastEventAtByPlanId[plan.id] ?: 0L) > (lastStart ?: 0L) -> ProgramWorkoutState.SKIPPED
                                    else -> ProgramWorkoutState.DONE
                                }
                            )
                        },
                        exclusivePlanCount = MetaPlanMembership.exclusivePlanIds(metaPlan.id, members).size,
                        program = program
                    )
                }
            }
                .catch { error ->
                    AppLogger.e("MetaPlanListVM", "Flow-Fehler: ${error.message}", error)
                    _uiState.value = MetaPlanListUiState(
                        items = emptyList(),
                        isLoading = false,
                        error = strings.get(UxR.string.meta_plans_load_failed, error.toUserDetail(strings))
                    )
                }
                .collect { items ->
                    _uiState.value = MetaPlanListUiState(
                        items = items,
                        isLoading = false,
                        error = null
                    )
                }
        }
    }

    /** With [deletePlans] the plans no other meta plan uses are deleted as well. */
    fun deleteMetaPlan(metaPlanId: Long, deletePlans: Boolean = false) {
        viewModelScope.launch {
            try {
                metaTrainingPlanRepository.deleteMetaPlan(metaPlanId, deletePlans)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    error = strings.get(UxR.string.meta_plan_delete_failed, e.toUserDetail(strings))
                )
            }
        }
    }

    /** Saves only the category, nothing else of the meta plan. */
    fun setCategory(metaPlanId: Long, category: String?) = changeCategories { metaTrainingPlanRepository.setCategory(metaPlanId, category) }

    /** For all meta plans of the category [from]; the name of another category merges the two. */
    fun renameCategory(from: String, to: String) = changeCategories { metaTrainingPlanRepository.renameCategory(from, to) }

    private fun changeCategories(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                runCatching { AppLogger.e("MetaPlanListVM", "Kategorie nicht gespeichert: ${e.message}", e) }
                _uiState.value = _uiState.value.copy(error = strings.get(UxR.string.plan_category_failed))
            }
        }
    }

    /**
     * Starts [plan] as a workout of the meta plan, which is what moves the rotation on. A running
     * workout is resumed if it is the same one, otherwise the user gets a message.
     */
    fun startWorkout(
        metaPlanId: Long,
        plan: TrainingPlan,
        onSessionCreated: (sessionId: Long, planId: Long, metaPlanId: Long) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val activeSession = workoutRepository.getActiveSession()
                if (activeSession != null) {
                    if (activeSession.planId == plan.id && activeSession.metaPlanId == metaPlanId) {
                        onSessionCreated(activeSession.id, plan.id, metaPlanId)
                    } else {
                        _uiState.value = _uiState.value.copy(
                            error = strings.get(UxR.string.plan_workout_already_active)
                        )
                    }
                    return@launch
                }

                workoutStart.begin(plan, metaPlanId, onError = ::showStartError) { sessionId, planId ->
                    onSessionCreated(sessionId, planId, metaPlanId)
                }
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
