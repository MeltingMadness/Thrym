package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MetaPlanRotationEvent
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeProgressionRepository
import com.thrym.app.fakes.FakeTrainingMaxRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.app.fakes.testWorkoutStartFlowFactory
import com.thrym.app.presentation.trainingmax.ExerciseName
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.TrainingMaxChange
import com.thrym.shared.trainingmax.TrainingMaxReason
import com.thrym.shared.trainingmax.TrainingMaxSuggestion
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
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
    private val trainingMaxRepo = FakeTrainingMaxRepository()
    private val exerciseRepo = FakeExerciseRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        planRepo = FakeTrainingPlanRepository()
        workoutRepo = FakeWorkoutRepository()
        metaPlanRepo = FakeMetaTrainingPlanRepository(workoutRepo, planRepo)
        mockkObject(AppLogger)
        every { AppLogger.e(any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(AppLogger)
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

        val vm = createViewModel()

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

        val vm = createViewModel()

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

        val vm = createViewModel()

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

        val vm = createViewModel()

        val before = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(planCId, before.nextWorkout?.plan?.id)
        assertEquals(listOf(3L, 1L, null), before.workouts.map { it.lastDoneDaysAgo })

        assertTrue(metaPlanRepo.skipCurrentSubPlan(metaId, planCId))
        testDispatcher.scheduler.advanceUntilIdle()

        val after = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(planAId, after.nextWorkout?.plan?.id)
        assertEquals(listOf(3L, 1L, null), after.workouts.map { it.lastDoneDaysAgo })

        val tomorrow = LocalDate.now().plusDays(1)
        vm.currentDay.clock = { tomorrow }
        vm.currentDay.refresh()
        testDispatcher.scheduler.advanceUntilIdle()
        val nextDay = vm.uiState.value.items.first { it.metaPlan.id == metaId }
        assertEquals(listOf(4L, 2L, null), nextDay.workouts.map { it.lastDoneDaysAgo })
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

        val vm = createViewModel()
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

    private fun createViewModel(): MetaPlanListViewModel = MetaPlanListViewModel(
        planRepo, workoutRepo, metaPlanRepo, testWorkoutStartFlowFactory(workoutRepo),
        trainingMaxRepo, FakeProgressionRepository(), exerciseRepo, FakeAppPreferencesRepository(),
        strings = com.thrym.app.fakes.TestUiStrings
    ).also { testDispatcher.scheduler.advanceUntilIdle() }

    private fun percentPlan(
        name: String,
        exerciseId: Long,
        sets: List<PlannedSet>,
        scheme: ProgressionScheme = ProgressionScheme.TM_CYCLE
    ) = TrainingPlan(
        name = name,
        exercises = listOf(
            PlanExercise(
                exerciseId = exerciseId, exerciseName = "", orderIndex = 0, targetSets = 1, targetReps = 5,
                setTargets = sets,
                progressionConfig = ProgressionConfig.TrainingMax(scheme, WeightStep(2.5, UnitSystem.METRIC, 2.5), FailurePolicy(2, 10.0))
            )
        )
    )

    private fun addExercises() {
        exerciseRepo.addExercise(Exercise(1L, "Kreuzheben (Langhantel)", MuscleGroup.RUECKEN, category = ExerciseCategory.LANGHANTEL))
        exerciseRepo.addExercise(Exercise(2L, "Sumo Kreuzheben", MuscleGroup.RUECKEN, category = ExerciseCategory.LANGHANTEL))
    }

    private fun suggestion(exerciseId: Long, metaPlanId: Long?) = OpenTrainingMaxSuggestion(
        metaPlanId,
        TrainingMaxSuggestion(
            exerciseId = exerciseId,
            scheme = if (metaPlanId == null) "TM_AMRAP" else "TM_CYCLE",
            currentKg = 100.0,
            suggested = TrainingMaxChange.INCREASE,
            reason = TrainingMaxReason.REPS_REACHED,
            increasedKg = 102.5,
            reducedKg = 90.0,
            decisionNotBefore = 1L,
            sourceSessionId = null,
            topSetReps = null
        )
    )

    @Test
    fun `a program shows its week, its training maxes and which workouts are done or skipped`() = runTest {
        addExercises()
        val weeks = (1..3).map { PlannedSet(reps = 5, percent = 80.0, week = it) }
        val dayOne = planRepo.savePlan(percentPlan("Tag 1", exerciseId = 1L, sets = weeks))
        val dayTwo = planRepo.savePlan(percentPlan("Tag 2", 2L, listOf(PlannedSet(reps = 5, percent = 50.0, percentOfExerciseId = 1L)), ProgressionScheme.TM_AMRAP))
        val dayThree = planRepo.savePlan(TrainingPlan(name = "Tag 3"))
        val programId = saveMetaPlan("5/3/1", dayOne, dayTwo, dayThree)
        val otherId = saveMetaPlan("Ohne Programm", dayThree)
        val start = LocalDateTime.now().minusHours(2)
        workoutRepo.addSession(
            WorkoutSession(id = 1L, startTime = start, endTime = start.plusHours(1), durationSeconds = 3600, planId = dayOne, metaPlanId = programId),
            isActive = false
        )
        assertTrue(metaPlanRepo.skipCurrentSubPlan(programId, dayTwo))
        // Later, but in the deload: it does not count for the week, so the plan stays skipped.
        workoutRepo.addSession(
            WorkoutSession(
                id = 2L, startTime = start.plusHours(1), endTime = start.plusHours(3), durationSeconds = 7200,
                planId = dayTwo, metaPlanId = programId, isDeload = true
            ),
            isActive = false
        )
        trainingMaxRepo.programs.value = listOf(
            ProgramStatus(
                metaPlanId = programId, cycle = 4, week = 2, weekCount = 3,
                donePlanIds = listOf(dayOne, dayTwo), skippedPlanIds = listOf(dayTwo)
            )
        )
        trainingMaxRepo.trainingMaxes.value = listOf(BackupTrainingMax(1, 1L, 100.0, 1_000), BackupTrainingMax(2, 1L, 105.0, 2_000))
        trainingMaxRepo.suggestions.value = listOf(suggestion(1L, programId), suggestion(1L, programId + 100), suggestion(99L, null))

        val vm = createViewModel()
        val item = vm.uiState.value.items.single { it.metaPlan.id == programId }

        assertEquals(ProgramWeekUi(week = 2, weekCount = 3, cycle = 4, doneCount = 2), item.program?.week)
        assertEquals(
            listOf(ProgramWorkoutState.DONE, ProgramWorkoutState.SKIPPED, ProgramWorkoutState.OPEN),
            item.workouts.map { it.weekState }
        )
        val deadlift = item.program!!.trainingMaxes.single()
        assertEquals(listOf(105.0, 100.0), deadlift.history.map { it.valueKg })
        assertEquals(listOf(ExerciseName("Sumo Kreuzheben", false)), deadlift.usedBy)
        assertEquals("Only the suggestion of this program", 1, item.program!!.suggestionCount)

        val other = vm.uiState.value.items.single { it.metaPlan.id == otherId }
        assertNull("A meta plan without program looks as before", other.program)
        assertTrue(other.workouts.all { it.weekState == null })
    }

    @Test
    fun `a program without weeks has training maxes and the suggestions after its workouts`() = runTest {
        addExercises()
        val plan = planRepo.savePlan(percentPlan("Tag 1", 1L, listOf(PlannedSet(reps = 1, percent = 95.0, amrap = true)), ProgressionScheme.TM_AMRAP))
        saveMetaPlan("nSuns", plan)
        trainingMaxRepo.suggestions.value = listOf(suggestion(1L, null), suggestion(2L, null))

        val program = createViewModel().uiState.value.items.single().program!!

        assertNull(program.week)
        assertEquals(listOf(1L), program.trainingMaxes.map { it.exerciseId })
        assertNull(program.trainingMaxes.single().currentKg)
        assertEquals(1, program.suggestionCount)
    }

    @Test
    fun `changing a training max stores one value, and leaving the sheet none`() = runTest {
        addExercises()
        saveMetaPlan("nSuns", planRepo.savePlan(percentPlan("Tag 1", 1L, listOf(PlannedSet(reps = 1, percent = 95.0)))))
        trainingMaxRepo.trainingMaxes.value = listOf(BackupTrainingMax(1, 1L, 100.0, 1_000))
        val vm = createViewModel()
        val item = vm.uiState.value.items.single()
        val programs = vm.programs
        fun sheet() = programs.sheet.value as? ProgramSheet.TrainingMaxes

        programs.openTrainingMaxes(item.metaPlan.id)
        programs.editTrainingMax(item.program!!.trainingMaxes.single())
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(100.0, sheet()!!.request!!.initialKg!!, 0.0)
        programs.dismiss()
        assertNull("Back to the list", sheet()!!.request)
        assertTrue(trainingMaxRepo.savedTrainingMaxes.isEmpty())

        programs.editTrainingMax(item.program!!.trainingMaxes.single())
        testDispatcher.scheduler.advanceUntilIdle()
        trainingMaxRepo.failSave = true
        programs.saveTrainingMax(mapOf(1L to 110.0))
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue("The field stays with its value", sheet()!!.saveFailed && sheet()!!.request != null)

        trainingMaxRepo.failSave = false
        programs.saveTrainingMax(mapOf(1L to 110.0))
        programs.saveTrainingMax(mapOf(1L to 110.0))
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("A second tap is ignored", listOf(mapOf(1L to 110.0)), trainingMaxRepo.savedTrainingMaxes)
        assertTrue(sheet()!!.hasSaved)
        programs.dismiss()
        assertNull(programs.sheet.value)
    }

    @Test
    fun `changing the week closes the sheet, a failure keeps it open`() = runTest {
        addExercises()
        val plan = planRepo.savePlan(percentPlan("Tag 1", 1L, (1..3).map { PlannedSet(reps = 5, percent = 80.0, week = it) }))
        val id = saveMetaPlan("5/3/1", plan)
        trainingMaxRepo.programs.value = listOf(ProgramStatus(id, cycle = 1, week = 1, weekCount = 3, donePlanIds = emptyList()))
        val vm = createViewModel()

        vm.programs.openChangeWeek(id)
        trainingMaxRepo.failSave = true
        vm.programs.changeWeek(3)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(ProgramSheet.ChangeWeek(id, hasFailed = true), vm.programs.sheet.value)

        trainingMaxRepo.failSave = false
        vm.programs.changeWeek(3)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.programs.sheet.value)
        assertEquals(3, vm.uiState.value.items.single().program?.week?.week)
    }

    @Test
    fun `the suggestion row opens the open suggestions of this program`() = runTest {
        addExercises()
        val plan = planRepo.savePlan(percentPlan("Tag 1", 1L, listOf(PlannedSet(reps = 1, percent = 95.0, week = 1), PlannedSet(reps = 1, percent = 95.0, week = 2))))
        val id = saveMetaPlan("5/3/1", plan)
        trainingMaxRepo.programs.value = listOf(ProgramStatus(id, cycle = 2, week = 1, weekCount = 2, donePlanIds = emptyList()))
        trainingMaxRepo.suggestions.value = listOf(suggestion(1L, id), suggestion(2L, id + 1))
        val vm = createViewModel()
        val item = vm.uiState.value.items.single()

        vm.programs.openSuggestions(id, item.workouts.map { it.plan })
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(1L), vm.programs.review.state.value.items.map { it.suggestion.exerciseId })

        vm.programs.review.decide(mapOf(1L to 102.5))
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, vm.uiState.value.items.single().program?.suggestionCount)
        vm.programs.dismiss()
        assertNull(vm.programs.sheet.value)
    }
}

private fun java.time.LocalDateTime.toEpochMillis(): Long =
    atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
