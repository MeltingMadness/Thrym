package com.thrym.app.presentation.navigation

import android.content.Context
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.AppearanceStyle
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * An exercise added during a plan workout becomes the active one: the list brings its set entry
 * on screen, its card opens and the plan exercise that was open closes. The next set therefore
 * lands on the new exercise, not on the one before (beta feedback: sets were logged on the
 * previous exercise by mistake).
 */
@RunWith(AndroidJUnit4::class)
class AddedExerciseFocusFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    // Expected texts come from the resources, so the test runs in any device language.
    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun workoutList() = ui.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and !hasAnyAncestor(isDialog()))
    private fun count(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun waitOrDump(timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        try { ui.waitUntil(timeoutMillis) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val announcements = CopyOnWriteArrayList<String>()

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun clearAppDatabaseAndDataStore() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
        automation.setOnAccessibilityEventListener { event ->
            if (event.eventType == ANNOUNCEMENT) announcements += event.text.joinToString("")
        }
    }

    @After fun stopListening() {
        automation.setOnAccessibilityEventListener(null)
    }

    @Test fun addedExerciseOpensScrollsIntoViewAndTakesTheNextSet() {
        val (sessionId, addedId) = startPlanWorkout(AppearanceStyle.EMBER)
        val logSet = hasText(text(R.string.workout_log_set_button_short, 1), substring = true)
        addExerciseDuringWorkout()

        // Only the new card is open: one set entry (weight, reps), and the screen reader hears it.
        val added = text(WorkoutR.string.workout_exercise_added, ADDED_NAME)
        waitOrDump { count(isDialog()) == 0 && count(hasSetTextAction()) == 2 && added in announcements }
        // No performScrollTo: the list brought the set entry on screen by itself.
        waitOrDump { ui.onAllNodes(logSet).fetchSemanticsNodes().size == 1 && ui.onNode(logSet).isDisplayed() }
        waitOrDump { ui.onAllNodesWithText(ADDED_NAME).fetchSemanticsNodes().isNotEmpty() }

        val inputs = ui.onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("20")
        inputs[1].performTextInput("10")
        waitOrDump { count(logSet and isEnabled()) == 1 }
        // The opening keyboard moves the list to the focused field, a tap during that would miss the button.
        Espresso.closeSoftKeyboard()
        ui.waitForIdle()
        ui.onNode(logSet and isEnabled()).performScrollTo().performClick()

        // The set belongs to the added exercise, not to the plan exercise that was open before.
        waitOrDump { runBlocking { workouts().getSetsForSessionList(sessionId).isNotEmpty() } }
        val set = runBlocking { workouts().getSetsForSessionList(sessionId) }.single()
        assertEquals(addedId, set.exerciseId)
        assertNull(set.planTargetSnapshotId)
        assertEquals(1, announcements.count { it == added })
    }

    /** Picking an exercise that is there already only leads back to it. */
    @Test fun pickingAnAddedExerciseAgainKeepsWhatWasTyped() {
        startPlanWorkout(AppearanceStyle.EMBER)
        addExerciseDuringWorkout()
        waitOrDump { count(isDialog()) == 0 && count(hasSetTextAction()) == 2 }
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("20")
        ui.onAllNodes(hasSetTextAction())[1].performTextInput("11")
        waitOrDump { count(hasSetTextAction() and hasText("11")) == 1 }
        Espresso.closeSoftKeyboard()
        ui.waitForIdle()
        addExerciseDuringWorkout()
        waitOrDump { count(isDialog()) == 0 }
        // Closed and opened again, the card reads the values that were kept.
        val head = hasText(ADDED_NAME) and hasClickAction() and hasAnyAncestor(hasScrollAction())
        // Not a tap: on a narrow screen the middle of the head is the button that moves the card.
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitOrDump { count(hasSetTextAction()) == 0 }
        ui.onAllNodes(head).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitOrDump { count(hasSetTextAction()) == 2 }
        waitOrDump { count(hasSetTextAction() and hasText("20")) == 1 && count(hasSetTextAction() and hasText("11")) == 1 }
    }

    /** Liquid Glass: the exercise rail scrolls by itself to the chip of the added exercise. */
    @Test fun addedExerciseChipComesIntoViewInTheRail() {
        startPlanWorkout(AppearanceStyle.LIQUID_GLASS)
        addExerciseDuringWorkout()

        val currentChip = hasContentDescription("$ADDED_NAME, ${text(WorkoutR.string.workout_glass_rail_current)}")
        waitOrDump { count(isDialog()) == 0 && count(currentChip) == 1 && ui.onNode(currentChip).isDisplayed() }
    }

    private fun workouts() = GlobalContext.get().get<WorkoutRepository>()

    /** A plan with [PLANNED_COUNT] exercises, started; returns the session and the exercise to add. */
    private fun startPlanWorkout(appearance: AppearanceStyle): Pair<Long, Long> {
        val plans = GlobalContext.get().get<TrainingPlanRepository>()
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val (planId, addedId) = runBlocking {
            val planned = (1..PLANNED_COUNT).map { number ->
                exercises.addCustomExercise(
                    Exercise(name = "Fokus Plan $number", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
                )
            }
            val added = exercises.addCustomExercise(
                Exercise(name = ADDED_NAME, primaryMuscleGroup = MuscleGroup.BIZEPS, category = ExerciseCategory.KURZHANTEL)
            )
            plans.savePlan(
                TrainingPlan(
                    name = "Fokus",
                    exercises = planned.mapIndexed { index, exerciseId ->
                        PlanExercise(exerciseId = exerciseId, orderIndex = index, targetSets = 3, targetWeightKg = 60.0)
                    }
                )
            ) to added
        }
        val sessionId = runBlocking { workouts().startWorkout("Fokus", planId) }
        ui.setContent {
            ThrymTheme(appearanceStyle = appearance) {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }
        // The plan's first exercise is open with its set entry; the others are closed.
        val logSet = hasText(text(R.string.workout_log_set_button_short, 1), substring = true)
        waitOrDump { count(logSet and isEnabled()) == 1 }
        return sessionId to addedId
    }

    private fun addExerciseDuringWorkout() {
        // The button is a lazy item below the cards: scroll the workout list (not the rail) to it.
        workoutList().performScrollToNode(hasText(text(R.string.workout_add_exercise)))
        ui.onNodeWithText(text(R.string.workout_add_exercise)).performClick()
        val pickerItem = hasText(ADDED_NAME) and hasAnyAncestor(isDialog())
        waitOrDump { count(pickerItem) > 0 }
        ui.onNode(pickerItem).performClick()
        val addOne = ui.activity.resources.getQuantityString(WorkoutR.plurals.workout_picker_add_selected, 1, 1)
        ui.onNodeWithText(addOne).performClick()
    }

    private companion object {
        // Deprecated from API 36 like View.announceForAccessibility, which the screen uses.
        @Suppress("DEPRECATION")
        const val ANNOUNCEMENT = AccessibilityEvent.TYPE_ANNOUNCEMENT
        const val PLANNED_COUNT = 6
        const val ADDED_NAME = "Fokus Curl"
    }
}
