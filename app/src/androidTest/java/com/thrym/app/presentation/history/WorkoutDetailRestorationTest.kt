package com.thrym.app.presentation.history

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.common.loadPartFieldTag
import com.thrym.app.presentation.navigation.Screen
import com.thrym.app.presentation.navigation.ThrymNavHost
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.LoadPosition
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.time.LocalDateTime

/**
 * Turning the device creates the activity anew. The dialogs of the workout detail stay open and
 * keep what was typed.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutDetailRestorationTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val restoration by lazy { StateRestorationTester(ui) }

    private fun text(@StringRes id: Int): String = ui.activity.getString(id)
    private fun await(matcher: SemanticsMatcher) =
        ui.waitUntil(20_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(@StringRes label: Int) {
        val button = hasText(text(label)) and hasClickAction() and isEnabled()
        await(button)
        ui.onNode(button).performClick()
    }

    @Before
    fun startClean() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
            // Not the default, so a dialog that opens before the settings are loaded is noticed.
            GlobalContext.get().get<AppPreferencesRepository>().updateUnitSystem(UnitSystem.IMPERIAL)
        }
        val sessionId = runBlocking { finishedWorkout() }
        restoration.setContent {
            ThrymTheme {
                ThrymNavHost(rememberNavController(), startDestination = Screen.WorkoutDetail.createRoute(sessionId))
            }
        }
    }

    private suspend fun finishedWorkout(): Long {
        val workouts = GlobalContext.get().get<WorkoutRepository>()
        val exerciseId = GlobalContext.get().get<ExerciseRepository>().addCustomExercise(
            Exercise(
                name = "Drehtest-Presse",
                primaryMuscleGroup = MuscleGroup.BRUST,
                category = ExerciseCategory.MASCHINE,
                isCustom = true,
                loadDistribution = true
            )
        )
        val sessionId = workouts.startWorkout("Drehtest")
        workouts.addSet(
            WorkoutSet(sessionId = sessionId, exerciseId = exerciseId, setNumber = 1, reps = 8, weightKg = 50.0, completedAt = LocalDateTime.now())
        )
        workouts.finishWorkout(sessionId)
        return sessionId
    }

    @Test
    fun typedNoteStaysWhenTheDeviceIsTurned() {
        tap(R.string.workout_detail_notes_add)
        await(hasSetTextAction())
        ui.onNode(hasSetTextAction()).performTextReplacement(NOTE)

        restoration.emulateSavedInstanceStateRestore()

        await(hasSetTextAction())
        ui.onNode(hasSetTextAction()).assertTextContains(NOTE)
    }

    @Test
    fun correctedSetStaysWhenTheDeviceIsTurned() {
        val set = SemanticsMatcher("opens the set editor") { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.OnClick) { null }
                ?.label == text(R.string.workout_detail_edit_set_action)
        }
        await(hasScrollToIndexAction())
        ui.waitUntil(20_000) { runCatching { ui.onNode(hasScrollToIndexAction()).performScrollToNode(set) }.isSuccess }
        ui.onNode(set).performClick()
        await(hasTestTag(REPS))
        ui.onNode(hasTestTag(REPS)).performTextReplacement("11")
        ui.onNode(hasTestTag(TOP)).performTextReplacement("33")

        restoration.emulateSavedInstanceStateRestore()

        await(hasTestTag(REPS))
        ui.onNode(hasTestTag(REPS)).assertTextContains("11")
        ui.onNode(hasTestTag(TOP)).assertTextContains("33")
    }

    private companion object {
        const val NOTE = "Schulter zwickt"
        const val REPS = "history_edit_reps"
        val TOP = loadPartFieldTag(LoadPosition.TOP)
    }
}
