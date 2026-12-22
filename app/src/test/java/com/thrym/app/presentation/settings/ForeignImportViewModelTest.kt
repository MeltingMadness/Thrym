package com.thrym.app.presentation.settings

import android.net.Uri
import com.thrym.app.data.backup.BackupConcurrentModificationException
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupImportPreview
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.RecoveryBackup
import com.thrym.feature.settings.R
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.SafetyCopyKind
import com.thrym.shared.importing.ExerciseImportTarget
import com.thrym.shared.importing.ExerciseMatchConfidence
import com.thrym.shared.importing.ForeignImportTexts
import com.thrym.shared.importing.ForeignPlanImportNote
import com.thrym.shared.importing.ForeignPlanImportNoteReason
import com.thrym.shared.importing.ForeignPlanImportTexts
import com.thrym.shared.importing.NewExerciseNameProblem
import com.thrym.shared.store.DefaultExerciseCatalog
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ForeignImportViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeImportRepository
    private lateinit var preferences: AppPreferencesRepository
    private lateinit var progression: ProgressionRepository
    private lateinit var viewModel: ForeignImportViewModel
    private val texts = ForeignImportTexts("Imported from Liftin")

    /** Synthetic Liftin export: one exact match, one suggestion, one new and one assisted exercise. */
    private val liftinCsv = """
        Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
        2025-03-03 18:00;1h 2m;Upper;Bankdrücken;1;;60 kg;8;8;
        2025-03-03 18:00;1h 2m;Upper;Bankdrücken;2;;62.5 kg;6;8;
        2025-03-03 18:00;1h 2m;Upper;Latzug;1;;55 kg;10;10;
        2025-03-03 18:00;1h 2m;Upper;Jefferson Curl;1;;20 kg;10;10;
        2025-03-03 18:00;1h 2m;Upper;Klimmzug hoch (assistiert);1;;-14 kg;8;8;
        2025-03-05 07:30;45m;Lower;Kniebeugen;1;;100 kg;5;5;
        2025-03-05 07:30;45m;Lower;Kniebeugen;2;;100 kg;0;5;
    """.trimIndent() + "\n"

    /** Synthetic Alpha Progression plan export: the newest plan has two days, the older one day. */
    private val plansCsv = "\uFEFF" + listOf(
        "\"Block B · 8 Wochen\";2026-03-01",
        "\"Tag 1 · A\"",
        "\"1. Bankdrücken · Langhantel · Superset 1\";\"3 Sätze\";\"8 Wdh\"",
        "\"2. Jefferson Curl · Kurzhanteln · Superset 1\";\"3 Sätze\";\"1 Dropset\";\"10 Wdh\"",
        "\"Tag 2 · Tag 2: Beine\"",
        "\"1. Kniebeugen · Langhantel\";\"4 Sätze\";\"6-8 Wdh\"",
        "\"2. Beinpresse · Maschine\";\"0 Sätze\";\"12 Wdh\"",
        "",
        "\"Block A · 4 Wochen\";2025-11-01",
        "\"Tag 1 · Ganzkörper\"",
        "\"1. Latzug · Kabelzug\";\"3 Sätze\";\"10 Wdh\"",
        ""
    ).joinToString("\r\n")
    private val planTexts = ForeignPlanImportTexts("Tag")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeImportRepository()
        preferences = mockk(relaxed = true)
        progression = mockk(relaxed = true)
        viewModel = ForeignImportViewModel(
            backupRepository = repository,
            appPreferencesRepository = preferences,
            progressionRepository = progression,
            localizedBuiltInNames = { mapOf("Soulevé de terre" to "Kreuzheben") },
            computeDispatcher = dispatcher,
            timeZone = { TimeZone.of("Europe/Berlin") },
            clock = { 1_000_000L }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `picked Liftin file shows preview and marks only the uncertain suggestion`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()

        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()

        val review = viewModel.uiState.value.review!!
        assertEquals(2, review.preview.workoutCount)
        assertEquals(6, review.preview.setCount)
        assertEquals(1, review.preview.skippedTotal)
        val bench = review.rows.single { it.sourceName == "Bankdrücken" }
        assertEquals(ExerciseMatchConfidence.CERTAIN, bench.proposedConfidence)
        assertEquals("Bankdrücken (Langhantel)", bench.targetName)
        assertFalse(bench.needsCheck)
        val latzug = review.rows.single { it.sourceName == "Latzug" }
        assertTrue(latzug.needsCheck)
        assertTrue(review.rows.single { it.sourceName == "Jefferson Curl" }.createsExercise)
        assertTrue(review.rows.single { it.sourceName.startsWith("Klimmzug") }.isAssisted)
    }

    @Test
    fun `the open picker belongs to its review and is gone with it`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val key = viewModel.uiState.value.review!!.rows.first().key
        viewModel.openPicker(key)
        assertEquals(key, viewModel.uiState.value.pickerForKey)
        viewModel.dismissPicker()
        assertNull(viewModel.uiState.value.pickerForKey)

        viewModel.openPicker(key)
        viewModel.cancel()
        // The same file again has the same row keys.
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        assertEquals(key, viewModel.uiState.value.review!!.rows.first().key)
        assertNull(viewModel.uiState.value.pickerForKey)
    }

    @Test
    fun `user choices change the review and confirm saves merged data then catches up`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        val imported = collectImported()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val review = viewModel.uiState.value.review!!
        val latzugKey = review.rows.single { it.sourceName == "Latzug" }.key
        val curlKey = review.rows.single { it.sourceName == "Jefferson Curl" }.key
        val latzugEng = DefaultExerciseCatalog.exercises().first { it.name == "Latzug eng" }.id

        viewModel.chooseExisting(latzugKey, latzugEng)
        viewModel.startNewExercise(curlKey)
        val draft = viewModel.uiState.value.draft!!
        viewModel.updateDraft(draft.form.copy(name = "Jefferson Curl (KH)", primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.KURZHANTEL))
        viewModel.confirmDraft()

        val rows = viewModel.uiState.value.review!!.rows
        assertEquals("Latzug eng", rows.single { it.key == latzugKey }.targetName)
        assertFalse(rows.single { it.key == latzugKey }.needsCheck)
        assertEquals("Jefferson Curl (KH)", rows.single { it.key == curlKey }.targetName)
        assertNull(viewModel.uiState.value.draft)

        viewModel.confirm(texts)
        advanceUntilIdle()

        val saved = repository.merged.single()
        assertTrue(BackupPayloadValidator.validate(saved, CURRENT_BACKUP_SCHEMA_VERSION).errors.joinToString(), BackupPayloadValidator.validate(saved, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
        assertEquals(2, saved.workoutSessions.size)
        val curl = saved.exercises.single { it.name == "Jefferson Curl (KH)" }
        assertEquals("RUECKEN", curl.primaryMuscleGroup)
        assertEquals("KURZHANTEL", curl.category)
        assertTrue(saved.workoutSets.any { it.exerciseId == latzugEng && it.weightKg == 55.0 })
        // The assisted sets go to the assisted built-in, the 14 kg support as a negative weight.
        val assisted = saved.workoutSets.single { it.weightKg < 0.0 }
        assertEquals(-14.0, assisted.weightKg, 0.0)
        assertEquals("Klimmzug (assistiert)", saved.exercises.single { it.id == assisted.exerciseId }.name)
        coVerify(exactly = 1) { preferences.writeCelebratedXp(null) }
        coVerify(exactly = 1) { progression.generateMissingOutcomes() }
        coVerify(exactly = 1) { progression.reconcileOutstandingSuggestions() }
        assertEquals(listOf(Triple(2, 6, 1)), imported)
        assertNull(viewModel.uiState.value.review)
    }

    @Test
    fun `new exercise cannot take a built-in name of another app language`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val curlKey = viewModel.uiState.value.review!!.rows.single { it.sourceName == "Jefferson Curl" }.key

        viewModel.startNewExercise(curlKey)
        viewModel.updateDraft(viewModel.uiState.value.draft!!.form.copy(name = "Soulevé de terre"))
        viewModel.confirmDraft()

        assertEquals(NewExerciseNameProblem.TAKEN, viewModel.uiState.value.draft!!.nameProblem)
    }

    @Test
    fun `new exercise with a taken name stays in the editor with a reason`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val curlKey = viewModel.uiState.value.review!!.rows.single { it.sourceName == "Jefferson Curl" }.key

        viewModel.startNewExercise(curlKey)
        viewModel.updateDraft(viewModel.uiState.value.draft!!.form.copy(name = "Kreuzheben"))
        viewModel.confirmDraft()

        assertEquals(NewExerciseNameProblem.TAKEN, viewModel.uiState.value.draft?.nameProblem)
        assertTrue(viewModel.uiState.value.review!!.rows.single { it.key == curlKey }.target is ExerciseImportTarget.NewExercise)
    }

    @Test
    fun `Thrym backup is refused with a pointer to the backup import`() = runTest {
        repository.document = """{"formatVersion":1,"schemaVersion":16,"workoutSessions":[]}""".encodeToByteArray()
        val messages = collectMessages()

        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()

        assertEquals(listOf(R.string.foreign_import_error_thrym_backup), messages)
        assertNull(viewModel.uiState.value.review)
    }

    @Test
    fun `data changed since the preview rebuilds the review on the new data`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        val messages = collectMessages()
        val imported = collectImported()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val latzugKey = viewModel.uiState.value.review!!.rows.single { it.sourceName == "Latzug" }.key
        val pulldown = DefaultExerciseCatalog.exercises().first { it.name == "Latzug eng" }.id
        viewModel.chooseExisting(latzugKey, pulldown)
        // Meanwhile a workout was logged: the review is stale.
        val own = BackupExercise(500, "Jefferson Curl", "RUECKEN", "", "LANGHANTEL", isCustom = true)
        repository.current = repository.current.copy(exercises = repository.current.exercises + own)

        viewModel.confirm(texts)
        advanceUntilIdle()

        assertEquals(listOf(R.string.foreign_import_error_data_changed), messages)
        assertTrue(repository.merged.isEmpty())
        assertFalse(viewModel.uiState.value.isBusy)
        coVerify(exactly = 0) { preferences.writeCelebratedXp(any()) }
        val rows = viewModel.uiState.value.review!!.rows
        // The choice stays, and the review knows the new exercise.
        assertEquals(ExerciseImportTarget.Existing(pulldown), rows.single { it.key == latzugKey }.target)
        assertEquals(ExerciseImportTarget.Existing(500), rows.single { it.sourceName == "Jefferson Curl" }.target)

        viewModel.confirm(texts)
        advanceUntilIdle()

        assertEquals(1, repository.merged.size)
        assertEquals(1, imported.size)
        assertNull(viewModel.uiState.value.review)
    }

    @Test
    fun `other save failures keep the review and report it`() = runTest {
        repository.document = liftinCsv.encodeToByteArray()
        repository.mergeError = IllegalStateException("disk full")
        val messages = collectMessages()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()

        viewModel.confirm(texts)
        advanceUntilIdle()

        assertEquals(listOf(R.string.foreign_import_error_failed), messages)
        assertNotNull(viewModel.uiState.value.review)
        assertFalse(viewModel.uiState.value.isBusy)
    }

    @Test
    fun `plan export opens a plan review with only the newest plan selected`() = runTest {
        repository.document = plansCsv.encodeToByteArray()

        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.review)
        val review = state.planReview!!
        assertEquals(listOf("Block B", "Block A"), review.plans.map { it.name })
        assertEquals(listOf(true, false), review.plans.map { it.isSelected })
        assertEquals(2, review.preview.trainingPlanCount)
        assertEquals(1, review.preview.metaPlanCount)
        assertEquals(
            listOf(
                ForeignPlanImportNote(ForeignPlanImportNoteReason.ZERO_SET_EXERCISES, 1),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED, 1)
            ),
            review.preview.notes
        )
        assertFalse(review.rows.any { it.sourceName.startsWith("Latzug") })
        assertTrue(review.rows.single { it.sourceName.startsWith("Jefferson Curl") }.createsExercise)
    }

    @Test
    fun `toggling a plan updates rows and confirm creates plans and meta plan`() = runTest {
        repository.document = plansCsv.encodeToByteArray()
        val events = collectPlanImports()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()

        viewModel.togglePlan(1)
        val review = viewModel.uiState.value.planReview!!
        assertEquals(listOf(true, true), review.plans.map { it.isSelected })
        val latzugKey = review.rows.single { it.sourceName.startsWith("Latzug") }.key
        val latzugEng = DefaultExerciseCatalog.exercises().first { it.name == "Latzug eng" }.id
        viewModel.chooseExisting(latzugKey, latzugEng)
        assertEquals("Latzug eng", viewModel.uiState.value.planReview!!.rows.single { it.key == latzugKey }.targetName)

        viewModel.confirmPlans(planTexts)
        advanceUntilIdle()

        val saved = repository.merged.single()
        val validation = BackupPayloadValidator.validate(saved, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(validation.errors.joinToString(), validation.isValid)
        assertEquals(listOf("Block A", "Block B · Tag 1: A", "Block B · Tag 2: Beine"), saved.trainingPlans.map { it.name })
        assertEquals(listOf("Block B"), saved.metaTrainingPlans.map { it.name })
        assertTrue(saved.planExercises.any { it.exerciseId == latzugEng })
        assertTrue(saved.workoutSessions.isEmpty())
        assertEquals(listOf(Triple(3, 1, 1)), events)
        assertNull(viewModel.uiState.value.planReview)
        // Plans bring no workouts: no XP reset and no progression catch-up.
        coVerify(exactly = 0) { preferences.writeCelebratedXp(any()) }
        coVerify(exactly = 0) { progression.generateMissingOutcomes() }
    }

    @Test
    fun `new exercise in the plan review uses the editor and its name check`() = runTest {
        repository.document = plansCsv.encodeToByteArray()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        val curlKey = viewModel.uiState.value.planReview!!.rows.single { it.sourceName.startsWith("Jefferson Curl") }.key

        viewModel.startNewExercise(curlKey)
        viewModel.updateDraft(viewModel.uiState.value.draft!!.form.copy(name = "Kreuzheben"))
        viewModel.confirmDraft()
        assertEquals(NewExerciseNameProblem.TAKEN, viewModel.uiState.value.draft?.nameProblem)

        viewModel.updateDraft(viewModel.uiState.value.draft!!.form.copy(name = "Jefferson Curl (KH)"))
        viewModel.confirmDraft()

        assertNull(viewModel.uiState.value.draft)
        assertEquals("Jefferson Curl (KH)", viewModel.uiState.value.planReview!!.rows.single { it.key == curlKey }.targetName)
    }

    @Test
    fun `plan import that hits changed data saves nothing and rebuilds the review`() = runTest {
        repository.document = plansCsv.encodeToByteArray()
        val messages = collectMessages()
        val events = collectPlanImports()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        viewModel.togglePlan(1)
        repository.current = repository.current.copy(
            trainingPlans = listOf(com.thrym.shared.backup.BackupTrainingPlan(1L, "Block A", 1L))
        )

        viewModel.confirmPlans(planTexts)
        advanceUntilIdle()

        assertEquals(listOf(R.string.foreign_import_error_data_changed), messages)
        assertTrue(repository.merged.isEmpty())
        assertEquals(listOf(true, true), viewModel.uiState.value.planReview!!.plans.map { it.isSelected })

        viewModel.confirmPlans(planTexts)
        advanceUntilIdle()

        assertEquals("Block A (2)", repository.merged.single().trainingPlans.last { it.name.startsWith("Block A") }.name)
        assertEquals(1, events.size)
    }

    @Test
    fun `plan export without plans is refused with its own message and cancel clears the plan review`() = runTest {
        repository.document = "\"Block · 4 Wochen\";2026-01-05\n\"Tag 1 · A\"\n\"1. Kniebeugen · Langhantel\";\"0 Sätze\";\"8 Wdh\"".encodeToByteArray()
        val messages = collectMessages()

        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        assertEquals(listOf(R.string.foreign_import_error_no_plans), messages)

        repository.document = plansCsv.encodeToByteArray()
        viewModel.onFilePicked(mockk<Uri>(), "assisted")
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.planReview)
        viewModel.cancel()
        assertNull(viewModel.uiState.value.planReview)
        viewModel.confirmPlans(planTexts)
        advanceUntilIdle()
        assertTrue(repository.merged.isEmpty())
    }

    private fun kotlinx.coroutines.test.TestScope.collectPlanImports(): List<Triple<Int, Int, Int>> {
        val imported = mutableListOf<Triple<Int, Int, Int>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.events.collect {
                if (it is ForeignImportEvent.ImportedPlans) imported += Triple(it.trainingPlans, it.metaPlans, it.createdExercises)
            }
        }
        return imported
    }

    private fun kotlinx.coroutines.test.TestScope.collectMessages(): List<Int> {
        val messages = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.events.collect { if (it is ForeignImportEvent.Message) messages += it.textRes }
        }
        return messages
    }

    private fun kotlinx.coroutines.test.TestScope.collectImported(): List<Triple<Int, Int, Int>> {
        val imported = mutableListOf<Triple<Int, Int, Int>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.events.collect {
                if (it is ForeignImportEvent.Imported) imported += Triple(it.workouts, it.sets, it.createdExercises)
            }
        }
        return imported
    }
}

