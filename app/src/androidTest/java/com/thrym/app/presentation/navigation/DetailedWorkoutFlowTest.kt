package com.thrym.app.presentation.navigation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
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

    private val workouts by lazy { GlobalContext.get().get<WorkoutRepository>() }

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
