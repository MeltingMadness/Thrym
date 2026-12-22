package com.thrym.app.presentation.plans

import androidx.lifecycle.SavedStateHandle
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MetaPlanEditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `moveSelectedPlanUp ignores stale out-of-bounds index`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planAId = planRepo.savePlan(TrainingPlan(name = "A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "B"))

        val vm = MetaPlanEditorViewModel(SavedStateHandle(), planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings)
        advanceUntilIdle()

        vm.togglePlan(planAId)
        vm.togglePlan(planBId)
        val before = vm.uiState.value.selectedPlanIds

        vm.moveSelectedPlanUp(index = 99)

        assertEquals(before, vm.uiState.value.selectedPlanIds)
    }

    @Test
    fun `observeAvailablePlans surfaces repository errors instead of crashing`() = runTest {
        val failingPlanRepo = object : TrainingPlanRepository {
            override fun getAllPlans(): Flow<List<TrainingPlan>> = flow {
                throw IllegalStateException("boom")
            }

            override suspend fun getPlanById(id: Long): TrainingPlan? = null

            override suspend fun savePlan(plan: TrainingPlan): Long = 0L

            override suspend fun deletePlan(planId: Long) = Unit
        }

        val vm = MetaPlanEditorViewModel(
            savedStateHandle = SavedStateHandle(),
            trainingPlanRepository = failingPlanRepo,
            metaTrainingPlanRepository = FakeMetaTrainingPlanRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )

        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.isLoading)
        assertEquals(
            com.thrym.app.fakes.TestUiStrings.get(
                com.thrym.feature.plans.R.string.meta_plan_children_load_failed,
                com.thrym.app.fakes.TestUiStrings.get(com.thrym.core.designsystem.R.string.common_error_unknown)
            ),
            vm.uiState.value.error
        )
    }

    @Test
    fun `initialize preserves repeated trainingPlanIds in rotation order`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planAId = planRepo.savePlan(TrainingPlan(name = "A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "B"))
        val metaId = metaRepo.saveMetaPlan(
            MetaTrainingPlan(
                name = "Meta",
                category = "Kraft",
                items = listOf(
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0),
                    MetaTrainingPlanItem(trainingPlanId = planBId, orderIndex = 1),
                    MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 2)
                )
            )
        )

        val vm = MetaPlanEditorViewModel(SavedStateHandle(), planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings)
        vm.initialize(metaId)
        advanceUntilIdle()

        assertEquals(listOf(planAId, planBId, planAId), vm.uiState.value.selectedPlanIds)

        // The category is not editable yet and must survive a save.
        vm.updateName("Neu")
        vm.saveMetaPlan()
        advanceUntilIdle()
        assertEquals("Kraft", metaRepo.getMetaPlanById(metaId)?.category)
    }

    @Test
    fun `adding a repeated plan and saving preserves the A B A rotation`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planAId = planRepo.savePlan(TrainingPlan(name = "A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "B"))
        val vm = MetaPlanEditorViewModel(SavedStateHandle(), planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings)
        advanceUntilIdle()

        vm.updateName("Rotation")
        vm.addPlan(planAId)
        vm.addPlan(planBId)
        vm.addPlan(planAId)
        vm.saveMetaPlan()
        advanceUntilIdle()

        val saved = metaRepo.getAllMetaPlans().first().single()
        assertEquals(
            listOf(planAId, planBId, planAId),
            saved.items.sortedBy { it.orderIndex }.map { it.trainingPlanId }
        )
    }

    @Test
    fun `saveMetaPlan ignores duplicate requests while save is in flight`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planId = planRepo.savePlan(TrainingPlan(name = "Kraft"))
        val vm = MetaPlanEditorViewModel(SavedStateHandle(), planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings)
        advanceUntilIdle()

        vm.updateName("Meine Rotation")
        vm.togglePlan(planId)
        vm.saveMetaPlan()
        vm.saveMetaPlan()

        assertTrue(vm.uiState.value.isSaving)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isSaved)
        assertEquals(1, metaRepo.getAllMetaPlans().first().size)
        assertTrue(!vm.uiState.value.isSaving)
    }

    /** What a new process gets: everything the view model put into its saved state. */
    private fun SavedStateHandle.afterProcessDeath() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    @Test
    fun `an unsaved new meta plan survives process death but not saving or discarding`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planId = planRepo.savePlan(TrainingPlan(name = "A"))
        fun editor(handle: SavedStateHandle) =
            MetaPlanEditorViewModel(handle, planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings).also { it.initialize(null) }
        val handle = SavedStateHandle()
        val vm = editor(handle)
        advanceUntilIdle()
        vm.updateName("Push/Pull")
        vm.updateCategory("Kraft")
        vm.addPlan(planId)
        vm.addPlan(planId)
        advanceUntilIdle()

        val restored = editor(handle.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(vm.uiState.value, restored.uiState.value)
        assertEquals(listOf(planId, planId), restored.uiState.value.selectedPlanIds)
        assertTrue(restored.uiState.value.hasUnsavedChanges)

        restored.discardChanges()
        vm.saveMetaPlan()
        advanceUntilIdle()
        assertEquals(1, metaRepo.getAllMetaPlans().first().size)
        assertEquals(emptySet<String>(), handle.keys())
        val afterSaving = editor(handle.afterProcessDeath())
        advanceUntilIdle()
        assertEquals("", afterSaving.uiState.value.name)
    }

    @Test
    fun `changes to a stored meta plan survive process death until they are discarded`() = runTest {
        val planRepo = FakeTrainingPlanRepository()
        val metaRepo = FakeMetaTrainingPlanRepository()
        val planAId = planRepo.savePlan(TrainingPlan(name = "A"))
        val planBId = planRepo.savePlan(TrainingPlan(name = "B"))
        val metaId = metaRepo.saveMetaPlan(
            MetaTrainingPlan(name = "Meta", items = listOf(MetaTrainingPlanItem(trainingPlanId = planAId, orderIndex = 0)))
        )
        fun editor(handle: SavedStateHandle) =
            MetaPlanEditorViewModel(handle, planRepo, metaRepo, strings = com.thrym.app.fakes.TestUiStrings).also { it.initialize(metaId) }
        val handle = SavedStateHandle(mapOf("metaPlanId" to metaId))
        val vm = editor(handle)
        advanceUntilIdle()
        assertEquals("Nothing to keep yet", setOf("metaPlanId"), handle.keys())
        vm.addPlan(planBId)
        advanceUntilIdle()

        val restored = editor(handle.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(vm.uiState.value, restored.uiState.value)
        assertEquals(listOf(planAId, planBId), restored.uiState.value.selectedPlanIds)

        vm.discardChanges()
        advanceUntilIdle()
        val afterDiscarding = editor(handle.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(listOf(planAId), afterDiscarding.uiState.value.selectedPlanIds)
    }
}
