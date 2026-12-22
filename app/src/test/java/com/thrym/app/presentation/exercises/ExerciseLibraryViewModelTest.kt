package com.thrym.app.presentation.exercises

import com.thrym.app.domain.error.ExerciseValidationException
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.fakes.FakeExerciseRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseLibraryViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var exerciseRepository: FakeExerciseRepository

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        exerciseRepository = FakeExerciseRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `saveCustomExercise adds custom exercise with optional fields`() = runTest {
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        viewModel.onShowAddDialog()

        viewModel.saveCustomExercise(
            id = null,
            name = "Cable Fly hoch",
            primaryMuscleGroup = MuscleGroup.BRUST,
            secondaryMuscleGroups = listOf(MuscleGroup.SCHULTERN),
            category = ExerciseCategory.KABEL,
            notes = "Langsam exzentrisch"
        )
        advanceUntilIdle()

        val created = exerciseRepository.searchExercises("Cable Fly").first().first()
        assertTrue(created.isCustom)
        assertEquals(listOf(MuscleGroup.SCHULTERN), created.secondaryMuscleGroups)
        assertEquals("Langsam exzentrisch", created.notes)
        assertFalse(viewModel.uiState.value.showExerciseDialog)
    }

    @Test
    fun `saveCustomExercise in edit mode updates custom exercise`() = runTest {
        val existing = Exercise(
            id = 10L,
            name = "Pushup",
            primaryMuscleGroup = MuscleGroup.BRUST,
            category = ExerciseCategory.EIGENGEWICHT,
            isCustom = true
        )
        exerciseRepository.addExercise(existing)
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }

        viewModel.onShowEditDialog(existing)
        viewModel.saveCustomExercise(
            id = existing.id,
            name = "Pushup langsam",
            primaryMuscleGroup = MuscleGroup.BRUST,
            secondaryMuscleGroups = listOf(MuscleGroup.TRIZEPS),
            category = ExerciseCategory.EIGENGEWICHT,
            notes = "2s Pause unten"
        )
        advanceUntilIdle()

        val updated = exerciseRepository.getExerciseById(existing.id)
        assertNotNull(updated)
        assertEquals("Pushup langsam", updated?.name)
        assertEquals(listOf(MuscleGroup.TRIZEPS), updated?.secondaryMuscleGroups)
        assertEquals("2s Pause unten", updated?.notes)
    }

    @Test
    fun `a search that finds only archived exercises points to the archive`() = runTest {
        val legPress = Exercise(
            id = 30L,
            name = "Beinpresse",
            primaryMuscleGroup = MuscleGroup.QUADRIZEPS,
            category = ExerciseCategory.MASCHINE,
            isArchived = true
        )
        exerciseRepository.addExercise(legPress)
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        fun hint(): ExerciseArchiveFilter? {
            advanceUntilIdle()
            return viewModel.uiState.value.otherFilterWithMatches
        }
        assertNull("without a search there is no hint", hint())

        viewModel.onSearchQueryChange("Beinpresse")
        assertEquals(ExerciseArchiveFilter.ARCHIVED, hint())
        viewModel.onArchiveFilterSelected(ExerciseArchiveFilter.ARCHIVED)
        assertNull(hint())

        // Reactivated, it leaves the archive: the search there points back to the active exercises.
        viewModel.reactivateExercise(30L)
        assertEquals(ExerciseArchiveFilter.ACTIVE, hint())
        viewModel.onSearchQueryChange("Gibt es nicht")
        assertNull(hint())
    }

    @Test
    fun `archived exercises are listed in the archive and can be reactivated`() = runTest {
        val legPress = Exercise(
            id = 30L,
            name = "Beinpresse",
            primaryMuscleGroup = MuscleGroup.QUADRIZEPS,
            category = ExerciseCategory.MASCHINE,
            isArchived = true
        )
        exerciseRepository.addExercise(legPress)
        exerciseRepository.addExercise(legPress.copy(id = 31L, name = "Hackenschmidt", isArchived = false))
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        fun listed() = viewModel.uiState.value.exercises.map { it.id }.toSet()
        advanceUntilIdle()
        assertEquals(setOf(31L), listed())

        viewModel.onArchiveFilterSelected(ExerciseArchiveFilter.ARCHIVED)
        advanceUntilIdle()
        assertEquals(setOf(30L), listed())
        viewModel.onArchiveFilterSelected(ExerciseArchiveFilter.ALL)
        advanceUntilIdle()
        assertEquals(setOf(30L, 31L), listed())

        // A taken name is refused with a message, the exercise stays archived.
        exerciseRepository.reactivateErrorToThrow =
            ExerciseValidationException(ExerciseValidationException.Reason.DUPLICATE_NAME, "dev text")
        viewModel.reactivateExercise(30L)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.error)
        assertTrue(requireNotNull(exerciseRepository.getExerciseById(30L)).isArchived)

        exerciseRepository.reactivateErrorToThrow = null
        viewModel.reactivateExercise(30L)
        viewModel.onArchiveFilterSelected(ExerciseArchiveFilter.ACTIVE)
        advanceUntilIdle()
        assertEquals(setOf(30L, 31L), listed())
    }

    @Test
    fun `built-in exercise opens the dialog and switches the load distribution on and off`() = runTest {
        val builtIn = Exercise(
            id = 20L,
            name = "Brustpresse (Maschine)",
            primaryMuscleGroup = MuscleGroup.BRUST,
            category = ExerciseCategory.MASCHINE,
            isCustom = false
        )
        exerciseRepository.addExercise(builtIn)
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }

        viewModel.onShowEditDialog(builtIn)
        advanceUntilIdle()
        val editor = requireNotNull(viewModel.uiState.value.editor)
        assertTrue(editor.isBuiltIn)
        assertFalse(editor.form.loadDistribution)

        viewModel.onLoadDistributionChange(true)
        viewModel.onConfirmExerciseDialog()
        advanceUntilIdle()

        val saved = requireNotNull(exerciseRepository.getExerciseById(builtIn.id))
        assertTrue(saved.loadDistribution)
        assertFalse(saved.isCustom)
        assertEquals("Brustpresse (Maschine)", saved.name)
        assertNull(viewModel.uiState.value.editor)

        // Reopened, the dialog shows the switch on; turning it off saves only the switch again.
        viewModel.onShowEditDialog(saved)
        advanceUntilIdle()
        assertTrue(requireNotNull(viewModel.uiState.value.editor).form.loadDistribution)
        viewModel.onLoadDistributionChange(false)
        viewModel.onConfirmExerciseDialog()
        advanceUntilIdle()

        val switchedOff = requireNotNull(exerciseRepository.getExerciseById(builtIn.id))
        assertEquals(builtIn, switchedOff)
        assertNull(viewModel.uiState.value.editor)
    }

    @Test
    fun `custom exercise switches the load distribution off in the editor`() = runTest {
        val custom = Exercise(
            id = 21L,
            name = "Prime Row",
            primaryMuscleGroup = MuscleGroup.RUECKEN,
            category = ExerciseCategory.MASCHINE,
            isCustom = true,
            loadDistribution = true
        )
        exerciseRepository.addExercise(custom)
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }

        viewModel.onShowEditDialog(custom)
        advanceUntilIdle()
        val editor = requireNotNull(viewModel.uiState.value.editor)
        assertFalse(editor.isBuiltIn)
        assertTrue(editor.form.loadDistribution)

        viewModel.onEditorFormChange(editor.form.copy(loadDistribution = false))
        viewModel.onConfirmExerciseDialog()
        advanceUntilIdle()

        val saved = requireNotNull(exerciseRepository.getExerciseById(custom.id))
        assertFalse(saved.loadDistribution)
        assertEquals("Prime Row", saved.name)
        assertNull(viewModel.uiState.value.editor)
    }

    @Test
    fun `custom exercise keeps the load distribution switch on save`() = runTest {
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        viewModel.onShowAddDialog()

        viewModel.saveCustomExercise(
            id = null,
            name = "Prime Row",
            primaryMuscleGroup = MuscleGroup.RUECKEN,
            secondaryMuscleGroups = emptyList(),
            category = ExerciseCategory.MASCHINE,
            notes = "",
            loadDistribution = true
        )
        advanceUntilIdle()

        assertTrue(exerciseRepository.searchExercises("Prime Row").first().single().loadDistribution)
    }

    @Test
    fun `archived exercises are hidden from ui state`() = runTest {
        exerciseRepository.addExercise(
            Exercise(
                id = 1L,
                name = "Archiviert",
                primaryMuscleGroup = MuscleGroup.BRUST,
                category = ExerciseCategory.KABEL,
                isCustom = true,
                isArchived = true
            )
        )
        exerciseRepository.addExercise(
            Exercise(
                id = 2L,
                name = "Aktiv",
                primaryMuscleGroup = MuscleGroup.BRUST,
                category = ExerciseCategory.KABEL,
                isCustom = true
            )
        )

        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        val names = viewModel.uiState.value.exercises.map { it.name }
        assertEquals(listOf("Aktiv"), names)
    }

    @Test
    fun `list is sorted and searched by the localized name of built-ins`() = runTest {
        listOf("Kreuzheben", "Beinpresse", "Ab-Roller").forEachIndexed { index, canonical ->
            exerciseRepository.addExercise(
                Exercise(
                    id = index + 1L,
                    name = canonical,
                    primaryMuscleGroup = MuscleGroup.BEINE,
                    category = ExerciseCategory.LANGHANTEL,
                    isCustom = false
                )
            )
        }

        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        // English UI: Ab Wheel, Deadlift, Leg Press (the stored German names would sort differently).
        assertEquals(listOf(3L, 1L, 2L), viewModel.uiState.value.exercises.map { it.id })

        viewModel.onSearchQueryChange("leg press")
        advanceUntilIdle()
        assertEquals(listOf(2L), viewModel.uiState.value.exercises.map { it.id })

        viewModel.onSearchQueryChange("kreuz")
        advanceUntilIdle()
        assertEquals(listOf(1L), viewModel.uiState.value.exercises.map { it.id })
    }

    @Test
    fun `error while loading exercises clears isLoading and surfaces an error message`() = runTest {
        exerciseRepository.errorToThrow = RuntimeException("DB kaputt")

        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        assertFalse("isLoading must not stay stuck at true after a load error", viewModel.uiState.value.isLoading)
        assertNotNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.exercises.isEmpty())
    }

    @Test
    fun `deleteCustomExercise failure surfaces an error and keeps the exercise`() = runTest {
        exerciseRepository.addExercise(
            Exercise(
                id = 5L,
                name = "Kurzhantel Curl",
                primaryMuscleGroup = MuscleGroup.BIZEPS,
                category = ExerciseCategory.KURZHANTEL,
                isCustom = true
            )
        )

        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        exerciseRepository.deleteErrorToThrow = RuntimeException("DB kaputt")
        viewModel.deleteCustomExercise(5L)
        advanceUntilIdle()

        assertTrue(
            "delete failure must surface an error",
            viewModel.uiState.value.error == com.thrym.app.fakes.TestUiStrings.get(
                com.thrym.feature.exercises.R.string.exercises_delete_failed,
                com.thrym.app.fakes.TestUiStrings.get(com.thrym.core.designsystem.R.string.common_error_unknown)
            )
        )
        assertNotNull("exercise must survive a failed delete", exerciseRepository.getExerciseById(5L))
    }

    @Test
    fun `deleting an archived exercise that is still in use says why it stays`() = runTest {
        exerciseRepository.addExercise(
            Exercise(
                id = 7L,
                name = "Rudern",
                primaryMuscleGroup = MuscleGroup.RUECKEN,
                category = ExerciseCategory.LANGHANTEL,
                isCustom = true,
                isArchived = true
            )
        )
        exerciseRepository.markReferenced(7L)
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }

        viewModel.deleteCustomExercise(7L)
        advanceUntilIdle()

        assertEquals(
            com.thrym.app.fakes.TestUiStrings.get(
                com.thrym.feature.exercises.R.string.exercises_delete_failed,
                com.thrym.app.fakes.TestUiStrings.get(com.thrym.core.designsystem.R.string.error_exercise_archived_in_use)
            ),
            viewModel.uiState.value.error
        )
        assertNotNull(exerciseRepository.getExerciseById(7L))
    }

    @Test
    fun `deleteCustomExercise archives a referenced exercise instead of removing it`() = runTest {
        exerciseRepository.addExercise(
            Exercise(
                id = 6L,
                name = "Rudern",
                primaryMuscleGroup = MuscleGroup.RUECKEN,
                category = ExerciseCategory.LANGHANTEL,
                isCustom = true
            )
        )
        // Real referenziert die Uebung z.B. ueber progression_suggestions oder
        // workout_plan_targets - dann wird archiviert statt geloescht.
        exerciseRepository.markReferenced(6L)

        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        viewModel.deleteCustomExercise(6L)
        advanceUntilIdle()

        val after = exerciseRepository.getExerciseById(6L)
        assertNotNull("referenced exercise must remain, archived", after)
        assertTrue("referenced exercise must be archived, not deleted", after?.isArchived == true)
        assertNull(viewModel.uiState.value.error)
        assertTrue(
            "archived exercise must disappear from the library list",
            viewModel.uiState.value.exercises.none { it.id == 6L }
        )
    }

    @Test
    fun `uiState liefert Trainingszahlen je Uebung ohne Aufwaermsaetze`() = runTest {
        val stats = com.thrym.app.fakes.FakeStatisticsRepository()
        val day = java.time.LocalDateTime.of(2026, 9, 20, 10, 0)
        stats.addExerciseSet(com.thrym.app.domain.model.WorkoutSet(id = 1, sessionId = 1, exerciseId = 5, setNumber = 1, reps = 8, weightKg = 80.0, completedAt = day.minusDays(7)))
        stats.addExerciseSet(com.thrym.app.domain.model.WorkoutSet(id = 2, sessionId = 2, exerciseId = 5, setNumber = 1, reps = 8, weightKg = 82.5, completedAt = day))
        stats.addExerciseSet(com.thrym.app.domain.model.WorkoutSet(id = 3, sessionId = 3, exerciseId = 6, setNumber = 1, reps = 10, weightKg = 40.0, completedAt = day, setType = com.thrym.app.domain.model.SetType.WARMUP))
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, stats, strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        val summaries = viewModel.uiState.value.trainingSummaries
        assertEquals(2, summaries.getValue(5L).sessionCount)
        assertEquals(day, summaries.getValue(5L).lastCompletedAt)
        assertFalse(summaries.containsKey(6L))
    }

    @Test
    fun `onShowAddDialog belegt den Namen mit dem Suchbegriff vor`() = runTest {
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }

        viewModel.onShowAddDialog("  Antirotation Pull ")
        advanceUntilIdle()

        val editor = viewModel.uiState.value.editor
        assertNotNull(editor)
        assertFalse(editor!!.isEditMode)
        assertEquals("Antirotation Pull", editor.form.name)
    }

    @Test
    fun `onConfirmExerciseDialog speichert das Formular und schliesst den Dialog`() = runTest {
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        viewModel.onShowAddDialog("Pallof Press")
        advanceUntilIdle()
        viewModel.onEditorFormChange(
            viewModel.uiState.value.editor!!.form
                .withPrimary(MuscleGroup.CORE)
                .toggleSecondary(MuscleGroup.SCHULTERN)
                .copy(category = ExerciseCategory.KABEL, notes = " langsam ")
        )
        advanceUntilIdle()

        viewModel.onConfirmExerciseDialog()
        advanceUntilIdle()

        val created = exerciseRepository.searchExercises("Pallof").first().single()
        assertTrue(created.isCustom)
        assertEquals(MuscleGroup.CORE, created.primaryMuscleGroup)
        assertEquals(listOf(MuscleGroup.SCHULTERN), created.secondaryMuscleGroups)
        assertEquals(ExerciseCategory.KABEL, created.category)
        assertEquals("langsam", created.notes)
        assertFalse(viewModel.uiState.value.showExerciseDialog)
    }

    @Test
    fun `ein fehlgeschlagenes Speichern bleibt im Dialog statt in der Snackbar`() = runTest {
        exerciseRepository.addErrorToThrow = RuntimeException("doppelt")
        val viewModel = ExerciseLibraryViewModel(exerciseRepository, com.thrym.app.fakes.FakeStatisticsRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        backgroundScope.launch { viewModel.uiState.collect { } }
        viewModel.onShowAddDialog("Kniebeuge")
        advanceUntilIdle()

        viewModel.onConfirmExerciseDialog()
        advanceUntilIdle()

        val editor = viewModel.uiState.value.editor
        assertNotNull("dialog must stay open after a failed save", editor)
        assertNotNull(editor!!.errorMessage)
        assertFalse(editor.isSaving)
        assertNull(viewModel.uiState.value.error)

        // Typing another name clears the stale error.
        viewModel.onEditorFormChange(editor.form.copy(name = "Kniebeuge eng"))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.editor?.errorMessage)
    }
}
