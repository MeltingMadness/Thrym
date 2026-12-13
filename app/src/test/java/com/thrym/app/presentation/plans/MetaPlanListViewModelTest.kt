package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MetaPlanRotationEvent
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MetaPlanListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var planRepo: FakeTrainingPlanRepository
    private lateinit var workoutRepo: FakeWorkoutRepository
    private lateinit var metaPlanRepo: FakeMetaTrainingPlanRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        planRepo = FakeTrainingPlanRepository()
        workoutRepo = FakeWorkoutRepository()
        metaPlanRepo = FakeMetaTrainingPlanRepository(workoutRepo, planRepo)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `nextWorkout uses last completed subplan as anchor`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val planCId = planRepo.savePlan(TrainingPlan(name = "Plan C"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planCId, orderIndex = 2)
                )
            )
        )

        val twoDaysAgo = LocalDateTime.of(LocalDate.now().minusDays(2), LocalTime.of(8, 0))
        val oneDayAgo = LocalDateTime.of(LocalDate.now().minusDays(1), LocalTime.of(8, 0))
        workoutRepo.addSession(
            WorkoutSession(
                id = 1L,
                startTime = twoDaysAgo,
                endTime = twoDaysAgo.plusHours(1),
                durationSeconds = 3600,
                planId = planAId,
                metaPlanId = metaId
            ),
            isActive = false
        )
        workoutRepo.addSession(
            WorkoutSession(
                id = 2L,
                startTime = oneDayAgo,
                endTime = oneDayAgo.plusHours(1),
                durationSeconds = 3600,
                planId = planBId,
                metaPlanId = metaId
            ),
            isActive = false
        )

        val vm = MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        val item = vm.uiState.value.items.firstOrNull { it.metaPlan.id == metaId }
        assertNotNull(item)
        assertEquals(planCId, item?.nextWorkout?.plan?.id)
    }

    @Test
    fun `nextWorkout falls back to first subplan when last completed plan is missing`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1)
                )
            )
        )

        val yesterday = LocalDateTime.of(LocalDate.now().minusDays(1), LocalTime.of(9, 0))
        workoutRepo.addSession(
            WorkoutSession(
                id = 9L,
                startTime = yesterday,
                endTime = yesterday.plusHours(1),
                durationSeconds = 3600,
                planId = 99999L,
                metaPlanId = metaId
            ),
            isActive = false
        )

        val vm = MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        val item = vm.uiState.value.items.firstOrNull { it.metaPlan.id == metaId }
        assertNotNull(item)
        assertEquals(planAId, item?.nextWorkout?.plan?.id)
    }

    @Test
    fun `nextWorkout ignores sessions from plans no longer in rotation`() = runTest {
        // Regression test for the Dashboard vs MetaPlanList divergence bug: a session for a
        // sub-plan that has since been removed from the rotation (but the TrainingPlan itself
        // still exists) must not be treated as "most recent" for rotation purposes.
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val removedPlanId = planRepo.savePlan(TrainingPlan(name = "Removed Plan"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1)
                )
            )
        )

        val twoDaysAgo = LocalDateTime.of(LocalDate.now().minusDays(2), LocalTime.of(8, 0))
        val oneDayAgo = LocalDateTime.of(LocalDate.now().minusDays(1), LocalTime.of(8, 0))
        workoutRepo.addSession(
            WorkoutSession(
                id = 1L,
                startTime = twoDaysAgo,
                endTime = twoDaysAgo.plusHours(1),
                durationSeconds = 3600,
                planId = planAId,
                metaPlanId = metaId
            ),
            isActive = false
        )
        // Most recent session overall, but its plan is no longer part of the rotation.
        workoutRepo.addSession(
            WorkoutSession(
                id = 2L,
                startTime = oneDayAgo,
                endTime = oneDayAgo.plusHours(1),
                durationSeconds = 3600,
                planId = removedPlanId,
                metaPlanId = metaId
            ),
            isActive = false
        )

        val vm = MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        val item = vm.uiState.value.items.firstOrNull { it.metaPlan.id == metaId }
        assertNotNull(item)
        assertEquals(planBId, item?.nextWorkout?.plan?.id)
    }

    @Test
    fun `skipCurrentSubPlan records rotation event in fake repository`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val planCId = planRepo.savePlan(TrainingPlan(name = "Plan C"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planCId, orderIndex = 2)
                )
            )
        )

        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planAId))
        val events = metaPlanRepo.observeLastRotationEventPerMetaPlanSubPlan().first()

        assertEquals(
            listOf(
                MetaPlanRotationEvent(
                    trainingPlanId = planAId,
                    metaPlanId = metaId,
                    lastEventAt = 1L
                )
            ),
            events
        )
    }

    @Test
    fun `skipCurrentSubPlan rejects stale expected plan in fake repository`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val planCId = planRepo.savePlan(TrainingPlan(name = "Plan C"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planCId, orderIndex = 2)
                )
            )
        )

        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planAId))
        assertFalse(metaPlanRepo.skipCurrentSubPlan(metaId, planAId))
        val events = metaPlanRepo.observeLastRotationEventPerMetaPlanSubPlan().first()

        assertEquals(
            listOf(
                MetaPlanRotationEvent(
                    trainingPlanId = planAId,
                    metaPlanId = metaId,
                    lastEventAt = 1L
                )
            ),
            events
        )
    }

    @Test
    fun `rotation events aggregate completed sessions and skips`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val planCId = planRepo.savePlan(TrainingPlan(name = "Plan C"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planCId, orderIndex = 2)
                )
            )
        )

        val planAStart = LocalDateTime.of(2026, 8, 1, 8, 0)
        val planBStart = LocalDateTime.of(2026, 8, 2, 8, 0)
        workoutRepo.addSession(
            WorkoutSession(
                id = 1L,
                startTime = planAStart,
                endTime = planAStart.plusHours(1),
                durationSeconds = 3600,
                planId = planAId,
                metaPlanId = metaId
            ),
            isActive = false
        )
        workoutRepo.addSession(
            WorkoutSession(
                id = 2L,
                startTime = planBStart,
                endTime = planBStart.plusHours(1),
                durationSeconds = 3600,
                planId = planBId,
                metaPlanId = metaId
            ),
            isActive = false
        )

        val sessionEvents = metaPlanRepo.observeLastRotationEventPerMetaPlanSubPlan()
            .first()
        assertEquals(2, sessionEvents.size)
        // planC has no event yet, so it is the current rotation target.
        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planCId))
        val eventsByPlan = metaPlanRepo.observeLastRotationEventPerMetaPlanSubPlan()
            .first()
            .associateBy { it.trainingPlanId }

        assertEquals(planBStart.toEpochMillis(), eventsByPlan.getValue(planBId).lastEventAt)
        assertTrue(
            eventsByPlan.getValue(planCId).lastEventAt >
                eventsByPlan.getValue(planBId).lastEventAt
        )
    }

    @Test
    fun `nextWorkout advances after skip while last done stays session-based`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val planCId = planRepo.savePlan(TrainingPlan(name = "Plan C"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planCId, orderIndex = 2)
                )
            )
        )

        val threeDaysAgo = LocalDateTime.of(LocalDate.now().minusDays(3), LocalTime.of(8, 0))
        val oneDayAgo = LocalDateTime.of(LocalDate.now().minusDays(1), LocalTime.of(8, 0))
        workoutRepo.addSession(
            WorkoutSession(
                id = 1L,
                startTime = threeDaysAgo,
                endTime = threeDaysAgo.plusHours(1),
                durationSeconds = 3600,
                planId = planAId,
                metaPlanId = metaId
            ),
            isActive = false
        )
        workoutRepo.addSession(
            WorkoutSession(
                id = 2L,
                startTime = oneDayAgo,
                endTime = oneDayAgo.plusHours(1),
                durationSeconds = 3600,
                planId = planBId,
                metaPlanId = metaId
            ),
            isActive = false
        )

        val vm = MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        val before = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(planCId, before.nextWorkout?.plan?.id)
        assertEquals(listOf(3L, 1L, null), before.workouts.map { it.lastDoneDaysAgo })

        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planCId))
        testDispatcher.scheduler.advanceUntilIdle()

        val after = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(planAId, after.nextWorkout?.plan?.id)
        assertEquals(listOf(3L, 1L, null), after.workouts.map { it.lastDoneDaysAgo })
        assertEquals(2, workoutRepo.getAllCompletedSessionsList().size)
    }

    @Test
    fun `skip without completed session does not become last done history`() = runTest {
        val planAId = planRepo.savePlan(TrainingPlan(name = "Plan A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "Plan B"))
        val metaId = metaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1)
                )
            )
        )

        val vm = MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(planAId, vm.uiState.value.items.first().nextWorkout?.plan?.id)

        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planAId))
        testDispatcher.scheduler.advanceUntilIdle()

        val item = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(planBId, item.nextWorkout?.plan?.id)
        assertTrue(item.workouts.all { it.lastDoneDaysAgo == null })
        assertTrue(workoutRepo.getAllCompletedSessionsList().isEmpty())
    }

    @Test
    fun `workouts keep the order of the meta plan, once each and with short names`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "PPL · Push"))
        val pullId = planRepo.savePlan(TrainingPlan(name = "PPL · Pull"))
        saveMetaPlan("PPL", pullId, pushId, pullId, 9999L)

        val item = createViewModel().uiState.value.items.single()

        assertEquals(listOf(pullId, pushId), item.workouts.map { it.plan.id })
        assertEquals(listOf("Pull", "Push"), item.workouts.map { it.title })
        assertEquals(listOf(true, false), item.workouts.map { it.isNext })
    }

    @Test
    fun `meta plan without workouts has no next workout`() = runTest {
        saveMetaPlan("Leer")

        val item = createViewModel().uiState.value.items.single()

        assertTrue(item.workouts.isEmpty())
        assertNull(item.nextWorkout)
        assertEquals(0, item.exclusivePlanCount)
    }

    @Test
    fun `startWorkout starts exactly this workout in the meta plan`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "PPL · Push"))
        val pullId = planRepo.savePlan(TrainingPlan(name = "PPL · Pull"))
        val metaId = saveMetaPlan("PPL", pushId, pullId)
        val vm = createViewModel()
        val pull = vm.uiState.value.items.single().workouts.first { it.plan.id == pullId }

        var started: Triple<Long, Long, Long>? = null
        vm.startWorkout(metaId, pull.plan) { sessionId, planId, metaPlanId ->
            started = Triple(sessionId, planId, metaPlanId)
        }
        testDispatcher.scheduler.advanceUntilIdle()

        val session = workoutRepo.getActiveSession()!!
        assertEquals(Triple(session.id, pullId, metaId), started)
        assertEquals(pullId, session.planId)
        assertEquals(metaId, session.metaPlanId)
        assertEquals("PPL · Pull", session.name)
    }

    @Test
    fun `startWorkout resumes the same running workout and rejects any other`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "Push"))
        val pullId = planRepo.savePlan(TrainingPlan(name = "Pull"))
        val metaId = saveMetaPlan("PPL", pushId, pullId)
        workoutRepo.addSession(
            WorkoutSession(id = 5L, startTime = LocalDateTime.now(), planId = pushId, metaPlanId = metaId),
            isActive = true
        )
        val vm = createViewModel()
        val (push, pull) = vm.uiState.value.items.single().workouts.map { it.plan }
        val started = mutableListOf<Long>()

        vm.startWorkout(metaId, push) { sessionId, _, _ -> started += sessionId }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(5L), started)
        assertNull(vm.uiState.value.error)

        vm.startWorkout(metaId, pull) { sessionId, _, _ -> started += sessionId }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(5L), started)
        assertEquals(
            com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.plans.R.string.plan_workout_already_active),
            vm.uiState.value.error
        )
    }

    @Test
    fun `deleteMetaPlan keeps the plans unless asked and never takes shared ones`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "Push"))
        val pullId = planRepo.savePlan(TrainingPlan(name = "Pull"))
        val legsId = planRepo.savePlan(TrainingPlan(name = "Beine"))
        val firstId = saveMetaPlan("PPL", pushId, pullId)
        val secondId = saveMetaPlan("PP", pullId, legsId)
        val vm = createViewModel()
        assertEquals(listOf(1, 1), vm.uiState.value.items.map { it.exclusivePlanCount })

        vm.deleteMetaPlan(firstId, deletePlans = true)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(setOf(pullId, legsId), planRepo.getAllPlans().first().mapTo(mutableSetOf()) { it.id })
        assertEquals(2, vm.uiState.value.items.single().exclusivePlanCount)

        vm.deleteMetaPlan(secondId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, planRepo.getAllPlans().first().size)
        assertTrue(vm.uiState.value.items.isEmpty())
    }

    private suspend fun saveMetaPlan(name: String, vararg planIds: Long): Long = metaPlanRepo.saveMetaPlan(
        MetaTrainingPlan(
            name = name,
            items = planIds.mapIndexed { index, id -> MetaTrainingPlanItem(trainingPlanId = id, orderIndex = index) }
        )
    )

    private fun createViewModel(): MetaPlanListViewModel =
        MetaPlanListViewModel(planRepo, workoutRepo, metaPlanRepo, strings = com.thrym.app.fakes.TestUiStrings)
            .also { testDispatcher.scheduler.advanceUntilIdle() }
}

private fun java.time.LocalDateTime.toEpochMillis(): Long =
    atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
