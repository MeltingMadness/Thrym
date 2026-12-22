package com.thrym.app.presentation.workout

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.workout.R as WorkoutR
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Search, ticks and the form of a new exercise survive a rotation while the picker stays open. */
@RunWith(AndroidJUnit4::class)
class ExercisePickerRestoreTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun count(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun await(matcher: SemanticsMatcher) {
        try { ui.waitUntil(20_000) { count(matcher) > 0 } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${matcher.description}: ${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    @Before fun twoExercises() = runBlocking<Unit> {
        GlobalContext.get().get<ThrymDatabase>().clearAllTables()
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        listOf("Auswahl 1", "Auswahl 2").forEach {
            exercises.addCustomExercise(Exercise(name = it, primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL))
        }
    }

    @Test fun searchAndTicksComeBack() {
        val added = mutableListOf<String>()
        val tester = StateRestorationTester(ui)
        tester.setContent {
            ThrymTheme {
                ExercisePickerSheet(onDismiss = {}, onExerciseSelected = {}, onExercisesSelected = { picked -> added += picked.map { it.name } })
            }
        }
        await(hasSetTextAction())
        ui.onNode(hasSetTextAction()).performTextInput("Auswahl")
        // On a small screen the keyboard leaves no room for the hits.
        Espresso.closeSoftKeyboard()
        listOf("Auswahl 2", "Auswahl 1").forEach {
            // The card takes the tap, the name inside it is a node of its own.
            val row = hasClickAction() and hasAnyDescendant(hasText(it))
            await(row)
            ui.onNode(row).performClick()
        }

        tester.emulateSavedInstanceStateRestore()

        await(hasSetTextAction() and hasText("Auswahl"))
        val add = hasText(ui.activity.resources.getQuantityString(WorkoutR.plurals.workout_picker_add_selected, 2, 2)) and isEnabled()
        await(add)
        ui.onNode(add).performClick()
        ui.runOnIdle { assertEquals(listOf("Auswahl 2", "Auswahl 1"), added) }
    }

    @Test fun formOfANewExerciseComesBack() {
        val tester = StateRestorationTester(ui)
        tester.setContent {
            ThrymTheme { ExercisePickerSheet(onDismiss = {}, onExerciseSelected = {}, allowCreateCustomExercise = true) }
        }
        await(hasSetTextAction())
        ui.onNode(hasSetTextAction()).performTextInput("Pallof Press")
        // On a small screen the keyboard leaves no room for the hits.
        Espresso.closeSoftKeyboard()
        // The form takes the name from the search, so the name stands in both fields.
        val create = hasText(ui.activity.getString(R.string.exercise_create_from_search, "Pallof Press")) and hasClickAction()
        await(create)
        ui.onNode(create).performClick()
        val name = hasSetTextAction() and hasText("Pallof Press")
        ui.waitUntil(20_000) { count(name) == 2 }

        tester.emulateSavedInstanceStateRestore()

        ui.waitUntil(20_000) { count(name) == 2 }
    }
}
