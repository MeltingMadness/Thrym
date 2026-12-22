package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MetaPlanRotationEvent
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.shared.plans.PlanCategories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class MetaTrainingPlanRepositoryImpl(
    private val metaTrainingPlanDao: MetaTrainingPlanDao,
    /** Every change here can finish the week of a program. Null only in tests without programs. */
    private val trainingMaxRepository: TrainingMaxRepositoryImpl? = null,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis
) : MetaTrainingPlanRepository {

    override fun getAllMetaPlans(): Flow<List<MetaTrainingPlan>> {
        return metaTrainingPlanDao.getAllMetaPlansWithItems().map { plans ->
            plans.map { relation ->
                val normalizedItems = normalizeItems(
                    relation.items
                        .sortedBy { it.orderIndex }
                        .map { it.toDomain() }
                )
                relation.metaPlan.toDomain(
                    items = normalizedItems.map { item ->
                        MetaPlanItemEntity.fromDomain(metaPlanId = relation.metaPlan.id, item = item)
                    }
                )
            }
        }
    }

    override fun observeLastRotationEventPerMetaPlanSubPlan(): Flow<List<MetaPlanRotationEvent>> =
        metaTrainingPlanDao.observeRotationEvents().map { rows ->
            val now = nowEpochMillis()
            rows.filter { it.lastEventAt <= now }
                .groupBy { it.trainingPlanId to it.metaPlanId }
                .map { (ids, events) ->
                    MetaPlanRotationEvent(
                        trainingPlanId = ids.first,
                        metaPlanId = ids.second,
                        lastEventAt = events.maxOf { it.lastEventAt }
                    )
                }
        }

    override suspend fun getMetaPlanById(id: Long): MetaTrainingPlan? {
        val relation = metaTrainingPlanDao.getMetaPlanWithItemsById(id) ?: return null
        val normalizedItems = normalizeItems(
            relation.items
                .sortedBy { it.orderIndex }
                .map { it.toDomain() }
        ).map { item ->
            MetaPlanItemEntity.fromDomain(metaPlanId = relation.metaPlan.id, item = item)
        }
        return relation.metaPlan.toDomain(normalizedItems)
    }

    override suspend fun saveMetaPlan(plan: MetaTrainingPlan): Long {
        require(plan.name.isNotBlank()) { "Meta plan name must not be blank" }
        val category = PlanCategories.resolve(
            plan.category,
            if (plan.category.isNullOrBlank()) emptyList()
            else metaTrainingPlanDao.getAllMetaPlansList().filterNot { it.id == plan.id }.map { it.category }
        )
        val entity = if (plan.id == 0L) {
            MetaTrainingPlanEntity(
                id = 0L,
                name = plan.name,
                createdAt = nowEpochMillis(),
                category = category
            )
        } else {
            val existing = metaTrainingPlanDao.getMetaPlanById(plan.id)
                ?: throw IllegalStateException("Meta plan ${plan.id} does not exist")
            // Cycle, week and their start stay as stored, whatever the form still holds.
            existing.copy(name = plan.name, category = category)
        }

        val itemEntities = normalizeItems(plan.items).map { item ->
            MetaPlanItemEntity.fromDomain(
                metaPlanId = 0L,
                item = item.copy(id = 0L)
            )
        }

        return trainingMaxRepository.advancingWeeksIfPresent {
            metaTrainingPlanDao.replaceMetaPlanAndItems(entity, itemEntities)
        }
    }

    override suspend fun deleteMetaPlan(metaPlanId: Long, deletePlans: Boolean) {
        trainingMaxRepository.advancingWeeksIfPresent {
            if (deletePlans) {
                metaTrainingPlanDao.deleteMetaPlanWithExclusivePlans(metaPlanId)
            } else {
                metaTrainingPlanDao.deleteMetaPlanAndDetachSessions(metaPlanId)
            }
        }
    }

    override suspend fun setCategory(metaPlanId: Long, category: String?) =
        metaTrainingPlanDao.setMetaPlanCategory(metaPlanId, category)

    override suspend fun renameCategory(from: String, to: String) =
        metaTrainingPlanDao.renameMetaPlanCategory(from, to)

    override suspend fun skipCurrentSubPlan(
        metaPlanId: Long,
        expectedTrainingPlanId: Long
    ): Boolean = trainingMaxRepository.advancingWeeksIfPresent {
        metaTrainingPlanDao.skipCurrentSubPlanIfCurrent(
            metaPlanId = metaPlanId,
            expectedTrainingPlanId = expectedTrainingPlanId,
            skippedAt = nowEpochMillis()
        )
    }

    private fun normalizeItems(items: List<MetaTrainingPlanItem>) =
        items.mapIndexed { index, item -> item.copy(orderIndex = index) }
}
