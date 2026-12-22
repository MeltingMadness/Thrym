package com.thrym.app.presentation.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import com.thrym.app.presentation.common.LocalAnimatedVisibilityScope
import com.thrym.app.presentation.common.LocalSharedTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.thrym.app.presentation.dashboard.DashboardScreen
import com.thrym.app.presentation.dashboard.DashboardStatisticsScreen
import com.thrym.app.presentation.exercises.ExerciseLibraryScreen
import com.thrym.app.presentation.history.HistoryMode
import com.thrym.app.presentation.history.WorkoutDetailScreen
import com.thrym.app.presentation.history.WorkoutHistoryScreen
import com.thrym.app.presentation.onboarding.OnboardingScreen
import com.thrym.app.presentation.plans.AddedPlanTemplate
import com.thrym.app.presentation.plans.MetaPlanEditorScreen
import com.thrym.app.presentation.plans.PlanEditorScreen
import com.thrym.app.presentation.plans.PlanTemplateListScreen
import com.thrym.app.presentation.plans.PlanTemplatePreviewScreen
import com.thrym.app.presentation.plans.TrainingPlanListScreen
import com.thrym.app.presentation.progression.ProgressionReviewScreen
import com.thrym.app.presentation.settings.SettingsScreen
import com.thrym.app.presentation.statistics.ExerciseStatsScreen
import com.thrym.app.presentation.theme.thrymMotion
import com.thrym.app.presentation.workout.ActiveWorkoutScreen

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ThrymNavHost(
    navController: NavHostController,
    startDestination: String = Screen.Dashboard.route
) {
    val motion = thrymMotion

    SharedTransitionLayout {
        CompositionLocalProvider(
            LocalSharedTransitionScope provides this@SharedTransitionLayout
        ) {
            NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            if (motion.reduced) {
                fadeIn(animationSpec = snap())
            } else {
                fadeIn(animationSpec = tween(motion.normalMillis)) +
                    slideInHorizontally(
                        animationSpec = tween(motion.normalMillis),
                        initialOffsetX = { fullWidth -> fullWidth / 4 }
                    )
            }
        },
        exitTransition = {
            if (motion.reduced) {
                fadeOut(animationSpec = snap())
            } else {
                fadeOut(animationSpec = tween(motion.fastMillis))
            }
        },
        popEnterTransition = {
            if (motion.reduced) {
                fadeIn(animationSpec = snap())
            } else {
                fadeIn(animationSpec = tween(motion.normalMillis)) +
                    slideInHorizontally(
                        animationSpec = tween(motion.normalMillis),
                        initialOffsetX = { fullWidth -> -fullWidth / 4 }
                    )
            }
        },
        popExitTransition = {
            if (motion.reduced) {
                fadeOut(animationSpec = snap())
            } else {
                fadeOut(animationSpec = tween(motion.fastMillis)) +
                    slideOutHorizontally(
                        animationSpec = tween(motion.fastMillis),
                        targetOffsetX = { fullWidth -> fullWidth / 4 }
                    )
            }
        }
    ) {
        composable(Screen.Dashboard.route) {
            DashboardScreen(
                onStartWorkout = { sessionId, planId, metaPlanId ->
                    navController.navigate(
                        Screen.ActiveWorkout.createRoute(
                            sessionId = sessionId,
                            planId = planId ?: 0L,
                            metaPlanId = metaPlanId ?: 0L
                        )
                    )
                },
                onContinueWorkout = { sessionId, planId, metaPlanId ->
                    navController.navigate(
                        Screen.ActiveWorkout.createRoute(
                            sessionId = sessionId,
                            planId = planId ?: 0L,
                            metaPlanId = metaPlanId ?: 0L
                        )
                    )
                },
                onOpenSettings = {
                    navController.navigate(Screen.Settings.route)
                },
                onOpenProgressionReview = {
                    navController.navigate(Screen.ProgressionReview.createRoute(null))
                },
                onOpenStatistics = { navController.navigate(Screen.Statistics.route) },
                onOpenBackupSettings = { navController.navigate(Screen.FolderBackupSettings.route) },
                onOpenAchievements = {
                    navController.openAchievements()
                }
            )
        }

        composable(Screen.Statistics.route) {
            DashboardStatisticsScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                onFinished = {
                    navController.navigate(Screen.Dashboard.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.FolderBackupSettings.route) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                startAtFolderBackup = true
            )
        }

        composable(
            route = Screen.ActiveWorkout.route,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.LongType },
                navArgument("planId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("metaPlanId") { type = NavType.LongType; defaultValue = 0L }
            )
        ) {
            ActiveWorkoutScreen(
                onWorkoutDetails = { sessionId -> navController.navigate(Screen.WorkoutDetail.createRoute(sessionId)) },
                onPlanEditor = { planId -> navController.navigate(Screen.PlanEditor.createRoute(planId)) },
                onWorkoutFinished = {
                    navController.popBackStack(Screen.Dashboard.route, inclusive = false)
                },
                onProgressionReview = { sessionId ->
                    navController.navigate(Screen.ProgressionReview.createRoute(sessionId))
                }
            )
        }

        composable(
            route = Screen.ProgressionReview.route,
            arguments = listOf(
                navArgument("sessionId") {
                    type = NavType.LongType
                    defaultValue = 0L
                }
            )
        ) {
            ProgressionReviewScreen(
                onClose = {
                    navController.popBackStack(Screen.Dashboard.route, inclusive = false)
                }
            )
        }

        composable(Screen.ExerciseLibrary.route) {
            ExerciseLibraryScreen(
                onExerciseClick = { exerciseId ->
                    navController.navigate(Screen.ExerciseStats.createRoute(exerciseId))
                }
            )
        }

        composable(Screen.WorkoutHistory.route) { entry ->
            // Set by openAchievements(); read once by the screen and then cleared.
            val requestedMode by entry.savedStateHandle
                .getStateFlow<String?>(HISTORY_MODE_REQUEST_KEY, null)
                .collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                WorkoutHistoryScreen(
                onWorkoutClick = { sessionId ->
                    navController.navigate(Screen.WorkoutDetail.createRoute(sessionId))
                },
                requestedMode = HistoryMode.entries.firstOrNull { it.name == requestedMode },
                onModeRequestHandled = {
                    entry.savedStateHandle[HISTORY_MODE_REQUEST_KEY] = null
                }
            )
            }
        }

        composable(
            route = Screen.WorkoutDetail.route,
            arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
        ) {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                WorkoutDetailScreen(
                onBack = { navController.popBackStack() },
                onExerciseClick = { exerciseId ->
                    navController.navigate(Screen.ExerciseStats.createRoute(exerciseId))
                }
            )
            }
        }

        composable(
            route = Screen.ExerciseStats.route,
            arguments = listOf(navArgument("exerciseId") { type = NavType.LongType })
        ) {
            ExerciseStatsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.TrainingPlanList.route) { entry ->
            // Set by returnToPlans(); read once by the screen and then cleared.
            val addedTemplate by entry.savedStateHandle
                .getStateFlow<AddedPlanTemplate?>(ADDED_PLAN_TEMPLATE_KEY, null)
                .collectAsStateWithLifecycle()
            TrainingPlanListScreen(
                onCreatePlan = {
                    navController.navigate(Screen.PlanEditorNew.route)
                },
                onEditPlan = { planId ->
                    navController.navigate(Screen.PlanEditor.createRoute(planId))
                },
                onStartWorkout = { sessionId, planId, metaPlanId ->
                    navController.navigate(Screen.ActiveWorkout.createRoute(sessionId, planId, metaPlanId ?: 0L))
                },
                onCreateMetaPlan = {
                    navController.navigate(Screen.MetaPlanEditorNew.route)
                },
                onEditMetaPlan = { metaPlanId ->
                    navController.navigate(Screen.MetaPlanEditor.createRoute(metaPlanId))
                },
                onOpenProgressionReview = {
                    navController.navigate(Screen.ProgressionReview.createRoute(null))
                },
                onOpenTemplates = {
                    navController.navigate(Screen.PlanTemplateList.route) { launchSingleTop = true }
                },
                addedTemplate = addedTemplate,
                onAddedTemplateShown = { entry.savedStateHandle[ADDED_PLAN_TEMPLATE_KEY] = null }
            )
        }

        composable(Screen.PlanTemplateList.route) {
            PlanTemplateListScreen(
                onBack = { navController.popBackStack() },
                onOpenTemplate = { templateId ->
                    navController.navigate(Screen.PlanTemplatePreview.createRoute(templateId)) {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(
            route = Screen.PlanTemplatePreview.route,
            arguments = listOf(navArgument("templateId") { type = NavType.StringType })
        ) { entry ->
            PlanTemplatePreviewScreen(
                templateId = entry.arguments?.getString("templateId").orEmpty(),
                onBack = { navController.popBackStack() },
                onAdded = { navController.returnToPlans(AddedPlanTemplate(it)) }
            )
        }

        composable(Screen.PlanEditorNew.route) {
            PlanEditorScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.PlanEditor.route,
            arguments = listOf(navArgument("planId") { type = NavType.LongType })
        ) {
            PlanEditorScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.MetaPlanEditorNew.route) {
            MetaPlanEditorScreen(
                metaPlanId = null,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.MetaPlanEditor.route,
            arguments = listOf(navArgument("metaPlanId") { type = NavType.LongType })
        ) { backStackEntry ->
            MetaPlanEditorScreen(
                metaPlanId = backStackEntry.arguments?.getLong("metaPlanId"),
                onBack = { navController.popBackStack() }
            )
        }
    }
    }
}
}
