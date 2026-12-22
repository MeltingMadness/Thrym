package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutLoggingStyle
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.cardio.CardioSummary
import com.thrym.app.presentation.cardio.cardioFigures
import com.thrym.app.presentation.cardio.cardioLine
import com.thrym.app.presentation.cardio.cardioResult
import com.thrym.app.presentation.cardio.spokenCardioTime
import com.thrym.app.presentation.common.ResourcesUiStrings
import com.thrym.app.presentation.common.exerciseName
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioDistanceUnit
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import com.thrym.feature.workout.R as WorkoutR

/**
 * Cardio from the plan to the history: blocks are logged without weight and reps, in the detailed
 * and in the simple view, can be corrected, deleted and brought back, and a workout of cardio
 * only ends with its time and distance instead of "0 kg".
 */
@RunWith(AndroidJUnit4::class)
class CardioWorkoutFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val koin get() = GlobalContext.get()
    private val workouts by lazy { koin.get<WorkoutRepository>() }
    private val exercises by lazy { koin.get<ExerciseRepository>() }
    private val preferences by lazy { koin.get<AppPreferencesRepository>() }
    private lateinit var navController: NavHostController

    private val intervals = CardioBlock(rounds = 8, workSeconds = 60, restSeconds = 60)
    private val halfHour = CardioBlock(durationSeconds = 1800)

    private val strings by lazy { ResourcesUiStrings(ui.activity.resources) }
    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun await(matcher: SemanticsMatcher) = waitOrDump { exists(matcher) }
    private fun storedSets(sessionId: Long) = runBlocking { workouts.getSetsForSessionList(sessionId).sortedBy { it.id } }
    private fun field(tag: String) = hasTestTag(tag)
    private fun input(tag: String) = hasSetTextAction() and hasAnyAncestor(hasTestTag(tag))
    private fun waitOrDump(condition: () -> Boolean) {
        try { ui.waitUntil(20_000) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }
    /** The list on screen: on a small display most of it is not composed yet. */
    private fun scrollTo(matcher: SemanticsMatcher) {
        await(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        ui.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(matcher)
    }
    /** What the app writes for [block], in the language of the device. */
    private fun result(exercise: String, block: CardioBlock) =
        strings.cardioResult(block, CardioProfile.forExercise(exercise), UnitSystem.METRIC)
    private fun summary(vararg blocks: CardioBlock) = CardioSummary(CardioFigures.total(blocks.toList()), CardioDistanceUnit.KILOMETERS, isOnlyCardio = true)

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun startClean() {
        runBlocking {
            koin.get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
            preferences.updateUnitSystem(UnitSystem.METRIC)
        }
    }

    /** Clearing the tables took the built-in exercises along, see [startClean]. */
    private fun builtIn(name: String): Long = runBlocking {
        exercises.getAllExercises().first().firstOrNull { it.name == name }?.id ?: run {
            koin.get<ThrymDatabase>().exerciseDao().insertAll(ExerciseSeedData.getAll().filter { it.name == name })
            exercises.getAllExercises().first().first { it.name == name }.id
        }
    }

    private fun cardio(id: Long, index: Int, block: CardioBlock?, count: Int = 1) = PlanExercise(
        exerciseId = id, orderIndex = index, targetSets = count, targetReps = 1, targetWeightKg = 0.0,
        setTargets = CardioPlan.setTargets(CardioPlanTarget(count, block))
    )

    private fun start(vararg planned: PlanExercise): Long {
        val plans = koin.get<TrainingPlanRepository>()
        val planId = runBlocking { plans.savePlan(TrainingPlan(name = "Ausdauer", exercises = planned.toList())) }
        val sessionId = runBlocking { workouts.startWorkout("Ausdauer", planId) }
        ui.setContent {
            ThrymTheme {
                navController = rememberNavController()
                ThrymNavHost(navController, startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }
        return sessionId
    }

    private fun finish(sessionId: Long) {
        scrollTo(hasTestTag("workout_finish_card_button"))
        ui.onNode(hasTestTag("workout_finish_card_button")).performClick()
        await(hasText(text(WorkoutR.string.workout_finish_all_done)))
        val confirm = hasText(text(R.string.workout_finish_confirm)) and !hasTestTag("workout_finish_card_button") and isEnabled()
        await(confirm)
        ui.onAllNodes(confirm).onFirst().performClick()
        await(hasText(text(R.string.workout_summary_open_details)))
        assertNotNull(runBlocking { workouts.getSessionById(sessionId) }?.endTime)
    }

    @Test fun strengthIntervalsAndARunFromThePlanToTheHistory() {
        runBlocking { preferences.updateIntensitySystem(IntensitySystem.RPE) }
        val press = builtIn("Bankdrücken (Langhantel)")
        val rowing = builtIn(ROWING)
        val jogging = builtIn(JOGGING)
        val sessionId = start(
            PlanExercise(exerciseId = press, orderIndex = 0, targetSets = 1, targetReps = 5, targetWeightKg = 60.0),
            cardio(rowing, 1, intervals),
            cardio(jogging, 2, halfHour)
        )

        val logSet = hasText(text(R.string.workout_log_set_button_short, 1), substring = true) and isEnabled()
        await(logSet)
        ui.onAllNodes(logSet).onFirst().performScrollTo().performClick()
        waitOrDump { storedSets(sessionId).size == 1 }

        // The plan fills in the intervals, so they are logged with one tap, and only once.
        openAndAwait(ROWING, input("cardio_rounds") and hasText("8"))
        ui.onNode(field("cardio_log")).performScrollTo()
        ui.onNode(field("cardio_log")).performTouchInput { doubleClick() }
        waitOrDump { storedSets(sessionId).size == 2 }

        openAndAwait(JOGGING, input("cardio_time") and hasText("30:00"))
        ui.onNode(input("cardio_distance")).performScrollTo().performTextReplacement("5")
        chooseRpe("7")
        ui.onNode(field("cardio_log")).performScrollTo().performClick()
        waitOrDump { storedSets(sessionId).size == 3 }
        val (_, row, run) = storedSets(sessionId)
        assertEquals(intervals, row.cardio)
        assertEquals(halfHour.copy(distanceMeters = 5000.0), run.cardio)
        assertEquals(7.0, run.rpe!!, 0.0)
        assertTrue(listOf(row, run).all { it.reps == 0 && it.weightKg == 0.0 })

        finish(sessionId)
        val line = result(JOGGING, run.cardio!!)
        ui.onNode(hasContentDescription(line.description, substring = true)).performScrollTo()

        ui.runOnUiThread { navController.navigate(Screen.WorkoutHistory.route) }
        val sums = strings.cardioLine(summary(row.cardio!!, run.cardio!!))
        // On a small screen the list starts below the filters.
        waitOrDump { runCatching { scrollTo(hasContentDescription(sums.description, substring = true)) }.isSuccess }

        ui.runOnUiThread { navController.navigate(Screen.WorkoutDetail.createRoute(sessionId)) }
        waitOrDump { runCatching { scrollTo(hasContentDescription(line.description, substring = true)) }.isSuccess }
        ui.onNode(hasContentDescription(line.description, substring = true)).performClick()
        await(input("cardio_time") and hasText("30:00"))
        ui.onNode(input("cardio_time")).performTextReplacement("31:30")
        ui.onNode(field("cardio_save")).performClick()
        waitOrDump { storedSets(sessionId)[2].cardio == CardioBlock(durationSeconds = 1890, distanceMeters = 5000.0) }
        assertEquals(7.0, storedSets(sessionId)[2].rpe!!, 0.0)
    }

    @Test fun cardioOnlyInTheSimpleView() {
        runBlocking { preferences.updateWorkoutLoggingStyle(WorkoutLoggingStyle.SIMPLE) }
        val jogging = builtIn(JOGGING)
        val sessionId = start(cardio(jogging, 0, block = null, count = 2))

        // Without a target and a last time the button leads to the first field.
        await(field("cardio_log") and isEnabled())
        ui.onNode(field("cardio_log")).performScrollTo().performClick()
        ui.onNode(input("cardio_time")).assertIsFocused()
        assertEquals(emptyList<WorkoutSet>(), storedSets(sessionId))

        ui.onNode(input("cardio_time")).performTextReplacement("20")
        ui.onNode(input("cardio_distance")).performTextReplacement("3")
        Espresso.closeSoftKeyboard()
        ui.onNode(field("cardio_log")).performScrollTo().performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        val first = CardioBlock(durationSeconds = 1200, distanceMeters = 3000.0)
        assertEquals(first, storedSets(sessionId).single().cardio)

        // The second block starts with the time of the first; its distance is only a hint.
        await(hasContentDescription(text(R.string.cardio_block_log_cd, 2, result(JOGGING, CardioBlock(durationSeconds = 1200)).description)))
        Thread.sleep(600)
        ui.onNode(field("cardio_log")).performScrollTo().performClick()
        waitOrDump { storedSets(sessionId).size == 2 }
        assertEquals(CardioBlock(durationSeconds = 1200), storedSets(sessionId)[1].cardio)

        // Correct the first one, then delete it and bring it back.
        openLogged(1)
        ui.onAllNodes(input("cardio_time")).onFirst().performTextReplacement("25")
        // The keyboard would still move the list under the tap.
        Espresso.closeSoftKeyboard()
        ui.waitForIdle()
        ui.onNode(field("cardio_save")).performScrollTo().performClick()
        val corrected = first.copy(durationSeconds = 1500)
        waitOrDump { storedSets(sessionId)[0].cardio == corrected }
        waitOrDump { !exists(field("cardio_save")) }
        openLogged(1)
        ui.onNode(hasText(text(R.string.cardio_block_delete))).performScrollTo().performClick()
        await(hasText(text(R.string.cardio_block_deleted, 1)))
        assertEquals(1, storedSets(sessionId).size)
        ui.onNode(hasText(text(R.string.common_undo))).performClick()
        waitOrDump { storedSets(sessionId).any { it.cardio == corrected } }
        assertNull(storedSets(sessionId).first().rpe)

        finish(sessionId)
        // 25 and 20 minutes, 3 km, and nowhere a volume.
        strings.cardioFigures(summary(corrected, CardioBlock(durationSeconds = 1200))).forEach {
            await(hasContentDescription(it.value.description, substring = true))
        }
        assertTrue(!exists(hasText(text(R.string.workout_summary_volume), ignoreCase = true)))
    }

    @Test fun fieldsReplaceTheirValueAndLeadToTheNextOne() {
        val jogging = builtIn(JOGGING)
        val sessionId = start(cardio(jogging, 0, intervals))
        await(input("cardio_rounds") and hasText("8"))
        val volume = WeightFormatting.formatVolume(0.0, UnitSystem.METRIC)
        assertTrue(!exists(hasText(volume, substring = true)))

        ui.onNode(input("cardio_rounds")).performScrollTo().performClick()
        listOf("cardio_rounds" to "6", "cardio_work" to "45", "cardio_rest" to "15").forEach { (tag, typed) ->
            waitOrDump { exists(input(tag) and isFocused()) }
            ui.waitForIdle()
            ui.onNode(input(tag)).performTextInput(typed)
            ui.onNode(input(tag) and hasText(typed)).performImeAction()
        }
        waitOrDump { exists(input("cardio_distance") and isFocused()) }
        ui.onNode(input("cardio_distance")).performTextInput("2")
        // Written out, and spoken in words.
        val spoken = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, strings.spokenCardioTime(45))
        ui.onNode(input("cardio_work") and hasText("0:45") and spoken).assertExists()

        Espresso.closeSoftKeyboard()
        ui.onNode(field("cardio_log")).performScrollTo().performClick()
        waitOrDump { storedSets(sessionId).size == 1 }
        assertEquals(CardioBlock(distanceMeters = 2000.0, rounds = 6, workSeconds = 45, restSeconds = 15), storedSets(sessionId).single().cardio)
        // Fewer rounds than planned: done, but no target reached.
        await(hasText(text(R.string.workout_exercise_done), substring = true))
        assertTrue(!exists(hasText(text(R.string.workout_target_completed), substring = true)))
    }

    private fun openAndAwait(storedName: String, shown: SemanticsMatcher) {
        val exercise = strings.exerciseName(storedName)
        scrollTo(hasText(exercise))
        if (!exists(shown)) ui.onAllNodes(hasText(exercise)).onFirst().performClick()
        await(shown)
    }

    private fun openLogged(number: Int) {
        // A logged block takes taps a moment later, see LogTapGuard.
        Thread.sleep(600)
        // With all blocks done the simple view closes the exercise.
        openAndAwait(JOGGING, field("cardio_logged_$number"))
        ui.onNode(field("cardio_logged_$number")).performScrollTo().performClick()
        await(field("cardio_save"))
    }

    private fun chooseRpe(value: String) {
        // The keyboard of the distance would still move the list under the tap.
        Espresso.closeSoftKeyboard()
        ui.waitForIdle()
        ui.onNode(field("cardio_rpe")).performScrollTo().performClick()
        await(hasText(value))
        ui.onAllNodes(hasText(value)).onLast().performClick()
    }

    private companion object {
        // The stored names of the built-in exercises decide between pace and /500 m.
        const val ROWING = "Rudergerät"
        const val JOGGING = "Joggen"
    }
}
