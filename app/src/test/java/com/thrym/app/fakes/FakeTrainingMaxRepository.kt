package com.thrym.app.fakes

import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.trainingmax.WorkoutStartFlowFactory
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A user without programs unless the test sets something else; the calls are recorded. */
class FakeTrainingMaxRepository : TrainingMaxRepository {
    var automaticIncreaseCalls = 0
        private set
    var automaticIncreases: Map<Long, Double> = emptyMap()
    val trainingMaxes = MutableStateFlow<List<BackupTrainingMax>>(emptyList())
    val programs = MutableStateFlow<List<ProgramStatus>>(emptyList())
    val suggestions = MutableStateFlow<List<OpenTrainingMaxSuggestion>>(emptyList())
    /** Every call of [setTrainingMaxes], oldest first. */
    val savedTrainingMaxes = mutableListOf<Map<Long, Double>>()
    var failSave = false
    /** What a start needs; by default nothing. */
    var preparation: (planId: Long, metaPlanId: Long?, week: Int?) -> WorkoutStartPreparation =
        { planId, metaPlanId, _ -> WorkoutStartPreparation(planId = planId, metaPlanId = metaPlanId) }
    var firstTrainingMaxKg: (exerciseId: Long, sharePercent: Double) -> Double? = { _, _ -> null }

    override fun observeTrainingMaxes(): Flow<List<BackupTrainingMax>> = trainingMaxes
    override fun observePrograms(): Flow<List<ProgramStatus>> = programs
    override fun observeSuggestions(): Flow<List<OpenTrainingMaxSuggestion>> = suggestions
    override suspend fun prepareStart(planId: Long, metaPlanId: Long?, week: Int?) = preparation(planId, metaPlanId, week)
    override suspend fun firstTrainingMaxKg(exerciseId: Long, sharePercent: Double): Double? =
        firstTrainingMaxKg.invoke(exerciseId, sharePercent)
    override suspend fun setTrainingMaxes(valuesKg: Map<Long, Double>) {
        if (failSave) throw IllegalStateException("Injected setTrainingMaxes failure")
        savedTrainingMaxes += valuesKg
        // A decision closes every open suggestion of the exercise.
        suggestions.update { open -> open.filterNot { it.suggestion.exerciseId in valuesKg } }
    }
    override suspend fun applyAutomaticIncreases(): Map<Long, Double> {
        automaticIncreaseCalls++
        return automaticIncreases
    }
    override suspend fun setProgramWeek(metaPlanId: Long, week: Int) {
        if (failSave) throw IllegalStateException("Injected setProgramWeek failure")
        programs.update { all ->
            all.map { if (it.metaPlanId == metaPlanId) it.copy(week = week, donePlanIds = emptyList()) else it }
        }
    }
}

/** Starts at once, like for a user without programs, unless [trainingMaxRepository] says otherwise. */
fun testWorkoutStartFlowFactory(
    workoutRepository: WorkoutRepository,
    trainingMaxRepository: TrainingMaxRepository = FakeTrainingMaxRepository(),
    exerciseRepository: ExerciseRepository = FakeExerciseRepository(),
    metaTrainingPlanRepository: MetaTrainingPlanRepository = FakeMetaTrainingPlanRepository()
) = WorkoutStartFlowFactory(
    workoutRepository, trainingMaxRepository, metaTrainingPlanRepository, exerciseRepository, FakeAppPreferencesRepository()
)
