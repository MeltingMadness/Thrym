package com.thrym.app.presentation.plans

import com.thrym.app.domain.error.PlanInUseException
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.app.fakes.testWorkoutStartFlowFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class TrainingPlanListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var planRepo: FakeTrainingPlanRepository
    private lateinit var exerciseRepo: FakeExerciseRepository
    private lateinit var workoutRepo: FakeWorkoutRepository
    private lateinit var metaPlanRepo: FakeMetaTrainingPlanRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        planRepo = FakeTrainingPlanRepository()
        exerciseRepo = FakeExerciseRepository()
        workoutRepo = FakeWorkoutRepository()
        metaPlanRepo = FakeMetaTrainingPlanRepository(workoutRepo, planRepo)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `loadPlans erzeugt keine Exercise N+1 Lookups pro Plan`() = runTest {
        exerciseRepo.addExercise(
            Exercise(
                id = 1L,
                name = "Bankdruecken",
                primaryMuscleGroup = MuscleGroup.BRUST,
                category = ExerciseCategory.LANGHANTEL
            )
        )
        exerciseRepo.addExercise(
            Exercise(
                id = 2L,
                name = "Rudern",
                primaryMuscleGroup = MuscleGroup.RUECKEN,
                category = ExerciseCategory.LANGHANTEL
            )
        )

        val sharedExercises = listOf(
            PlanExercise(exerciseId = 1L, orderIndex = 0),
            PlanExercise(exerciseId = 2L, orderIndex = 1)
        )
        planRepo.savePlan(TrainingPlan(name = "Plan A", exercises = sharedExercises))
        planRepo.savePlan(TrainingPlan(name = "Plan B", exercises = sharedExercises))

        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)

        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, vm.uiState.value.plans.size)
        assertEquals(0, exerciseRepo.getExerciseByIdCallCount)
    }

    @Test
    fun `deletePlan says why the plan of the running workout stays`() = runTest {
        val repository = object : TrainingPlanRepository by planRepo {
            override suspend fun deletePlan(planId: Long) = throw PlanInUseException("dev text")
        }
        val vm = TrainingPlanListViewModel(repository, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.deletePlan(1L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            com.thrym.app.fakes.TestUiStrings.get(com.thrym.core.designsystem.R.string.error_plan_in_use),
            vm.uiState.value.error
        )
    }

    @Test
    fun `startPlanWorkout startet neue Session wenn keine aktive Session existiert`() = runTest {
        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()
        val plan = TrainingPlan(id = 101L, name = "Push", exercises = emptyList())
        var createdSessionId: Long? = null
        var createdPlanId: Long? = null

        vm.startPlanWorkout(plan) { sessionId, planId ->
            createdSessionId = sessionId
            createdPlanId = planId
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(createdSessionId)
        assertEquals(101L, createdPlanId)
        val session = workoutRepo.getSessionById(createdSessionId!!)
        assertEquals(101L, session?.planId)
    }

    @Test
    fun `startPlanWorkout blockiert wenn anderes aktives Training existiert`() = runTest {
        workoutRepo.addSession(
            com.thrym.app.domain.model.WorkoutSession(
                id = 7L,
                startTime = LocalDateTime.now(),
                name = "Active Session",
                planId = 999L
            ),
            isActive = true
        )
        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()
        val plan = TrainingPlan(id = 101L, name = "Push", exercises = emptyList())
        var callbackCalled = false

        vm.startPlanWorkout(plan) { _, _ ->
            callbackCalled = true
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(callbackCalled)
        assertEquals(com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.plans.R.string.plan_workout_already_active), vm.uiState.value.error)
        assertEquals(7L, workoutRepo.getActiveSession()?.id)
    }

    @Test
    fun `loadPlans liefert zuletzt trainiert`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "Push", exercises = emptyList()))
        val pullId = planRepo.savePlan(TrainingPlan(name = "Pull", exercises = emptyList()))
        workoutRepo.addSession(
            com.thrym.app.domain.model.WorkoutSession(
                id = 1L,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                name = "Push",
                planId = pushId
            )
        )

        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(3L, state.plans.first { it.plan.id == pushId }.lastDoneDaysAgo)
        assertEquals(null, state.plans.first { it.plan.id == pullId }.lastDoneDaysAgo)
    }

    @Test
    fun `ein neuer Tag rueckt zuletzt trainiert weiter`() = runTest {
        val planId = planRepo.savePlan(TrainingPlan(name = "Push", exercises = emptyList()))
        val today = LocalDate.now()
        workoutRepo.addSession(
            com.thrym.app.domain.model.WorkoutSession(
                id = 1L,
                startTime = today.atStartOfDay(),
                endTime = today.atStartOfDay().plusMinutes(1),
                planId = planId
            )
        )
        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.plans.single().lastDoneDaysAgo)

        vm.currentDay.clock = { today.plusDays(2) }
        vm.currentDay.refresh()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2L, vm.uiState.value.plans.single().lastDoneDaysAgo)
    }

    @Test
    fun `plans lists only plans outside of meta plans and counts the others`() = runTest {
        val pushId = planRepo.savePlan(TrainingPlan(name = "Push"))
        val pullId = planRepo.savePlan(TrainingPlan(name = "Pull"))
        val freeId = planRepo.savePlan(TrainingPlan(name = "Ganzkörper"))
        fun items(vararg ids: Long) =
            ids.mapIndexed { index, id -> MetaTrainingPlanItem(trainingPlanId = id, orderIndex = index) }
        val firstId = metaPlanRepo.saveMetaPlan(MetaTrainingPlan(name = "PPL", items = items(pushId, pullId, pushId)))
        metaPlanRepo.saveMetaPlan(MetaTrainingPlan(name = "PP", items = items(pullId)))

        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(freeId), vm.uiState.value.plans.map { it.plan.id })
        assertEquals(2, vm.uiState.value.plansInMetaPlansCount)

        metaPlanRepo.deleteMetaPlan(firstId)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(setOf(pushId, freeId), vm.uiState.value.plans.mapTo(mutableSetOf()) { it.plan.id })
        assertEquals(1, vm.uiState.value.plansInMetaPlansCount)
    }

    @Test
    fun `a category is set, shared in its known spelling, renamed and merged`() = runTest {
        val first = planRepo.savePlan(TrainingPlan(name = "A", category = "Kraft"))
        val second = planRepo.savePlan(TrainingPlan(name = "B"))
        val third = planRepo.savePlan(TrainingPlan(name = "C", category = "Reha"))
        val vm = TrainingPlanListViewModel(planRepo, exerciseRepo, workoutRepo, metaPlanRepo, FakeAppPreferencesRepository(), testWorkoutStartFlowFactory(workoutRepo), strings = com.thrym.app.fakes.TestUiStrings)
        testDispatcher.scheduler.advanceUntilIdle()
        fun categories() = vm.uiState.value.plans.associate { it.plan.id to it.plan.category }

        vm.setCategory(second, "KRAFT")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Kraft", categories()[second])

        vm.renameCategory("Kraft", "reha")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(mapOf(first to "Reha", second to "Reha", third to "Reha"), categories())
        assertEquals(listOf("Reha"), vm.uiState.value.categories)
        assertEquals(null, vm.uiState.value.error)
    }

    @Test
    fun `headings stand in the order of the language and only if there is a category`() {
        assertFalse(categoryGroups(listOf(null, null), Locale.GERMANY).hasHeadings)
        assertEquals(1, categoryGroups(listOf(null, null), Locale.GERMANY).positionOf(1))

        val groups = categoryGroups(listOf("Zug", null, "Übung", "Reha", "zug"), Locale.GERMANY)
        assertEquals(listOf("Reha", "Übung", "Zug", null), groups.map { it.name })
        // Reha, 3, Übung, 2, Zug, 0, 4, without, 1
        assertEquals(listOf(5, 8, 3, 1, 6), (0..4).map(groups::positionOf))
        assertEquals(-1, groups.positionOf(-1))
    }
}
