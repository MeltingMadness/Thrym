package com.thrym.app.domain.repository

import com.thrym.app.domain.model.TrainingPlan
import kotlinx.coroutines.flow.Flow

interface TrainingPlanRepository {
    fun getAllPlans(): Flow<List<TrainingPlan>>
    suspend fun getPlanById(id: Long): TrainingPlan?
    suspend fun savePlan(plan: TrainingPlan): Long
    suspend fun applyPerformedSetTargets(sessionId: Long) { error("Applying performed sets is not supported") }

    /** Plan targets of a workout whose coach step is accepted; [applyPerformedSetTargets] leaves them alone. */
    suspend fun coachAdjustedTargetIds(sessionId: Long): Set<Long> = emptySet()

    suspend fun deletePlan(planId: Long)

    /**
     * Assigns only the category, null removes it; the plan content stays untouched. A name that
     * differs from an existing one only in upper and lower case takes the existing spelling.
     */
    suspend fun setCategory(planId: Long, category: String?) { error("Plan categories are not supported") }

    /**
     * Renames a category of all plans in one step. If [to] exists already, both become one.
     * Meta plans have categories of their own.
     */
    suspend fun renameCategory(from: String, to: String) { error("Plan categories are not supported") }
}
