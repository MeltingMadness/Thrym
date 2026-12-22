package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.app.presentation.workout.SET_WEIGHT_INPUT_TAG
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** The detailed workout view ("Ausführlich"), the default. See [SimpleWorkoutFlowTest] for the other one. */
@RunWith(AndroidJUnit4::class)
class DetailedWorkoutFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans by lazy { GlobalContext.get().get<TrainingPlanRepository>() }
    private val workouts by lazy { GlobalContext.get().get<WorkoutRepository>() }
    private val exercises by lazy { GlobalContext.get().get<ExerciseRepository>() }
    private val weightField = hasTestTag(SET_WEIGHT_INPUT_TAG)

    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun count(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun await(matcher: SemanticsMatcher) = waitOrDump { count(matcher) > 0 }
    private fun waitOrDump(condition: () -> Boolean) {
        try { ui.waitUntil(20_000) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun startClean() = runBlocking<Unit> {
        GlobalContext.get().get<ThrymDatabase>().clearAllTables()
        ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
    }

    private suspend fun exercise(name: String) = exercises.addCustomExercise(
        Exercise(name = name, primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL, isCustom = true)
    )

    /** A planned workout with one exercise, "Plan 1", 8 x 80 kg. */
    private fun plannedWorkout(sets: Int): Pair<Long, Long> = runBlocking {
        val planned = PlanExercise(exerciseId = exercise("Plan 1"), orderIndex = 0, targetSets = sets, targetReps = 8, targetWeightKg = 80.0)
        val planId = plans.savePlan(TrainingPlan(name = "Plan", exercises = listOf(planned)))
        planId to workouts.startWorkout("Plan", planId)
    }

    /** A workout without a plan, one exercise with the sets 80, 81 and 82 kg. */
    private fun freeWorkout(): Long = runBlocking {
        val exerciseId = exercise("Frei 1")
        val sessionId = workouts.startWorkout("Frei", null)
        (1..3).forEach { workouts.addSet(WorkoutSet(sessionId = sessionId, exerciseId = exerciseId, setNumber = it, reps = 8, weightKg = 79.0 + it)) }
        sessionId
    }

    private fun show(sessionId: Long, planId: Long = 0L) = StateRestorationTester(ui).apply {
        setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }
    }

    private fun enterWeight(text: String) {
        await(weightField)
        ui.onNode(weightField).performTextReplacement(text)
        await(weightField and hasText(text))
    }

    private fun deleteSet(weight: String) {
        // The row comes before the log button, which also names a weight.
        val row = hasText("$weight kg", substring = true) and hasClickAction()
        await(row)
        ui.onAllNodes(row).onFirst().performScrollTo().performClick()
        val delete = hasText(text(R.string.workout_delete_set_cd)) and isEnabled()
        await(delete)
        ui.onNode(delete).performScrollTo().performClick()
        waitOrDump { count(delete) == 0 }
    }

    @Test fun enteredValuesSurviveTurningThePhone() {
        val (planId, sessionId) = plannedWorkout(sets = 1)
        val state = show(sessionId, planId)
        enterWeight("91")
        state.emulateSavedInstanceStateRestore()
        await(weightField)
        ui.onNode(weightField).assert(hasText("91"))
    }

    @Test fun enteredValuesSurviveClosingTheCard() {
        val (planId, sessionId) = plannedWorkout(sets = 1)
        show(sessionId, planId)
        enterWeight("91")
        val head = hasText("Plan 1") and hasClickAction()
        // Not a tap: on a narrow screen the middle of the head is the button that moves the card.
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitOrDump { count(weightField) == 0 }
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        await(weightField)
        ui.onNode(weightField).assert(hasText("91"))
    }

    @Test fun aLoggedSetLeavesNothingBehindInItsInput() {
        // Two sets, because the card closes once the last planned one is logged.
        val (planId, sessionId) = plannedWorkout(sets = 2)
        show(sessionId, planId)
        enterWeight("91")
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(log)
        ui.onAllNodes(log).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        // The slot is free again and starts with the plan, not with the value of the deleted set.
        deleteSet("91")
        await(weightField and hasText("80"))
    }

    @Test fun anOpenCorrectionSurvivesTurningThePhone() {
        val state = show(freeWorkout())
        val row = hasText("82 kg", substring = true) and hasClickAction()
        await(row)
        ui.onAllNodes(row).onFirst().performScrollTo().performClick()
        val delete = hasText(text(R.string.workout_delete_set_cd))
        await(delete)
        // The correction comes before the input of the next set.
        ui.onAllNodes(weightField).onFirst().performTextReplacement("85")
        state.emulateSavedInstanceStateRestore()
        await(delete)
        ui.onAllNodes(weightField).onFirst().assert(hasText("85"))
    }

    @Test fun aFurtherSetCanBeCancelledAndClosesOnceLogged() {
        // Two sets, because the further set fills an open slot and the card closes after the last one.
        val (planId, sessionId) = plannedWorkout(sets = 2)
        show(sessionId, planId)
        val open = hasText(text(R.string.workout_add_extra_set))
        val cancel = hasText(text(R.string.common_cancel))
        await(open)
        ui.onNode(open).performScrollTo().performClick()
        waitOrDump { count(weightField) == 2 }
        await(cancel)
        ui.onNode(cancel).performScrollTo().performClick()
        waitOrDump { count(weightField) == 1 && count(open) == 1 }

        ui.onNode(open).performScrollTo().performClick()
        waitOrDump { count(weightField) == 2 }
        // The further set comes below the open planned one.
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        waitOrDump { count(log) == 2 }
        ui.onAllNodes(log).onLast().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        waitOrDump { count(open) == 1 && count(cancel) == 0 }
    }

    @Test fun theButtonNamesTheNumberTheSetGetsAfterADeletion() {
        val sessionId = freeWorkout()
        show(sessionId)
        deleteSet("80")
        val log = hasText(text(R.string.workout_log_set_button_short, 4), substring = true) and isEnabled()
        await(log)
        ui.onAllNodes(log).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 3 } }
        assertEquals(listOf(2, 3, 4), runBlocking { workouts.getSetsForSessionList(sessionId).map { it.setNumber }.sorted() })
    }

    @Test fun theSummaryCountsTheSetsWithoutTheGapOfADeletion() {
        val sessionId = freeWorkout()
        runBlocking {
            workouts.deleteSet(workouts.getSetsForSessionList(sessionId).single { it.setNumber == 2 }.id)
            workouts.finishWorkout(sessionId)
        }
        show(sessionId)
        // "Set 2 · 82 kg × 8 reps", although the set is stored as number 3.
        val lines = listOf("80" to 1, "82" to 2).map { (weight, number) ->
            hasText(ui.activity.resources.getQuantityString(R.plurals.workout_summary_set_line, 8, number, "$weight kg", 8))
        }
        await(hasText(text(R.string.workout_summary_headline_complete)))
        lines.forEach(::await)
    }

    @Test fun valuesTypedBeforeASwapAreGoneOnTheWayBack() {
        val sessionId = runBlocking {
            val planned = PlanExercise(
                exerciseId = exercise("Plan 1"), orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 80.0,
                alternativeExerciseIds = listOf(exercise("Plan 2"))
            )
            workouts.startWorkout("Plan", plans.savePlan(TrainingPlan(name = "Plan", exercises = listOf(planned))))
        }
        show(sessionId)
        enterWeight("91")
        val toSecond = hasContentDescription(text(WorkoutR.string.workout_swap_switch_to_cd, "Plan 2")) and isEnabled()
        await(toSecond)
        ui.onNode(toSecond).performScrollTo().performClick()
        val back = hasText(text(WorkoutR.string.workout_swap_back_to, "Plan 1")) and isEnabled()
        await(back)
        await(weightField)
        ui.onNode(weightField).assert(!hasText("91"))
        ui.onNode(back).performScrollTo().performClick()
        await(toSecond)
        await(weightField and hasText("80"))
    }

    @Test fun aSetThatCouldNotBeSavedCanBeLoggedAgain() {
        val (planId, sessionId) = plannedWorkout(sets = 2)
        show(sessionId, planId)
        enterWeight("91")
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(log)
        val database = GlobalContext.get().get<ThrymDatabase>().openHelper.writableDatabase
        database.execSQL("CREATE TRIGGER fail_set BEFORE INSERT ON workout_sets BEGIN SELECT RAISE(ABORT, 'full'); END")
        try {
            ui.onAllNodes(log).onFirst().performScrollTo().performClick()
            await(hasText(text(R.string.common_retry)))
        } finally {
            database.execSQL("DROP TRIGGER fail_set")
        }
        // The message lies over the button; it is dismissed instead of using its retry.
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        waitOrDump { count(hasText(text(R.string.common_retry))) == 0 }
        await(log)
        ui.onNode(weightField).assert(hasText("91"))
        ui.onAllNodes(log).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        assertEquals(91.0, runBlocking { workouts.getSetsForSessionList(sessionId).single().weightKg }, 0.001)
    }

    @Test fun aFurtherSetStoredAfterTurningThePhoneClosesItsForm() {
        val (planId, sessionId) = plannedWorkout(sets = 2)
        val state = show(sessionId, planId)
        val open = hasText(text(R.string.workout_add_extra_set))
        await(open)
        ui.onNode(open).performScrollTo().performClick()
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        waitOrDump { count(log) == 2 }
        val retry = hasText(text(R.string.common_retry))
        val database = GlobalContext.get().get<ThrymDatabase>().openHelper.writableDatabase
        database.execSQL("CREATE TRIGGER fail_set BEFORE INSERT ON workout_sets BEGIN SELECT RAISE(ABORT, 'full'); END")
        try {
            ui.onAllNodes(log).onLast().performScrollTo().performClick()
            await(retry)
        } finally {
            database.execSQL("DROP TRIGGER fail_set")
        }
        // The set is stored only after the turn, by the retry of the message.
        state.emulateSavedInstanceStateRestore()
        await(retry)
        ui.onNode(retry).performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        waitOrDump { count(open) == 1 && count(hasText(text(R.string.common_cancel))) == 0 }
    }

    @Test fun aCorrectionStoredWhileItsCardIsClosedDoesNotStayOpen() {
        val (planId, sessionId) = plannedWorkout(sets = 2)
        show(sessionId, planId)
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(log)
        ui.onAllNodes(log).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        val row = hasText("80 kg", substring = true) and hasClickAction()
        await(row)
        ui.onAllNodes(row).onFirst().performScrollTo().performClick()
        val delete = hasText(text(R.string.workout_delete_set_cd))
        await(delete)
        ui.onAllNodes(weightField).onFirst().performTextReplacement("85")
        val save = hasText(text(R.string.workout_update_set_button, 1)) and isEnabled()
        val retry = hasText(text(R.string.common_retry))
        await(save)
        val database = GlobalContext.get().get<ThrymDatabase>().openHelper.writableDatabase
        database.execSQL("CREATE TRIGGER fail_update BEFORE UPDATE ON workout_sets BEGIN SELECT RAISE(ABORT, 'full'); END")
        try {
            ui.onNode(save).performScrollTo().performClick()
            await(retry)
        } finally {
            database.execSQL("DROP TRIGGER fail_update")
        }
        // Scrolled down, the bar above the list names the exercise as well.
        val head = hasText("Plan 1") and hasClickAction() and hasAnyAncestor(hasScrollAction())
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitOrDump { count(delete) == 0 }
        ui.onNode(retry).performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).single().weightKg == 85.0 } }
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        await(hasText("85 kg", substring = true) and hasClickAction())
        waitOrDump { count(delete) == 0 }
    }

    @Test fun anUntouchedWeightInPoundsIsStoredExactly() {
        val (planId, sessionId) = plannedWorkout(sets = 2)
        runBlocking { GlobalContext.get().get<AppPreferencesRepository>().updateUnitSystem(UnitSystem.IMPERIAL) }
        show(sessionId, planId)
        // 80 kg are 176.37 lb.
        await(weightField and hasText("176", substring = true))
        val log = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(log)
        ui.onAllNodes(log).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        assertEquals(80.0, runBlocking { workouts.getSetsForSessionList(sessionId).single().weightKg }, 0.0)
    }

    @Test fun discardingAnEmptyWorkoutLeadsBackToTheDashboard() {
        lateinit var navigation: NavHostController
        val sessionId = runBlocking { workouts.startWorkout("Leer", null) }
        ui.setContent {
            navigation = rememberNavController()
            ThrymTheme { ThrymNavHost(navController = navigation, startDestination = Screen.Dashboard.route) }
        }
        ui.waitForIdle()
        ui.runOnUiThread { navigation.navigate(Screen.ActiveWorkout.createRoute(sessionId)) }

        val finish = hasText(text(R.string.workout_finish_action)) and isEnabled()
        await(finish)
        ui.onAllNodes(finish).onFirst().performClick()
        await(hasText(text(R.string.workout_finish_empty)))
        val confirm = (hasText(text(R.string.workout_finish_confirm)) or hasText(text(R.string.workout_finish_confirm_partial))) and isEnabled()
        await(confirm)
        ui.onAllNodes(confirm).onLast().performClick()

        waitOrDump { ui.runOnUiThread { navigation.currentDestination?.route } == Screen.Dashboard.route }
        assertEquals(null, runBlocking { workouts.getSessionById(sessionId) })
    }
}
