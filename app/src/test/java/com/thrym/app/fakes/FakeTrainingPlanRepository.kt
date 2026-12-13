package com.thrym.app.fakes

import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.shared.plans.PlanCategories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeTrainingPlanRepository : TrainingPlanRepository {

    private val plans = MutableStateFlow<List<TrainingPlan>>(emptyList())
    private var nextId = 1L

    override fun getAllPlans(): Flow<List<TrainingPlan>> = plans

    override suspend fun getPlanById(id: Long): TrainingPlan? {
        return plans.value.find { it.id == id }
    }

    override suspend fun savePlan(plan: TrainingPlan): Long {
        val id = if (plan.id == 0L) nextId++ else plan.id
        val saved = plan.copy(id = id)
        val current = plans.value.toMutableList()
        current.removeAll { it.id == id }
        current.add(saved)
        plans.value = current
        return id
    }

    override suspend fun deletePlan(planId: Long) {
        plans.value = plans.value.filter { it.id != planId }
    }

    override suspend fun setCategory(planId: Long, category: String?) {
        val resolved = PlanCategories.resolve(category, plans.value.filterNot { it.id == planId }.map { it.category })
        plans.value = plans.value.map { if (it.id == planId) it.copy(category = resolved) else it }
    }

    override suspend fun renameCategory(from: String, to: String) {
        val renamed = PlanCategories.renamed(plans.value.map { it.category }, from, to)
        plans.value = plans.value.zip(renamed) { plan, category -> plan.copy(category = category) }
    }
}
