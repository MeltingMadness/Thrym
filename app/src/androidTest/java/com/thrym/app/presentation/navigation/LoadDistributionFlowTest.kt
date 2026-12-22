package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.local.entity.ExerciseEntity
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
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.common.LOAD_DISTRIBUTION_SWITCH_TAG
import com.thrym.app.presentation.common.LOAD_PARTS_TOTAL_TAG
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.app.presentation.common.ResourcesUiStrings
import com.thrym.app.presentation.common.loadDistributionContentDescription
import com.thrym.app.presentation.common.loadDistributionTotalText
import com.thrym.app.presentation.common.loadPartFieldTag
import com.thrym.app.presentation.workout.SET_WEIGHT_INPUT_TAG
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPosition
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.time.LocalDateTime

/**
 * Logging sets of an exercise with load distribution ("Lastverteilung"): the set input shows the
 * three fields top · middle · bottom load instead of one weight field, with their total under
 * them and without the plate calculator. A logged set stores the parts and their sum, the set
 * list shows them, and the next set is prefilled with the parts of the last one.
 *
 * The switch itself: the exercise library turns it on and off for a built-in exercise, and with
 * the switch off the set input is back to one weight field while logged sets keep their parts.
 *
 * Texts and the expected number formats come from the resources and the app's formatters, so
 * the test runs in any device language.
 */
