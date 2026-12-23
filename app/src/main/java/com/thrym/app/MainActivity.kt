package com.thrym.app

import android.content.Intent
import android.content.res.Configuration
import androidx.navigation.NavHostController
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreen
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreenIntents
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.thrym.app.crash.CrashReportPrompt
import com.thrym.app.domain.model.AppPreferences
import com.thrym.app.domain.model.ThemeMode
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ReminderScheduler
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.navigation.BottomNavBar
import com.thrym.app.presentation.navigation.ThrymNavHost
import com.thrym.app.presentation.navigation.Screen
import com.thrym.app.presentation.onboarding.OnboardingGate
import com.thrym.app.presentation.settings.DamagedDataDialog
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import com.thrym.app.presentation.theme.ThrymTheme
import org.koin.compose.koinInject
import com.thrym.app.domain.model.AppearanceStyle
import com.thrym.app.presentation.theme.LiquidGlassHost
import androidx.compose.runtime.Composable

class MainActivity : ComponentActivity() {

    // Keeps the splash screen visible until the theme preferences are loaded,
    // avoiding a white flash between the dark splash theme and the dark Compose UI.
    private val splashKeepOnScreen = mutableStateOf(true)

    // Read by the system bar style on every configuration change that does not recreate the
    // activity (activity 1.13 re-applies edge-to-edge then), so it has to follow the current theme.
    private var systemBarsDark = true

    /** Set by the rest timer notification's tap; handled once the navigation graph exists. */
    private val openWorkoutRequest = mutableStateOf<OpenWorkoutRequest?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openWorkoutRequest.value = OpenWorkoutRequest.from(intent)
    }

    override fun onResume() {
        super.onResume()
        // Back in the app, maybe from the system settings or the permission question: the rest on
        // the lock screen shows anew with the current permissions, switch and exact alarms.
        lifecycleScope.launch {
            val active = runCatching { lockScreenWorkouts.getActiveSession() }
                .onFailure { e -> if (e is CancellationException) throw e }
                .getOrElse { return@launch }
            lockScreenRest.reconcile(active?.id)
        }
    }

    private val lockScreenRest: RestTimerLockScreen by inject()
    private val lockScreenWorkouts: WorkoutRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { splashKeepOnScreen.value }
        super.onCreate(savedInstanceState)
        // Not again after a configuration change: the workout is already open then.
        if (savedInstanceState == null) openWorkoutRequest.value = OpenWorkoutRequest.from(intent)

        val systemInDarkMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        // Preferences load asynchronously; until then the app-default theme mode (DARK) applies,
        // so the launch theme is dark regardless of the system setting.
        val launchThemeMode = ThemeMode.DARK
        systemBarsDark = when (launchThemeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> systemInDarkMode
        }
        val transparentScrim = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(transparentScrim, transparentScrim) { systemBarsDark },
            navigationBarStyle = SystemBarStyle.auto(transparentScrim, transparentScrim) { systemBarsDark }
        )
        setContent {
            val preferencesRepository: AppPreferencesRepository = koinInject()
            val reminderScheduler: ReminderScheduler = koinInject()
            val workoutRepository: WorkoutRepository = koinInject()
            val workoutRunning by remember(workoutRepository) {
                workoutRepository.observeActiveSession().map { it != null }
            }.collectAsStateWithLifecycle(initialValue = false)
            val preferencesState by preferencesRepository.preferences.collectAsStateWithLifecycle(
                initialValue = null
            )

            // Decided once per activity: a fresh install starts with the onboarding, everyone
            // else on the dashboard. Saved so a configuration change keeps the same graph.
            val onboardingGate: OnboardingGate = koinInject()
            var startDestination by rememberSaveable { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                if (startDestination == null) {
                    val showOnboarding = try {
                        onboardingGate.shouldShow()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.w("MainActivity", "Onboarding-Status nicht lesbar: ${e.message}", e)
                        false
                    }
                    startDestination = if (showOnboarding) Screen.Onboarding.route else Screen.Dashboard.route
                }
            }

            splashKeepOnScreen.value = preferencesState == null || startDestination == null

            val preferences = preferencesState ?: return@setContent
            val resolvedStartDestination = startDestination ?: return@setContent

            val isDarkTheme = when (preferences.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            ThrymTheme(
                themeMode = preferences.themeMode,
                themeScheme = preferences.themeScheme,
                useDynamicColor = preferences.useDynamicColor,
                reducedMotion = preferences.reducedMotion,
                appearanceStyle = preferences.appearanceStyle
            ) {
                LaunchedEffect(isDarkTheme) {
                    systemBarsDark = isDarkTheme
                    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                    insetsController.isAppearanceLightStatusBars = !isDarkTheme
                    insetsController.isAppearanceLightNavigationBars = !isDarkTheme
                }

                // While a workout runs the screen stays on in the whole app, also on other tabs
                // and in the full-screen pause; afterwards it may sleep again.
                val keepScreenOn = preferences.keepScreenOnDuringWorkout && workoutRunning
                LaunchedEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(preferences.reminderConfig) {
                    reminderScheduler.sync(preferences.reminderConfig)
                }

                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route

                val showBottomBar = currentRoute in listOf(
                    Screen.Dashboard.route,
                    Screen.WorkoutHistory.route,
                    Screen.ExerciseLibrary.route,
                    Screen.TrainingPlanList.route
                )
                val appShell: @Composable () -> Unit = {
                    androidx.compose.material3.Scaffold(
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        bottomBar = {
                            if (showBottomBar) {
                                BottomNavBar(navController)
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                        ) {
                            ThrymNavHost(navController, startDestination = resolvedStartDestination)
                            // A tap on the rest timer notification opens its running workout.
                            val openRequest = openWorkoutRequest.value
                            LaunchedEffect(openRequest) {
                                if (openRequest == null) return@LaunchedEffect
                                openWorkoutRequest.value = null
                                val active = runCatching { workoutRepository.getActiveSession() }.getOrNull()
                                if (active?.id == openRequest.sessionId) {
                                    navController.openRunningWorkout(openRequest)
                                }
                            }
                        }
                    }
                }
                CrashReportPrompt((application as ThrymApplication).crashReports) {
                    // An unreadable database must not hide the report of the crash it caused.
                    runCatching { workoutRepository.getActiveSession() }.getOrNull() != null
                }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    if (preferences.appearanceStyle == AppearanceStyle.LIQUID_GLASS) {
                        LiquidGlassHost(modifier = Modifier.fillMaxSize()) { appShell() }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                                            MaterialTheme.colorScheme.background,
                                            MaterialTheme.colorScheme.background
                                        )
                                    )
                                )
                        ) { appShell() }
                    }
                }
                DamagedDataDialog()
            }
        }
    }
}

