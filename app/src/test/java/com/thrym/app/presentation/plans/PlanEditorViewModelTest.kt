package com.thrym.app.presentation.plans

import com.thrym.app.presentation.common.exerciseName
import com.thrym.shared.cardio.CardioField
import com.thrym.shared.workout.CardioBlock
import androidx.lifecycle.SavedStateHandle
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.MetaTrainingPlanItem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.shared.plans.PlannedSet
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeMetaTrainingPlanRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanEditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakePlanRepo: RecordingTrainingPlanRepository
    private lateinit var fakeExerciseRepo: FakeExerciseRepository
    private lateinit var fakeMetaPlanRepo: FakeMetaTrainingPlanRepository
    private lateinit var preferencesRepository: FakeAppPreferencesRepository

    private val mockExercise1 = Exercise(
        id = 1L,
        name = "Bankdrücken",
        primaryMuscleGroup = MuscleGroup.BRUST,
        category = ExerciseCategory.LANGHANTEL
    )
    
    private val mockExercise2 = Exercise(
        id = 2L,
        name = "Kniebeuge",
        primaryMuscleGroup = MuscleGroup.BEINE,
        category = ExerciseCategory.LANGHANTEL
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakePlanRepo = RecordingTrainingPlanRepository()
        fakeExerciseRepo = FakeExerciseRepository()
        fakeMetaPlanRepo = FakeMetaTrainingPlanRepository()
        preferencesRepository = FakeAppPreferencesRepository()
        fakeExerciseRepo.addExercise(mockExercise1)
        fakeExerciseRepo.addExercise(mockExercise2)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(planId: Long = 0L): PlanEditorViewModel =
        createViewModel(SavedStateHandle(mapOf("planId" to planId)))

    /** What a new process gets: everything the view model put into its saved state. */
    private fun SavedStateHandle.afterProcessDeath() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private fun createViewModel(savedStateHandle: SavedStateHandle): PlanEditorViewModel {
        return PlanEditorViewModel(
            savedStateHandle = savedStateHandle,
            planRepository = fakePlanRepo,
            exerciseRepository = fakeExerciseRepo,
            metaPlanRepository = fakeMetaPlanRepo,
            appPreferencesRepository = preferencesRepository,
            strings = com.thrym.app.fakes.TestUiStrings
        )
    }

    private suspend fun seedPlanExercise(
        config: ProgressionConfig,
        targetWeightKg: Double = 100.0
    ): Long = fakePlanRepo.seed(
        TrainingPlan(
            name = "Bestehender Plan",
            exercises = listOf(
                PlanExercise(
                    exerciseId = mockExercise1.id,
                    exerciseName = mockExercise1.name,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 10,
                    targetWeightKg = targetWeightKg,
                    progressionConfig = config
                )
            )
        )
    )

    @Test
    fun `linear confirmation count survives editing and plan persistence`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Linear(WeightStep(2.5, UnitSystem.METRIC, 2.5), successThreshold = 2))
        val vm = createViewModel(planId)
        advanceUntilIdle()
        vm.openProgressionEditor(0)
        assertEquals("2", vm.uiState.value.progressionEditor?.successThreshold)
        vm.updateProgressionField(ProgressionField.SUCCESS_THRESHOLD, "3")
        vm.saveProgressionEditor()
        vm.savePlan()
        advanceUntilIdle()
        val config = fakePlanRepo.getPlanById(planId)!!.exercises.single().progressionConfig as ProgressionConfig.Linear
        assertEquals(3, config.successThreshold)
        assertEquals(2, config.ruleRevision)
    }

    /** 5/3/1 with two weeks, one set by the training max of another exercise, and an unusual step. */
    private val percentExercise = PlanExercise(
        exerciseId = mockExercise1.id,
        exerciseName = mockExercise1.name,
        orderIndex = 0,
        targetSets = 1,
        targetReps = 5,
        targetWeightKg = 0.0,
        setTargets = listOf(
            PlannedSet("WARMUP", reps = 5, percent = 40.0, week = 1),
            PlannedSet(reps = 5, percent = 85.0, amrap = true, week = 1),
            PlannedSet(reps = 3, percent = 90.0, percentOfExerciseId = 2L, week = 2),
            PlannedSet(reps = 3, percent = 70.5, week = 2)
        ),
        progressionConfig = ProgressionConfig.TrainingMax(
            ProgressionScheme.TM_CYCLE, WeightStep(5.0, UnitSystem.IMPERIAL, 2.26796185), FailurePolicy(3, 10.0)
        )
    )

    private suspend fun editorFor(exercise: PlanExercise): Pair<Long, PlanEditorViewModel> {
        val planId = fakePlanRepo.seed(TrainingPlan(name = "5/3/1", category = "Kraft", exercises = listOf(exercise)))
        return planId to createViewModel(planId)
    }

    @Test
    fun `percentages weeks and their rule survive editing the rest of the plan`() = runTest {
        val (planId, vm) = editorFor(percentExercise)
        advanceUntilIdle()
        assertEquals(mockExercise2, vm.uiState.value.referenceExercises[2L])

        // The plain targets are not on screen for individual sets.
        vm.updateTargetSetsInput(0, "9")
        vm.updateTargetWeightInput(0, "80")
        assertFalse(vm.uiState.value.hasUnsavedChanges)

        vm.updatePlanName("Neuer Name")
        vm.updateRestSeconds(0, 150)
        vm.addExercise(mockExercise2)
        vm.savePlan()
        advanceUntilIdle()

        val saved = fakePlanRepo.getPlanById(planId)!!
        assertEquals("Neuer Name", saved.name)
        assertEquals("Kraft", saved.category)
        assertEquals(percentExercise.copy(restSeconds = 150), saved.exercises.first().copy(id = percentExercise.id))
        assertEquals(2, saved.exercises.size)
    }

    @Test
    fun `the training max rule stays exactly as long as a set uses the own training max`() = runTest {
        val (_, vm) = editorFor(percentExercise)
        advanceUntilIdle()
        fun exercise() = vm.uiState.value.exercises.single().planExercise

        val threeWeeks = percentExercise.setTargets + PlannedSet(reps = 1, percent = 95.0, amrap = true, week = 3)
        vm.updateSetTargets(0, threeWeeks)
        assertEquals(threeWeeks, exercise().setTargets)
        assertEquals("The work sets of week 1", 1, exercise().targetSets)
        assertEquals(percentExercise.progressionConfig, exercise().progressionConfig)

        vm.updateSetTargets(0, listOf(PlannedSet(reps = 3, percent = 90.0, percentOfExerciseId = 2L)))
        assertEquals(ProgressionConfig.Manual(), exercise().progressionConfig)
    }

    @Test
    fun `going back to equal sets drops the training max rule`() = runTest {
        val (_, vm) = editorFor(percentExercise)
        advanceUntilIdle()

        vm.updateSetTargets(0, emptyList())

        val item = vm.uiState.value.exercises.single()
        assertEquals(ProgressionConfig.Manual(), item.planExercise.progressionConfig)
        assertTrue(item.planExercise.setTargets.isEmpty())
    }

    @Test
    fun `sets in percent offer only the rules of the training max`() = runTest {
        val (_, vm) = editorFor(percentExercise.copy(progressionConfig = ProgressionConfig.Manual()))
        advanceUntilIdle()

        vm.openProgressionEditor(0)
        vm.chooseProgressionScheme(ProgressionScheme.LINEAR)
        assertEquals(ProgressionConfig.Manual(), vm.uiState.value.exercises.single().planExercise.progressionConfig)

        vm.openProgressionEditor(0)
        vm.chooseProgressionScheme(ProgressionScheme.TM_AMRAP)
        val config = vm.uiState.value.exercises.single().planExercise.progressionConfig as ProgressionConfig.TrainingMax
        assertEquals(ProgressionScheme.TM_AMRAP, config.scheme)
        assertEquals(2.5, config.step.kilograms, 0.0)
        assertNull(vm.uiState.value.progressionEditor)
    }

    @Test
    fun `percentages of another exercise or on a bodyweight exercise allow no training max rule`() = runTest {
        val ofAnother = percentExercise.copy(
            setTargets = listOf(PlannedSet(reps = 3, percent = 90.0, percentOfExerciseId = 2L)),
            progressionConfig = ProgressionConfig.Manual()
        )
        val (_, vm) = editorFor(ofAnother)
        advanceUntilIdle()
        vm.openProgressionEditor(0)
        assertFalse(vm.uiState.value.progressionEditor!!.allowsTrainingMaxSchemes)
        vm.chooseProgressionScheme(ProgressionScheme.TM_CYCLE)
        assertEquals(ProgressionConfig.Manual(), vm.uiState.value.exercises.single().planExercise.progressionConfig)

        val pullUp = Exercise(id = 3L, name = "Klimmzug", primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.EIGENGEWICHT)
        fakeExerciseRepo.addExercise(pullUp)
        val (_, bodyweight) = editorFor(ofAnother.copy(exerciseId = 3L, exerciseName = "Klimmzug"))
        advanceUntilIdle()
        bodyweight.openProgressionEditor(0)
        assertNull(bodyweight.uiState.value.progressionEditor)
    }

    private val jogging = Exercise(id = 60L, name = "Joggen", primaryMuscleGroup = MuscleGroup.QUADRIZEPS, category = ExerciseCategory.CARDIO)

    private suspend fun cardioPlan(vararg blocks: CardioBlock): Long {
        fakeExerciseRepo.addExercise(jogging)
        return fakePlanRepo.savePlan(
            TrainingPlan(
                name = "Ausdauer",
                exercises = listOf(
                    PlanExercise(
                        exerciseId = jogging.id,
                        orderIndex = 0,
                        targetSets = blocks.size.coerceAtLeast(1),
                        targetReps = 1,
                        setTargets = blocks.map { PlannedSet(reps = 1, cardio = it) }
                    )
                )
            )
        )
    }

    @Test
    fun `a cardio exercise starts as one block and its target is saved for every block`() = runTest {
        fakeExerciseRepo.addExercise(jogging)
        val vm = createViewModel()
        vm.updatePlanName("Ausdauer")
        vm.addExercise(jogging)
        advanceUntilIdle()
        val added = vm.uiState.value.exercises.single()
        assertEquals("1", added.targetSetsInput)
        assertFalse(added.cardio!!.hasTarget)
        assertFalse(added.canChooseProgression)
        vm.openProgressionEditor(0)
        assertNull(vm.uiState.value.progressionEditor)

        vm.setCardioHasTarget(0, true)
        assertEquals("20:00", vm.uiState.value.exercises.single().cardio!!.draft.time)
        vm.updateCardioDraft(0, vm.uiState.value.exercises.single().cardio!!.draft.copy(time = "30", distance = "5"))
        vm.updateTargetSetsInput(0, "2")
        vm.savePlan()
        advanceUntilIdle()

        val saved = fakePlanRepo.getAllPlans().first().single().exercises.single()
        val block = CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0)
        assertEquals(listOf(block, block), saved.setTargets.map { it.cardio })
        assertEquals(2, saved.targetSets)
        assertEquals(1, saved.targetReps)
        assertEquals(0.0, saved.targetWeightKg, 0.0)
        assertEquals(ProgressionConfig.Manual(), saved.progressionConfig)
    }

    @Test
    fun `intervals chosen for the first time start with a suggestion`() = runTest {
        val vm = createViewModel(cardioPlan(CardioBlock(durationSeconds = 1200)))
        advanceUntilIdle()
        vm.updateCardioDraft(0, vm.uiState.value.exercises.single().cardio!!.draft.copy(isInterval = true))

        val draft = vm.uiState.value.exercises.single().cardio!!.draft
        assertEquals(listOf("8", "0:30", "1:30"), listOf(draft.rounds, draft.work, draft.rest))
        assertEquals("20:00", draft.time)
    }

    @Test
    fun `a cardio target that cannot be read names its exercise and is not saved`() = runTest {
        val planId = cardioPlan(CardioBlock(durationSeconds = 1200))
        val vm = createViewModel(planId)
        advanceUntilIdle()
        vm.updateCardioDraft(0, vm.uiState.value.exercises.single().cardio!!.draft.copy(time = "", distance = ""))
        vm.savePlan()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isSaved)
        assertEquals(CardioField.TIME, state.exercises.single().cardio!!.problem!!.field)
        val strings = com.thrym.app.fakes.TestUiStrings
        assertEquals(
            strings.get(com.thrym.feature.plans.R.string.cardio_target_check, strings.exerciseName(jogging)), state.error
        )

        vm.updateTargetSetsInput(0, "101")
        vm.validateTargetInput(0, PlanExerciseNumericField.SETS)
        assertEquals(setOf(PlanExerciseNumericField.SETS), vm.uiState.value.targetInputErrors[0])
        vm.updateTargetSetsInput(0, "1")
        vm.setCardioHasTarget(0, false)
        vm.savePlan()
        advanceUntilIdle()
        assertEquals(emptyList<PlannedSet>(), fakePlanRepo.getPlanById(planId)!!.exercises.single().setTargets)
    }

    @Test
    fun `different blocks stay as they are until something is changed`() = runTest {
        val first = CardioBlock(durationSeconds = 600)
        val planId = cardioPlan(first, CardioBlock(distanceMeters = 1234.5))
        val stored = fakePlanRepo.getPlanById(planId)!!.exercises.single().setTargets
        val untouched = createViewModel(planId)
        advanceUntilIdle()
        assertTrue(untouched.uiState.value.exercises.single().cardio!!.isMixed)
        assertFalse(untouched.uiState.value.hasUnsavedChanges)
        untouched.updatePlanName("Neu")
        untouched.savePlan()
        advanceUntilIdle()
        assertEquals(stored, fakePlanRepo.getPlanById(planId)!!.exercises.single().setTargets)

        val changed = createViewModel(planId)
        advanceUntilIdle()
        changed.updateTargetSetsInput(0, "3")
        changed.savePlan()
        advanceUntilIdle()
        assertEquals(List(3) { first }, fakePlanRepo.getPlanById(planId)!!.exercises.single().setTargets.map { it.cardio })
    }

    @Test
    fun `the category is chosen in the editor and keeps the known spelling`() = runTest {
        fakePlanRepo.savePlan(TrainingPlan(name = "Anderer", category = "Kraft"))
        val planId = cardioPlan()
        val vm = createViewModel(planId)
        advanceUntilIdle()
        assertEquals(listOf("Kraft"), vm.uiState.value.categories)
        vm.updateCategory(" kraft ")
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        vm.savePlan()
        advanceUntilIdle()
        assertEquals("Kraft", fakePlanRepo.getPlanById(planId)!!.category)
    }

    @Test
    fun `a plan in a meta plan offers no category but keeps its own`() = runTest {
        val planId = fakePlanRepo.seed(TrainingPlan(name = "Pull", category = "Kraft"))
        fakeMetaPlanRepo.saveMetaPlan(
            MetaTrainingPlan(name = "PPL", items = listOf(MetaTrainingPlanItem(trainingPlanId = planId, orderIndex = 0)))
        )
        val vm = createViewModel(planId)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isInMetaPlan)
        vm.updatePlanName("Pull A")
        vm.savePlan()
        advanceUntilIdle()
        assertEquals("Kraft", fakePlanRepo.getPlanById(planId)!!.category)

        val freePlan = createViewModel(fakePlanRepo.seed(TrainingPlan(name = "Frei")))
        advanceUntilIdle()
        assertFalse(freePlan.uiState.value.isInMetaPlan)
    }

    @Test
    fun `rest time per exercise is set, reset to default and persisted`() = runTest {
        preferencesRepository.updateAutoRestTimerEnabled(true)
        preferencesRepository.updateDefaultRestTimeSeconds(90)
        val planId = seedPlanExercise(ProgressionConfig.Manual())
        val vm = createViewModel(planId)
        advanceUntilIdle()
        assertNull(vm.uiState.value.exercises.single().planExercise.restSeconds)
        assertEquals(GlobalRestUi(autoRestTimerEnabled = true, defaultRestSeconds = 90), vm.uiState.value.globalRest)
        assertFalse(vm.uiState.value.hasUnsavedChanges)

        // Values outside the editor's list are ignored.
        vm.updateRestSeconds(0, 0)
        vm.updateRestSeconds(0, 20)
        assertNull(vm.uiState.value.exercises.single().planExercise.restSeconds)
        assertFalse(vm.uiState.value.hasUnsavedChanges)

        vm.updateRestSeconds(0, 150)
        assertEquals(150, vm.uiState.value.exercises.single().planExercise.restSeconds)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        vm.savePlan()
        advanceUntilIdle()
        assertEquals(150, fakePlanRepo.getPlanById(planId)!!.exercises.single().restSeconds)

        val reopened = createViewModel(planId)
        advanceUntilIdle()
        assertEquals(150, reopened.uiState.value.exercises.single().planExercise.restSeconds)
        reopened.updateRestSeconds(0, null)
        reopened.savePlan()
        advanceUntilIdle()
        assertNull(fakePlanRepo.getPlanById(planId)!!.exercises.single().restSeconds)
    }

    @Test
    fun `invalid success count stays editable without changing the plan`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Linear(WeightStep(2.5, UnitSystem.METRIC, 2.5), successThreshold = 2))
        val vm = createViewModel(planId)
        advanceUntilIdle()
        vm.openProgressionEditor(0)
        vm.updateProgressionField(ProgressionField.SUCCESS_THRESHOLD, "0")
        vm.saveProgressionEditor()
        assertTrue(vm.uiState.value.progressionEditor!!.errors.containsKey(ProgressionField.SUCCESS_THRESHOLD))
        assertEquals(2, (vm.uiState.value.exercises.single().planExercise.progressionConfig as ProgressionConfig.Linear).successThreshold)
    }

    @Test
    fun `quick progression choice closes sheet and persists after saving plan`() = runTest {
        val original = ProgressionConfig.DoubleProgression(
            minReps = 8, maxReps = 12,
            step = WeightStep(1.5, UnitSystem.METRIC, 1.5),
            failurePolicy = FailurePolicy(stallThreshold = 3, backoffPercent = 12.0)
        )
        val planId = seedPlanExercise(original)
        val viewModel = createViewModel(planId)
        advanceUntilIdle()
        viewModel.openProgressionEditor(0)

        viewModel.chooseProgressionScheme(ProgressionScheme.LINEAR)

        assertNull("Choosing a progression must close the menu", viewModel.uiState.value.progressionEditor)
        val expected = ProgressionConfig.Linear(original.step, original.failurePolicy)
        assertEquals(expected, viewModel.uiState.value.exercises.single().planExercise.progressionConfig)
        assertTrue(viewModel.uiState.value.hasUnsavedChanges)
        viewModel.dismissProgressionEditor()
        viewModel.savePlan()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSaved)
        val reopened = createViewModel(planId)
        advanceUntilIdle()
        assertEquals(expected, reopened.uiState.value.exercises.single().planExercise.progressionConfig)
    }

    @Test
    fun `explicit progression apply persists linear choice`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.DoubleProgression(
            minReps = 8, maxReps = 12, step = WeightStep(2.5, UnitSystem.METRIC, 2.5)
        ))
        val viewModel = createViewModel(planId)
        advanceUntilIdle()
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)
        viewModel.saveProgressionEditor()
        viewModel.savePlan()
        advanceUntilIdle()
        assertEquals(ProgressionScheme.LINEAR, fakePlanRepo.getPlanById(planId)!!.exercises.single().progressionConfig.scheme)
    }

    @Test
    fun `updatePlanName correctly updates ui state`() = runTest {
        val viewModel = createViewModel()
        
        viewModel.updatePlanName("Neuer Trainingsplan")
        
        assertEquals("Neuer Trainingsplan", viewModel.uiState.value.planName)
    }

    @Test
    fun `addExercise adds exercise to the list`() = runTest {
        val viewModel = createViewModel()
        
        viewModel.addExercise(mockExercise1)
        
        val exercises = viewModel.uiState.value.exercises
        assertEquals(1, exercises.size)
        assertEquals(mockExercise1.id, exercises[0].exercise.id)
        assertEquals(3, exercises[0].planExercise.targetSets)
        assertEquals(10, exercises[0].planExercise.targetReps)
    }

    @Test
    fun `a double tap in the picker adds the picked exercises once`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        // What the button of the picker does; the second tap still hits the old frame.
        val tap = {
            viewModel.addExercises(listOf(mockExercise1, mockExercise2))
            viewModel.dismissExercisePicker()
        }

        viewModel.showExercisePicker()
        tap()
        tap()

        assertFalse(viewModel.uiState.value.showExercisePicker)
        assertEquals(listOf(1L, 2L), viewModel.uiState.value.exercises.map { it.exercise.id })

        // A second, deliberate selection may repeat an exercise.
        viewModel.showExercisePicker()
        viewModel.addExercises(listOf(mockExercise1))
        assertEquals(listOf(1L, 2L, 1L), viewModel.uiState.value.exercises.map { it.exercise.id })
    }

    @Test
    fun `new exercises default to manual progression`() = runTest {
        val viewModel = createViewModel()

        viewModel.addExercise(mockExercise1)

        assertEquals(
            ProgressionConfig.Manual(),
            viewModel.uiState.value.exercises.single().planExercise.progressionConfig
        )
    }

    @Test
    fun `active scheme drafts use deterministic defaults from the exercise target`() = runTest {
        val activeSchemes = listOf(
            ProgressionScheme.LINEAR,
            ProgressionScheme.DOUBLE,
            ProgressionScheme.TOTAL_REPS,
            ProgressionScheme.RPE_RIR
        )

        activeSchemes.forEach { scheme ->
            val viewModel = createViewModel()
            viewModel.addExercise(mockExercise1)
            viewModel.openProgressionEditor(0)

            viewModel.selectProgressionScheme(scheme)

            val draft = requireNotNull(viewModel.uiState.value.progressionEditor)
            assertEquals(scheme, draft.scheme)
            assertEquals("2.5", draft.step)
            assertEquals("10", draft.minReps)
            assertEquals("12", draft.maxReps)
            assertEquals("30", draft.totalReps)
            assertEquals("8", draft.targetRpe)
            assertEquals("0.5", draft.rpeTolerance)
            assertEquals("2", draft.stallThreshold)
            assertEquals("10", draft.backoffPercent)
            assertEquals(UnitSystem.METRIC, draft.unitSystem)
            assertNull(draft.originalStep)
            assertTrue(draft.stepWasEdited)
        }
    }

    @Test
    fun `metric step accepts decimal comma and stores canonical kilograms`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)

        viewModel.updateProgressionField(ProgressionField.STEP, "2,75")
        viewModel.saveProgressionEditor()

        val config = viewModel.uiState.value.exercises.single()
            .planExercise.progressionConfig as ProgressionConfig.Linear
        assertEquals(2.75, config.step.originalValue, 0.0)
        assertEquals(UnitSystem.METRIC, config.step.originalUnit)
        assertEquals(2.75, config.step.kilograms, 0.0)
    }

    @Test
    fun `imperial step saves original pounds and canonical kilograms`() = runTest {
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)

        val defaultDraft = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertEquals("5", defaultDraft.step)
        assertEquals(UnitSystem.IMPERIAL, defaultDraft.unitSystem)
        assertNull(defaultDraft.originalStep)
        assertTrue(defaultDraft.stepWasEdited)

        viewModel.updateProgressionField(ProgressionField.STEP, "5")
        viewModel.saveProgressionEditor()

        val config = viewModel.uiState.value.exercises.single()
            .planExercise.progressionConfig as ProgressionConfig.Linear
        assertEquals(5.0, config.step.originalValue, 0.0)
        assertEquals(UnitSystem.IMPERIAL, config.step.originalUnit)
        assertEquals(
            WeightFormatting.convertToKg(5.0, UnitSystem.IMPERIAL),
            config.step.kilograms,
            0.000001
        )
    }

    @Test
    fun `opening and saving an existing step in another display unit is lossless`() = runTest {
        val original = WeightStep(
            originalValue = 5.0,
            originalUnit = UnitSystem.IMPERIAL,
            kilograms = WeightFormatting.convertToKg(5.0, UnitSystem.IMPERIAL)
        )
        val planId = seedPlanExercise(ProgressionConfig.Linear(step = original))
        val viewModel = createViewModel(planId)
        advanceUntilIdle()

        viewModel.openProgressionEditor(0)

        val draft = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertEquals(UnitSystem.METRIC, draft.unitSystem)
        // 5 lb = 2.26796 kg, shown rounded; saving unchanged keeps the exact original step.
        assertEquals("2.3", draft.step)
        assertSame(original, draft.originalStep)
        assertFalse(draft.stepWasEdited)

        viewModel.saveProgressionEditor()

        val saved = viewModel.uiState.value.exercises.single()
            .planExercise.progressionConfig as ProgressionConfig.Linear
        assertSame(original, saved.step)
    }

    @Test
    fun `preference change does not reinterpret a dirty progression draft`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)
        viewModel.updateProgressionField(ProgressionField.STEP, "3,5")

        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        advanceUntilIdle()

        val dirtyDraft = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertEquals(UnitSystem.IMPERIAL, viewModel.uiState.value.unitSystem)
        assertEquals(UnitSystem.METRIC, dirtyDraft.unitSystem)
        assertEquals("3,5", dirtyDraft.step)

        viewModel.saveProgressionEditor()

        val saved = viewModel.uiState.value.exercises.single()
            .planExercise.progressionConfig as ProgressionConfig.Linear
        assertEquals(3.5, saved.step.originalValue, 0.0)
        assertEquals(UnitSystem.METRIC, saved.step.originalUnit)
        assertEquals(3.5, saved.step.kilograms, 0.0)

        viewModel.openProgressionEditor(0)
        val reopened = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertEquals(UnitSystem.IMPERIAL, reopened.unitSystem)
        assertSame(saved.step, reopened.originalStep)
        assertFalse(reopened.stepWasEdited)
    }

    @Test
    fun `invalid rpe config stays in editor and maps validator paths to exact fields`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.RPE_RIR)
        viewModel.updateProgressionField(ProgressionField.TARGET_RPE, "11")
        viewModel.updateProgressionField(ProgressionField.RPE_TOLERANCE, "3")

        viewModel.saveProgressionEditor()

        val draft = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertTrue(draft.errors.containsKey(ProgressionField.TARGET_RPE))
        assertTrue(draft.errors.containsKey(ProgressionField.RPE_TOLERANCE))
        assertTrue(
            viewModel.uiState.value.exercises.single()
                .planExercise.progressionConfig is ProgressionConfig.Manual
        )
    }

    @Test
    fun `double progression reports all simultaneous parse errors without changing plan state`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.DOUBLE)
        viewModel.updateProgressionField(ProgressionField.STEP, "")
        viewModel.updateProgressionField(ProgressionField.MIN_REPS, "")
        viewModel.updateProgressionField(ProgressionField.MAX_REPS, "")
        viewModel.updateProgressionField(ProgressionField.STALL_THRESHOLD, "")
        viewModel.updateProgressionField(ProgressionField.BACKOFF_PERCENT, "")

        viewModel.saveProgressionEditor()

        val draft = requireNotNull(viewModel.uiState.value.progressionEditor)
        assertEquals(
            setOf(
                ProgressionField.STEP,
                ProgressionField.MIN_REPS,
                ProgressionField.MAX_REPS,
                ProgressionField.STALL_THRESHOLD,
                ProgressionField.BACKOFF_PERCENT
            ),
            draft.errors.keys
        )
        assertEquals(
            ProgressionConfig.Manual(),
            viewModel.uiState.value.exercises.single().planExercise.progressionConfig
        )
    }

    @Test
    fun `cancel closes the editor without changing the exercise config`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)
        viewModel.updateProgressionField(ProgressionField.STEP, "4")

        viewModel.dismissProgressionEditor()

        assertNull(viewModel.uiState.value.progressionEditor)
        assertTrue(
            viewModel.uiState.value.exercises.single()
                .planExercise.progressionConfig is ProgressionConfig.Manual
        )
    }

    @Test
    fun `manual scheme changes an active config only after apply`() = runTest {
        val original = ProgressionConfig.Linear(
            step = WeightStep(2.5, UnitSystem.METRIC, 2.5),
            failurePolicy = FailurePolicy(stallThreshold = 3, backoffPercent = 12.0)
        )
        val planId = seedPlanExercise(original)
        val viewModel = createViewModel(planId)
        advanceUntilIdle()
        viewModel.openProgressionEditor(0)

        viewModel.selectProgressionScheme(ProgressionScheme.MANUAL)

        assertEquals(
            original,
            viewModel.uiState.value.exercises.single().planExercise.progressionConfig
        )

        viewModel.saveProgressionEditor()

        assertNull(viewModel.uiState.value.progressionEditor)
        assertEquals(
            ProgressionConfig.Manual(),
            viewModel.uiState.value.exercises.single().planExercise.progressionConfig
        )
    }

    @Test
    fun `savePlan revalidates configs against edited targets before repository save`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Ungültiger Plan")
        viewModel.addExercise(mockExercise1)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.DOUBLE)
        viewModel.saveProgressionEditor()
        viewModel.updateTargetReps(0, 20)

        viewModel.savePlan()
        advanceUntilIdle()

        assertEquals(0, fakePlanRepo.saveCallCount)
        assertFalse(viewModel.uiState.value.isSaved)
        assertEquals(
            com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.plans.R.string.plan_progression_incomplete, mockExercise1.name),
            viewModel.uiState.value.error
        )
    }

    @Test
    fun `an unsaved new plan survives process death`() = runTest {
        val handle = SavedStateHandle(mapOf("planId" to 0L))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.updatePlanName("Push A")
        vm.updateCategory("Kraft")
        vm.addExercise(mockExercise1)
        vm.addExercise(mockExercise2)
        vm.groupWithPrevious(1)
        vm.updateRestSeconds(0, 90)
        vm.updateTargetSetsInput(0, "")
        vm.updateTargetWeightInput(1, "72,")
        vm.openProgressionEditor(0)
        vm.selectProgressionScheme(ProgressionScheme.DOUBLE)
        vm.saveProgressionEditor()
        advanceUntilIdle()

        val restored = createViewModel(handle.afterProcessDeath())
        advanceUntilIdle()

        assertEquals(vm.uiState.value, restored.uiState.value)
        assertEquals("Push A" to 2, restored.uiState.value.planName to restored.uiState.value.exercises.size)
        assertTrue(restored.uiState.value.hasUnsavedChanges)
    }

    @Test
    fun `changes to a stored plan survive process death`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Linear(WeightStep(2.5, UnitSystem.METRIC, 2.5), successThreshold = 2))
        val handle = SavedStateHandle(mapOf("planId" to planId))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.updatePlanName("Umbenannt")
        vm.addExercise(mockExercise2)
        advanceUntilIdle()

        val restored = createViewModel(handle.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(vm.uiState.value, restored.uiState.value)

        restored.savePlan()
        advanceUntilIdle()
        val stored = fakePlanRepo.getPlanById(planId)!!
        assertEquals("Umbenannt", stored.name)
        assertEquals(listOf(1L, 2L), stored.exercises.map { it.exerciseId })
        assertEquals(2, (stored.exercises.first().progressionConfig as ProgressionConfig.Linear).successThreshold)
    }

    @Test
    fun `an open form of the individual sets survives process death`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Manual(), targetWeightKg = 100.0)
        val handle = SavedStateHandle(mapOf("planId" to planId))
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.openSetTargets(0)
        vm.rememberReference(mockExercise2)
        vm.updateSetTargetsDraft { form -> form.addWeek().update(1) { it.copy(usesPercent = true, percent = "82.", referenceId = 2L) } }
        advanceUntilIdle()

        val restored = createViewModel(handle.afterProcessDeath())
        advanceUntilIdle()

        assertEquals(vm.uiState.value, restored.uiState.value)
        assertFalse("The plan itself is unchanged", restored.uiState.value.hasUnsavedChanges)
        restored.updateSetTargetsDraft { form -> form.update(1) { it.copy(percent = "82.5") } }
        restored.applySetTargets()
        val sets = restored.uiState.value.exercises.single().planExercise.setTargets
        assertEquals("The untouched weight is not rounded", 100.0, sets.first().weightKg, 0.0)
        assertEquals(82.5 to 2L, sets[1].percent to sets[1].percentOfExerciseId)
    }

    @Test
    fun `every progression and an open progression form survive process death`() = runTest {
        val step = WeightStep(5.0, UnitSystem.IMPERIAL, WeightFormatting.convertToKg(5.0, UnitSystem.IMPERIAL))
        val policy = FailurePolicy(stallThreshold = 3, backoffPercent = 7.5)
        val configs = listOf(
            ProgressionConfig.Manual(ruleRevision = 2),
            ProgressionConfig.Linear(step, policy, ruleRevision = 1, successThreshold = 2),
            ProgressionConfig.DoubleProgression(8, 12, step, policy),
            ProgressionConfig.TotalReps(30, step, policy),
            ProgressionConfig.RpeRir(8.5, 0.5, step, policy),
            ProgressionConfig.TrainingMax(ProgressionScheme.TM_AMRAP, step, policy),
            ProgressionConfig.Invalid(ProgressionScheme.LINEAR, 9, "Schritt fehlt", rawScheme = "ALT")
        )
        val planId = fakePlanRepo.seed(TrainingPlan(name = "Alle", exercises = configs.mapIndexed { index, config ->
            PlanExercise(exerciseId = 1L, exerciseName = mockExercise1.name, orderIndex = index, progressionConfig = config)
        }))
        val handle = SavedStateHandle(mapOf("planId" to planId))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.openProgressionEditor(1)
        vm.updateProgressionField(ProgressionField.BACKOFF_PERCENT, "12,")
        advanceUntilIdle()

        val restored = createViewModel(handle.afterProcessDeath())
        advanceUntilIdle()

        assertEquals(configs, restored.uiState.value.exercises.map { it.planExercise.progressionConfig })
        assertEquals(vm.uiState.value, restored.uiState.value)
    }

    @Test
    fun `an edited cardio target survives process death`() = runTest {
        val planId = cardioPlan(CardioBlock(durationSeconds = 1200, distanceMeters = 5012.3))
        val handle = SavedStateHandle(mapOf("planId" to planId))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.updateCardioDraft(0, vm.uiState.value.exercises.single().cardio!!.draft.copy(time = "25:"))
        vm.updateTargetSetsInput(0, "2")
        advanceUntilIdle()

        val restored = createViewModel(handle.afterProcessDeath())
        advanceUntilIdle()

        assertEquals(vm.uiState.value, restored.uiState.value)
    }

    @Test
    fun `no draft comes back after saving or discarding`() = runTest {
        val handle = SavedStateHandle(mapOf("planId" to 0L))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        vm.updatePlanName("Push A")
        vm.addExercise(mockExercise1)
        advanceUntilIdle()
        val discarded = handle.afterProcessDeath()
        val saveGate = CompletableDeferred<Unit>()
        fakePlanRepo.saveGate = saveGate

        vm.savePlan()
        advanceUntilIdle()
        // The process may end before the editor learns that the plan is stored.
        assertEquals(setOf("planId"), handle.keys())
        saveGate.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSaved)
        assertEquals(setOf("planId"), handle.keys())

        val restored = createViewModel(discarded)
        advanceUntilIdle()
        assertEquals("Push A", restored.uiState.value.planName)
        restored.discardChanges()
        advanceUntilIdle()
        val again = createViewModel(discarded.afterProcessDeath())
        advanceUntilIdle()
        assertEquals("" to 0, again.uiState.value.planName to again.uiState.value.exercises.size)
    }

    @Test
    fun `the draft of a long program stays small and one that is too large is given up`() = runTest {
        val handle = SavedStateHandle(mapOf("planId" to 0L))
        val vm = createViewModel(handle)
        advanceUntilIdle()
        fun draftSize() = (handle.keys() - "planId").sumOf { handle.get<ByteArray>(it)!!.size }
        fun addLongExercise(setsPerWeek: Int) {
            vm.addExercise(mockExercise1)
            vm.updateSetTargets(vm.uiState.value.exercises.lastIndex, (1..12).flatMap { week ->
                List(setsPerWeek) { PlannedSet(reps = 5, percent = 82.5, week = week, amrap = true) }
            })
        }
        repeat(8) { addLongExercise(setsPerWeek = 6) }
        advanceUntilIdle()
        assertTrue("${draftSize()} bytes", draftSize() in 1..60_000)

        repeat(60) { addLongExercise(setsPerWeek = 8) }
        advanceUntilIdle()
        assertEquals(0, draftSize())
    }

    @Test
    fun `reorder preserves each exercises progression config`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)
        viewModel.openProgressionEditor(0)
        viewModel.selectProgressionScheme(ProgressionScheme.LINEAR)
        viewModel.saveProgressionEditor()
        viewModel.openProgressionEditor(1)
        viewModel.selectProgressionScheme(ProgressionScheme.TOTAL_REPS)
        viewModel.saveProgressionEditor()

        viewModel.moveDown(0)

        assertTrue(
            viewModel.uiState.value.exercises[0]
                .planExercise.progressionConfig is ProgressionConfig.TotalReps
        )
        assertTrue(
            viewModel.uiState.value.exercises[1]
                .planExercise.progressionConfig is ProgressionConfig.Linear
        )
    }

    @Test
    fun `target weight input uses display unit and stores canonical kilograms`() = runTest {
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addExercise(mockExercise1)

        viewModel.updateTargetWeightDisplay(0, 220.5)

        assertEquals(UnitSystem.IMPERIAL, viewModel.uiState.value.unitSystem)
        assertEquals("220.5", viewModel.uiState.value.exercises.single().targetWeightInput)
        assertEquals(
            WeightFormatting.convertToKg(220.5, UnitSystem.IMPERIAL),
            viewModel.uiState.value.exercises.single().planExercise.targetWeightKg,
            0.000001
        )
    }

    @Test
    fun `target of an assisted exercise is typed unsigned and stored negative`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.addExercise(mockExercise1.copy(category = ExerciseCategory.ASSISTIERT))

        viewModel.updateTargetWeightInput(0, "20")
        advanceUntilIdle()

        val row = viewModel.uiState.value.exercises.single()
        assertTrue(row.targetWeightIsAssistance)
        assertEquals("20", row.targetWeightInput)
        assertEquals(-20.0, row.planExercise.targetWeightKg, 0.0)

        viewModel.updateTargetWeightInput(0, "0")
        // No negative zero in the store.
        assertEquals(0.0 as Any, viewModel.uiState.value.exercises.single().planExercise.targetWeightKg as Any)
    }

    @Test
    fun `imperial target weight reopens as typed`() = runTest {
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.updatePlanName("Pfund")
        viewModel.addExercise(mockExercise1)
        viewModel.updateTargetWeightInput(0, "205")

        viewModel.savePlan()
        advanceUntilIdle()

        // 205 lb -> kg -> lb is 205.00000000000003; the field shows the rounded value.
        assertEquals("205", viewModel.uiState.value.exercises.single().targetWeightInput)
        val planId = fakePlanRepo.getAllPlans().first().single().id
        val reopened = createViewModel(planId)
        advanceUntilIdle()
        assertEquals("205", reopened.uiState.value.exercises.single().targetWeightInput)
    }

    @Test
    fun `an untouched target weight is saved exactly as stored`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Manual(), targetWeightKg = 100.0)
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        val vm = createViewModel(planId)
        advanceUntilIdle()
        assertEquals("220.5", vm.uiState.value.exercises.single().targetWeightInput.replace(',', '.'))

        vm.updatePlanName("Umbenannt")
        vm.savePlan()
        advanceUntilIdle()

        assertEquals(1, fakePlanRepo.saveCallCount)
        assertEquals(100.0, fakePlanRepo.getPlanById(planId)!!.exercises.single().targetWeightKg, 0.0)
    }

    @Test
    fun `the open form of the individual sets belongs to the editor until it is applied`() = runTest {
        val planId = seedPlanExercise(ProgressionConfig.Manual(), targetWeightKg = 80.0)
        val vm = createViewModel(planId)
        advanceUntilIdle()
        fun form() = vm.uiState.value.setTargetsEditor!!.draft

        vm.openSetTargets(0)
        assertEquals(List(3) { "80" }, form().rows.map { it.weight })
        vm.updateSetTargetsDraft { it.addWarmUp("LANGHANTEL") }
        vm.updateSetTargetsDraft { form -> form.update(0) { it.copy(weight = "") } }

        // Whatever screen is attached now, for example after turning the device, gets the same entries.
        assertEquals(listOf("", "80", "80", "80"), vm.uiState.first().setTargetsEditor!!.draft.rows.map { it.weight })
        assertTrue("Nothing is taken over yet", vm.uiState.value.exercises.single().planExercise.setTargets.isEmpty())
        assertFalse(vm.uiState.value.hasUnsavedChanges)

        vm.applySetTargets()
        assertEquals(SetTargetsProblem.VALUES, vm.uiState.value.setTargetsEditor?.problem?.problem)
        vm.updateSetTargetsDraft { form -> form.update(0) { it.copy(weight = "40") } }
        assertNull(vm.uiState.value.setTargetsEditor?.problem)
        vm.applySetTargets()

        assertNull(vm.uiState.value.setTargetsEditor)
        assertEquals(listOf(40.0, 80.0, 80.0, 80.0), vm.uiState.value.exercises.single().planExercise.setTargets.map { it.weightKg })
        assertTrue(vm.uiState.value.hasUnsavedChanges)
    }

    @Test
    fun `closing the form of the individual sets changes nothing`() = runTest {
        val vm = createViewModel(seedPlanExercise(ProgressionConfig.Manual(), targetWeightKg = 80.0))
        advanceUntilIdle()
        val before = vm.uiState.value

        vm.openSetTargets(0)
        vm.updateSetTargetsDraft { it.addWorkSet("LANGHANTEL") }
        vm.dismissSetTargets()

        assertEquals(before, vm.uiState.value)
    }

    @Test
    fun `a rejected week is shown and its problem stays while looking at other weeks`() = runTest {
        val vm = createViewModel(seedPlanExercise(ProgressionConfig.Manual(), targetWeightKg = 80.0))
        advanceUntilIdle()
        vm.openSetTargets(0)
        vm.updateSetTargetsDraft { it.addWeek() }
        vm.updateSetTargetsDraft { form -> form.update(0) { it.copy(reps = "x") } }

        vm.applySetTargets()

        assertEquals(1, vm.uiState.value.setTargetsEditor!!.draft.selectedWeek)
        vm.selectSetTargetsWeek(2)
        assertEquals(SetTargetsResult.Invalid(SetTargetsProblem.VALUES, 1), vm.uiState.value.setTargetsEditor!!.problem)
    }

    @Test
    fun `clean target weight draft follows a changed display unit`() = runTest {
        val planId = seedPlanExercise(
            config = ProgressionConfig.Manual(),
            targetWeightKg = 100.0
        )
        val viewModel = createViewModel(planId)
        advanceUntilIdle()

        assertEquals("100", viewModel.uiState.value.exercises.single().targetWeightInput)

        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        advanceUntilIdle()

        // 220.46226218 lb, rounded like every other weight field.
        assertEquals("220.5", viewModel.uiState.value.exercises.single().targetWeightInput)
        assertEquals(UnitSystem.IMPERIAL, viewModel.uiState.value.exercises.single().targetWeightInputUnit)
    }

    @Test
    fun `removeExercise removes the exercise at correct index`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)
        
        viewModel.removeExercise(0)
        
        val exercises = viewModel.uiState.value.exercises
        assertEquals(1, exercises.size)
        assertEquals(mockExercise2.id, exercises[0].exercise.id)
    }

    @Test
    fun `moveUp and moveDown swap exercise order correctly`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)
        
        // Move Kniebeuge up
        viewModel.moveUp(1)
        
        var exercises = viewModel.uiState.value.exercises
        assertEquals(mockExercise2.id, exercises[0].exercise.id)
        assertEquals(mockExercise1.id, exercises[1].exercise.id)
        
        // Move Kniebeuge down again
        viewModel.moveDown(0)
        
        exercises = viewModel.uiState.value.exercises
        assertEquals(mockExercise1.id, exercises[0].exercise.id)
        assertEquals(mockExercise2.id, exercises[1].exercise.id)
    }

    @Test
    fun `groupWithPrevious groups adjacent exercises into same superset`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)

        viewModel.groupWithPrevious(1)

        val exercises = viewModel.uiState.value.exercises
        val firstGroupId = exercises[0].planExercise.supersetGroupId
        assertNotNull(firstGroupId)
        assertEquals(firstGroupId, exercises[1].planExercise.supersetGroupId)
    }

    @Test
    fun `ungroup removes element and normalizes invalid supersets`() = runTest {
        val viewModel = createViewModel()
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)
        viewModel.addExercise(mockExercise1)

        viewModel.groupWithPrevious(1)
        viewModel.groupWithPrevious(2)
        viewModel.ungroup(1)

        val groups = viewModel.uiState.value.exercises.map { it.planExercise.supersetGroupId }
        assertEquals(listOf(null, null, null), groups)
    }

    @Test
    fun `savePlan persists compact superset group ids`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Superset Plan")
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)
        viewModel.addExercise(mockExercise1)
        viewModel.addExercise(mockExercise2)

        viewModel.groupWithPrevious(1)
        viewModel.groupWithPrevious(3)
        viewModel.savePlan()
        advanceUntilIdle()

        val savedPlan = fakePlanRepo.getAllPlans().first().first()
        val savedGroupIds = savedPlan.exercises.map { it.supersetGroupId }
        assertEquals(listOf(1, 1, 2, 2), savedGroupIds)
    }

    @Test
    fun `savePlan stores the plan in repository and updates state`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Mein Plan")
        viewModel.addExercise(mockExercise1)
        
        viewModel.savePlan()
        advanceUntilIdle() // Wait for coroutine to finish
        
        assertTrue(viewModel.uiState.value.isSaved)
        val savedPlans = fakePlanRepo.getAllPlans().first()
        // StateFlow initially is empty, after save it has 1
        assertEquals(1, savedPlans.size)
        assertEquals("Mein Plan", savedPlans[0].name)
        assertEquals(1, savedPlans[0].exercises.size)
        assertEquals(mockExercise1.id, savedPlans[0].exercises[0].exerciseId)
        // Check order indices
        assertEquals(0, savedPlans[0].exercises[0].orderIndex)
    }

    @Test
    fun `savePlan rejects an empty exercise plan`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Leerer Plan")

        viewModel.savePlan()
        advanceUntilIdle()

        assertEquals(0, fakePlanRepo.saveCallCount)
        assertFalse(viewModel.uiState.value.isSaved)
        assertEquals(com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.plans.R.string.plan_exercise_required), viewModel.uiState.value.error)
    }

    @Test
    fun `savePlan keeps editable numeric drafts and rejects invalid target input`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Zielwerte")
        viewModel.addExercise(mockExercise1)

        viewModel.updateTargetSetsInput(0, "")
        viewModel.updateTargetRepsInput(0, "2,")
        viewModel.updateTargetWeightInput(0, ".")

        assertEquals("", viewModel.uiState.value.exercises.single().targetSetsInput)
        assertEquals("2,", viewModel.uiState.value.exercises.single().targetRepsInput)
        assertEquals(".", viewModel.uiState.value.exercises.single().targetWeightInput)

        viewModel.savePlan()
        advanceUntilIdle()

        assertEquals(0, fakePlanRepo.saveCallCount)
        assertFalse(viewModel.uiState.value.isSaved)
        assertEquals(
            setOf(
                PlanExerciseNumericField.SETS,
                PlanExerciseNumericField.REPS,
                PlanExerciseNumericField.WEIGHT
            ),
            viewModel.uiState.value.targetInputErrors[0]
        )
    }

    @Test
    fun `savePlan ignores duplicate requests while save is in flight`() = runTest {
        val viewModel = createViewModel()
        viewModel.updatePlanName("Einmal speichern")
        viewModel.addExercise(mockExercise1)

        viewModel.savePlan()
        viewModel.savePlan()

        assertTrue(viewModel.uiState.value.isSaving)
        assertEquals(0, fakePlanRepo.saveCallCount)

        advanceUntilIdle()

        assertEquals(1, fakePlanRepo.saveCallCount)
        assertTrue(viewModel.uiState.value.isSaved)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun `loading a missing plan sets notFound and clears isLoading instead of spinning forever`() = runTest {
        val viewModel = createViewModel(planId = 9999L)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.notFound)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    private val dumbbellPress = Exercise(id = 3L, name = "Kurzhantel-Bankdrücken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.KURZHANTEL)
    private val machinePress = Exercise(id = 4L, name = "Maschinen-Brustpresse", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE)
    private val archivedPress = Exercise(id = 5L, name = "Alte Presse", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE, isArchived = true)

    private fun registerAlternativeCandidates() {
        listOf(dumbbellPress, machinePress, archivedPress, jogging).forEach(fakeExerciseRepo::addExercise)
    }

    private fun PlanEditorViewModel.alternativesOfRow(index: Int): List<Long> =
        uiState.value.exercises[index].planExercise.alternativeExerciseIds

    @Test
    fun `alternatives are appended in picking order without duplicates`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)

        vm.showAlternativePicker(0)
        assertEquals(0, vm.uiState.value.alternativePickerFor)
        vm.addAlternatives(0, listOf(dumbbellPress, machinePress, dumbbellPress))
        assertEquals(listOf(3L, 4L), vm.alternativesOfRow(0))

        vm.addAlternatives(0, listOf(machinePress, dumbbellPress))
        assertEquals(listOf(3L, 4L), vm.alternativesOfRow(0))
        assertNull(vm.uiState.value.alternativePickerFor)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertEquals(dumbbellPress, vm.uiState.value.alternativeExercises[3L])
    }

    @Test
    fun `the exercise itself, another kind and archived exercises are never alternatives`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)
        vm.addExercise(jogging)

        vm.addAlternatives(0, listOf(mockExercise1, jogging, archivedPress, dumbbellPress))
        assertEquals(listOf(3L), vm.alternativesOfRow(0))

        vm.addAlternatives(1, listOf(mockExercise1))
        assertEquals(emptyList<Long>(), vm.alternativesOfRow(1))
    }

    @Test
    fun `offersAsAlternative excludes self, other kind, archived and existing alternatives`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)
        vm.addAlternatives(0, listOf(dumbbellPress))

        val row = vm.uiState.value.exercises[0]
        assertFalse(row.offersAsAlternative(mockExercise1))
        assertFalse(row.offersAsAlternative(jogging))
        assertFalse(row.offersAsAlternative(archivedPress))
        assertFalse(row.offersAsAlternative(dumbbellPress))
        assertTrue(row.offersAsAlternative(machinePress))
    }

    @Test
    fun `picking nothing usable leaves the plan unchanged`() = runTest {
        registerAlternativeCandidates()
        val planId = seedPlanExercise(ProgressionConfig.Manual())
        val vm = createViewModel(planId)
        advanceUntilIdle()

        vm.showAlternativePicker(0)
        vm.addAlternatives(0, listOf(mockExercise1))

        assertEquals(emptyList<Long>(), vm.alternativesOfRow(0))
        assertFalse(vm.uiState.value.hasUnsavedChanges)
        assertNull(vm.uiState.value.alternativePickerFor)
    }

    @Test
    fun `removing an alternative keeps the order of the others`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)
        vm.addAlternatives(0, listOf(dumbbellPress, machinePress))

        vm.removeAlternative(0, 3L)
        assertEquals(listOf(4L), vm.alternativesOfRow(0))

        val before = vm.uiState.value
        vm.removeAlternative(0, 99L)
        assertSame(before, vm.uiState.value)
    }

    @Test
    fun `alternatives cannot be changed while saving or after saving`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.updatePlanName("Mit Alternativen")
        vm.addExercise(mockExercise1)
        vm.addAlternatives(0, listOf(dumbbellPress))

        vm.savePlan()
        assertTrue(vm.uiState.value.isSaving)
        vm.addAlternatives(0, listOf(machinePress))
        assertEquals(listOf(3L), vm.alternativesOfRow(0))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSaved)

        vm.addAlternatives(0, listOf(machinePress))
        vm.removeAlternative(0, 3L)
        vm.showAlternativePicker(0)
        assertEquals(listOf(3L), vm.alternativesOfRow(0))
        assertNull(vm.uiState.value.alternativePickerFor)
    }

    @Test
    fun `alternatives move with their row and leave with it`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)
        vm.addExercise(mockExercise2)
        vm.addAlternatives(0, listOf(dumbbellPress))
        vm.addAlternatives(1, listOf(machinePress))
        fun rows() = vm.uiState.value.exercises.map { it.planExercise.exerciseId to it.planExercise.alternativeExerciseIds }

        vm.moveDown(0)
        assertEquals(listOf(2L to listOf(4L), 1L to listOf(3L)), rows())

        vm.removeExercise(0)
        assertEquals(listOf(1L to listOf(3L)), rows())
    }

    @Test
    fun `the same exercise twice in a plan keeps separate alternatives`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        vm.addExercise(mockExercise1)
        vm.addExercise(mockExercise1)

        vm.addAlternatives(0, listOf(dumbbellPress))

        assertEquals(listOf(3L), vm.alternativesOfRow(0))
        assertEquals(emptyList<Long>(), vm.alternativesOfRow(1))
    }

    @Test
    fun `alternatives survive individual set targets, superset grouping and a unit change`() = runTest {
        registerAlternativeCandidates()
        val vm = createViewModel()
        advanceUntilIdle()
        vm.addExercise(mockExercise1)
        vm.addAlternatives(0, listOf(dumbbellPress))

        vm.updateSetTargets(0, listOf(PlannedSet(reps = 5, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 60.0)))
        assertEquals(2, vm.uiState.value.exercises[0].planExercise.setTargets.size)
        vm.addExercise(mockExercise2)
        vm.groupWithPrevious(1)
        assertNotNull(vm.uiState.value.exercises[0].planExercise.supersetGroupId)
        preferencesRepository.updateUnitSystem(UnitSystem.IMPERIAL)
        advanceUntilIdle()
        assertEquals(UnitSystem.IMPERIAL, vm.uiState.value.unitSystem)

        assertEquals(listOf(3L), vm.alternativesOfRow(0))
    }

    private suspend fun seedPlanWithAlternatives(alternatives: List<Long>): Long = fakePlanRepo.seed(
        TrainingPlan(
            name = "Mit Alternativen",
            exercises = listOf(
                PlanExercise(
                    exerciseId = mockExercise1.id,
                    exerciseName = mockExercise1.name,
                    orderIndex = 0,
                    targetSets = 3,
                    targetReps = 10,
                    targetWeightKg = 60.0,
                    alternativeExerciseIds = alternatives
                )
            )
        )
    )

    @Test
    fun `saved alternatives load again with names and archived state`() = runTest {
        registerAlternativeCandidates()
        val planId = seedPlanWithAlternatives(listOf(5L, 3L))
        val vm = createViewModel(planId)
        advanceUntilIdle()

        val state = vm.uiState.value
        val alts = state.alternativesOf(state.exercises[0])
        assertEquals(listOf(5L, 3L), alts.map { it.exerciseId })
        assertEquals(listOf(true, false), alts.map { it.isArchived })
        assertEquals("Kurzhantel-Bankdrücken", alts[1].exercise?.name)
        assertFalse(state.hasUnsavedChanges)
    }

    @Test
    fun `an alternative the database no longer knows loads without a name`() = runTest {
        registerAlternativeCandidates()
        val planId = seedPlanWithAlternatives(listOf(99L))
        val vm = createViewModel(planId)
        advanceUntilIdle()

        val state = vm.uiState.value
        val unknown = state.alternativesOf(state.exercises[0]).single()
        assertEquals(PlanAlternativeUi(99L, null), unknown)
        assertFalse(unknown.isArchived)
    }

    @Test
    fun `savePlan stores alternatives and an archived one stays until removed`() = runTest {
        registerAlternativeCandidates()
        val planId = seedPlanWithAlternatives(listOf(5L, 3L))
        val vm = createViewModel(planId)
        advanceUntilIdle()

        vm.addAlternatives(0, listOf(machinePress))
        vm.savePlan()
        advanceUntilIdle()
        assertEquals(listOf(5L, 3L, 4L), fakePlanRepo.getPlanById(planId)!!.exercises.single().alternativeExerciseIds)

        val again = createViewModel(planId)
        advanceUntilIdle()
        again.removeAlternative(0, 5L)
        again.savePlan()
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L), fakePlanRepo.getPlanById(planId)!!.exercises.single().alternativeExerciseIds)
    }

    private class RecordingTrainingPlanRepository : TrainingPlanRepository {
        private val delegate = FakeTrainingPlanRepository()
        var saveCallCount: Int = 0
            private set
        /** Holds back the end of a save until it is completed. */
        var saveGate: CompletableDeferred<Unit>? = null

        override fun getAllPlans(): Flow<List<TrainingPlan>> = delegate.getAllPlans()

        override suspend fun getPlanById(id: Long): TrainingPlan? = delegate.getPlanById(id)

        override suspend fun savePlan(plan: TrainingPlan): Long {
            saveCallCount++
            saveGate?.await()
            return delegate.savePlan(plan)
        }

        override suspend fun deletePlan(planId: Long) = delegate.deletePlan(planId)

        suspend fun seed(plan: TrainingPlan): Long = delegate.savePlan(plan)
    }
}
