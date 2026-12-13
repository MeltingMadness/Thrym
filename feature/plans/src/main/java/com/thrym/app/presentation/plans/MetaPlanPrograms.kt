package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.presentation.trainingmax.ExerciseName
import com.thrym.app.presentation.trainingmax.TRAINING_MAX_SHARES
import com.thrym.app.presentation.trainingmax.TrainingMaxRequest
import com.thrym.app.presentation.trainingmax.TrainingMaxReview
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where a program with weeks stands. */
data class ProgramWeekUi(val week: Int, val weekCount: Int, val cycle: Int, val doneCount: Int)

/** The training max of one exercise of a program. */
data class ProgramTrainingMaxUi(
    val exerciseId: Long,
    val exercise: ExerciseName,
    /** Every stored value, the current one first. */
    val history: List<BackupTrainingMax>,
    /** Other exercises of the program that take their weights from this training max. */
    val usedBy: List<ExerciseName>
) {
    val currentKg: Double? get() = history.firstOrNull()?.valueKg
}

/** What a meta plan shows on top if its plans go by weeks or by a training max. */
data class MetaPlanProgramUi(
    /** Null for a program that is the same every week. */
    val week: ProgramWeekUi? = null,
    /** In the order of the plans; empty for a program without percentages. */
    val trainingMaxes: List<ProgramTrainingMaxUi> = emptyList(),
    val suggestionCount: Int = 0
)

/** The stored data of all programs. */
internal data class ProgramData(
    val statuses: List<ProgramStatus> = emptyList(),
    val trainingMaxes: List<BackupTrainingMax> = emptyList(),
    val suggestions: List<OpenTrainingMaxSuggestion> = emptyList(),
    val exercises: Map<Long, Exercise> = emptyMap()
) {
    /** Null for a meta plan that is no program; [plans] are its plans. */
    fun programOf(metaPlanId: Long, plans: List<TrainingPlan>): MetaPlanProgramUi? {
        val status = statuses.find { it.metaPlanId == metaPlanId && it.weekCount > 1 }
        val usedBy = trainingMaxUsers(plans)
        if (status == null && usedBy.isEmpty()) return null
        return MetaPlanProgramUi(
            week = status?.let { ProgramWeekUi(it.week, it.weekCount, it.cycle, it.donePlanIds.size) },
            trainingMaxes = usedBy.mapNotNull { (id, users) ->
                val exercise = exercises[id] ?: return@mapNotNull null
                ProgramTrainingMaxUi(
                    exerciseId = id,
                    exercise = exercise.toName(),
                    history = trainingMaxes.filter { it.exerciseId == id }
                        .sortedWith(compareBy({ it.recordedAt }, { it.id }))
                        .asReversed(),
                    usedBy = (users - id).mapNotNull { exercises[it]?.toName() }
                )
            },
            suggestionCount = suggestions.filter(belongsTo(metaPlanId, plans)).distinctBy { it.suggestion.exerciseId }.size
        )
    }

    private fun Exercise.toName() = ExerciseName(name, isCustom)
}

/** The exercises whose training max [plans] use, each with the exercises that use it. */
private fun trainingMaxUsers(plans: List<TrainingPlan>): Map<Long, Set<Long>> {
    val users = linkedMapOf<Long, MutableSet<Long>>()
    plans.forEach { plan ->
        plan.exercises.forEach { exercise ->
            exercise.setTargets.filter { it.percent != null }.forEach { set ->
                users.getOrPut(set.percentOfExerciseId ?: exercise.exerciseId, ::linkedSetOf) += exercise.exerciseId
            }
        }
    }
    return users
}

/**
 * The suggestions to show with a meta plan: those after its cycle, and those after a workout for an
 * exercise that goes by its top set here. The latter belong to no meta plan in the data.
 */
private fun belongsTo(metaPlanId: Long, plans: List<TrainingPlan>): (OpenTrainingMaxSuggestion) -> Boolean {
    val afterWorkout = plans.flatMap { it.exercises }
        .filter { it.progressionConfig.scheme == ProgressionScheme.TM_AMRAP }
        .mapTo(mutableSetOf()) { it.exerciseId }
    return { open ->
        open.metaPlanId == metaPlanId || (open.metaPlanId == null && open.suggestion.exerciseId in afterWorkout)
    }
}

/** What is open on top of the list of meta plans, always about one of them. */
sealed interface ProgramSheet {
    val metaPlanId: Long

    data class TrainingMaxes(
        override val metaPlanId: Long,
        /** The one being changed; null shows the list. */
        val request: TrainingMaxRequest? = null,
        val isBusy: Boolean = false,
        val hasSaved: Boolean = false,
        val saveFailed: Boolean = false
    ) : ProgramSheet

    data class ChangeWeek(
        override val metaPlanId: Long,
        val isBusy: Boolean = false,
        val hasFailed: Boolean = false
    ) : ProgramSheet

    data class Suggestions(override val metaPlanId: Long) : ProgramSheet
}

/**
 * The training maxes, the weeks and the open suggestions of the programs in the list of meta plans.
 * Dismissing a sheet changes nothing, and while something is stored further taps are ignored.
 */
