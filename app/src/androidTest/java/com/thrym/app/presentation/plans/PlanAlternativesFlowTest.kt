package com.thrym.app.presentation.plans

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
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
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.presentation.navigation.Screen
import com.thrym.app.presentation.navigation.ThrymNavHost
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import com.thrym.feature.workout.R as WorkoutR
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Alternatives of a plan exercise in the plan editor: add through the picker, remove, save. */
@RunWith(AndroidJUnit4::class)
class PlanAlternativesFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans get() = GlobalContext.get().get<TrainingPlanRepository>()
    private val exercises get() = GlobalContext.get().get<ExerciseRepository>()

    private fun text(@StringRes id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun quantityText(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        ui.activity.resources.getQuantityString(id, quantity, *args)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun await(matcher: SemanticsMatcher) = waitOrDump { exists(matcher) }
    private fun waitOrDump(condition: () -> Boolean) {
        try { ui.waitUntil(20_000) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    /**
     * Scrolls a list until [matcher] is composed; on a small display not all of it fits. [list]
     * picks the list, e.g. the one in the picker sheet while the editor list lies behind it.
     */
    private fun scrollTo(matcher: SemanticsMatcher, list: SemanticsMatcher = hasScrollToIndexAction()) =
        waitOrDump { runCatching { ui.onNode(list).performScrollToNode(matcher) }.isSuccess && exists(matcher) }

    /** Taps [matcher] once enabled; inside a list it first scrolls it into view, like a user would. */
    private fun tap(matcher: SemanticsMatcher) {
        val target = matcher and isEnabled()
        await(target)
        if (exists(target and hasAnyAncestor(hasScrollAction()))) ui.onNode(target).performScrollTo()
        ui.onNode(target).performClick()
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

    private fun addExercise(name: String, category: ExerciseCategory): Long = runBlocking {
        exercises.addCustomExercise(Exercise(name = name, primaryMuscleGroup = MuscleGroup.BRUST, category = category))
    }

    @Test
    fun editor_addsAndRemovesAlternatives_andSavesThem() {
        val main = addExercise(MAIN, ExerciseCategory.LANGHANTEL)
        val dumbbell = addExercise(DUMBBELL, ExerciseCategory.KURZHANTEL)
        val archived = addExercise(ARCHIVED, ExerciseCategory.MASCHINE)
        addExercise(CARDIO, ExerciseCategory.CARDIO)
        val planId = runBlocking {
            plans.savePlan(
                TrainingPlan(
                    name = PLAN,
                    exercises = listOf(
                        PlanExercise(
                            exerciseId = main, exerciseName = "", orderIndex = 0,
                            targetSets = 3, targetReps = 10, targetWeightKg = 0.0,
                            alternativeExerciseIds = listOf(archived)
                        )
                    )
                )
            ).also {
                // Archived, not deleted: it is the alternative of the plan.
                exercises.deleteCustomExercise(archived)
            }
        }

        show(Screen.TrainingPlanList.route)
        tap(hasText(PLAN) and hasClickAction())
        await(hasContentDescription(text(R.string.plan_editor_save_cd)))

        scrollTo(hasTestTag("plan_alternatives_add_0"))
        await(hasText(text(PlansR.string.plan_alternative_archived), substring = true))

        tap(hasTestTag("plan_alternatives_add_0"))
        val search = hasSetTextAction() and hasAnyAncestor(isDialog())
        await(search)
        ui.onNode(search).performTextReplacement("Alt-")
        // With the keyboard open, a 320 × 640 dp screen leaves the result list room for the
        // "Create custom exercise" row only; the results lie below it and are not composed yet.
        Espresso.closeSoftKeyboard()
        val inPicker = { name: String -> hasText(name) and hasAnyAncestor(isDialog()) }
        scrollTo(inPicker(DUMBBELL), list = hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
        assertFalse("The exercise itself", exists(inPicker(MAIN)))
        assertFalse("Another kind", exists(inPicker(CARDIO)))
        assertFalse("Archived", exists(inPicker(ARCHIVED)))

        tap(inPicker(DUMBBELL))
        tap(hasText(quantityText(WorkoutR.plurals.workout_picker_add_selected, 1, 1)))
        waitOrDump { !exists(hasAnyAncestor(isDialog())) }

        // The chip itself removes nothing, only its ✕ does.
        val dumbbellChip = hasTestTag("plan_alternative_0_$dumbbell")
        tap(dumbbellChip)
        ui.waitForIdle()
        assertTrue("A tap on the chip keeps it", exists(dumbbellChip))
        assertTrue(exists(hasContentDescription(text(PlansR.string.plan_alternative_remove_cd, DUMBBELL))))
        assertTrue(exists(hasContentDescription(text(PlansR.string.plan_alternatives_add_cd))))

        tap(hasContentDescription(text(PlansR.string.plan_alternative_remove_cd, ARCHIVED)))
        waitOrDump { !exists(hasText(ARCHIVED, substring = true)) }

        val save = hasContentDescription(text(R.string.plan_editor_save_cd))
        tap(save)
        waitOrDump { !exists(save) }

        assertEquals(listOf(dumbbell), runBlocking { plans.getPlanById(planId) }!!.exercises.single().alternativeExerciseIds)
    }

    private companion object {
        const val PLAN = "Alternativen-Testplan"
        const val MAIN = "Alt-Hauptübung"
        const val DUMBBELL = "Alt-Kurzhantel"
        const val ARCHIVED = "Alt-Archiv"
        const val CARDIO = "Alt-Cardio"
    }
}
