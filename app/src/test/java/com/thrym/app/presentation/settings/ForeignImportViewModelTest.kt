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
import com.thrym.shared.importing.ExerciseImportTarget
import com.thrym.shared.importing.ExerciseMatchConfidence
import com.thrym.shared.importing.ForeignImportTexts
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
    private val texts = ForeignImportTexts("Imported from Liftin", "Assistance")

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
            computeDispatcher = dispatcher,
            timeZone = { TimeZone.of("Europe/Berlin") }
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
        coVerify(exactly = 1) { preferences.writeCelebratedXp(null) }
        coVerify(exactly = 1) { progression.generateMissingOutcomes() }
        coVerify(exactly = 1) { progression.reconcileOutstandingSuggestions() }
        assertEquals(listOf(Triple(2, 6, 2)), imported)
        assertNull(viewModel.uiState.value.review)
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
    override suspend fun latestRecovery(): RecoveryBackup? = null
    override suspend fun restoreLatestRecovery(): RecoveryBackup? = null
    override suspend fun resetUserData() = Unit
}
