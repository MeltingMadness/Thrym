package com.thrym.app.presentation.plans

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.presentation.navigation.Screen
import com.thrym.app.presentation.navigation.ThrymNavHost
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.app.presentation.trainingmax.TRAINING_MAX_CONFIRM_TAG
import com.thrym.app.presentation.trainingmax.TRAINING_MAX_FIELD_TAG
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.plans.PlannedSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Programs in the plans tab: the training maxes and the week behind the menu of a meta plan, and
 * percentages, weeks and "as many as possible" in the plan editor.
 */
@RunWith(AndroidJUnit4::class)
class ProgramPlanFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans get() = GlobalContext.get().get<TrainingPlanRepository>()
    private val metaPlans get() = GlobalContext.get().get<MetaTrainingPlanRepository>()
    private val exercises get() = GlobalContext.get().get<ExerciseRepository>()
    private val trainingMaxes get() = GlobalContext.get().get<TrainingMaxRepository>()

    private fun text(@StringRes id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun await(matcher: SemanticsMatcher) = waitOrDump { exists(matcher) }
    private fun waitOrDump(condition: () -> Boolean) {
        try { ui.waitUntil(20_000) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    /** Scrolls the list of the screen; on a small display not all of it fits. */
    private fun scrollTo(matcher: SemanticsMatcher) =
        waitOrDump { runCatching { ui.onNode(hasScrollToIndexAction()).performScrollToNode(matcher) }.isSuccess && exists(matcher) }

    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and isEnabled())
        ui.onNode(matcher and isEnabled()).performClick()
    }

    private fun type(tag: String, value: String) {
        await(hasTestTag(tag))
        ui.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    }

    @Before
    fun startClean() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
    }

    private fun show(route: String) = ui.setContent {
        ThrymTheme { ThrymNavHost(rememberNavController(), startDestination = route) }
    }

    private fun exerciseId(name: String): Long =
        runBlocking { exercises.getAllExercises().first() }.single { it.name == name }.id

    private fun currentTrainingMaxKg(exerciseId: Long) =
        runBlocking { trainingMaxes.observeTrainingMaxes().first() }.currentTrainingMax(exerciseId)?.valueKg

    /** Adds the template as a user would and returns its meta plan, shown open in the list. */
    private fun addTemplate(id: String): MetaTrainingPlan {
        await(hasTestTag("plan_templates_discover"))
        ui.onNodeWithTag("plan_templates_discover").performClick()
        await(hasTestTag("plan_template_list"))
        ui.onNodeWithTag("plan_template_list").performScrollToNode(hasTestTag("plan_template_$id"))
        ui.onNodeWithTag("plan_template_$id").performClick()
        tap(hasTestTag("plan_template_add"))
        waitOrDump { runBlocking { metaPlans.getAllMetaPlans().first() }.isNotEmpty() }
        val metaPlan = runBlocking { metaPlans.getAllMetaPlans().first() }.single()
        // On a small display the message covers the card until it is gone.
        val added = hasText(text(PlansR.string.plan_template_added, metaPlan.name))
        await(added)
        waitOrDump { !exists(added) }
        return metaPlan
    }

    private fun openMenu(name: String) {
        val more = hasContentDescription(text(R.string.common_more_actions_cd, name))
        scrollTo(more)
        ui.onNode(more).performClick()
    }

    @Test
    fun nSuns_hasTrainingMaxesButNoWeeks_andChangesOneOfThem() {
        show(Screen.TrainingPlanList.route)
        val program = addTemplate("nsuns_4")
        val bench = exerciseId("Bankdrücken (Langhantel)")

        openMenu(program.name)
        await(hasText(text(R.string.training_max_plural)))
        assertEquals("No weeks to change", false, exists(hasText(text(PlansR.string.training_max_menu_change_week))))
        tap(hasText(text(R.string.training_max_plural)) and hasClickAction())
        val edit = hasTestTag("program_training_max_edit_$bench")
        await(edit)
        ui.onNodeWithTag("program_training_max_$bench").assertTextContains(text(PlansR.string.training_max_not_set))

        // Leaving the field stores nothing and leads back to the list.
        ui.onNode(edit).performScrollTo().performClick()
        type(TRAINING_MAX_FIELD_TAG + bench, "80")
        tap(hasText(text(R.string.common_cancel)))
        await(edit)
        assertNull(currentTrainingMaxKg(bench))

        listOf("80", "82.5").forEach { value ->
            await(edit and isEnabled())
            ui.onNode(edit).performScrollTo().performClick()
            type(TRAINING_MAX_FIELD_TAG + bench, value)
            tap(hasTestTag(TRAINING_MAX_CONFIRM_TAG))
            waitOrDump { currentTrainingMaxKg(bench) == value.toDouble() }
        }
        await(hasText(text(R.string.training_max_saved)))
        assertEquals("The old value stays in the history", 2, runBlocking { trainingMaxes.observeTrainingMaxes().first() }.size)
    }

    @Test
    fun beginnerProgram_startsInTheChosenWeek() {
        show(Screen.TrainingPlanList.route)
        val program = addTemplate("fuenf_drei_eins_einsteiger")
        await(hasText(text(PlansR.string.training_max_week_of_cycle, 1, 3, 1)))

        openMenu(program.name)
        tap(hasText(text(PlansR.string.training_max_menu_change_week)) and hasClickAction())
        val weekTwo = hasText(text(R.string.training_max_week_n, 2)) and hasClickAction()
        await(weekTwo)
        ui.onNode(weekTwo).performScrollTo().performClick()
        tap(hasTestTag(TRAINING_MAX_CONFIRM_TAG))

        await(hasText(text(PlansR.string.training_max_week_of_cycle, 2, 3, 1)))
        assertEquals(2, runBlocking { trainingMaxes.observePrograms().first() }.single().week)
    }

    @Test
    fun editor_buildsWeeksInPercent_andShowsThemAgain() {
        val planId = runBlocking {
            val press = exercises.addCustomExercise(
                Exercise(name = "Prozent-Testübung", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
            )
            plans.savePlan(
                TrainingPlan(
                    name = PLAN,
                    exercises = listOf(
                        PlanExercise(exerciseId = press, exerciseName = "", orderIndex = 0, targetSets = 2, targetReps = 5, targetWeightKg = 60.0)
                    )
                )
            ).also { metaPlans.saveMetaPlan(MetaTrainingPlan(name = META, items = listOf(MetaTrainingPlanItem(trainingPlanId = it, orderIndex = 0)))) }
        }
        show(Screen.TrainingPlanList.route)
        openPlanEditor()

        // Two sets in percent, the second one with as many reps as possible.
        openSets(PlansR.string.plan_targets_individual)
        tap(hasTestTag(ADVANCED))
        val percent = hasText(text(PlansR.string.training_max_load_percent)) and hasClickAction()
        await(percent)
        ui.onNode(percent).performScrollTo().performClick()
        type("set_targets_load_1", "75")
        type("set_targets_load_2", "200")
        tap(hasTestTag(APPLY))
        await(hasText(text(PlansR.string.training_max_error_percent)))
        type("set_targets_load_2", "85")
        ui.onNodeWithTag("set_targets_amrap_2").performScrollTo().performClick().assertIsSelected()
        // The new week starts with the sets of the last one.
        ui.onNodeWithTag("set_targets_add_week").performScrollTo().performClick()
        await(hasTestTag("set_targets_week_2"))
        ui.onNodeWithTag("set_targets_week_2").assertIsSelected()
        type("set_targets_load_2", "90")
        type("set_targets_reps_2", "3")
        tap(hasTestTag(APPLY))
        waitOrDump { !exists(hasTestTag(APPLY)) }

        // The rule of the training max fits now.
        val rule = hasText(text(R.string.plan_editor_progression_summary, text(R.string.plan_editor_progression_off)))
        scrollTo(rule)
        ui.onNode(rule).performClick()
        val afterCycle = hasTestTag("progression_scheme_TM_CYCLE")
        await(afterCycle)
        ui.onNode(afterCycle).performScrollTo().performClick()
        waitOrDump { !exists(afterCycle) }
        savePlan()

        val week = { number: Int, percents: List<Double>, topReps: Int ->
            listOf(
                PlannedSet(reps = 5, percent = percents[0], week = number),
                PlannedSet(reps = topReps, percent = percents[1], week = number, amrap = true)
            )
        }
        val twoWeeks = week(1, listOf(75.0, 85.0), 5) + week(2, listOf(75.0, 90.0), 3)
        stored(planId).let {
            assertEquals(twoWeeks, it.setTargets)
            assertEquals(ProgressionScheme.TM_CYCLE, it.progressionConfig.scheme)
        }

        // Opened again: the form has the same sets, and a third week keeps the rule.
        await(hasText(text(PlansR.string.training_max_week_of_cycle, 1, 2, 1)))
        openPlanEditor()
        openSets(PlansR.string.plan_targets_edit)
        await(hasTestTag("set_targets_week_2"))
        ui.onNodeWithTag("set_targets_load_2").performScrollTo().assertTextContains("85")
        tap(hasTestTag(ADVANCED))
        await(hasTestTag("set_targets_add_week"))
        ui.onNodeWithTag("set_targets_add_week").performScrollTo().performClick()
        await(hasTestTag("set_targets_week_3"))
        type("set_targets_load_2", "95")
        type("set_targets_reps_2", "1")
        tap(hasTestTag(APPLY))
        waitOrDump { !exists(hasTestTag(APPLY)) }
        savePlan()

        stored(planId).let {
            assertEquals(twoWeeks + week(3, listOf(75.0, 95.0), 1), it.setTargets)
            assertEquals(ProgressionScheme.TM_CYCLE, it.progressionConfig.scheme)
        }
        await(hasText(text(PlansR.string.training_max_week_of_cycle, 1, 3, 1)))
    }

    /** Turning the device creates the activity anew; the view model and the saved state are what is left. */
    @Test
    fun editor_keepsTheOpenSetsWhenTheDeviceIsTurned() {
        val planId = runBlocking {
            val press = exercises.addCustomExercise(
                Exercise(name = "Prozent-Testübung", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
            )
            plans.savePlan(
                TrainingPlan(
                    name = PLAN,
                    exercises = listOf(
                        PlanExercise(exerciseId = press, exerciseName = "", orderIndex = 0, targetSets = 2, targetReps = 5, targetWeightKg = 60.0)
                    )
                )
            )
        }
        val restoration = StateRestorationTester(ui)
        restoration.setContent {
            ThrymTheme { ThrymNavHost(rememberNavController(), startDestination = Screen.TrainingPlanList.route) }
        }
        // A free plan has no menu button; a tap on its card opens the editor.
        tap(hasText(PLAN) and hasClickAction())
        await(hasContentDescription(text(R.string.plan_editor_save_cd)))
        openSets(PlansR.string.plan_targets_individual)
        type("set_targets_load_2", "72.5")

        restoration.emulateSavedInstanceStateRestore()

        await(hasTestTag("set_targets_load_2"))
        ui.onNodeWithTag("set_targets_load_2").performScrollTo().assertTextContains("72.5")
        tap(hasTestTag(APPLY))
        waitOrDump { !exists(hasTestTag(APPLY)) }
        savePlan()
        assertEquals(listOf(60.0, 72.5), stored(planId).setTargets.map { it.weightKg })
    }

    private fun stored(planId: Long) = runBlocking { plans.getPlanById(planId) }!!.exercises.single()

    /** Through the workout row of the meta plan, the way a program is changed. */
    private fun openPlanEditor() {
        val metaSection = hasText(text(R.string.plans_section_meta))
        await(metaSection)
        ui.onNode(metaSection).performClick()
        openMenu(PLAN)
        tap(hasText(text(R.string.common_edit)) and hasClickAction())
        await(hasContentDescription(text(R.string.plan_editor_save_cd)))
    }

    private fun openSets(@StringRes button: Int) {
        val open = hasText(text(button)) and hasClickAction()
        scrollTo(open)
        ui.onNode(open).performClick()
        await(hasTestTag(APPLY))
    }

    private fun savePlan() {
        val save = hasContentDescription(text(R.string.plan_editor_save_cd))
        tap(save)
        waitOrDump { !exists(save) }
    }

    private companion object {
        const val PLAN = "Prozent-Testplan"
        const val META = "Testprogramm"
        const val ADVANCED = "set_targets_advanced"
        const val APPLY = "set_targets_apply"
    }
}
