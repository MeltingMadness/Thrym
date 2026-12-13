package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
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
import com.thrym.app.domain.model.WorkoutLoggingStyle
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.app.presentation.trainingmax.TRAINING_MAX_CONFIRM_TAG
import com.thrym.app.presentation.trainingmax.TRAINING_MAX_FIELD_TAG
import com.thrym.app.presentation.workout.SIMPLE_REPS_INPUT_TAG
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.backup.currentTrainingMax
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * A program from the template to the finished workout: "5-3-1 für Einsteiger" is added, its first
 * start asks for the training maxes, the sets get their weights from them, and a set with as many
 * reps as possible is only stored with a typed result.
 */
@RunWith(AndroidJUnit4::class)
class ProgramWorkoutFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val metaPlans by lazy { GlobalContext.get().get<MetaTrainingPlanRepository>() }
    private val workouts by lazy { GlobalContext.get().get<WorkoutRepository>() }
    private val exercises by lazy { GlobalContext.get().get<ExerciseRepository>() }
    private val progression by lazy { GlobalContext.get().get<ProgressionRepository>() }
    private val trainingMaxes by lazy { GlobalContext.get().get<TrainingMaxRepository>() }

    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun await(matcher: SemanticsMatcher) = waitOrDump { exists(matcher) }
    private fun logCheck(number: Int) = hasContentDescription(text(R.string.workout_log_set_button_short, number)) and isEnabled()
    private fun waitOrDump(condition: () -> Boolean) {
        try { ui.waitUntil(20_000) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun startClean() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
            GlobalContext.get().get<AppPreferencesRepository>().updateWorkoutLoggingStyle(WorkoutLoggingStyle.SIMPLE)
        }
        ui.setContent {
            ThrymTheme { ThrymNavHost(rememberNavController(), startDestination = Screen.TrainingPlanList.route) }
        }
    }

    @Test fun beginnerProgramRunsFromTheTemplateToTheFinishedWorkout() {
        addTemplate()
        val metaPlanId = runBlocking { metaPlans.getAllMetaPlans().first() }.single().id
        val start = hasTestTag("meta_plan_start_$metaPlanId")
        val squat = exerciseId("Kniebeuge (Langhantel)")
        val bench = exerciseId("Bankdrücken (Langhantel)")

        // Leaving the sheet starts nothing and stores nothing.
        tapStart(start)
        await(hasTestTag(TRAINING_MAX_FIELD_TAG + squat))
        ui.onNode(hasText(text(R.string.common_cancel))).performClick()
        waitOrDump { !exists(hasTestTag(TRAINING_MAX_CONFIRM_TAG)) }
        runBlocking {
            assertNull(workouts.getActiveSession())
            assertEquals(0, trainingMaxes.observeTrainingMaxes().first().size)
        }

        tapStart(start)
        await(hasTestTag(TRAINING_MAX_FIELD_TAG + squat))
        ui.onNodeWithTag(TRAINING_MAX_FIELD_TAG + squat).performScrollTo().performTextReplacement("90")
        ui.onNodeWithTag(TRAINING_MAX_FIELD_TAG + bench).performScrollTo().performTextReplacement("55")
        ui.onNodeWithTag(TRAINING_MAX_CONFIRM_TAG).performClick()
        waitOrDump { runBlocking { workouts.getActiveSession() } != null }
        val sessionId = runBlocking { workouts.getActiveSession() }!!.id

        // Week 1: 5 × 65 %, 5 × 75 %, 5+ × 85 %, then 5 × 5 with 65 %.
        val targets = runBlocking { progression.observeTargetsForSession(sessionId).first() }.sortedBy { it.orderIndex }
        assertWeights(targets.single { it.exerciseId == squat }, 57.5, 67.5, 77.5, 57.5)
        assertWeights(targets.single { it.exerciseId == bench }, 35.0, 42.5, 47.5, 35.0)
        runBlocking {
            val stored = trainingMaxes.observeTrainingMaxes().first()
            assertEquals(90.0, stored.currentTrainingMax(squat)!!.valueKg, 0.0)
            assertEquals(55.0, stored.currentTrainingMax(bench)!!.valueKg, 0.0)
        }

        log(1, storedSets = 1, sessionId)
        log(2, storedSets = 2, sessionId)
        // The minimum is only shown: the check asks for the result instead of storing "5".
        await(logCheck(3))
        Thread.sleep(TAP_GUARD_MILLIS)
        ui.onNode(logCheck(3)).performClick()
        ui.onNodeWithTag(SIMPLE_REPS_INPUT_TAG).assertIsFocused()
        assertEquals(2, storedSets(sessionId).size)
        // A typed 0 is no result either, and the message stays.
        ui.onNodeWithTag(SIMPLE_REPS_INPUT_TAG).performTextReplacement("0")
        ui.onNode(logCheck(3)).performClick()
        await(hasText(text(WorkoutR.string.training_max_amrap_enter_reps)))
        assertEquals(2, storedSets(sessionId).size)
        ui.onNodeWithTag(SIMPLE_REPS_INPUT_TAG).performTextReplacement("8")
        log(3, storedSets = 3, sessionId)
        storedSets(sessionId).last().let {
            assertEquals(77.5, it.weightKg, 0.001)
            assertEquals(8, it.reps)
        }

        ui.onNode(hasText(text(R.string.workout_finish_action))).performClick()
        val finish = hasText(text(R.string.workout_finish_confirm_partial)) and isEnabled()
        await(finish)
        ui.onNode(finish).performClick()
        await(hasText(text(R.string.workout_summary_headline_partial)))
        runBlocking {
            val session = workouts.getSessionById(sessionId)!!
            assertNotNull(session.endTime)
            assertEquals("Das Training zählt für sein Programm", metaPlanId, session.metaPlanId)
            assertEquals(1, trainingMaxes.observePrograms().first().single().donePlanIds.size)
        }
    }

    private fun addTemplate() {
        await(hasTestTag("plan_templates_discover"))
        ui.onNodeWithTag("plan_templates_discover").performClick()
        await(hasTestTag("plan_template_list"))
        ui.onNodeWithTag("plan_template_list").performScrollToNode(hasTestTag("plan_template_$TEMPLATE"))
        ui.onNodeWithTag("plan_template_$TEMPLATE").performClick()
        val add = hasTestTag("plan_template_add") and isEnabled()
        await(add)
        ui.onNode(add).performClick()
        // On a small display the message covers the start button until it is gone.
        val added = hasText(text(PlansR.string.plan_template_added, text(PlansR.string.plan_template_fuenf_drei_eins_einsteiger_title)))
        await(added)
        waitOrDump { !exists(added) }
    }

    private fun tapStart(start: SemanticsMatcher) {
        await(start)
        ui.onNode(start).performScrollTo().performClick()
    }

    private fun log(number: Int, storedSets: Int, sessionId: Long) {
        await(logCheck(number))
        // The next row takes taps a moment later, see LogTapGuard.
        Thread.sleep(TAP_GUARD_MILLIS)
        ui.onAllNodes(logCheck(number)).onFirst().performClick()
        waitOrDump { storedSets(sessionId).size == storedSets }
    }

    private fun storedSets(sessionId: Long) = runBlocking { workouts.getSetsForSessionList(sessionId).sortedBy { it.setNumber } }

    private fun exerciseId(name: String): Long = runBlocking { exercises.getAllExercises().first() }.single { it.name == name }.id

    private fun assertWeights(target: WorkoutPlanTarget, first: Double, second: Double, top: Double, volume: Double) {
        assertEquals(listOf(first, second, top) + List(5) { volume }, target.setTargets.map { it.weightKg })
        assertEquals(List(8) { 5 }, target.setTargets.map { it.reps })
        assertEquals(listOf(2), target.setTargets.indices.filter { target.setTargets[it].amrap })
    }

    private companion object {
        const val TEMPLATE = "fuenf_drei_eins_einsteiger"
        const val TAP_GUARD_MILLIS = 600L
    }
}