private class FakeImportRepository : BackupRepository {
    var document: ByteArray = ByteArray(0)
    var mergeError: Throwable? = null
    val merged = mutableListOf<BackupPayloadV1>()

    var current = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "test",
        exportedAtEpochMillis = 0L,
        exercises = DefaultExerciseCatalog.exercises(),
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = emptyList()
    )

    override suspend fun currentPayload(): BackupPayloadV1 = current
    override suspend fun exportDocument(): ByteArray? = null
    override suspend fun readImportDocument(uri: Uri): ByteArray = document

    override suspend fun importMerged(expectedCurrent: BackupPayloadV1, merged: BackupPayloadV1): RecoveryBackup {
        mergeError?.let { throw it }
        if (expectedCurrent != current) throw BackupConcurrentModificationException()
        this.merged += merged
        return RecoveryBackup(timestampMillis = 1L, sha256 = "abc", sizeBytes = 1L)
    }

    override suspend fun exportBackup(uri: Uri) = Unit
    override suspend fun previewImport(uri: Uri): BackupImportPreview = throw UnsupportedOperationException()
    override suspend fun importBackup(uri: Uri, expectedSha256: String) = Unit
    override suspend fun safetyCopies(): List<RecoveryBackup> = emptyList()
    override suspend fun saveSafetyCopy(kind: SafetyCopyKind): RecoveryBackup? = null
    override suspend fun keepSafetyCopy(copy: RecoveryBackup) = Unit
    override suspend fun restoreSafetyCopy(copy: RecoveryBackup) = Unit
    override suspend fun resetUserData() = Unit
}
