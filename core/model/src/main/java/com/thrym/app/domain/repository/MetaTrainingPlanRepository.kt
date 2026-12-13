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
    suspend fun skipCurrentSubPlan(metaPlanId: Long, expectedTrainingPlanId: Long): Boolean
}
