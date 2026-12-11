package com.thrym.app.presentation.settings

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.preferences.appPreferencesDataStore
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.presentation.theme.ThrymTheme
import com.thrym.feature.settings.R as SettingsR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * Planimport aus Alpha Progression über die echte Oberfläche und die echten Repositories:
 * Prüfansicht mit Planauswahl (neuester Plan vorausgewählt), zweiten Plan dazuwählen, eine
 * Zuordnung ändern, importieren, Ergebnis in der Datenbank prüfen. Den Dateiauswahldialog des
 * Systems überspringt der Test und reicht die Datei direkt ans ViewModel.
 *
 * UI-Texte kommen aus den Ressourcen; die Plan- und Übungsnamen sind ausgedachte Testdaten.
 */
@RunWith(AndroidJUnit4::class)
class ForeignPlanImportFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun text(@StringRes id: Int, vararg args: Any): String = ui.activity.getString(id, *args)
    private fun quantity(@PluralsRes id: Int, count: Int): String = ui.activity.resources.getQuantityString(id, count, count)

    private fun waitOrDump(timeoutMillis: Long = 20_000L, condition: () -> Boolean) {
        try {
            ui.waitUntil(timeoutMillis) { condition() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message}\n${ui.onAllNodes(isRoot()).printToString(maxDepth = 60)}", e)
        }
    }

    private fun exists(matcher: SemanticsMatcher) = ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun capture(name: String) {
        ui.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Scrollt die Liste der Prüfansicht (nicht die des Übungspickers), bis [matcher] zusammengesetzt ist. */
    private fun scrollReviewTo(matcher: SemanticsMatcher) {
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(REVIEW_TAG))).performScrollToNode(matcher)
    }

    @Before
    fun clearAppDatabaseAndDataStore() {
        runBlocking {
            GlobalContext.get().get<ThrymDatabase>().clearAllTables()
            ApplicationProvider.getApplicationContext<Context>().appPreferencesDataStore.edit { it.clear() }
        }
    }

    @Test
    fun planImport_selectsNewest_addsSecondPlan_changesMapping_createsPlansAndMetaPlan() {
        val exercises = GlobalContext.get().get<ExerciseRepository>()
        val plans = GlobalContext.get().get<TrainingPlanRepository>()
        val metaPlans = GlobalContext.get().get<MetaTrainingPlanRepository>()
        val targetId = runBlocking {
            exercises.addCustomExercise(Exercise(name = TARGET_EXERCISE, primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.LANGHANTEL))
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "ap-plaene-test.csv").apply { writeText(PLAN_CSV) }

        lateinit var viewModel: ForeignImportViewModel
        ui.setContent {
            ThrymTheme {
                viewModel = koinViewModel()
                SettingsScreen(onBack = {}, foreignImportViewModel = viewModel)
            }
        }
        ui.runOnIdle { viewModel.onFilePicked(Uri.fromFile(file), text(SettingsR.string.foreign_import_assisted_suffix)) }
        waitOrDump { exists(hasTestTag(REVIEW_TAG)) }

        // Nur der neueste Plan (jüngstes Startdatum) ist gewählt, auch wenn er nicht oben in der Datei steht.
        ui.onNodeWithTag("foreign_import_plan_1").assertIsOn()
        ui.onNodeWithTag("foreign_import_plan_0").assertIsOff()
        ui.onNodeWithTag(CONFIRM_TAG).assertIsEnabled()
        scrollReviewTo(hasText(quantity(SettingsR.plurals.foreign_import_plan_note_drop_sets, 1)))
        ui.onNodeWithText(quantity(SettingsR.plurals.foreign_import_plan_note_zero_sets, 1)).assertExists()
        capture("android-plan-import-review")

        // Ohne Auswahl lässt sich nichts importieren.
        scrollReviewTo(hasTestTag("foreign_import_plan_1"))
        ui.onNodeWithTag("foreign_import_plan_1").performClick().assertIsOff()
        ui.onNodeWithTag(CONFIRM_TAG).assertIsNotEnabled()
        ui.onNodeWithText(text(SettingsR.string.foreign_import_plans_none_selected)).assertExists()
        ui.onNodeWithTag("foreign_import_plan_1").performClick().assertIsOn()
        ui.onNodeWithTag("foreign_import_plan_0").performClick().assertIsOn()

        // Zuordnung ändern: die Übung des dazugewählten Plans auf die eigene Übung legen.
        val row = hasText(SOURCE_EXERCISE, substring = true) and hasClickAction()
        waitOrDump { runCatching { scrollReviewTo(row) }.isSuccess && exists(row) }
        ui.onNode(row).performClick()
        ui.onNodeWithText(text(SettingsR.string.foreign_import_action_choose)).performClick()
        val pickerEntry = hasText(TARGET_EXERCISE) and hasAnyAncestor(isDialog())
        waitOrDump(30_000L) {
            runCatching { ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(pickerEntry) }.isSuccess &&
                exists(pickerEntry)
        }
        ui.onNode(pickerEntry).performClick()
        val chosen = hasText(text(SettingsR.string.foreign_import_row_target, TARGET_EXERCISE))
        waitOrDump { !exists(hasAnyAncestor(isDialog())) && runCatching { scrollReviewTo(chosen) }.isSuccess && exists(chosen) }
        capture("android-plan-import-mapping")

        waitOrDump { exists(hasTestTag(CONFIRM_TAG) and isEnabled()) }
        ui.onNodeWithTag(CONFIRM_TAG).performClick()
        val done = text(
            SettingsR.string.foreign_import_plans_done,
            quantity(SettingsR.plurals.foreign_import_plans_done_day_plans, 3),
            quantity(SettingsR.plurals.foreign_import_plans_done_meta_plans, 1)
        )
        waitOrDump(30_000L) { ui.onAllNodesWithText(done).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!exists(hasTestTag(REVIEW_TAG)))
        capture("android-plan-import-done")

        runBlocking {
            val created = plans.getAllPlans().first().map { plans.getPlanById(it.id)!! }
            assertEquals(3, created.size)
            val meta = metaPlans.getAllMetaPlans().first().single()
            assertEquals(NEWEST_PLAN, meta.name)
            val days = meta.items.sortedBy { it.orderIndex }.map { item -> created.single { it.id == item.trainingPlanId } }
            assertEquals(2, days.size)
            assertTrue(days.all { it.name.startsWith("$NEWEST_PLAN · ") })

            // Tag 1: Satzzahl und Untergrenze des Wdh-Bereichs, Supersatz, ohne 0-Satz-Übung und ohne Dropsets.
            val day1 = days[0].exercises.sortedBy { it.orderIndex }
            assertEquals(3, day1.size)
            assertEquals(listOf(3, 3, 3), day1.map { it.targetSets })
            assertEquals(listOf(8, 15, 12), day1.map { it.targetReps })
            assertEquals(null, day1[0].supersetGroupId)
            assertNotNull(day1[1].supersetGroupId)
            assertEquals(day1[1].supersetGroupId, day1[2].supersetGroupId)
            assertTrue(day1.all { it.setTargets.isEmpty() && it.targetWeightKg == 0.0 })

            // Der ältere Plan hat nur einen Tag: ein einzelner Plan ohne Meta-Plan, mit der geänderten Zuordnung.
            val single = created.single { it.id !in days.map { day -> day.id } }
            assertEquals(OLDER_PLAN, single.name)
            assertEquals(listOf(targetId), single.exercises.map { it.exerciseId })
            assertEquals(5, single.exercises.single().targetReps)

            // Die Planliste sortiert nach Anlagezeit, neueste zuerst: oben Tag 1 des neuesten Plans.
            assertEquals(days.map { it.id } + single.id, created.map { it.id })
        }
    }

    private companion object {
        const val REVIEW_TAG = "foreign_plan_import_review"
        const val CONFIRM_TAG = "foreign_import_confirm"
        const val NEWEST_PLAN = "Winterblock Test"
        const val OLDER_PLAN = "Kurzplan Test"
        const val SOURCE_EXERCISE = "Kreuzheben Testvariante"
        const val TARGET_EXERCISE = "Testrudern Eigenbau"

        // Der ältere Plan steht oben, damit die Vorauswahl nach Datum und nicht nach Position geprüft wird.
        val PLAN_CSV = "﻿" + listOf(
            "\"$OLDER_PLAN · 1 Woche\";2025-03-03",
            "\"Tag 1 · A\"",
            "\"1. $SOURCE_EXERCISE · Langhantel\";\"2 Sätze\";\"5 Wdh\"",
            "",
            "\"$NEWEST_PLAN · 8 Wochen\";2026-11-02",
            "\"Tag 1 · Tag 1: Oben\"",
            "\"1. Bankdrücken Testvariante · Langhantel\";\"3 Sätze\";\"8-10 Wdh\"",
            "\"2. Seitheben Testvariante · Kurzhantel · Superset 1\";\"3 Sätze\";\"15 Wdh\"",
            "\"3. Facepull Testvariante · Kabelzug · Superset 1\";\"3 Sätze\";\"1 Dropset\";\"12 Wdh\"",
            "\"4. Wadenheben Testvariante · Maschine\";\"0 Sätze\";\"15 Wdh\"",
            "\"Tag 2 · Tag 2: Unten\"",
            "\"1. Kniebeugen Testvariante · Langhantel\";\"4 Sätze\";\"6 Wdh\"",
            ""
        ).joinToString("\r\n")
    }
}
