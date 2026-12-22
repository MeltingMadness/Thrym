package com.thrym.app.presentation.history

import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.RecordSetInput
import com.thrym.shared.workout.SessionRecords
import com.thrym.app.presentation.common.UiStrings
import com.thrym.feature.history.R as UxR
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.error.toAppError
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionOutcome
import com.thrym.app.domain.model.ProgressionSuggestion
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.common.toUserMessage
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.domain.util.WorkoutNumericValidation
import com.thrym.app.presentation.progression.ProgressionReviewItemUi
import com.thrym.app.domain.repository.ReadinessRepository
import com.thrym.shared.readinessdata.SetIntention
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

data class ExerciseDetail(
    val exercise: Exercise,
    val sets: List<WorkoutSet>,
    /** This workout beat a record of the exercise, see `bringsRecord`. */
    val hasRecord: Boolean = false,
    /** The sets do not count toward the exercise's history: their own card, without records. */
    val excludedFromExerciseHistory: Boolean = false
)

data class WorkoutDetailUiState(
    val session: WorkoutSession? = null,
    val exercises: List<ExerciseDetail> = emptyList(),
    val totalVolume: Double = 0.0,
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val error: String? = null,
    /** Progression coach outcomes that were evaluated for this past session. */
    val progressionOutcomes: List<ProgressionReviewItemUi> = emptyList(),
    val setIntentions: Map<Long, SetIntention> = emptyMap(),
    val intentionsLoaded: Boolean = false,
    val intentionError: String? = null,
    /** True while a set or note correction is being written. */
    val editSaving: Boolean = false,
    val editError: String? = null
)

class WorkoutDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val statisticsRepository: StatisticsRepository,
    private val progressionRepository: ProgressionRepository,
    private val readinessRepository: ReadinessRepository,
    private val strings: UiStrings
) : ViewModel() {

    private val sessionId: Long = savedStateHandle["sessionId"] ?: -1L

    private val _uiState = MutableStateFlow(WorkoutDetailUiState())
    val uiState: StateFlow<WorkoutDetailUiState> = _uiState

    init {
        loadDetail()
        observeProgressionOutcomes()
        observeSetIntentions()
    }

    private fun observeSetIntentions() {
        viewModelScope.launch {
            readinessRepository.observeSetIntentions()
                .catch { error ->
                    if (error is CancellationException) throw error
                    _uiState.update { it.copy(intentionsLoaded = false, intentionError = strings.get(UxR.string.history_intentions_load_failed)) }
                }
                .collect { values ->
                    _uiState.update { it.copy(setIntentions = values, intentionsLoaded = true, intentionError = null) }
                }
        }
    }

    /**
     * Corrects a logged set of this finished session. The repository rebuilds records and
     * marks this session's pending progression suggestions as stale.
     *
     * With [loadParts] (the three load fields of an exercise with load distribution, or of a set
     * that has one) the set gets these parts and their sum as its weight; [weightKg] is ignored.
     * Without, a stored distribution stays while the total is unchanged and is dropped when
     * [weightKg] differs (shared rule `LoadDistribution.reconcileEdit`).
     */
    fun updateSet(
        setId: Long,
        reps: Int,
        weightKg: Double,
        rpe: Double?,
        intention: SetIntention?,
        loadParts: LoadParts? = null,
        onSaved: () -> Unit = {}
    ) {
        val detail = _uiState.value.exercises.firstOrNull { detail -> detail.sets.any { it.id == setId } } ?: return
        val set = detail.sets.first { it.id == setId }
        val edited = set.copy(reps = reps, weightKg = loadParts?.totalKg ?: weightKg, rpe = rpe)
            .let { if (loadParts != null) it.withLoadParts(loadParts) else it }
        runEdit(strings.get(UxR.string.history_set_save_failed), onSaved) {
            require(
                WorkoutNumericValidation.isValidInputWeightKg(
                    edited.weightKg,
                    allowsAssistance = set.weightKg < 0.0 || detail.exercise.tracksAddedLoad
                )
            ) { "Assistance needs an exercise that counts from the body weight" }
            workoutRepository.updateCompletedSet(edited, intention)
        }
    }

    /** Corrects a cardio block of this finished session. */
    fun updateCardio(setId: Long, block: CardioBlock, rpe: Double?, onSaved: () -> Unit = {}) {
        val set = _uiState.value.exercises.flatMap { it.sets }.firstOrNull { it.id == setId } ?: return
        runEdit(strings.get(UxR.string.history_set_save_failed), onSaved) {
            workoutRepository.updateCompletedSet(set.copy(cardio = block, rpe = rpe), intention = null)
        }
    }

    fun deleteSet(setId: Long, onDeleted: () -> Unit = {}) {
        runEdit(strings.get(UxR.string.history_set_delete_failed), onDeleted) {
            workoutRepository.deleteCompletedSet(setId)
        }
    }

    /** Saves the session note; blank text removes it. */
    fun updateNotes(notes: String, onSaved: () -> Unit = {}) {
        runEdit(strings.get(UxR.string.history_note_save_failed), onSaved) {
            workoutRepository.updateSessionNotes(sessionId, notes)
        }
    }

    fun clearEditError() {
        _uiState.update { it.copy(editError = null) }
    }

    private fun runEdit(failureMessage: String, onDone: () -> Unit, block: suspend () -> Unit) {
        if (_uiState.value.editSaving) return
        _uiState.update { it.copy(editSaving = true, editError = null) }
        viewModelScope.launch {
            try {
                block()
                reloadDetail()
                onDone()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _uiState.update { it.copy(editError = strings.get(UxR.string.history_edit_failed, failureMessage)) }
            } finally {
                _uiState.update { it.copy(editSaving = false) }
            }
        }
    }

    /**
     * Streams the progression suggestions the coach generated for this session
     * (all statuses — pending, accepted, rejected, informational, stale) so the
     * detail screen can show what the coach concluded for each exercise.
     */
    private fun observeProgressionOutcomes() {
        viewModelScope.launch {
            progressionRepository.observeReviewItems(sessionId).collect { suggestions ->
                val exerciseIds = suggestions.map { it.sourceTarget.exerciseId }.distinct()
                val namesById = if (exerciseIds.isEmpty()) {
                    emptyMap()
                } else {
                    exerciseRepository.getExercisesByIds(exerciseIds)
                        .associate { it.id to it.name }
                }
                val items = suggestions.map { suggestion ->
                    suggestion.toDetailItem(namesById[suggestion.sourceTarget.exerciseId])
                }
                _uiState.update { it.copy(progressionOutcomes = items) }
            }
        }
    }

    private fun loadDetail() {
        viewModelScope.launch { reloadDetail() }
    }

    private suspend fun reloadDetail() {
        try {
            val session = workoutRepository.getSessionById(sessionId)
            if (session == null) {
                // Session was deleted (e.g. from the history list) or the id is invalid —
                // surface an explicit not-found state instead of an empty scaffold.
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    notFound = true
                )
                return
            }

            val sets = workoutRepository.getSetsForSessionList(sessionId)
            val volume = workoutRepository.getTotalVolumeForSession(sessionId)

            // Sets outside the exercise's history get a card of their own, in the order of their first set.
            val grouped = sets.groupBy { it.exerciseId to it.excludedFromExerciseHistory }
            val exerciseIds = sets.map { it.exerciseId }.distinct()
            val exercisesById = exerciseRepository.getExercisesByIds(exerciseIds).associateBy { it.id }

            val exercises = grouped.map { (key, exerciseSets) ->
                val (exerciseId, excluded) = key
                val exercise = exercisesById[exerciseId] ?: Exercise(
                    id = exerciseId,
                    name = strings.get(UxR.string.history_unknown_exercise),
                    primaryMuscleGroup = com.thrym.app.domain.model.MuscleGroup.BRUST,
                    category = com.thrym.app.domain.model.ExerciseCategory.LANGHANTEL
                )
                ExerciseDetail(
                    exercise = exercise,
                    sets = exerciseSets.sortedBy { it.setNumber },
                    hasRecord = !excluded && bringsRecord(session, exercise, exerciseSets),
                    excludedFromExerciseHistory = excluded
                )
            }

            _uiState.update {
                it.copy(
                    session = session,
                    exercises = exercises,
                    totalVolume = volume,
                    isLoading = false
                )
            }
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                error = e.toAppError().toUserMessage(strings.get(UxR.string.history_action_load_detail), strings)
            )
        }
    }

    /**
     * Whether the workout beat a record when it was done, by the rule of the marker in the running
     * workout (`SessionSetBadges`): a set holds a line of [SessionRecords], so volume does not
     * count and neither does the first workout of an exercise. The stored records only keep the
     * best of all time and cannot tell. Later workouts take nothing away here.
     */
    private suspend fun bringsRecord(session: WorkoutSession, exercise: Exercise, sets: List<WorkoutSet>): Boolean {
        val earlier = statisticsRepository.getSetsForExerciseList(exercise.id)
            .filter { it.sessionId != session.id && it.completedAt.isBefore(session.startTime) }
        return SessionRecords.summarize(
            sessionId = session.id,
            exerciseIdsInOrder = listOf(exercise.id),
            sets = (earlier + sets).map { it.toRecordInput() },
            addedLoadExerciseIds = if (exercise.tracksAddedLoad) listOf(exercise.id) else emptyList()
        ).exercises.any { records -> records.lines.any { it.setId != null } }
    }

    private fun WorkoutSet.toRecordInput() = RecordSetInput(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        weightKg = weightKg,
        reps = reps,
        setType = setType.name,
        completedAtEpochMillis = completedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        sessionFinished = true
    )

    /** Maps a stored suggestion to the read-only review row used by the detail screen. */
    private fun ProgressionSuggestion.toDetailItem(
        exerciseName: String?
    ): ProgressionReviewItemUi {
        val proposed = (outcome as? ProgressionOutcome.ProposeChange)?.proposedTarget
        return ProgressionReviewItemUi(
            id = id,
            sourceSessionId = sourceTarget.sessionId,
            planId = sourceTarget.planId,
            exerciseId = sourceTarget.exerciseId,
            exerciseName = exerciseName,
            orderIndex = sourceTarget.orderIndex,
            scheme = sourceTarget.config.scheme,
            source = sourceTarget.target,
            proposed = proposed,
            countedSets = countedSets,
            reasonCode = outcome.reasonCode,
            reasonArguments = outcome.reasonArguments,
            status = status,
            // History is read-only: decision actions stay in the review screen.
            canDecide = false,
            configuredStep = sourceTarget.config.configuredStep()
        )
    }

    private fun ProgressionConfig.configuredStep(): WeightStep? = when (this) {
        is ProgressionConfig.Linear -> step
        is ProgressionConfig.DoubleProgression -> step
        is ProgressionConfig.TotalReps -> step
        is ProgressionConfig.RpeRir -> step
        is ProgressionConfig.TrainingMax -> step
        is ProgressionConfig.Manual,
        is ProgressionConfig.Invalid -> null
    }
}
