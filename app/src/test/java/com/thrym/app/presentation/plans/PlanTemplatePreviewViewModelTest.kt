package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.app.domain.repository.PlanTemplateRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.app.fakes.TestUiStrings
import com.thrym.shared.plans.templates.PlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateCatalog
import com.thrym.shared.plans.templates.PlanTemplateNames
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanTemplatePreviewViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val templates = RecordingPlanTemplateRepository()
    private val plans = FakeTrainingPlanRepository()
    private val preferences = FakeAppPreferencesRepository()
    private val template = PlanTemplateCatalog.find("wkm")!!
    private val names = template.englishNames()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        // On the JVM it would reach android.util.Log.
        mockkObject(AppLogger)
        every { AppLogger.e(any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(AppLogger)
        Dispatchers.resetMain()
    }

    private fun viewModel() = PlanTemplatePreviewViewModel(
        templates, plans, FakeMetaTrainingPlanRepository(FakeWorkoutRepository(), plans), preferences
    )

    @Test
    fun `two taps add the template once, in the unit of the app`() = runTest {
        preferences.updateUnitSystem(UnitSystem.IMPERIAL)
        val viewModel = viewModel()

        viewModel.add(template, names)
        viewModel.add(template, names)
        assertTrue(viewModel.uiState.value.isAdding)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.add(template, names)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(Triple("wkm", names, UnitSystem.IMPERIAL)), templates.installs)
        assertEquals(templates.result, viewModel.uiState.value.installed)
    }

    @Test
    fun `a taken title is added again only after a yes`() = runTest {
        plans.savePlan(TrainingPlan(name = names.title))
        val viewModel = viewModel()

        viewModel.add(template, names)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.uiState.value.confirmsDuplicate)
        viewModel.dismissDuplicate()
        assertFalse(viewModel.uiState.value.confirmsDuplicate)
        assertTrue(templates.installs.isEmpty())

        viewModel.add(template, names)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.add(template, names, confirmed = true)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, templates.installs.size)
        assertFalse(viewModel.uiState.value.confirmsDuplicate)
    }

    @Test
    fun `after a failure the template can be added again`() = runTest {
        templates.failure = IllegalStateException("disk full")
        val viewModel = viewModel()

        viewModel.add(template, names)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasFailed)
        assertFalse(viewModel.uiState.value.isAdding)
        assertNull(viewModel.uiState.value.installed)

        templates.failure = null
        viewModel.add(template, names)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(templates.result, viewModel.uiState.value.installed)
    }

    /** The catalog and the texts are separate, so a new template could miss one of them. */
    @Test
    fun `every template and every workout of the catalog has its texts`() {
        val catalog = PlanTemplateCatalog.templates
        assertEquals(catalog.map { it.id }.toSet(), PlanTemplateTexts.byTemplateId.keys)
        assertEquals(
            catalog.flatMap { it.workouts }.map { it.dayCode }.toSet(),
            PlanTemplateTexts.dayNameByCode.keys
        )
        // Titles and, within a template, workouts are told apart by their names alone.
        assertEquals(catalog.size, catalog.map { it.englishNames().title }.toSet().size)
        catalog.forEach { template ->
            assertEquals(template.id, template.workouts.size, template.englishNames().days.values.toSet().size)
        }
    }

    private fun PlanTemplate.englishNames() = PlanTemplateNames(
        title = TestUiStrings.get(PlanTemplateTexts.byTemplateId.getValue(id).title),
        days = workouts.associate { it.dayCode to TestUiStrings.get(PlanTemplateTexts.dayNameByCode.getValue(it.dayCode)) }
    )

    private class RecordingPlanTemplateRepository : PlanTemplateRepository {
        val installs = mutableListOf<Triple<String, PlanTemplateNames, UnitSystem>>()
        val result = InstalledPlanTemplate(title = "WKM Plan", metaPlanId = 5L, trainingPlanIds = listOf(1L, 2L))
        var failure: Exception? = null

        override suspend fun installTemplate(
            templateId: String,
            names: PlanTemplateNames,
            unitSystem: UnitSystem
        ): InstalledPlanTemplate {
            failure?.let { throw it }
            installs += Triple(templateId, names, unitSystem)
            return result
        }
    }
}
