package com.thrym.app.fakes

import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** A user without programs, whose calls are counted. */
class FakeTrainingMaxRepository : TrainingMaxRepository {
    var automaticIncreaseCalls = 0
        private set

    override fun observeTrainingMaxes(): Flow<List<BackupTrainingMax>> = MutableStateFlow(emptyList())
    override fun observePrograms(): Flow<List<ProgramStatus>> = MutableStateFlow(emptyList())
    override fun observeSuggestions(): Flow<List<OpenTrainingMaxSuggestion>> = MutableStateFlow(emptyList())
    override suspend fun prepareStart(planId: Long, metaPlanId: Long?, week: Int?) =
        WorkoutStartPreparation(planId = planId, metaPlanId = metaPlanId)
    override suspend fun firstTrainingMaxKg(exerciseId: Long, sharePercent: Double): Double? = null
    override suspend fun setTrainingMaxes(valuesKg: Map<Long, Double>) = Unit
    override suspend fun applyAutomaticIncreases(): Map<Long, Double> {
        automaticIncreaseCalls++
        return emptyMap()
    }
    override suspend fun setProgramWeek(metaPlanId: Long, week: Int) = Unit
}
