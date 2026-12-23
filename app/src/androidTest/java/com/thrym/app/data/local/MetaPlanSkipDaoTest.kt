package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.domain.error.PlanInUseException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MetaPlanSkipDaoTest {

    private lateinit var database: ThrymDatabase
    private lateinit var dao: MetaTrainingPlanDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        dao = database.metaTrainingPlanDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun oneItemMetaPlanRejectsSkip() = runBlocking {
        val planId = insertPlan("Plan A")
        val metaPlanId = seedMetaPlan(planId)

        val skipped = dao.skipCurrentSubPlanIfCurrent(
            metaPlanId = metaPlanId,
            expectedTrainingPlanId = planId,
            skippedAt = 100L
        )

        assertFalse(skipped)
        assertEquals(0, skipCount())
    }

    @Test
    fun missingMembershipRejectsSkip() = runBlocking {
        val planId = insertPlan("Plan A")
        val missingPlanId = insertPlan("Not In Rotation")
        val metaPlanId = seedMetaPlan(planId)

        val skipped = dao.skipCurrentSubPlanIfCurrent(
            metaPlanId = metaPlanId,
            expectedTrainingPlanId = missingPlanId,
            skippedAt = 100L
        )

        assertFalse(skipped)
        assertEquals(0, skipCount())
    }

    @Test
    fun secondCallWithSameStaleExpectedPlanRejectedAfterRotationAdvances() = runBlocking {
        val planAId = insertPlan("Plan A")
        val planBId = insertPlan("Plan B")
        val metaPlanId = seedMetaPlan(planAId, planBId)

        assertTrue(
            dao.skipCurrentSubPlanIfCurrent(
                metaPlanId = metaPlanId,
                expectedTrainingPlanId = planAId,
                skippedAt = 100L
            )
        )
        val secondResult = dao.skipCurrentSubPlanIfCurrent(
            metaPlanId = metaPlanId,
            expectedTrainingPlanId = planAId,
            skippedAt = 101L
        )

        assertFalse(secondResult)
        assertEquals(1, skipCount())
        assertEquals(listOf(planAId), skippedTrainingPlanIds())
    }

    @Test
    fun equalMillisecondTimestampsAreNormalizedToIncreasingAnchors() = runBlocking {
        val planAId = insertPlan("Plan A")
        val planBId = insertPlan("Plan B")
        val metaPlanId = seedMetaPlan(planAId, planBId)

        assertTrue(
            dao.skipCurrentSubPlanIfCurrent(
                metaPlanId = metaPlanId,
                expectedTrainingPlanId = planAId,
                skippedAt = 100L
            )
        )
        assertTrue(
            dao.skipCurrentSubPlanIfCurrent(
                metaPlanId = metaPlanId,
                expectedTrainingPlanId = planBId,
                skippedAt = 100L
            )
        )

        assertEquals(listOf(100L, 101L), skippedAtValues())
    }

    @Test
    fun skipNeverCreatesOrChangesWorkoutSession() = runBlocking {
        val planAId = insertPlan("Plan A")
        val planBId = insertPlan("Plan B")
        val metaPlanId = seedMetaPlan(planAId, planBId)
        val session = WorkoutSessionEntity(
            startTime = 1000L,
            endTime = 2000L,
            durationSeconds = 1L,
            name = "Meta Session",
            notes = "keep notes",
            planId = planAId,
            metaPlanId = metaPlanId
        )
        val sessionId = database.workoutSessionDao().insert(session)

        // The completed planA session makes planB the current rotation target.
        assertTrue(
            dao.skipCurrentSubPlanIfCurrent(
                metaPlanId = metaPlanId,
                expectedTrainingPlanId = planBId,
                skippedAt = 3000L
            )
        )

        val before = database.workoutSessionDao().getSessionById(sessionId)
        assertEquals(session.copy(id = sessionId), before)
        val sessions = database.workoutSessionDao().getAllCompletedSessionsList()
        assertEquals(1, sessions.size)
        assertEquals(session.copy(id = sessionId), sessions.single())
        assertEquals(null, database.workoutSessionDao().getActiveSession())
    }

    @Test
    fun nothingIsSkippedDuringAWorkout() = runBlocking {
        val planAId = insertPlan("Plan A")
        val metaPlanId = seedMetaPlan(planAId, insertPlan("Plan B"))
        database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1000L, planId = planAId, metaPlanId = metaPlanId))

        assertFalse(dao.skipCurrentSubPlanIfCurrent(metaPlanId, planAId, skippedAt = 2000L))
        assertEquals(0, skipCount())
    }

    @Test
    fun aMetaPlanWithOneWorkoutTwiceHasNothingToSkip() = runBlocking {
        val planAId = insertPlan("Plan A")
        val metaPlanId = seedMetaPlan(planAId, planAId)

        assertFalse(dao.skipCurrentSubPlanIfCurrent(metaPlanId, planAId, skippedAt = 2000L))
        assertEquals(0, skipCount())
    }

    /** A workout logged with a clock that was ahead must not hold its place until that time comes. */
    @Test
    fun aFutureEventDoesNotCountForTheRotation() = runBlocking {
        val planAId = insertPlan("Plan A")
        val planBId = insertPlan("Plan B")
        val metaPlanId = seedMetaPlan(planAId, planBId)
        fun session(planId: Long, start: Long) = WorkoutSessionEntity(
            startTime = start, endTime = start + 1L, durationSeconds = 1L, planId = planId, metaPlanId = metaPlanId
        )
        database.workoutSessionDao().insert(session(planAId, 9_000L))
        database.workoutSessionDao().insert(session(planBId, 1_000L))

        assertTrue(dao.skipCurrentSubPlanIfCurrent(metaPlanId, planAId, skippedAt = 2_000L))
        assertEquals(listOf(2_000L), skippedAtValues())
    }

    /** Two workouts can start in the same moment after an import. The last one added is the newest, as on iOS. */
    @Test
    fun ofTwoWorkoutsWithTheSameStartTheLastOneIsTheNewest() = runBlocking {
        val sessions = database.workoutSessionDao()
        val ids = listOf("First", "Second").map { name ->
            sessions.insert(WorkoutSessionEntity(startTime = 1_000L, endTime = 2_000L, durationSeconds = 1L, name = name))
        }

        assertEquals(ids[1], sessions.getLastCompletedSession()!!.id)
        assertEquals(ids.reversed(), sessions.getAllCompletedSessionsList().map { it.id })
    }

    @Test
    fun mixedSessionAndSkipEventsAggregateToMaxPerSubPlan() = runBlocking {
        val planAId = insertPlan("Plan A")
        val planBId = insertPlan("Plan B")
        val metaPlanId = seedMetaPlan(planAId, planBId)
        database.workoutSessionDao().insert(
            WorkoutSessionEntity(
                startTime = 1000L,
                endTime = 2000L,
                durationSeconds = 1L,
                planId = planAId,
                metaPlanId = metaPlanId
            )
        )
        database.workoutSessionDao().insert(
            WorkoutSessionEntity(
                startTime = 2000L,
                endTime = 3000L,
                durationSeconds = 1L,
                planId = planBId,
                metaPlanId = metaPlanId
            )
        )

        // planA is current after the two sessions; the skip is newer than its session.
        assertTrue(
            dao.skipCurrentSubPlanIfCurrent(
                metaPlanId = metaPlanId,
                expectedTrainingPlanId = planAId,
                skippedAt = 3000L
            )
        )

        val expected = mapOf(
            planAId to 3000L,
            planBId to 2000L
        )
        val suspendAggregate = dao.getLastRotationEventsForMetaPlan(metaPlanId, now = 3000L)
            .associate { it.trainingPlanId to it.lastEventAt }
        assertEquals(expected, suspendAggregate)

        // The flow has every event; the repository takes the last ones.
        assertEquals(
            setOf(planAId to 1000L, planBId to 2000L, planAId to 3000L),
            dao.observeRotationEvents().first().map { it.trainingPlanId to it.lastEventAt }.toSet()
        )
    }

    @Test
    fun deletingWithPlansKeepsSharedPlansAndHistory() = runBlocking {
        val exclusiveId = insertPlan("Push")
        val sharedId = insertPlan("Pull")
        val freeId = insertPlan("Free")
        val metaPlanId = seedMetaPlan(exclusiveId, sharedId, exclusiveId)
        val otherMetaPlanId = seedMetaPlan(sharedId)
        val sessionIds = listOf(exclusiveId, sharedId).map { planId ->
            database.workoutSessionDao().insert(
                WorkoutSessionEntity(
                    startTime = 1000L,
                    endTime = 2000L,
                    durationSeconds = 1L,
                    planId = planId,
                    metaPlanId = metaPlanId
                )
            )
        }

        dao.deleteMetaPlanWithExclusivePlans(metaPlanId)

        assertEquals(null, database.trainingPlanDao().getPlanById(exclusiveId))
        assertTrue(listOf(sharedId, freeId).all { database.trainingPlanDao().getPlanById(it) != null })
        assertEquals(listOf(otherMetaPlanId), dao.getAllMetaPlanItemsList().map { it.metaPlanId })
        val sessions = sessionIds.map { database.workoutSessionDao().getSessionById(it)!! }
        assertEquals(listOf(null, sharedId), sessions.map { it.planId })
        assertEquals(listOf(null, null), sessions.map { it.metaPlanId })
    }

    @Test
    fun plansOfTheRunningWorkoutAreNotDeleted() = runBlocking {
        val runningId = insertPlan("Push")
        val otherId = insertPlan("Pull")
        val metaPlanId = seedMetaPlan(runningId)
        val session = WorkoutSessionEntity(startTime = 1000L, planId = runningId)
        val sessionId = database.workoutSessionDao().insert(session)
        val plans = database.trainingPlanDao()

        assertThrows(PlanInUseException::class.java) { runBlocking { plans.deletePlanAndDetachSessions(runningId) } }
        assertThrows(PlanInUseException::class.java) { runBlocking { dao.deleteMetaPlanWithExclusivePlans(metaPlanId) } }

        assertEquals("Push", plans.getPlanById(runningId)?.name)
        assertEquals(listOf(metaPlanId), dao.getAllMetaPlansList().map { it.id })
        assertEquals(runningId, database.workoutSessionDao().getSessionById(sessionId)?.planId)

        plans.deletePlanAndDetachSessions(otherId)
        assertEquals(null, plans.getPlanById(otherId))
    }

    private suspend fun insertPlan(name: String): Long =
        database.trainingPlanDao().insertPlan(
            TrainingPlanEntity(id = 0L, name = name, createdAt = 1L)
        )

    private suspend fun seedMetaPlan(vararg trainingPlanIds: Long): Long {
        val metaPlanId = dao.insertMetaPlan(
            MetaTrainingPlanEntity(id = 0L, name = "Meta", createdAt = 1L)
        )
        dao.insertItems(
            trainingPlanIds.mapIndexed { index, trainingPlanId ->
                MetaPlanItemEntity(
                    id = 0L,
                    metaPlanId = metaPlanId,
                    trainingPlanId = trainingPlanId,
                    orderIndex = index
                )
            }
        )
        return metaPlanId
    }

    private fun skipCount(): Int =
        database.openHelper.writableDatabase.query(
            "SELECT COUNT(*) FROM meta_plan_skips"
        ).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun skippedTrainingPlanIds(): List<Long> {
        val result = mutableListOf<Long>()
        database.openHelper.writableDatabase.query(
            "SELECT trainingPlanId FROM meta_plan_skips ORDER BY id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.getLong(0))
            }
        }
        return result
    }

    private fun skippedAtValues(): List<Long> {
        val result = mutableListOf<Long>()
        database.openHelper.writableDatabase.query(
            "SELECT skippedAt FROM meta_plan_skips ORDER BY id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.getLong(0))
            }
        }
        return result
    }
}