/** The running workout the rest timer notification asks to open. */
private data class OpenWorkoutRequest(val sessionId: Long, val planId: Long, val metaPlanId: Long) {
    companion object {
        fun from(intent: Intent?): OpenWorkoutRequest? {
            val sessionId = intent?.getLongExtra(RestTimerLockScreenIntents.EXTRA_OPEN_SESSION_ID, 0L) ?: 0L
            if (sessionId <= 0L) return null
            return OpenWorkoutRequest(
                sessionId = sessionId,
                planId = intent?.getLongExtra(RestTimerLockScreenIntents.EXTRA_OPEN_PLAN_ID, 0L) ?: 0L,
                metaPlanId = intent?.getLongExtra(RestTimerLockScreenIntents.EXTRA_OPEN_META_PLAN_ID, 0L) ?: 0L
            )
        }
    }
}

/** Shows the workout of [request]: back to it if it is on the back stack, otherwise opens it. */
private fun NavHostController.openRunningWorkout(request: OpenWorkoutRequest) {
    fun showsRequest() = currentBackStackEntry?.let { entry ->
        entry.destination.route == Screen.ActiveWorkout.route &&
            entry.arguments?.getLong("sessionId") == request.sessionId
    } == true
    if (showsRequest()) return
    if (popBackStack(Screen.ActiveWorkout.route, inclusive = false) && showsRequest()) return
    navigate(Screen.ActiveWorkout.createRoute(request.sessionId, request.planId, request.metaPlanId)) {
        launchSingleTop = true
    }
}