@RunWith(AndroidJUnit4::class)
class LoadDistributionFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val strings by lazy { ResourcesUiStrings(ui.activity.resources) }
    private val locale get() = ui.activity.resources.configuration.locales[0]

    private fun text(id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun awaitEnabled(matcher: SemanticsMatcher) =
        waitOrDump { ui.onAllNodes(matcher and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    private fun awaitNode(matcher: SemanticsMatcher) =
        waitOrDump { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun waitOrDump(timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        try { ui.waitUntil(timeoutMillis) { condition() } } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    /** Isolation as in [NavigationSmokeTest]: no active session from earlier tests. */
    @Before fun clearAppDatabaseAndDataStore() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
            // On, so the test sees that the load distribution hides it.
            GlobalContext.get().get<AppPreferencesRepository>().updatePlateCalculatorEnabled(true)
        }
    }

    @Test fun setsOfAnExerciseWithLoadDistributionStoreAndShowTheirParts() {
        val plans = GlobalContext.get().get<TrainingPlanRepository>()
        val workouts = GlobalContext.get().get<WorkoutRepository>()
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val planId = runBlocking {
            val exerciseId = exercises.addCustomExercise(
                Exercise(
                    name = "Lastverteilung Presse",
                    primaryMuscleGroup = MuscleGroup.BRUST,
                    category = ExerciseCategory.MASCHINE,
                    isCustom = true,
                    loadDistribution = true
                )
            )
            plans.savePlan(
                TrainingPlan(
                    name = "Lastverteilung",
                    exercises = listOf(
                        PlanExercise(exerciseId = exerciseId, orderIndex = 0, targetSets = 2, targetReps = 10, targetWeightKg = 50.0)
                    )
                )
            )
        }
        val sessionId = runBlocking { workouts.startWorkout("Lastverteilung", planId) }
        ui.setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }

        // Without an earlier set the plan target (a total) goes into "mid".
        awaitNode(hasTestTag(loadPartFieldTag(LoadPosition.MID)))
        val planPrefill = LoadPartsInput.fromParts(LoadParts.allInMid(50.0), UnitSystem.METRIC, locale)
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.MID)).assert(hasText(planPrefill.mid))
        LoadPosition.entries.forEach { position ->
            ui.onNodeWithTag(loadPartFieldTag(position)).assertIsDisplayed()
        }
        // The plate calculator is on but has nothing to show on a machine with several arms. It
        // lives in the set details, so they are opened first.
        ui.onAllNodesWithText(text(R.string.workout_set_details_show)).onFirst().performScrollTo().performClick()
        awaitNode(hasText(text(R.string.workout_set_details_hide)))
        val platePrefix = text(R.string.workout_barbell_loading_side, "").substringBefore("(").trim()
        assertEquals(0, ui.onAllNodesWithText(platePrefix, substring = true, ignoreCase = true).fetchSemanticsNodes().size)

        val first = LoadParts(20.0, 20.0, 10.0)
        val firstInput = LoadPartsInput.fromParts(first, UnitSystem.METRIC, locale)
        LoadPosition.entries.forEach { position ->
            ui.onNodeWithTag(loadPartFieldTag(position)).performTextReplacement(firstInput[position])
        }
        ui.onNodeWithTag(LOAD_PARTS_TOTAL_TAG)
            .assert(hasText(strings.loadDistributionTotalText(50.0, UnitSystem.METRIC)))

        val logFirst = hasText(text(R.string.workout_log_set_button_short, 1), substring = true)
        awaitEnabled(logFirst)
        ui.onAllNodes(logFirst and isEnabled()).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 1 } }
        runBlocking {
            val set = workouts.getSetsForSessionList(sessionId).single()
            assertEquals(50.0, set.weightKg, 0.001)
            assertEquals(first, set.loadParts)
        }

        // The logged set names the three positions for TalkBack.
        awaitNode(hasContentDescription(strings.loadDistributionContentDescription(first, UnitSystem.METRIC), substring = true))

        // The second set starts with the parts of the first one.
        val logSecond = hasText(text(R.string.workout_log_set_button_short, 2), substring = true)
        awaitEnabled(logSecond)
        LoadPosition.entries.forEach { position ->
            ui.onNodeWithTag(loadPartFieldTag(position)).assert(hasText(firstInput[position]))
        }
        val second = LoadParts(25.0, 20.0, 10.0)
        val secondInput = LoadPartsInput.fromParts(second, UnitSystem.METRIC, locale)
        ui.onNodeWithTag(loadPartFieldTag(LoadPosition.TOP)).performTextReplacement(secondInput.top)
        ui.onAllNodes(logSecond and isEnabled()).onFirst().performScrollTo().performClick()
        waitOrDump { runBlocking { workouts.getSetsForSessionList(sessionId).size == 2 } }
        runBlocking {
            val set = workouts.getSetsForSessionList(sessionId).maxBy { it.setNumber }
            assertEquals(55.0, set.weightKg, 0.001)
            assertEquals(second, set.loadParts)
        }
    }

    /** The input card of an exercise without a plan stays the same one from set to set. */
    @Test fun withoutAPlanEverySetStartsWithThePartsOfTheLastWorkout() {
        val workouts = GlobalContext.get().get<WorkoutRepository>()
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val lastTime = LoadParts(20.0, 20.0, 10.0)
        val sessionId = runBlocking {
            val exerciseId = exercises.addCustomExercise(
                Exercise(
                    name = "Lastverteilung frei",
                    primaryMuscleGroup = MuscleGroup.BRUST,
                    category = ExerciseCategory.MASCHINE,
                    isCustom = true,
                    loadDistribution = true
                )
            )
            fun set(session: Long, number: Int, parts: LoadParts) =
                WorkoutSet(sessionId = session, exerciseId = exerciseId, setNumber = number, reps = 8, weightKg = 0.0)
                    .withLoadPartsAndTotal(parts)
            val earlier = workouts.startWorkout("Vorher", null)
            (1..3).forEach { workouts.addSet(set(earlier, it, lastTime)) }
            workouts.finishWorkout(earlier)
            // The exercise shows up in the free workout through its first set.
            workouts.startWorkout("Frei", null).also { workouts.addSet(set(it, 1, lastTime)) }
        }
        ui.setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId))
            }
        }

        val prefill = LoadPartsInput.fromParts(lastTime, UnitSystem.METRIC, locale)
        val logSecond = hasText(text(R.string.workout_log_set_button_short, 2), substring = true)
        awaitEnabled(logSecond)
        val heavier = LoadPartsInput.fromParts(LoadParts(25.0, 25.0, 10.0), UnitSystem.METRIC, locale)
        LoadPosition.entries.forEach { position ->
            ui.onNodeWithTag(loadPartFieldTag(position)).performTextReplacement(heavier[position])
        }
        ui.onAllNodes(logSecond and isEnabled()).onFirst().performScrollTo().performClick()

        awaitEnabled(hasText(text(R.string.workout_log_set_button_short, 3), substring = true))
        LoadPosition.entries.forEach { position ->
            ui.onNodeWithTag(loadPartFieldTag(position)).assert(hasText(prefill[position]))
        }
    }

    @Test fun theLibrarySwitchesTheDistributionOnAndOffForABuiltInExercise() {
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val exerciseId = runBlocking {
            GlobalContext.get().get<ThrymDatabase>().exerciseDao().insert(
                ExerciseEntity(
                    name = "Brustpresse (Maschine)",
                    primaryMuscleGroup = MuscleGroup.BRUST.name,
                    secondaryMuscleGroups = "",
                    category = ExerciseCategory.MASCHINE.name,
                    isCustom = false
                )
            )
        }
        val before = runBlocking { requireNotNull(exercises.getExerciseById(exerciseId)) }
        ui.setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ExerciseLibrary.route)
            }
        }

        val edit = hasContentDescription(text(R.string.exercises_edit_cd))
        val save = hasText(text(R.string.exercises_save_cd))
        listOf(true, false).forEach { enabled ->
            awaitEnabled(edit)
            ui.onAllNodes(edit).onFirst().performClick()
            awaitNode(hasTestTag(LOAD_DISTRIBUTION_SWITCH_TAG))
            val switch = ui.onNodeWithTag(LOAD_DISTRIBUTION_SWITCH_TAG)
            if (enabled) switch.assertIsOff() else switch.assertIsOn()
            switch.performClick()
            if (enabled) switch.assertIsOn() else switch.assertIsOff()
            awaitEnabled(save)
            ui.onAllNodes(save and isEnabled()).onFirst().performClick()
            waitOrDump { runBlocking { exercises.getExerciseById(exerciseId)?.loadDistribution == enabled } }
            waitOrDump { ui.onAllNodes(hasTestTag(LOAD_DISTRIBUTION_SWITCH_TAG)).fetchSemanticsNodes().isEmpty() }
        }
        // Only the switch was saved: the built-in is unchanged otherwise.
        runBlocking { assertEquals(before, exercises.getExerciseById(exerciseId)) }
    }

    @Test fun withTheSwitchOffTheSetInputHasOneWeightFieldAndLoggedSetsKeepTheirParts() {
        val plans = GlobalContext.get().get<TrainingPlanRepository>()
        val workouts = GlobalContext.get().get<WorkoutRepository>()
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val parts = LoadParts(20.0, 20.0, 10.0)
        val (planId, sessionId) = runBlocking {
            val exerciseId = exercises.addCustomExercise(
                Exercise(
                    name = "Lastverteilung aus",
                    primaryMuscleGroup = MuscleGroup.BRUST,
                    category = ExerciseCategory.MASCHINE,
                    isCustom = true,
                    loadDistribution = true
                )
            )
            val planId = plans.savePlan(
                TrainingPlan(
                    name = "Lastverteilung aus",
                    exercises = listOf(
                        PlanExercise(exerciseId = exerciseId, orderIndex = 0, targetSets = 2, targetReps = 10, targetWeightKg = 50.0)
                    )
                )
            )
            val sessionId = workouts.startWorkout("Lastverteilung aus", planId)
            val target = GlobalContext.get().get<ProgressionRepository>().observeTargetsForSession(sessionId).first().single()
            workouts.addSet(
                WorkoutSet(
                    sessionId = sessionId,
                    exerciseId = exerciseId,
                    setNumber = 1,
                    reps = 10,
                    weightKg = 0.0,
                    completedAt = LocalDateTime.now(),
                    planTargetSnapshotId = target.id
                ).withLoadPartsAndTotal(parts)
            )
            // Switched off after the first set: the stored parts must stay.
            exercises.setLoadDistribution(exerciseId, false)
            planId to sessionId
        }
        ui.setContent {
            ThrymTheme {
                ThrymNavHost(navController = rememberNavController(), startDestination = Screen.ActiveWorkout.createRoute(sessionId, planId))
            }
        }

        awaitNode(hasTestTag(SET_WEIGHT_INPUT_TAG))
        LoadPosition.entries.forEach { position ->
            assertEquals(0, ui.onAllNodes(hasTestTag(loadPartFieldTag(position))).fetchSemanticsNodes().size)
        }
        assertEquals(0, ui.onAllNodes(hasTestTag(LOAD_PARTS_TOTAL_TAG)).fetchSemanticsNodes().size)
        // The logged set still shows and speaks its distribution.
        awaitNode(hasContentDescription(strings.loadDistributionContentDescription(parts, UnitSystem.METRIC), substring = true))
        runBlocking {
            val set = workouts.getSetsForSessionList(sessionId).single()
            assertEquals(parts, set.loadParts)
            assertFalse(requireNotNull(exercises.getExerciseById(set.exerciseId)).loadDistribution)
        }
    }
}
