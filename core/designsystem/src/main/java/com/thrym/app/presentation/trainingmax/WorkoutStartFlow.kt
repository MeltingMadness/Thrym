package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.trainingmax.ProgramException
import com.thrym.shared.trainingmax.TrainingMaxWeights
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a start asks for before the workout exists. */
sealed interface WorkoutStartStep {
    data class ChooseProgram(val programs: List<ProgramChoice>) : WorkoutStartStep
    data class ChooseWeek(val weekCount: Int, val preselected: Int) : WorkoutStartStep
    data class EnterTrainingMaxes(val requests: List<TrainingMaxRequest>, val unitSystem: UnitSystem) : WorkoutStartStep
}

/** [week] is the one the program is in. */
data class ProgramChoice(val metaPlanId: Long, val name: String, val week: Int?)

data class WorkoutStartUiState(
    val step: WorkoutStartStep,
    val isBusy: Boolean = false,
    val saveFailed: Boolean = false
)

/** Creates a [WorkoutStartFlow] for a screen that can start plans. */
class WorkoutStartFlowFactory(
    private val workoutRepository: WorkoutRepository,
    private val trainingMaxRepository: TrainingMaxRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    private val exerciseRepository: ExerciseRepository,
    private val appPreferencesRepository: AppPreferencesRepository
) {
    fun create(scope: CoroutineScope) = WorkoutStartFlow(
        scope, workoutRepository, trainingMaxRepository, metaTrainingPlanRepository, exerciseRepository, appPreferencesRepository
    )
}

/**
 * Starts a plan and, only where the plan needs it, first asks for the program, the week and the
 * missing training maxes. Every other plan starts at once. Nothing is written before the last
 * answer, so [cancel] leaves no trace. While an answer is worked on, further taps are ignored.
 *
 * The callback for the started workout comes with every answer and not only with [begin]: the
 * screen may have been recreated while the sheet was open.
 */
class WorkoutStartFlow internal constructor(
    private val scope: CoroutineScope,
    private val workoutRepository: WorkoutRepository,
    private val trainingMaxRepository: TrainingMaxRepository,
    private val metaTrainingPlanRepository: MetaTrainingPlanRepository,
    private val exerciseRepository: ExerciseRepository,
    private val appPreferencesRepository: AppPreferencesRepository
) {
    private data class Request(
        val plan: TrainingPlan,
        val metaPlanId: Long?,
        val week: Int? = null,
        val onError: (Exception) -> Unit
    )

    private val _state = MutableStateFlow<WorkoutStartUiState?>(null)
    val state: StateFlow<WorkoutStartUiState?> = _state.asStateFlow()

    private var request: Request? = null

    suspend fun begin(
        plan: TrainingPlan,
        metaPlanId: Long?,
        onError: (Exception) -> Unit,
        onStarted: (sessionId: Long, planId: Long) -> Unit
    ) {
        if (request != null) return
        advance(Request(plan, metaPlanId, onError = onError), onStarted)
    }

    fun chooseProgram(metaPlanId: Long, onStarted: (sessionId: Long, planId: Long) -> Unit) =
        answer { advance(it.copy(metaPlanId = metaPlanId), onStarted) }

    fun chooseWeek(week: Int, onStarted: (sessionId: Long, planId: Long) -> Unit) =
        answer { advance(it.copy(week = week), onStarted) }

    fun enterTrainingMaxes(valuesKg: Map<Long, Double>, onStarted: (sessionId: Long, planId: Long) -> Unit) = answer {
        try {
            trainingMaxRepository.setTrainingMaxes(valuesKg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Training maxes could not be saved", e)
            _state.update { state -> state?.copy(isBusy = false, saveFailed = true) }
            return@answer
        }
        advance(it, onStarted)
    }

    fun cancel() {
        if (_state.value?.isBusy == true) return
        close()
    }

    private fun answer(block: suspend (Request) -> Unit) {
        val current = request ?: return
        if (_state.value?.isBusy != false) return
        _state.update { it?.copy(isBusy = true, saveFailed = false) }
        scope.launch { block(current) }
    }

    private suspend fun advance(next: Request, onStarted: (sessionId: Long, planId: Long) -> Unit) {
        request = next
        try {
            val step = nextStep(next)
            if (step != null) {
                _state.value = WorkoutStartUiState(step)
                return
            }
            val sessionId = workoutRepository.startWorkout(
                name = next.plan.name,
                planId = next.plan.id,
                metaPlanId = next.metaPlanId,
                week = next.week
            )
            close()
            onStarted(sessionId, next.plan.id)
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (e: Exception) {
            close()
            next.onError(e)
        }
    }

    private suspend fun nextStep(request: Request): WorkoutStartStep? {
        val start = trainingMaxRepository.prepareStart(request.plan.id, request.metaPlanId, request.week)
        return when {
            start.canStart -> null
            start.programIds.isNotEmpty() -> WorkoutStartStep.ChooseProgram(programChoices(start.programIds))
            // Nobody should enter training maxes for a start that is refused afterwards.
            start.unsupportedExerciseIds.isNotEmpty() ->
                throw ProgramException(ProgramException.Reason.NO_EXTERNAL_LOAD, start.unsupportedExerciseIds)
            start.chooseWeek -> WorkoutStartStep.ChooseWeek(start.weekCount, preselected = start.week ?: 1)
            else -> WorkoutStartStep.EnterTrainingMaxes(
                requests = trainingMaxRequests(request.plan, start),
                unitSystem = appPreferencesRepository.preferences.first().unitSystem
            )
        }
    }

    private suspend fun programChoices(metaPlanIds: List<Long>): List<ProgramChoice> {
        val names = metaTrainingPlanRepository.getAllMetaPlans().first().associate { it.id to it.name }
        val weeks = trainingMaxRepository.observePrograms().first().associate { it.metaPlanId to it.week }
        return metaPlanIds.map { ProgramChoice(it, names[it].orEmpty(), weeks[it]) }
    }

    private suspend fun trainingMaxRequests(plan: TrainingPlan, start: WorkoutStartPreparation): List<TrainingMaxRequest> {
        val usedBy = plan.exercises
            .flatMap { exercise -> exercise.setTargets.mapNotNull { it.percentOfExerciseId }.map { it to exercise.exerciseId } }
            .filter { (sourceId, exerciseId) -> sourceId != exerciseId }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.distinct() }
        val exercises = exerciseRepository
            .getExercisesByIds((start.missingExerciseIds + usedBy.values.flatten()).distinct())
            .associateBy { it.id }
        return start.missingExerciseIds.map { id ->
            TrainingMaxRequest(
                exerciseId = id,
                exerciseName = exercises[id]?.name.orEmpty(),
                isCustom = exercises[id]?.isCustom == true,
                suggestedKgByShare = TRAINING_MAX_SHARES
                    .mapNotNull { share -> trainingMaxRepository.firstTrainingMaxKg(id, share)?.let { share to it } }
                    .toMap(),
                usedBy = usedBy[id].orEmpty().mapNotNull(exercises::get).map { ExerciseName(it.name, it.isCustom) }
            )
        }
    }

    private fun close() {
        request = null
        _state.value = null
    }

    private companion object {
        const val TAG = "WorkoutStartFlow"
    }
}

/** The shares of the one-rep max the sheet offers, the cautious one first. */
val TRAINING_MAX_SHARES =
    listOf(TrainingMaxWeights.BEGINNER_SHARE_PERCENT, TrainingMaxWeights.DEFAULT_SHARE_PERCENT)
