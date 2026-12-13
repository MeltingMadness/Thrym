package com.thrym.app.domain.repository

import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaPlanRotationEvent
import kotlinx.coroutines.flow.Flow

interface MetaTrainingPlanRepository {
    fun getAllMetaPlans(): Flow<List<MetaTrainingPlan>>
    fun observeLastRotationEventPerMetaPlanSubPlan(): Flow<List<MetaPlanRotationEvent>>
    suspend fun getMetaPlanById(id: Long): MetaTrainingPlan?
    suspend fun saveMetaPlan(plan: MetaTrainingPlan): Long

    /**
     * Deletes the meta plan. Its plans stay, unless [deletePlans] is set: then the plans no other
     * meta plan uses are deleted in the same transaction. Workout history is kept either way.
     */
    suspend fun deleteMetaPlan(metaPlanId: Long, deletePlans: Boolean = false)

    /** As [TrainingPlanRepository.setCategory]; items, week and cycle of the meta plan stay. */
    suspend fun setCategory(metaPlanId: Long, category: String?) { error("Plan categories are not supported") }

    /** As [TrainingPlanRepository.renameCategory], for the categories of the meta plans. */
    suspend fun renameCategory(from: String, to: String) { error("Plan categories are not supported") }
    suspend fun skipCurrentSubPlan(metaPlanId: Long, expectedTrainingPlanId: Long): Boolean
}
