package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.dao.MetaTrainingPlanWithItems
import com.thrym.app.data.local.dao.LastMetaPlanRotationEventRow
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaPlanSkipEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.domain.error.PlanInUseException
import com.thrym.app.domain.model.MetaPlanRotationEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import com.thrym.app.domain.model.MetaTrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class MetaTrainingPlanRepositoryImplTest {

    @Test
    fun `deleteMetaPlan uses atomic detach-then-delete dao method`() = runTest {
        val dao = FakeMetaTrainingPlanDao().apply {
            metaPlans[1L] = MetaTrainingPlanEntity(id = 1L, name = "Push Split", createdAt = 1L)
        }
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        repository.deleteMetaPlan(1L)

        assertEquals(listOf("atomic:1", "detach:1", "delete:1"), dao.operationOrder)
        assertTrue(dao.metaPlans.isEmpty())
    }

    @Test
    fun `deleteMetaPlan with plans deletes only plans no other meta plan uses`() = runTest {
        val dao = FakeMetaTrainingPlanDao().apply {
            metaPlans[1L] = MetaTrainingPlanEntity(id = 1L, name = "Push Pull", createdAt = 1L)
            metaPlans[2L] = MetaTrainingPlanEntity(id = 2L, name = "Ganzkörper", createdAt = 2L)
            itemsByMetaPlan[1L] = mutableListOf(
                MetaPlanItemEntity(id = 1L, metaPlanId = 1L, trainingPlanId = 10L, orderIndex = 0),
                MetaPlanItemEntity(id = 2L, metaPlanId = 1L, trainingPlanId = 20L, orderIndex = 1),
                MetaPlanItemEntity(id = 3L, metaPlanId = 1L, trainingPlanId = 10L, orderIndex = 2)
            )
            itemsByMetaPlan[2L] = mutableListOf(
                MetaPlanItemEntity(id = 4L, metaPlanId = 2L, trainingPlanId = 20L, orderIndex = 0)
            )
        }
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        repository.deleteMetaPlan(1L, deletePlans = true)

        assertEquals(
            listOf("atomic:1", "detach:1", "delete:1", "detachPlans:[10]", "deletePlans:[10]"),
            dao.operationOrder
        )
        assertEquals(setOf(2L), dao.metaPlans.keys)
    }

    @Test
    fun `deleteMetaPlan with plans refuses while the running workout uses one of them`() = runTest {
        val dao = FakeMetaTrainingPlanDao().apply {
            metaPlans[1L] = MetaTrainingPlanEntity(id = 1L, name = "Push Pull", createdAt = 1L)
            itemsByMetaPlan[1L] = mutableListOf(
                MetaPlanItemEntity(id = 1L, metaPlanId = 1L, trainingPlanId = 10L, orderIndex = 0)
            )
            runningPlanId = 10L
        }
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        assertFailsWith<PlanInUseException> { repository.deleteMetaPlan(1L, deletePlans = true) }
        assertEquals(emptyList<String>(), dao.operationOrder)

        // Its plans stay in this case, so the running workout loses nothing.
        repository.deleteMetaPlan(1L)
        assertEquals(listOf("atomic:1", "detach:1", "delete:1"), dao.operationOrder)
    }

    @Test
    fun `saveMetaPlan takes the program position from storage, never from the form`() = runTest {
        val stored = MetaTrainingPlanEntity(
            id = 1L, name = "Block", createdAt = 42L, programCycle = 2, programWeek = 3,
            programWeekStartedAt = 900L, programCycleStartedAt = 700L, category = "Kraft"
        )
        val dao = FakeMetaTrainingPlanDao().apply { metaPlans[1L] = stored }
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        // An editor opened in week 1 saves after the week moved on.
        repository.saveMetaPlan(MetaTrainingPlan(id = 1L, name = "Neu", category = null, programCycle = 1, programWeek = 1))

        assertEquals(stored.copy(name = "Neu", category = null), dao.metaPlans.getValue(1L))

        val newId = repository.saveMetaPlan(MetaTrainingPlan(name = "Frisch", programCycle = 5, programWeek = 4))
        val fresh = requireNotNull(repository.getMetaPlanById(newId))
        assertEquals(listOf(1, 1), listOf(fresh.programCycle, fresh.programWeek))
    }

    @Test
    fun `getAllMetaPlans passes the creation time on`() = runTest {
        val dao = FakeMetaTrainingPlanDao().apply {
            metaPlans[1L] = MetaTrainingPlanEntity(id = 1L, name = "Push Split", createdAt = 42L)
        }

        assertEquals(42L, MetaTrainingPlanRepositoryImpl(dao).getAllMetaPlans().first().single().createdAt)
    }

    @Test
    fun `skipCurrentSubPlan delegates to transactional dao method`() = runTest {
        val dao = mockk<MetaTrainingPlanDao>()
        coEvery { dao.skipCurrentSubPlanIfCurrent(5L, 10L, any<Long>()) } returns true
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        val skipped = repository.skipCurrentSubPlan(
            metaPlanId = 5L,
            expectedTrainingPlanId = 10L
        )

        assertTrue(skipped)
        coVerify(exactly = 1) { dao.skipCurrentSubPlanIfCurrent(5L, 10L, any<Long>()) }
    }

    @Test
    fun `skipCurrentSubPlan rejects stale expected plan without inserting skip`() = runTest {
        val dao = mockk<MetaTrainingPlanDao>()
        coEvery { dao.skipCurrentSubPlanIfCurrent(5L, 20L, any<Long>()) } returns false
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        val skipped = repository.skipCurrentSubPlan(
            metaPlanId = 5L,
            expectedTrainingPlanId = 20L
        )

        assertFalse(skipped)
        coVerify(exactly = 0) { dao.insertMetaPlanSkip(match { it.trainingPlanId == 20L }) }
    }

    @Test
    fun `observeLastRotationEventPerMetaPlanSubPlan maps dao rows`() = runTest {
        val dao = mockk<MetaTrainingPlanDao>()
        val rows = listOf(
            LastMetaPlanRotationEventRow(trainingPlanId = 10L, metaPlanId = 5L, lastEventAt = 200L),
            LastMetaPlanRotationEventRow(trainingPlanId = 20L, metaPlanId = 5L, lastEventAt = 100L)
        )
        every { dao.observeRotationEvents() } returns flowOf(rows)
        val repository = MetaTrainingPlanRepositoryImpl(dao)

        val events = repository.observeLastRotationEventPerMetaPlanSubPlan().first()

        assertEquals(
            listOf(
                MetaPlanRotationEvent(trainingPlanId = 10L, metaPlanId = 5L, lastEventAt = 200L),
                MetaPlanRotationEvent(trainingPlanId = 20L, metaPlanId = 5L, lastEventAt = 100L)
            ),
            events
        )
    }

    @Test
    fun `rotation events of a clock that was ahead do not count`() = runTest {
        val dao = mockk<MetaTrainingPlanDao>()
        every { dao.observeRotationEvents() } returns flowOf(
            listOf(100L, 300L, 9_000L).map { LastMetaPlanRotationEventRow(trainingPlanId = 10L, metaPlanId = 5L, lastEventAt = it) }
        )
        val repository = MetaTrainingPlanRepositoryImpl(dao, nowEpochMillis = { 1_000L })

        val events = repository.observeLastRotationEventPerMetaPlanSubPlan().first()

        assertEquals(listOf(MetaPlanRotationEvent(trainingPlanId = 10L, metaPlanId = 5L, lastEventAt = 300L)), events)
    }

    @Test
    fun `saveMetaPlan refuses a blank name`() = runTest {
        val dao = FakeMetaTrainingPlanDao()

        assertFailsWith<IllegalArgumentException> { MetaTrainingPlanRepositoryImpl(dao).saveMetaPlan(MetaTrainingPlan(name = " ")) }

        assertTrue(dao.metaPlans.isEmpty())
    }

    private class FakeMetaTrainingPlanDao : MetaTrainingPlanDao {
        val metaPlans = linkedMapOf<Long, MetaTrainingPlanEntity>()
        val itemsByMetaPlan = linkedMapOf<Long, MutableList<MetaPlanItemEntity>>()
        val skipsByMetaPlan = linkedMapOf<Long, MutableList<MetaPlanSkipEntity>>()
        val operationOrder = mutableListOf<String>()
        private val metaPlansFlow = MutableStateFlow<List<MetaTrainingPlanEntity>>(emptyList())
        private val rotationEventsFlow =
            MutableStateFlow<List<LastMetaPlanRotationEventRow>>(emptyList())
        var nextMetaPlanId = 100L
        var nextItemId = 1000L
        var nextSkipId = 10000L

        private fun publish() {
            metaPlansFlow.value = metaPlans.values.sortedByDescending { it.createdAt }
        }

        private fun publishRotationEvents() {
            rotationEventsFlow.value = skipsByMetaPlan.values.flatten().map { skip ->
                LastMetaPlanRotationEventRow(
                    trainingPlanId = skip.trainingPlanId,
                    metaPlanId = skip.metaPlanId,
                    lastEventAt = skip.skippedAt
                )
            }
        }

        override fun getAllMetaPlans(): Flow<List<MetaTrainingPlanEntity>> {
            publish()
            return metaPlansFlow
        }

        override fun getAllMetaPlansWithItems(): Flow<List<MetaTrainingPlanWithItems>> =
            MutableStateFlow(metaPlans.values.map { plan ->
                MetaTrainingPlanWithItems(
                    metaPlan = plan,
                    items = itemsByMetaPlan[plan.id]?.sortedBy { it.orderIndex } ?: emptyList()
                )
            })

        override suspend fun getAllMetaPlansList(): List<MetaTrainingPlanEntity> =
            metaPlans.values.sortedBy { it.id }

        override suspend fun getAllMetaPlanItemsList(): List<MetaPlanItemEntity> =
            itemsByMetaPlan.values.flatten().sortedBy { it.id }

        override suspend fun getMetaPlanById(id: Long): MetaTrainingPlanEntity? = metaPlans[id]

        override suspend fun getMetaPlanWithItemsById(id: Long): MetaTrainingPlanWithItems? =
            metaPlans[id]?.let { plan ->
                MetaTrainingPlanWithItems(
                    metaPlan = plan,
                    items = itemsByMetaPlan[id]?.sortedBy { it.orderIndex } ?: emptyList()
                )
            }

        override suspend fun getItemsForMetaPlan(metaPlanId: Long): List<MetaPlanItemEntity> =
            itemsByMetaPlan[metaPlanId]?.sortedBy { it.orderIndex } ?: emptyList()

        override fun observeRotationEvents():
            Flow<List<LastMetaPlanRotationEventRow>> {
            publishRotationEvents()
            return rotationEventsFlow
        }

        override suspend fun hasActiveSession(): Boolean = false

        override suspend fun getLastRotationEventsForMetaPlan(
            metaPlanId: Long,
            now: Long
        ): List<LastMetaPlanRotationEventRow> =
            skipsByMetaPlan[metaPlanId]
                ?.map { skip ->
                    LastMetaPlanRotationEventRow(
                        trainingPlanId = skip.trainingPlanId,
                        metaPlanId = skip.metaPlanId,
                        lastEventAt = skip.skippedAt
                    )
                }
                ?: emptyList()

        override suspend fun insertMetaPlanSkip(skip: MetaPlanSkipEntity) {
            val id = nextSkipId++
            skipsByMetaPlan
                .getOrPut(skip.metaPlanId) { mutableListOf() }
                .add(skip.copy(id = id))
            publishRotationEvents()
        }

        override suspend fun getAllMetaPlanSkipsList(): List<MetaPlanSkipEntity> =
            skipsByMetaPlan.values.flatten().sortedBy { it.id }

        override suspend fun replaceAllMetaPlanSkips(skips: List<MetaPlanSkipEntity>) {
            skipsByMetaPlan.clear()
            skips.groupBy { it.metaPlanId }.forEach { (metaPlanId, list) ->
                skipsByMetaPlan[metaPlanId] = list.toMutableList()
            }
            publishRotationEvents()
        }

        override suspend fun deleteAllMetaPlanSkips() {
            skipsByMetaPlan.clear()
            publishRotationEvents()
        }

        override suspend fun insertMetaPlan(plan: MetaTrainingPlanEntity): Long {
            val id = nextMetaPlanId++
            metaPlans[id] = plan.copy(id = id)
            publish()
            return id
        }

        override suspend fun replaceAllMetaPlans(plans: List<MetaTrainingPlanEntity>) {
            metaPlans.clear()
            plans.forEach { metaPlans[it.id] = it }
            publish()
        }

        override suspend fun updateMetaPlan(plan: MetaTrainingPlanEntity) {
            metaPlans[plan.id] = plan
            publish()
        }

        override suspend fun insertItems(items: List<MetaPlanItemEntity>) {
            items.forEach { item ->
                val id = nextItemId++
                itemsByMetaPlan.getOrPut(item.metaPlanId) { mutableListOf() }
                    .add(item.copy(id = id))
            }
        }

        override suspend fun replaceAllItems(items: List<MetaPlanItemEntity>) {
            itemsByMetaPlan.clear()
            items.groupBy { it.metaPlanId }.forEach { (metaPlanId, list) ->
                itemsByMetaPlan[metaPlanId] = list.toMutableList()
            }
        }

        override suspend fun deleteItemsForMetaPlan(metaPlanId: Long) {
            itemsByMetaPlan[metaPlanId] = mutableListOf()
        }

        override suspend fun deleteAllMetaPlanItems() {
            itemsByMetaPlan.clear()
        }

        override suspend fun deleteMetaPlan(metaPlanId: Long) {
            operationOrder += "delete:$metaPlanId"
            metaPlans.remove(metaPlanId)
            itemsByMetaPlan.remove(metaPlanId)
            publish()
        }

        override suspend fun detachSessionsFromMetaPlan(metaPlanId: Long) {
            operationOrder += "detach:$metaPlanId"
        }

        var runningPlanId: Long? = null
        override suspend fun arePlansUsedByRunningWorkout(planIds: List<Long>): Boolean = runningPlanId in planIds

        override suspend fun detachSessionsFromPlans(planIds: List<Long>) {
            operationOrder += "detachPlans:$planIds"
        }

        override suspend fun deletePlans(planIds: List<Long>) {
            operationOrder += "deletePlans:$planIds"
        }

        override suspend fun deleteMetaPlanAndDetachSessions(metaPlanId: Long) {
            operationOrder += "atomic:$metaPlanId"
            super.deleteMetaPlanAndDetachSessions(metaPlanId)
        }

        override suspend fun deleteAllMetaPlans() {
            metaPlans.clear()
            publish()
        }

        override suspend fun replaceMetaPlanAndItems(
            plan: MetaTrainingPlanEntity,
            items: List<MetaPlanItemEntity>
        ): Long = super.replaceMetaPlanAndItems(plan, items)
    }
}
