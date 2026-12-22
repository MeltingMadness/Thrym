package com.thrym.app.presentation.plans

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.presentation.dashboard.DashboardMetaPlanOption
import com.thrym.app.presentation.dashboard.DashboardMetaSubPlanStatus
import com.thrym.app.presentation.dashboard.PlanSelectionSheet
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.core.designsystem.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * Meta plans as expandable cards, in the plans tab (with the real repositories) and in the start
 * sheet: free plans stay apart, and every start of a workout carries plan and meta plan.
 */
@RunWith(AndroidJUnit4::class)
class MetaPlanCardsFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val plans get() = GlobalContext.get().get<TrainingPlanRepository>()
    private val metaPlans get() = GlobalContext.get().get<MetaTrainingPlanRepository>()
    private val workouts get() = GlobalContext.get().get<WorkoutRepository>()

    private fun text(@StringRes id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun quantity(@PluralsRes id: Int, count: Int): String = ui.activity.resources.getQuantityString(id, count, count)
    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(condition: () -> Boolean) = ui.waitUntil(20_000L) { condition() }
    private fun hasState(@StringRes id: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(id))

    /** Scrolls the plan list until [matcher] is there; on a small display the cards do not fit. */
    private fun scrollTo(matcher: SemanticsMatcher) {
        waitFor { runCatching { ui.onNode(hasScrollToIndexAction()).performScrollToNode(matcher) }.isSuccess && exists(matcher) }
    }

    private fun capture(name: String) {
        ui.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before
    fun clearAppDatabaseAndDataStore() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
    }

    @Test
    fun plansTab_separatesFreePlans_startsWorkoutInMetaPlan_deletesWithPlans() {
        val (pushId, pullId, freeId) = runBlocking {
            listOf("$META · Push", "$META · Pull", FREE).map { plans.savePlan(TrainingPlan(name = it)) }
        }
        val metaId = runBlocking { metaPlans.saveMetaPlan(metaPlan(META, pushId, pullId)) }
        val started = mutableListOf<Triple<Long, Long, Long?>>()
        ui.setContent {
            ThrymTheme {
                TrainingPlanListScreen(
                    onCreatePlan = {},
                    onEditPlan = {},
                    onStartWorkout = { sessionId, planId, metaPlanId -> started += Triple(sessionId, planId, metaPlanId) },
                    onCreateMetaPlan = {},
                    onEditMetaPlan = {},
                    onOpenProgressionReview = {},
                    onOpenTemplates = {}
                )
            }
        }

        // Only the free plan is listed; the last row leads to the meta plans.
        waitFor { exists(hasText(FREE)) }
        assertTrue(!exists(hasText("Push", substring = true)))
        scrollTo(hasTestTag(MEMBERS_ROW))
        ui.onNodeWithText(quantity(R.plurals.plans_in_meta_plans, 2)).assertExists()
        capture("android-plans-free")
        ui.onNodeWithTag(MEMBERS_ROW).performClick()

        // A single meta plan is open. A tap on its header closes and opens it.
        val header = "meta_plan_header_$metaId"
        val pullRow = hasTestTag("meta_plan_workout_$pullId")
        waitFor { exists(hasTestTag(header)) }
        ui.onNodeWithTag(header).assert(hasState(R.string.common_expanded)).performClick()
        waitFor { !exists(pullRow) }
        ui.onNodeWithTag(header).assert(hasState(R.string.common_collapsed)).performClick()
        scrollTo(pullRow)
        capture("android-meta-plan-open")

        // Starting a workout that is not the next one still counts for the meta plan.
        val more = hasContentDescription(text(R.string.common_more_actions_cd, "Pull"))
        scrollTo(more)
        ui.onNode(more).performClick()
        ui.onNodeWithText(text(R.string.dashboard_start_workout)).performClick()
        waitFor { started.isNotEmpty() }
        val session = runBlocking { workouts.getActiveSession()!! }
        assertEquals(listOf(Triple(session.id, pullId, metaId)), started)
        assertEquals(listOf(pullId, metaId), listOf(session.planId, session.metaPlanId))

        // While the workout runs its plans stay, or its open exercises would be gone.
        val withPlans = quantity(R.plurals.meta_plans_delete_with_plans, 2)
        fun deleteWithPlans(capture: Boolean = false) {
            val moreMeta = hasContentDescription(text(R.string.common_more_actions_cd, META))
            scrollTo(moreMeta)
            ui.onNode(moreMeta).performClick()
            ui.onNodeWithText(text(R.string.common_delete)).performClick()
            waitFor { exists(hasText(withPlans) and isEnabled()) }
            if (capture) capture("android-meta-plan-delete")
            ui.onNodeWithText(withPlans).performClick()
        }
        deleteWithPlans(capture = true)
        val inUse = hasText(text(R.string.error_plan_in_use), substring = true)
        waitFor { exists(inUse) }
        assertEquals(listOf(metaId), runBlocking { metaPlans.getAllMetaPlans().first().map { it.id } })
        waitFor { !exists(inUse) }

        // After the workout they can go; the workout itself stays.
        runBlocking { workouts.finishWorkout(session.id) }
        deleteWithPlans()
        waitFor { runBlocking { metaPlans.getAllMetaPlans().first().isEmpty() } }
        runBlocking {
            assertEquals(listOf(freeId), plans.getAllPlans().first().map { it.id })
            val kept = workouts.getSessionById(session.id)!!
            assertEquals(listOf(null, null), listOf(kept.planId, kept.metaPlanId))
        }
    }

    @Test
    fun plansTab_rowToMetaPlans_showsTheirListFromTheTop() {
        runBlocking {
            repeat(15) { plans.savePlan(TrainingPlan(name = "$FREE $it")) }
            val memberId = plans.savePlan(TrainingPlan(name = META))
            repeat(15) { metaPlans.saveMetaPlan(metaPlan("$META $it", memberId)) }
        }
        ui.setContent {
            ThrymTheme {
                TrainingPlanListScreen(
                    onCreatePlan = {},
                    onEditPlan = {},
                    onStartWorkout = { _, _, _ -> },
                    onCreateMetaPlan = {},
                    onEditMetaPlan = {},
                    onOpenProgressionReview = {},
                    onOpenTemplates = {}
                )
            }
        }

        val switcher = hasText(text(R.string.plans_section_meta))
        waitFor { exists(switcher) }
        scrollTo(hasTestTag(MEMBERS_ROW))
        waitFor { !exists(switcher) }
        ui.onNodeWithTag(MEMBERS_ROW).performClick()
        waitFor { exists(switcher) }
        ui.onNode(switcher).assertIsDisplayed()
    }

    @Test
    fun startSheet_startsTheNextOrTheChosenWorkout() {
        val rotation = listOf("Push", "Pull", "Beine").mapIndexed { index, name ->
            DashboardMetaSubPlanStatus(TrainingPlan(id = index + 1L, name = "$META · $name"), null)
        }
        val option = DashboardMetaPlanOption(
            metaPlanId = 9L,
            metaPlanName = META,
            nextPlan = rotation.first().plan,
            rotationPlans = rotation,
            canSkip = true
        )
        val started = mutableListOf<Pair<Long, Long>>()
        ui.setContent {
            ThrymTheme {
                PlanSelectionSheet(
                    plans = emptyList(),
                    metaPlanOptions = listOf(option),
                    skippingMetaPlanId = null,
                    onDismiss = {},
                    onPlanSelected = {},
                    onMetaPlanSelected = { metaPlanId, planId -> started += metaPlanId to planId },
                    onSkipMetaPlan = {},
                    onFreeWorkoutSelected = {}
                )
            }
        }

        val toggle = "meta_option_toggle_9"
        waitFor { exists(hasTestTag(toggle)) }
        ui.onNodeWithTag(toggle).assert(hasState(R.string.common_expanded))
        ui.onNodeWithTag("meta_option_workout_3").performClick()
        ui.onNodeWithTag("meta_option_9").performClick()
        ui.runOnIdle { assertEquals(listOf(9L to 3L, 9L to 1L), started) }

        ui.onNodeWithTag(toggle).performClick()
        waitFor { !exists(hasTestTag("meta_option_workout_3")) }
    }

    private fun metaPlan(name: String, vararg planIds: Long) = MetaTrainingPlan(
        name = name,
        items = planIds.mapIndexed { index, id -> MetaTrainingPlanItem(trainingPlanId = id, orderIndex = index) }
    )

    private companion object {
        const val META = "Testrotation"
        const val FREE = "Freier Testplan"
        const val MEMBERS_ROW = "plans_in_meta_plans"
    }
}
