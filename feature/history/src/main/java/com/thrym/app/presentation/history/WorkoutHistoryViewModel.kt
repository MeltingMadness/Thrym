package com.thrym.app.presentation.history

import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.BuiltInExerciseNames
import com.thrym.feature.history.R as UxR
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.thrym.app.domain.error.toAppError
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.util.CurrentDay
import com.thrym.app.presentation.common.toUserMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import com.thrym.shared.cardio.CardioTotal
import java.time.LocalDate
import java.time.ZoneId

/** The bounded periods offered by the history filter. */
enum class HistoryTimeRange {
    ALL_TIME,
    LAST_30_DAYS,
    LAST_90_DAYS,
    THIS_YEAR
}

data class HistoryFilter(
    val planId: Long? = null,
    val timeRange: HistoryTimeRange = HistoryTimeRange.ALL_TIME,
    /** Free text over training name, note, plan and exercise names. */
    val query: String = ""
) {
    val isActive: Boolean
        get() = planId != null || timeRange != HistoryTimeRange.ALL_TIME || query.isNotBlank()

    fun fromEpochMillis(today: LocalDate): Long? = timeRange.fromEpochMillis(today)
}

/**
 * Converts a UI time range to the lower bound used by the Room query. Keeping this conversion
 * outside the composable makes the filter behavior deterministic and directly testable.
 */
fun HistoryTimeRange.fromEpochMillis(today: LocalDate): Long? {
    val date = when (this) {
        HistoryTimeRange.ALL_TIME -> return null
        HistoryTimeRange.LAST_30_DAYS -> today.minusDays(30)
        HistoryTimeRange.LAST_90_DAYS -> today.minusDays(90)
        HistoryTimeRange.THIS_YEAR -> LocalDate.of(today.year, 1, 1)
    }
    return date.atStartOfDay()
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
}

data class WorkoutHistoryItem(
    val session: WorkoutSession,
    val exerciseCount: Int = 0,
    val setCount: Int = 0,
    val totalVolume: Double = 0.0,
    /** Time and distance of the cardio blocks, null without any. */
    val cardio: CardioTotal? = null
)

data class WorkoutHistoryUiState(
    val filter: HistoryFilter = HistoryFilter(),
    val plans: List<TrainingPlan> = emptyList(),
    val error: String? = null
)

class WorkoutHistoryViewModel(
    private val workoutRepository: WorkoutRepository,
    private val trainingPlanRepository: TrainingPlanRepository,
    private val strings: UiStrings
) : ViewModel() {

    /** The day of "this week" and of the time filter; the screen refreshes it. */
    val currentDay = CurrentDay()

    private val _uiState = MutableStateFlow(WorkoutHistoryUiState())
    val uiState: StateFlow<WorkoutHistoryUiState> = _uiState.asStateFlow()

    private val filter = MutableStateFlow(HistoryFilter())

    /**
     * Recreates the PagingSource whenever a filter changes, or when a new day moves the lower
     * bound of the time filter. The repository applies the predicates before paging, so a filtered
     * result can never miss a matching session that sits on a later page of the unfiltered history.
     */
    val pagedWorkouts: Flow<PagingData<WorkoutHistoryItem>> = filter
        // Typing should not rebuild the PagingSource for every keystroke.
        .debounce { if (it.query.isBlank()) 0L else SEARCH_DEBOUNCE_MILLIS }
        .combine(currentDay.today) { selected, today ->
            selected.copy(query = selected.query.trim()) to selected.fromEpochMillis(today)
        }
        .distinctUntilChanged()
        .flatMapLatest { (selected, fromEpochMillis) ->
            workoutRepository.getPagedCompletedWorkoutSummaries(
                planId = selected.planId,
                fromEpochMillis = fromEpochMillis,
                toEpochMillis = null,
                searchQuery = selected.query.ifBlank { null },
                // Built-ins are stored under their German canonical name; also find them
                // by the localized name shown in the UI.
                matchingExerciseNames = BuiltInExerciseNames.canonicalNamesMatching(selected.query, strings)
            )
        }
        .map { pagingData ->
            pagingData.map { summary ->
                WorkoutHistoryItem(
                    session = summary.session,
                    exerciseCount = summary.exerciseCount,
                    setCount = summary.setCount,
                    totalVolume = summary.totalVolume,
                    cardio = summary.cardio
                )
            }
        }
        .cachedIn(viewModelScope)

    /** Same list with a header in front of each week (Liquid Glass). */
    val pagedHistoryEntries: Flow<PagingData<HistoryListEntry>> = pagedWorkouts
        .map { pagingData ->
            pagingData
                .map { HistoryListEntry.Workout(it) }
                .insertSeparators<HistoryListEntry.Workout, HistoryListEntry> { before, after ->
                    historyWeekSeparator(before?.item, after?.item)
                }
        }
        .cachedIn(viewModelScope)

    /** Minutes per day of every week with trainings, for the mini bars of the week headers. */
    val weekSummaries: StateFlow<Map<LocalDate, HistoryWeekSummary>> = workoutRepository
        .getAllCompletedSessions()
        .map(::summarizeHistoryWeeks)
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        observePlans()
    }

    private fun observePlans() {
        viewModelScope.launch {
            trainingPlanRepository.getAllPlans()
                .catch { error ->
                    _uiState.update {
                        it.copy(error = error.toAppError().toUserMessage(strings.get(UxR.string.history_action_load_plans), strings))
                    }
                }
                .collect { plans ->
                    // Its trainings no longer belong to a deleted plan, so its filter would hide all.
                    filter.update { current ->
                        if (plans.any { it.id == current.planId }) current else current.copy(planId = null)
                    }
                    _uiState.update { it.copy(filter = filter.value, plans = plans, error = null) }
                }
        }
    }

    fun setPlanFilter(planId: Long?) {
        filter.update { it.copy(planId = planId) }
        _uiState.update { it.copy(filter = filter.value) }
    }

    fun setTimeRange(timeRange: HistoryTimeRange) {
        filter.update { it.copy(timeRange = timeRange) }
        _uiState.update { it.copy(filter = filter.value) }
    }

    fun setSearchQuery(query: String) {
        filter.update { it.copy(query = query) }
        _uiState.update { it.copy(filter = filter.value) }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            try {
                workoutRepository.deleteSession(sessionId)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.toAppError().toUserMessage(strings.get(UxR.string.history_action_delete_workout), strings))
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 300L
    }
}
