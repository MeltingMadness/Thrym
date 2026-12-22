package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutLoggingStyle
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.app.presentation.common.loadPartFieldTag
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.app.presentation.workout.SET_WEIGHT_INPUT_TAG
import com.thrym.app.presentation.workout.SIMPLE_REPS_INPUT_TAG
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPosition
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * The simple workout view ("Einfach") stores the same data as the detailed one: the slot's set
 * type, one set per double tap, no untouched 0 kg, and a correction keeps type and RPE.
 */
@RunWith(AndroidJUnit4::class)
class SimpleWorkoutFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans by lazy { GlobalContext.get().get<TrainingPlanRepository>() }
    private val workouts by lazy { GlobalContext.get().get<WorkoutRepository>() }
    private val exercises by lazy { GlobalContext.get().get<ExerciseRepository>() }

    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun logCheck(number: Int) = hasContentDescription(text(R.string.workout_log_set_button_short, number)) and isEnabled()
    private fun await(matcher: SemanticsMatcher) = waitOrDump { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun storedSets(sessionId: Long) = runBlocking { workouts.getSetsForSessionList(sessionId).sortedBy { it.setNumber } }
    /** On a small screen the keyboard pushes the other exercises out of the lazy list. */
    private fun tapExercise(name: String) {
        ui.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText(name))
        ui.onNode(hasText(name)).performClick()
    }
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
            // Must not matter here: the type comes from the plan slot.
            GlobalContext.get().get<AppPreferencesRepository>().updateDefaultWarmupFlag(true)
        }
    }

    private fun startWorkout(vararg planned: PlanExercise, loadDistribution: Boolean = false): Pair<Long, Long> = runBlocking {
        val withIds = planned.mapIndexed { index, exercise ->
            val id = exercises.addCustomExercise(
                Exercise(
                    name = "Einfach ${index + 1}",
                    primaryMuscleGroup = MuscleGroup.BRUST,
                    category = ExerciseCategory.LANGHANTEL,
                    isCustom = true,
                    loadDistribution = loadDistribution
                )
            )
            exercise.copy(exerciseId = id, orderIndex = index)
        }
        val planId = plans.savePlan(TrainingPlan(name = "Einfach", exercises = withIds))
        planId to workouts.startWorkout("Einfach", planId)
    }

    private fun show(planId: Long, sessionId: Long) = ui.setContent {
        ThrymTheme {
            ThrymNavHost(
                navController = rememberNavController(),
                startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId)
            )
        }
    }

    @Test fun aDoubleTapLogsOneWarmUpAndTheNextSetIsAWorkSet() {
        val slots = listOf(PlannedSet("WARMUP", 12, 40.0), PlannedSet("NORMAL", 8, 80.0), PlannedSet("NORMAL", 8, 80.0))
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 80.0, setTargets = slots),
            PlanExercise(exerciseId = 0, orderIndex = 1, targetSets = 3, targetReps = 10, targetWeightKg = 50.0)
        )
        show(planId, sessionId)

        await(logCheck(1))
        // Only the current exercise is open, and it has one input.
        assertEquals(1, ui.onAllNodes(hasTestTag(SET_WEIGHT_INPUT_TAG)).fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodesWithText(text(R.string.workout_set_details_show)).fetchSemanticsNodes().size)
        ui.onNode(logCheck(1)).performTouchInput { doubleClick() }
        await(logCheck(2))
        ui.waitForIdle()
        storedSets(sessionId).single().let {
            assertEquals(SetType.WARMUP, it.setType)
            assertEquals(40.0, it.weightKg, 0.001)
            assertEquals(12, it.reps)
        }

        // The next row takes taps a moment later, see LogTapGuard.
        Thread.sleep(600)
        ui.onNode(logCheck(2)).performClick()
        waitOrDump { storedSets(sessionId).size == 2 }
        assertEquals(SetType.NORMAL, storedSets(sessionId).last().setType)
        assertEquals(80.0, storedSets(sessionId).last().weightKg, 0.001)
    }

    @Test fun typedValuesSurviveOpeningAnotherExercise() {
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 80.0),
            PlanExercise(exerciseId = 0, orderIndex = 1, targetSets = 2, targetReps = 10, targetWeightKg = 50.0)
        )
        show(planId, sessionId)

        await(logCheck(1))
        ui.onNodeWithTag(SET_WEIGHT_INPUT_TAG).performTextReplacement("85")
        ui.onNodeWithTag(SIMPLE_REPS_INPUT_TAG).performTextReplacement("6")
        tapExercise("Einfach 2")
        // Opening the second one closes the first, whose line can then be tapped.
        await(hasTestTag(SET_WEIGHT_INPUT_TAG) and hasText("50"))
        tapExercise("Einfach 1")
        await(hasTestTag(SET_WEIGHT_INPUT_TAG) and hasText("85"))
        ui.onNode(logCheck(1)).performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        storedSets(sessionId).single().let {
            assertEquals(85.0, it.weightKg, 0.001)
            assertEquals(6, it.reps)
        }
    }

    @Test fun typedValuesAndTheChosenTypeSurviveTurningThePhone() {
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 80.0)
        )
        val state = StateRestorationTester(ui)
        state.setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }

        await(logCheck(1))
        ui.onNode(hasContentDescription(text(WorkoutR.string.workout_simple_more_cd, "Einfach 1"))).performClick()
        await(hasText(text(WorkoutR.string.workout_simple_warmup_set)))
        ui.onNode(hasText(text(WorkoutR.string.workout_simple_warmup_set))).performClick()
        // No slot takes a warm-up, so its row follows the two planned ones.
        await(logCheck(3))
        ui.onNodeWithTag(SET_WEIGHT_INPUT_TAG).performTextReplacement("45")
        ui.onNodeWithTag(SIMPLE_REPS_INPUT_TAG).performTextReplacement("6")
        state.emulateSavedInstanceStateRestore()

        await(hasTestTag(SET_WEIGHT_INPUT_TAG) and hasText("45"))
        ui.onNode(logCheck(3)).performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        storedSets(sessionId).single().let {
            assertEquals(SetType.WARMUP, it.setType)
            assertEquals(45.0, it.weightKg, 0.001)
            assertEquals(6, it.reps)
        }
    }

    @Test fun anUntouchedZeroIsNotLoggedButATypedOneIs() {
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 0.0)
        )
        show(planId, sessionId)

        await(logCheck(1))
        ui.onNode(logCheck(1)).performClick()
        ui.onNodeWithTag(SET_WEIGHT_INPUT_TAG).assertIsFocused()
        assertEquals(0, storedSets(sessionId).size)

        ui.onNodeWithTag(SET_WEIGHT_INPUT_TAG).performTextReplacement("0")
        ui.onNode(logCheck(1)).performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        assertEquals(0.0, storedSets(sessionId).single().weightKg, 0.0)
    }

    @Test fun aCorrectionKeepsTypeAndRpe() {
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 80.0)
        )
        runBlocking {
            val target = GlobalContext.get().get<ProgressionRepository>().observeTargetsForSession(sessionId).first().single()
            workouts.addSet(
                WorkoutSet(
                    sessionId = sessionId,
                    exerciseId = target.exerciseId,
                    setNumber = 1,
                    reps = 8,
                    weightKg = 80.0,
                    setType = SetType.FAILURE,
                    completedAt = LocalDateTime.now(),
                    rpe = 8.5,
                    planTargetSnapshotId = target.id
                )
            )
        }
        show(planId, sessionId)

        await(logCheck(2))
        ui.onNode(hasContentDescription(text(R.string.workout_detail_set_work, 1))).performClick()
        val save = hasContentDescription(text(R.string.workout_update_set_button, 1))
        await(save)
        // The correction stands above the active row.
        ui.onAllNodes(hasTestTag(SIMPLE_REPS_INPUT_TAG)).onFirst().performTextReplacement("9")
        ui.onNode(save).performClick()
        waitOrDump { storedSets(sessionId).single().reps == 9 }
        storedSets(sessionId).single().let {
            assertEquals(SetType.FAILURE, it.setType)
            assertEquals(8.5, it.rpe!!, 0.0)
            assertEquals(80.0, it.weightKg, 0.001)
        }
    }

    @Test fun aLoadDistributionIsAskedForLoggedAndKeptByACorrection() {
        val (planId, sessionId) = startWorkout(
            PlanExercise(exerciseId = 0, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 0.0),
            loadDistribution = true
        )
        show(planId, sessionId)

        await(logCheck(1))
        // Nothing entered yet: the check leads to the load fields.
        ui.onNode(logCheck(1)).performClick()
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.entries.first())).assertIsFocused()
        assertEquals(0, storedSets(sessionId).size)

        // Cleared again, the fields still hold no weight.
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.MID)).performTextReplacement("60")
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.MID)).performTextReplacement("")
        ui.onNode(logCheck(1)).performClick()
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.entries.first())).assertIsFocused()
        assertEquals(0, storedSets(sessionId).size)

        val parts = LoadParts(20.0, 20.0, 10.0)
        val input = LoadPartsInput.fromParts(parts, UnitSystem.METRIC, ui.activity.resources.configuration.locales[0])
        LoadPosition.entries.forEach { ui.onNodeWithTag(loadPartFieldTag(it)).performTextReplacement(input[it]) }
        ui.onNode(logCheck(1)).performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        assertEquals(parts, storedSets(sessionId).single().loadParts)

        await(logCheck(2))
        Thread.sleep(600)
        ui.onNode(hasContentDescription(text(R.string.workout_detail_set_work, 1))).performClick()
        val save = hasContentDescription(text(R.string.workout_update_set_button, 1))
        await(save)
        ui.onAllNodes(hasTestTag(SIMPLE_REPS_INPUT_TAG)).onFirst().performTextReplacement("9")
        ui.onNode(save).performClick()
        waitOrDump { storedSets(sessionId).single().reps == 9 }
        assertEquals(parts, storedSets(sessionId).single().loadParts)
        assertEquals(50.0, storedSets(sessionId).single().weightKg, 0.001)
    }
}
