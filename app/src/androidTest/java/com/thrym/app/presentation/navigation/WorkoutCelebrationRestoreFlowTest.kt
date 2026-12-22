package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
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
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.GamificationRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * The celebration of a level-up on its last step, then the process ends: the restored screen
 * stands on the same step of the same celebration, with new ViewModels.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutCelebrationRestoreFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun count(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun await(matcher: SemanticsMatcher) {
        try { ui.waitUntil(20_000) { count(matcher) > 0 } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${matcher.description}: ${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    @Before fun clearAppDatabaseAndDataStore() = runBlocking<Unit> {
        GlobalContext.get().get<ThrymDatabase>().clearAllTables()
        ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        GlobalContext.get().get<AppPreferencesRepository>().updateGamificationEnabled(true)
    }

    /** History just below the second level (300 XP), and a running workout that passes it. */
    private fun startWorkoutBeforeLevelUp(): Pair<Long, Long> = runBlocking {
        val workouts = GlobalContext.get().get<WorkoutRepository>()
        val gamification = GlobalContext.get().get<GamificationRepository>()
        val exerciseId = GlobalContext.get().get<ExerciseRepository>().addCustomExercise(
            Exercise(name = "Feier Übung", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
        )
        while (gamification.evaluate().totalXp < 250) {
            val earlier = workouts.startWorkout("Vorher", null)
            workouts.addSet(WorkoutSet(sessionId = earlier, exerciseId = exerciseId, setNumber = 1, reps = 5, weightKg = 50.0))
            workouts.finishWorkout(earlier)
        }
        check(gamification.evaluate().totalXp < 300)
        val planId = GlobalContext.get().get<TrainingPlanRepository>().savePlan(
            TrainingPlan(
                name = "Feier",
                exercises = listOf(PlanExercise(exerciseId = exerciseId, orderIndex = 0, targetSets = 1, targetReps = 8, targetWeightKg = 80.0))
            )
        )
        workouts.startWorkout("Feier", planId) to planId
    }

    @Test fun lastStepOfALevelUpSurvivesProcessDeath() {
        val (sessionId, planId) = startWorkoutBeforeLevelUp()
        val tester = StateRestorationTester(ui)
        tester.setContent {
            // Forgotten on the restore like after process death; only the saved state comes back.
            val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                ThrymTheme {
                    ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
                }
            }
        }

        val logSet = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(logSet)
        ui.onAllNodes(logSet).onFirst().performScrollTo().performClick()
        val finishCard = hasTestTag("workout_finish_card_button") and isEnabled()
        await(finishCard)
        ui.onNode(finishCard).performScrollTo().performClick()
        await(hasText(text(WorkoutR.string.workout_finish_all_done)))
        val confirm = hasText(text(R.string.workout_finish_confirm)) and !hasTestTag("workout_finish_card_button") and isEnabled()
        await(confirm)
        ui.onAllNodes(confirm).onLast().performClick()

        // Done, XP, level-up and highlights.
        val next = hasText(text(WorkoutR.string.workout_celebration_next))
        await(next)
        repeat(3) { step ->
            ui.onNode(next).performClick()
            await(hasContentDescription(text(WorkoutR.string.workout_celebration_step_cd, step + 2, 4)))
        }

        tester.emulateSavedInstanceStateRestore()

        await(hasContentDescription(text(WorkoutR.string.workout_celebration_step_cd, 4, 4)))
        ui.onNode(hasText(text(WorkoutR.string.workout_celebration_to_summary))).performClick()
        await(hasText(text(R.string.workout_summary_headline_complete)))
    }
}