class MetaPlanPrograms(
    private val trainingMaxRepository: TrainingMaxRepository,
    progressionRepository: ProgressionRepository,
    private val exerciseRepository: ExerciseRepository,
    appPreferencesRepository: AppPreferencesRepository,
    private val scope: CoroutineScope
) {
    private val _sheet = MutableStateFlow<ProgramSheet?>(null)
    val sheet: StateFlow<ProgramSheet?> = _sheet.asStateFlow()

    val unitSystem: Flow<UnitSystem> = appPreferencesRepository.preferences.map { it.unitSystem }

    /** The same card as after a workout, for the meta plan of [ProgramSheet.Suggestions]. */
    val review = TrainingMaxReview(trainingMaxRepository, progressionRepository, exerciseRepository, scope)

    /** Without this data the meta plans are still there, only without their program. */
    internal fun observeData(): Flow<ProgramData> = combine(
        trainingMaxRepository.observePrograms(),
        trainingMaxRepository.observeTrainingMaxes(),
        trainingMaxRepository.observeSuggestions(),
        exerciseRepository.getAllExercises()
    ) { statuses, trainingMaxes, suggestions, exercises ->
        ProgramData(statuses, trainingMaxes, suggestions, exercises.associateBy { it.id })
    }.catch { error ->
        AppLogger.e(TAG, "Programs could not be loaded: ${error.message}", error)
        emit(ProgramData())
    }

    fun openTrainingMaxes(metaPlanId: Long) = open(ProgramSheet.TrainingMaxes(metaPlanId))

    fun openChangeWeek(metaPlanId: Long) = open(ProgramSheet.ChangeWeek(metaPlanId))

    fun openSuggestions(metaPlanId: Long, plans: List<TrainingPlan>) {
        if (_sheet.value != null) return
        review.observe(isShown = belongsTo(metaPlanId, plans))
        open(ProgramSheet.Suggestions(metaPlanId))
    }

    /** Closes the sheet; from the field of one training max it goes back to the list. */
    fun dismiss() {
        when (val current = _sheet.value) {
            is ProgramSheet.TrainingMaxes -> if (!current.isBusy) {
                _sheet.value = current.request?.let { ProgramSheet.TrainingMaxes(current.metaPlanId) }
            }
            is ProgramSheet.ChangeWeek -> if (!current.isBusy) _sheet.value = null
            is ProgramSheet.Suggestions -> {
                review.stop()
                _sheet.value = null
            }
            null -> Unit
        }
    }

    /** Asks for a new value of [item]; without a current one the past sets suggest it. */
    fun editTrainingMax(item: ProgramTrainingMaxUi) {
        val current = _sheet.value as? ProgramSheet.TrainingMaxes ?: return
        if (current.isBusy || current.request != null) return
        _sheet.value = current.copy(isBusy = true)
        scope.launch {
            val request = TrainingMaxRequest(
                exerciseId = item.exerciseId,
                exerciseName = item.exercise.name,
                isCustom = item.exercise.isCustom,
                initialKg = item.currentKg,
                suggestedKgByShare = if (item.currentKg == null) suggestions(item.exerciseId) else emptyMap(),
                usedBy = item.usedBy
            )
            updateTrainingMaxes { it.copy(request = request, isBusy = false, hasSaved = false) }
        }
    }

    fun saveTrainingMax(valuesKg: Map<Long, Double>) {
        val current = _sheet.value as? ProgramSheet.TrainingMaxes ?: return
        if (current.isBusy || current.request == null) return
        _sheet.value = current.copy(isBusy = true, saveFailed = false)
        scope.launch {
            val isSaved = attempt("Training max not saved") { trainingMaxRepository.setTrainingMaxes(valuesKg) }
            updateTrainingMaxes {
                if (isSaved) ProgramSheet.TrainingMaxes(it.metaPlanId, hasSaved = true)
                else it.copy(isBusy = false, saveFailed = true)
            }
        }
    }

    fun changeWeek(week: Int) {
        val current = _sheet.value as? ProgramSheet.ChangeWeek ?: return
        if (current.isBusy) return
        _sheet.value = current.copy(isBusy = true, hasFailed = false)
        scope.launch {
            val isChanged = attempt("Program week not changed") {
                trainingMaxRepository.setProgramWeek(current.metaPlanId, week)
            }
            _sheet.value = if (isChanged) null else current.copy(hasFailed = true)
        }
    }

    private fun open(sheet: ProgramSheet) {
        _sheet.update { it ?: sheet }
    }

    private suspend fun suggestions(exerciseId: Long): Map<Double, Double> = try {
        TRAINING_MAX_SHARES
            .mapNotNull { share -> trainingMaxRepository.firstTrainingMaxKg(exerciseId, share)?.let { share to it } }
            .toMap()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "No suggestion for a first training max: ${e.message}", e)
        emptyMap()
    }

    private suspend fun attempt(failure: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.e(TAG, "$failure: ${e.message}", e)
        false
    }

    private fun updateTrainingMaxes(change: (ProgramSheet.TrainingMaxes) -> ProgramSheet) {
        _sheet.update { if (it is ProgramSheet.TrainingMaxes) change(it) else it }
    }

    private companion object {
        const val TAG = "MetaPlanPrograms"
    }
}
