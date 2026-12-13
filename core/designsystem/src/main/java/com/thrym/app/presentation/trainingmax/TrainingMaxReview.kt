package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.TrainingMaxReason
import com.thrym.shared.trainingmax.TrainingMaxSuggestion
import com.thrym.shared.trainingmax.TrainingMaxSuggestions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An open suggestion with what its card needs to explain it. */
data class TrainingMaxReviewItem(
    val suggestion: TrainingMaxSuggestion,
    val exercise: ExerciseName,
    /** The minimum of the set that controls the training max: the "1+" in "3 Wdh. im 1+-Satz". */
    val topSetMinimum: Int? = null,
    /** After how many workouts without an increase less weight is suggested. */
    val stallThreshold: Int = 1
) {
    /** The data does not say what comes next, so nothing is taken over together with the others. */
    val needsChoice: Boolean get() = suggestion.reason == TrainingMaxReason.TOP_SET_MISSING
}

/** An increase taken over without asking. */
data class AppliedTrainingMax(val exercise: ExerciseName, val fromKg: Double?, val toKg: Double)

enum class TrainingMaxReviewMessage { SAVED, SAVE_FAILED, OUTDATED }

data class TrainingMaxReviewUiState(
    val items: List<TrainingMaxReviewItem> = emptyList(),
    /** The cycle that ended, when the suggestions are about it. */
    val completedCycle: Int? = null,
    val applied: List<AppliedTrainingMax> = emptyList(),
    /** "Später": nothing is stored, the suggestions only wait at the meta plan. */
    val isPostponed: Boolean = false,
    /** Without a meta plan there is no place to find them again before the next workout. */
    val waitsAtMetaPlan: Boolean = true,
    val isBusy: Boolean = false,
    val message: TrainingMaxReviewMessage? = null
) {
    val isEmpty: Boolean get() = items.isEmpty() && applied.isEmpty() && message == null

    /** What "Alle übernehmen" takes over: not the ones the user has to choose for. */
    val acceptable: List<TrainingMaxReviewItem> get() = items.filterNot { it.needsChoice }
}

/**
 * The open suggestions for a new training max and the decisions on them, for every screen that
 * shows a [TrainingMaxReviewCard]. The suggestions follow from the data, so a decided one leaves
 * the list by itself.
 */
class TrainingMaxReview(
    private val trainingMaxRepository: TrainingMaxRepository,
    private val progressionRepository: ProgressionRepository,
    private val exerciseRepository: ExerciseRepository,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(TrainingMaxReviewUiState())
    val state: StateFlow<TrainingMaxReviewUiState> = _state.asStateFlow()

    private var observation: Job? = null

    /**
     * Follows the suggestions that [isShown] selects. Calling it again starts over with the new
     * selection. [waitsAtMetaPlan] is false for a workout started without a meta plan.
     */
    fun observe(waitsAtMetaPlan: Boolean = true, isShown: (OpenTrainingMaxSuggestion) -> Boolean) {
        observation?.let {
            it.cancel()
            _state.value = TrainingMaxReviewUiState()
        }
        _state.update { it.copy(waitsAtMetaPlan = waitsAtMetaPlan) }
        observation = scope.launch {
            combine(
                trainingMaxRepository.observeSuggestions(),
                trainingMaxRepository.observePrograms()
            ) { open, programs ->
                val shown = open.filter(isShown).distinctBy { it.suggestion.exerciseId }
                val program = shown.firstNotNullOfOrNull { it.metaPlanId }
                    ?.let { id -> programs.find { it.metaPlanId == id } }
                itemsOf(shown.map { it.suggestion }) to program?.let { it.cycle - 1 }?.takeIf { it > 0 }
            }.catch { error ->
                AppLogger.w(TAG, "Vorschlaege zum Trainingsmaximum nicht geladen: ${error.message}", error)
            }.collect { (items, completedCycle) ->
                _state.update { it.copy(items = items, completedCycle = completedCycle) }
            }
        }
    }

    /** Takes over the increases nobody has to be asked for and names them in [state]. */
    suspend fun applyAutomaticIncreases() {
        val before = trainingMaxRepository.observeTrainingMaxes().first()
        val applied = trainingMaxRepository.applyAutomaticIncreases()
        if (applied.isEmpty()) return
        val names = namesOf(applied.keys)
        _state.update { state ->
            state.copy(
                applied = applied.mapNotNull { (exerciseId, valueKg) ->
                    names[exerciseId]?.let { AppliedTrainingMax(it, before.currentTrainingMax(exerciseId)?.valueKg, valueKg) }
                }
            )
        }
    }

    /** Stores one value per exercise; an unchanged one is a decision too. Ignored while one is being stored. */
    fun decide(valuesKg: Map<Long, Double>) {
        if (valuesKg.isEmpty() || _state.value.isBusy) return
        val shown = _state.value.items.map { it.suggestion }.filter { it.exerciseId in valuesKg }
        _state.update { it.copy(isBusy = true, message = null) }
        scope.launch {
            val message = try {
                val open = trainingMaxRepository.observeSuggestions().first().map { it.suggestion }
                if (open.containsAll(shown)) {
                    trainingMaxRepository.setTrainingMaxes(valuesKg)
                    TrainingMaxReviewMessage.SAVED
                } else {
                    TrainingMaxReviewMessage.OUTDATED
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Trainingsmaximum nicht gespeichert: ${e.message}", e)
                TrainingMaxReviewMessage.SAVE_FAILED
            }
            _state.update { it.copy(isBusy = false, message = message) }
        }
    }

    /** Stops following the suggestions, for a screen that shows them only from time to time. */
    fun stop() {
        observation?.cancel()
    }

    fun postpone() {
        _state.update { if (it.isBusy) it else it.copy(isPostponed = true, message = null) }
    }

    private suspend fun itemsOf(suggestions: List<TrainingMaxSuggestion>): List<TrainingMaxReviewItem> {
        if (suggestions.isEmpty()) return emptyList()
        val names = namesOf(suggestions.map { it.exerciseId })
        return suggestions.mapNotNull { suggestion ->
            val exercise = names[suggestion.exerciseId] ?: return@mapNotNull null
            val card = suggestion.sourceSessionId?.let { sourceCard(it, suggestion) }
            TrainingMaxReviewItem(
                suggestion = suggestion,
                exercise = exercise,
                topSetMinimum = card?.let { TrainingMaxSuggestions.controllingTarget(it.setTargets)?.reps },
                stallThreshold = (card?.config as? ProgressionConfig.TrainingMax)?.failurePolicy?.stallThreshold ?: 1
            )
        }
    }

    /** The card behind the suggestion; with two of them the later one counts, as in the rule itself. */
    private suspend fun sourceCard(sessionId: Long, suggestion: TrainingMaxSuggestion): WorkoutPlanTarget? =
        progressionRepository.observeTargetsForSession(sessionId).first()
            .filter { it.exerciseId == suggestion.exerciseId && (it.config as? ProgressionConfig.TrainingMax) != null }
            .maxByOrNull { it.orderIndex }

    private suspend fun namesOf(exerciseIds: Collection<Long>): Map<Long, ExerciseName> =
        exerciseRepository.getExercisesByIds(exerciseIds.distinct())
            .associate { it.id to ExerciseName(it.name, it.isCustom) }

    private companion object {
        const val TAG = "TrainingMaxReview"
    }
}
