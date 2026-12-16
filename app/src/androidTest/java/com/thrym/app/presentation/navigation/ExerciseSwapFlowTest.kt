package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.click
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * A plan slot is done with another exercise: the menu replaces it, the set lands on the
 * replacement as a free set, the finish sheet saves the replacement as an alternative, and the
 * next start of the plan offers it as a chip that swaps without the history question.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseSwapFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    // Expected texts come from the resources, so the test runs in any device language.
    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun count(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun waitOrDump(timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        try { ui.waitUntil(timeoutMillis) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }
    // Scrolls only where the node sits in a scrolling container; a top bar or dialog button has none.
    private fun awaitAndClick(matcher: SemanticsMatcher) {
        val target = matcher and isEnabled()
        waitOrDump { count(target) > 0 }
        val node = ui.onAllNodes(target).onFirst()
        if (count(target and hasAnyAncestor(hasScrollAction())) > 0) node.performScrollTo()
        node.performClick()
    }

    /** Like [awaitAndClick], but taps near the start of the node instead of its middle. */
    private fun awaitAndTapStart(matcher: SemanticsMatcher) {
        val target = matcher and isEnabled()
        waitOrDump { count(target) > 0 }
        val node = ui.onAllNodes(target).onFirst()
        if (count(target and hasAnyAncestor(hasScrollAction())) > 0) node.performScrollTo()
        node.performTouchInput { click(Offset(16.dp.toPx(), centerY)) }
    }

    private val route = mutableLongStateOf(0L)

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun clearAppDatabaseAndDataStore() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
    }

    @Test fun replaceLogFinishRememberAndNextStartShowsChip() {
        val (planId, aId, bId) = createPlan()
        val sessionId = startAndShow(planId)

        openSwapPicker()
        val pickerItem = hasText(B_NAME) and hasAnyAncestor(isDialog())
        waitOrDump { count(pickerItem) > 0 }
        ui.onNode(pickerItem).performClick()

        // B was never trained: it takes the slot without the history question.
        val replaced = hasContentDescription(text(WorkoutR.string.workout_swap_replaces_cd, B_NAME, A_NAME))
        waitOrDump { count(isDialog()) == 0 && count(replaced) > 0 }
        assertEquals(0, count(hasText(text(WorkoutR.string.workout_swap_history_title, B_NAME))))
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_instead_of, A_NAME))) > 0 }

        val inputs = ui.onAllNodes(hasSetTextAction())
        waitOrDump { inputs.fetchSemanticsNodes().size >= 2 }
        inputs[0].performTextInput("20")
        inputs[1].performTextInput("8")
        Espresso.closeSoftKeyboard()
        ui.waitForIdle()
        awaitAndClick(hasText(text(R.string.workout_log_set_button_short, 1), substring = true))

        waitOrDump { runBlocking { workouts().getSetsForSessionList(sessionId).isNotEmpty() } }
        val set = runBlocking { workouts().getSetsForSessionList(sessionId) }.single()
        assertEquals(bId, set.exerciseId)
        assertNull(set.planTargetSnapshotId)
        assertEquals(1, set.setNumber)
        assertFalse(set.excludedFromExerciseHistory)

        awaitAndClick(hasText(text(R.string.workout_finish_action)))
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_finish_section))) > 0 }
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_finish_row, B_NAME, A_NAME))) > 0 }
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_decision_remember)) and isSelected()) > 0 }
        awaitAndClick(hasText(text(R.string.workout_finish_confirm_partial)))

        waitOrDump { runBlocking { workouts().getSessionById(sessionId)?.endTime != null } }
        waitOrDump {
            runBlocking { plans().getPlanById(planId)!!.exercises.single().alternativeExerciseIds == listOf(bId) }
        }
        assertEquals(aId, runBlocking { plans().getPlanById(planId)!!.exercises.single().exerciseId })

        // Next start of the plan: B is a chip under A and swaps without the question, also from
        // the closed card.
        val second = runBlocking { workouts().startWorkout("Tausch", planId) }
        ui.runOnIdle { route.longValue = second }
        // The head is tapped on the name: its middle holds the move arrows on a 320 dp screen, and
        // a tap there hits the disabled "up" arrow instead of closing the card.
        awaitAndTapStart(hasClickLabel(text(R.string.workout_exercise_collapse_cd, A_NAME)))
        waitOrDump { count(hasClickLabel(text(R.string.workout_exercise_expand_cd, A_NAME))) > 0 }
        awaitAndClick(hasContentDescription(text(WorkoutR.string.workout_swap_switch_to_cd, B_NAME)))
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_instead_of, A_NAME))) > 0 }
        assertEquals(0, count(hasText(text(WorkoutR.string.workout_swap_history_title, B_NAME))))
        waitOrDump {
            runBlocking { progression().observeTargetsForSession(second).first().single().replacementExerciseId == bId }
        }
    }

    @Test fun replaceWithExerciseCreatedFromSearch() {
        val (planId, _, _) = createPlan()
        val sessionId = startAndShow(planId)

        openSwapPicker()
        val search = hasSetTextAction() and hasAnyAncestor(isDialog())
        waitOrDump { count(search) > 0 }
        ui.onNode(search).performTextInput(NEW_NAME)
        val create = hasText(text(R.string.exercise_create_from_search, NEW_NAME)) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        awaitAndClick(create)
        awaitAndClick(hasText(text(R.string.common_create)))

        // The new exercise takes the slot at once; the picker and the editor are closed.
        waitOrDump { count(isDialog()) == 0 && count(hasText(text(WorkoutR.string.workout_swap_instead_of, A_NAME))) > 0 }
        val target = runBlocking { progression().observeTargetsForSession(sessionId).first().single() }
        val created = runBlocking { exercises().getExerciseById(target.replacementExerciseId!!) }!!
        assertEquals(NEW_NAME, created.name)
        assertEquals(ExerciseCategory.LANGHANTEL, created.category)
    }

    @Test fun replaceWithTrainedExerciseKeptSeparateShowsNotCountedNote() {
        val (planId, _, bId) = createPlan()
        // B has a finished workout, so the swap asks the history question.
        runBlocking {
            val earlier = workouts().startWorkout("Vorher")
            workouts().addSet(WorkoutSet(sessionId = earlier, exerciseId = bId, setNumber = 1, reps = 8, weightKg = 20.0))
            workouts().finishWorkout(earlier)
        }
        val sessionId = startAndShow(planId)

        openSwapPicker()
        val pickerItem = hasText(B_NAME) and hasAnyAncestor(isDialog())
        waitOrDump { count(pickerItem) > 0 }
        // A trained B also stands among the recent exercises: either entry picks it.
        ui.onAllNodes(pickerItem).onFirst().performClick()

        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_history_title, B_NAME))) > 0 }
        awaitAndClick(hasText(text(WorkoutR.string.workout_swap_history_no)))

        waitOrDump { count(isDialog()) == 0 && count(hasText(text(WorkoutR.string.workout_swap_instead_of, A_NAME))) > 0 }
        waitOrDump { count(hasText(text(R.string.exercise_history_excluded, B_NAME))) > 0 }
        waitOrDump {
            runBlocking {
                val target = progression().observeTargetsForSession(sessionId).first().single()
                target.replacementExerciseId == bId && target.replacementCountsForHistory == false
            }
        }

        // B logs a set and the slot goes back to A: B's set stays as an added exercise and still
        // says that it does not count.
        runBlocking { workouts().addSet(WorkoutSet(sessionId = sessionId, exerciseId = bId, setNumber = 1, reps = 8, weightKg = 20.0)) }
        waitOrDump { runBlocking { workouts().getSetsForSessionList(sessionId).singleOrNull()?.excludedFromExerciseHistory == true } }
        awaitAndClick(hasText(text(WorkoutR.string.workout_swap_back_to, A_NAME)))
        waitOrDump {
            runBlocking { progression().observeTargetsForSession(sessionId).first().single().replacementExerciseId == null }
        }
        waitOrDump { count(hasText(text(WorkoutR.string.workout_swap_instead_of, A_NAME))) == 0 }
        waitOrDump { count(hasText(text(R.string.exercise_history_excluded, B_NAME))) > 0 }
    }

    /** A node whose click action carries [label], e.g. "collapse" on the head of an exercise card. */
    private fun hasClickLabel(label: String) =
        SemanticsMatcher("click label $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    private fun workouts() = GlobalContext.get().get<WorkoutRepository>()
    private fun plans() = GlobalContext.get().get<TrainingPlanRepository>()
    private fun exercises() = GlobalContext.get().get<ExerciseRepository>()
    private fun progression() = GlobalContext.get().get<ProgressionRepository>()

    /** A plan with A (two sets), plus B as a custom exercise; returns plan, A and B. */
    private fun createPlan(): Triple<Long, Long, Long> = runBlocking {
        val aId = exercises().addCustomExercise(
            Exercise(name = A_NAME, primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
        )
        val bId = exercises().addCustomExercise(
            Exercise(name = B_NAME, primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.KURZHANTEL)
        )
        val planId = plans().savePlan(
            TrainingPlan(
                name = "Tausch",
                exercises = listOf(PlanExercise(exerciseId = aId, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 60.0))
            )
        )
        Triple(planId, aId, bId)
    }

    /** Starts the plan and shows the workout; a later [route] value opens another session. */
    private fun startAndShow(planId: Long): Long {
        val sessionId = runBlocking { workouts().startWorkout("Tausch", planId) }
        route.longValue = sessionId
        ui.setContent {
            ThrymTheme {
                key(route.longValue) {
                    ThrymNavHost(
                        navController = rememberNavController(),
                        startDestination = Screen.ActiveWorkout.createRoute(route.longValue, planId)
                    )
                }
            }
        }
        waitOrDump { count(hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()) == 1 }
        return sessionId
    }

    private fun openSwapPicker() {
        awaitAndClick(hasContentDescription(text(WorkoutR.string.workout_simple_more_cd, A_NAME)))
        awaitAndClick(hasText(text(WorkoutR.string.workout_swap_action)))
    }

    private companion object {
        const val A_NAME = "Tausch Bank"
        const val B_NAME = "Tausch Kurzhantel"
        const val NEW_NAME = "Tausch Neu"
    }
}
