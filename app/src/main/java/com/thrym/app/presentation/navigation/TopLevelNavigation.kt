package com.thrym.app.presentation.navigation

import androidx.navigation.NavController
import com.thrym.app.presentation.history.HistoryMode
import com.thrym.app.presentation.plans.AddedPlanTemplate

/** Key on the history entry's SavedStateHandle: a mode the history shows once when it appears. */
internal const val HISTORY_MODE_REQUEST_KEY = "history_mode_request"

/** Key on the plans entry's SavedStateHandle: a template that was just added, shown once. */
internal const val ADDED_PLAN_TEMPLATE_KEY = "added_plan_template"

/**
 * Switches to a tab of the bottom navigation: one copy per tab, each tab keeps its own stack and
 * gets it back when it is selected again.
 */
fun NavController.navigateToTopLevel(route: String) {
    navigate(route) {
        popUpTo(Screen.Dashboard.route) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Opens the history tab at its root in the achievements mode. The tab comes back like a tap in
 * the bottom navigation, without a detail that was still open there; the route stays the same,
 * so the request travels on the entry's SavedStateHandle.
 */
fun NavController.openAchievements() {
    navigateToTopLevel(Screen.WorkoutHistory.route)
    popBackStack(Screen.WorkoutHistory.route, inclusive = false)
    getBackStackEntry(Screen.WorkoutHistory.route).savedStateHandle[HISTORY_MODE_REQUEST_KEY] =
        HistoryMode.ACHIEVEMENTS.name
}

/** From the preview of a template back to the plans tab, which shows what was added. */
fun NavController.returnToPlans(added: AddedPlanTemplate) {
    getBackStackEntry(Screen.TrainingPlanList.route).savedStateHandle[ADDED_PLAN_TEMPLATE_KEY] = added
    popBackStack(Screen.TrainingPlanList.route, inclusive = false)
}
