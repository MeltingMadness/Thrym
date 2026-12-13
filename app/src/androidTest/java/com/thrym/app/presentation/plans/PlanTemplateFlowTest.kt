package com.thrym.app.presentation.plans

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.edit
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.navigation.Screen
import com.thrym.app.presentation.navigation.ThrymNavHost
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import com.thrym.feature.plans.R as PlansR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * From the plans tab through the list and the preview of a template back to the plans tab, with
 * the real navigation and repositories.
 */
@RunWith(AndroidJUnit4::class)
class PlanTemplateFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans get() = GlobalContext.get().get<TrainingPlanRepository>()
    private val metaPlans get() = GlobalContext.get().get<MetaTrainingPlanRepository>()
    private val workouts get() = GlobalContext.get().get<WorkoutRepository>()

    private fun text(@StringRes id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(matcher: SemanticsMatcher) = ui.waitUntil(20_000L) { exists(matcher) }

    /** Scrolls the list [listTag] until [matcher] is there; on a small display not all of it fits. */
    private fun scrollTo(listTag: String, matcher: SemanticsMatcher) {
        waitFor(hasTestTag(listTag))
        ui.onNodeWithTag(listTag).performScrollToNode(matcher)
    }

    private fun openTemplate(id: String) {
        scrollTo(LIST, hasTestTag("plan_template_$id"))
        ui.onNodeWithTag("plan_template_$id").performClick()
        waitFor(hasTestTag(PREVIEW))
    }

    private fun tapAdd() {
        waitFor(hasTestTag(ADD) and isEnabled())
        ui.onNodeWithTag(ADD).performClick()
    }

    private fun storedMetaPlans() = runBlocking { metaPlans.getAllMetaPlans().first() }

    @Before
    fun setUp() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
        ui.setContent {
            ThrymTheme { ThrymNavHost(rememberNavController(), startDestination = Screen.TrainingPlanList.route) }
        }
    }

    @Test
    fun template_isPreviewedAdded_andShownOpenInThePlansTab() {
        val title = text(PlansR.string.plan_template_ok_uk_4_title)
        waitFor(hasTestTag(DISCOVER))
        ui.onNodeWithTag(DISCOVER).performClick()

        // Two days a week: a range of 2 to 4 days fits as well, a program for 3 days does not.
        waitFor(hasTestTag("plan_template_days_2"))
        ui.onNodeWithTag("plan_template_days_2").performScrollTo().performClick().assertIsSelected()
        scrollTo(LIST, hasTestTag("plan_template_ganzkoerper_2"))
        assertEquals(false, exists(hasTestTag("plan_template_wkm")))
        openTemplate("ok_uk_4")
        ui.onNodeWithText(title).assertIsDisplayed()

        // Back leads to the list with its filter.
        ui.onNodeWithContentDescription(text(R.string.nav_back)).performClick()
        waitFor(hasTestTag("plan_template_days_2"))
        ui.onNodeWithTag("plan_template_days_2").assertIsSelected()
        openTemplate("ok_uk_4")
        tapAdd()

        waitFor(hasText(text(PlansR.string.plan_template_added, title)))
        val metaPlan = storedMetaPlans().single()
        assertEquals(title, metaPlan.name)
        assertShownOpen(metaPlan.id)
        runBlocking {
            assertEquals(
                setOf(PlansR.string.plan_template_day_lower, PlansR.string.plan_template_day_upper)
                    .mapTo(mutableSetOf()) { "$title · ${text(it)}" },
                plans.getAllPlans().first().map { it.name }.toSet()
            )
            assertNull(workouts.getActiveSession())
        }

        // The same template again, this time from the "+" menu: asks, then numbers the copy.
        ui.onNodeWithContentDescription(text(R.string.meta_plans_add_cd)).performClick()
        ui.onNodeWithText(text(PlansR.string.plan_template_menu_from_template)).performClick()
        openTemplate("ok_uk_4")
        tapAdd()
        val again = hasText(text(PlansR.string.plan_template_duplicate_confirm)) and hasClickAction()
        waitFor(again)
        ui.onNodeWithText(text(R.string.common_cancel)).performClick()
        assertEquals(1, storedMetaPlans().size)
        tapAdd()
        waitFor(again)
        ui.onNode(again).performClick()

        waitFor(hasText(text(PlansR.string.plan_template_added, "$title (2)")))
        val copy = storedMetaPlans().single { it.id != metaPlan.id }
        assertEquals("$title (2)", copy.name)
        assertShownOpen(copy.id)
    }

    @Test
    fun templateWithOneWorkout_becomesAPlainPlan() {
        val title = text(PlansR.string.plan_template_bodyweight_title)
        // Starts on the meta plans, whose empty list leads to the templates too.
        waitFor(hasText(text(R.string.plans_section_meta)))
        ui.onNodeWithText(text(R.string.plans_section_meta)).performClick()
        val discover = hasText(text(PlansR.string.plan_template_discover_title)) and hasClickAction() and !hasTestTag(DISCOVER)
        waitFor(hasScrollToIndexAction())
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(discover)
        ui.onNode(discover).performClick()
        openTemplate("bodyweight")
        tapAdd()

        waitFor(hasText(text(PlansR.string.plan_template_added, title)))
        ui.onNode(hasText(title) and hasClickAction()).assertIsDisplayed()
        assertEquals(listOf(title), runBlocking { plans.getAllPlans().first() }.map { it.name })
        assertEquals(0, storedMetaPlans().size)
    }

    /** The card is in view and expanded, as far down as its first workout. */
    private fun assertShownOpen(metaPlanId: Long) {
        val header = "meta_plan_header_$metaPlanId"
        waitFor(hasTestTag(header))
        ui.onNodeWithTag(header).assertIsDisplayed().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.common_expanded))
        )
        val firstPlanId = storedMetaPlans().single { it.id == metaPlanId }.items.minBy { it.orderIndex }.trainingPlanId
        ui.onNodeWithTag("meta_plan_workout_$firstPlanId").assertIsDisplayed()
    }

    private companion object {
        const val DISCOVER = "plan_templates_discover"
        const val LIST = "plan_template_list"
        const val PREVIEW = "plan_template_preview"
        const val ADD = "plan_template_add"
    }
}
