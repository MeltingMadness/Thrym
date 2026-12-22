package com.thrym.app.presentation.workout

import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.LoadPrefillSource
import androidx.lifecycle.SavedStateHandle
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.DeloadMode
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionGenerationResult
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.fakes.FakeAppPreferencesRepository
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeStatisticsRepository
import com.thrym.app.fakes.FakeTrainingPlanRepository
import com.thrym.app.fakes.FakeWorkoutRepository
import com.thrym.shared.workout.SessionExerciseOrderCodec
import com.thrym.shared.workout.SessionOrderMove
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import com.thrym.shared.workout.SessionSetBadge
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.confirmVerified
import io.mockk.verify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveWorkoutViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var workoutRepo: FakeWorkoutRepository
    private lateinit var exerciseRepo: FakeExerciseRepository
    private lateinit var statsRepo: FakeStatisticsRepository
    private lateinit var planRepo: FakeTrainingPlanRepository
    private lateinit var progressionRepo: ProgressionRepository
    private lateinit var progressionTargets: MutableStateFlow<List<WorkoutPlanTarget>>
    private lateinit var prefsRepo: FakeAppPreferencesRepository
    private var progressionGenerateCalls = 0
    private var progressionGenerateError: Throwable? = null
    private var progressionGenerateGate: CompletableDeferred<Unit>? = null
    private var progressionGenerationResult = ProgressionGenerationResult(
        insertedCount = 0,
        reviewItemCount = 0,
        pendingCount = 0
    )
    private val finishCallLog = mutableListOf<String>()

    private val testExercise = Exercise(
        id = 1L,
        name = "Bankdruecken",
        primaryMuscleGroup = MuscleGroup.BRUST,
        category = ExerciseCategory.LANGHANTEL
    )

    private val sessionId = 1L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        workoutRepo = FakeWorkoutRepository()
        exerciseRepo = FakeExerciseRepository()
        statsRepo = FakeStatisticsRepository()
        planRepo = FakeTrainingPlanRepository()
        progressionRepo = mockk(relaxed = true)
        progressionTargets = MutableStateFlow(emptyList())
        every { progressionRepo.observeTargetsForSession(any()) } returns progressionTargets
        coEvery { progressionRepo.generateOutcomesForSession(any()) } coAnswers {
            val generatedSessionId = firstArg<Long>()
            progressionGenerateCalls += 1
            finishCallLog += if (workoutRepo.getSessionById(generatedSessionId)?.endTime != null) {
                "finish:$generatedSessionId"
            } else {
                "generate-before-finish:$generatedSessionId"
            }
            finishCallLog += "generate:$generatedSessionId"
            progressionGenerateGate?.await()
            progressionGenerateError?.let { throw it }
            progressionGenerationResult
        }
        prefsRepo = FakeAppPreferencesRepository()

        exerciseRepo.addExercise(testExercise)
        workoutRepo.addSession(
            WorkoutSession(id = sessionId, startTime = LocalDateTime.now()),
            isActive = true
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        statistics: StatisticsRepository = statsRepo,
        gamification: com.thrym.app.domain.repository.GamificationRepository = com.thrym.app.fakes.FakeGamificationRepository(),
        trainingMaxes: com.thrym.app.fakes.FakeTrainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId)),
        preferences: com.thrym.app.domain.repository.AppPreferencesRepository = prefsRepo
    ): ActiveWorkoutViewModel {
        return ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statistics, progressionRepo, preferences, gamification, trainingMaxRepository = trainingMaxes, strings = com.thrym.app.fakes.TestUiStrings)
    }

    /** A set of [testExercise] (or [exerciseId]) as the statistics repository returns it for the record rules. */
    private fun exerciseSet(
        id: Long,
        sessionId: Long,
        reps: Int,
        weightKg: Double,
        setType: SetType = SetType.NORMAL,
        exerciseId: Long = testExercise.id
    ) =
        WorkoutSet(
            id = id,
            sessionId = sessionId,
            exerciseId = exerciseId,
            setNumber = 1,
            reps = reps,
            weightKg = weightKg,
            setType = setType,
            completedAt = LocalDateTime.of(2026, 10, 1, 18, 0).plusMinutes(id)
        )

    private fun withMockedAppLoggerWarnings(block: () -> Unit) {
        mockkObject(AppLogger)
        try {
            every { AppLogger.w(any(), any(), any()) } returns Unit
            block()
        } finally {
            unmockkObject(AppLogger)
        }
    }

    // --- Satzmarken ---

    private fun TestScope.setBadgesWithSetOf100Kg(excluded: Boolean): Map<Long, SessionSetBadge> {
        statsRepo.addExerciseSet(exerciseSet(id = 50L, sessionId = 99L, reps = 6, weightKg = 80.0))
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 51L, sessionId = sessionId, exerciseId = testExercise.id, setNumber = 1,
                reps = 10, weightKg = 100.0, excludedFromExerciseHistory = excluded
            )
        )
        val vm = createViewModel()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.setBadges.collect { } }
        return vm.setBadges.value
    }

    @Test
    fun `setBadges markiert keine Saetze, die nicht zum Verlauf zaehlen`() = runTest {
        assertTrue(setBadgesWithSetOf100Kg(excluded = true).isEmpty())
    }

    @Test
    fun `setBadges markiert gezaehlte Saetze ueber dem Verlauf`() = runTest {
        assertTrue(51L in setBadgesWithSetOf100Kg(excluded = false))
    }

    // --- Log Set ---

    @Test
    fun `logSet speichert rpe korrekt wenn IntensitySystem ist RPE`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "8.5")

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(8.5, sets[0].rpe)
    }

    @Test
    fun `logSet rechnet rir um in rpe wenn IntensitySystem ist RIR`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RIR)
        val vm = createViewModel()

        // 1.5 RIR = 8.5 RPE
        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "1.5")

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(8.5, sets[0].rpe)
    }

    @Test
    fun `logSet weist ungueltige intensitaet zurueck`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "abc")

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertTrue(sets.isEmpty())
        assertNotNull(vm.uiState.value.error)
        collector.cancel()
    }

    @Test
    fun `logSet weist nicht endliche und ausserhalb liegende RPE-Werte zurueck`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        listOf("0", "11", "NaN", "Infinity").forEach { value ->
            vm.logSet(
                exerciseId = 1L,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL,
                intensity = value
            )
        }

        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
        assertNotNull(vm.uiState.value.error)
        collector.cancel()
    }

    @Test
    fun `logSet weist RIR ausserhalb des gueltigen Bereichs zurueck`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RIR)
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.logSet(
            exerciseId = 1L,
            reps = 10,
            weightKg = 80.0,
            setType = SetType.NORMAL,
            intensity = "10"
        )

        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
        assertNotNull(vm.uiState.value.error)
        collector.cancel()
    }

    @Test
    fun `logSet ignoriert intensitaet wenn IntensitySystem aus ist`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.OFF)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "8.5")

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(null, sets[0].rpe)
    }

    @Test
    fun `logSet akzeptiert Komma als Dezimaltrennzeichen fuer Intensitaet`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "8,5")

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(8.5, sets[0].rpe)
    }

    @Test
    fun `logSet erstellt Satz korrekt`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(1, sets.size)
        assertEquals(10, sets[0].reps)
        assertEquals(80.0, sets[0].weightKg, 0.01)
        assertEquals(1, sets[0].setNumber)
    }

    @Test
    fun `logSet vergibt bei schnellen Folgeaufrufen fortlaufende Setnummern`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        vm.logSet(exerciseId = 1L, reps = 8, weightKg = 85.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val sets = workoutRepo.getSetsForSessionList(sessionId).sortedBy { it.setNumber }
        assertEquals(listOf(1, 2), sets.map { it.setNumber })
    }

    @Test
    fun `logSet emittiert NewRecords mit Wert und bisheriger Bestmarke und schreibt keine PRs`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val earlier = exerciseSet(id = 50L, sessionId = 99L, reps = 6, weightKg = 80.0)
        val logged = exerciseSet(id = 51L, sessionId = sessionId, reps = 10, weightKg = 100.0)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } returnsMany listOf(listOf(earlier), listOf(earlier, logged))
        val vm = createViewModel(stats)
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()

        // Alle Rekorde eines Satzes kommen gebuendelt als eine Meldung, Volumen nie live.
        val event = emitted.single() as WorkoutEvent.NewRecords
        assertEquals(testExercise.name, event.exerciseName)
        assertEquals(listOf(RecordType.MAX_WEIGHT, RecordType.MAX_E1RM, RecordType.MAX_REPS), event.records.map { it.type })
        val expected = listOf(100.0 to 80.0, 100.0 * (1 + 10 / 30.0) to 80.0 * (1 + 6 / 30.0), 10.0 to 6.0)
        event.records.zip(expected).forEach { (record, values) ->
            assertEquals(values.first, record.value, 1e-9)
            assertEquals(values.second, record.previous, 1e-9)
        }
        assertTrue(event.records.none { it.addedLoad })
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }
        coVerify(exactly = 0) { stats.getRecordsForExercisesList(any()) }

        eventCollector.cancel()
    }

    @Test
    fun `logSet bei Eigengewicht zaehlt das Gewicht als Zusatzlast und meldet kein e1RM`() = runTest {
        val pullUp = Exercise(id = 2L, name = "Klimmzuege", primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.EIGENGEWICHT)
        exerciseRepo.addExercise(pullUp)
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val earlier = exerciseSet(id = 50L, sessionId = 99L, reps = 8, weightKg = 10.0, exerciseId = pullUp.id)
        val logged = exerciseSet(id = 51L, sessionId = sessionId, reps = 10, weightKg = 12.5, exerciseId = pullUp.id)
        coEvery { stats.getSetsForExerciseList(pullUp.id) } returnsMany listOf(listOf(earlier), listOf(earlier, logged))
        val vm = createViewModel(stats)
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = pullUp.id, reps = 10, weightKg = 12.5)
        testDispatcher.scheduler.advanceUntilIdle()

        // Ein e1RM der Zusatzlast allein sagt nichts ueber die Uebung; die Meldung zeigt die Last.
        val event = emitted.single() as WorkoutEvent.NewRecords
        assertEquals(pullUp.name, event.exerciseName)
        assertEquals(listOf(RecordType.MAX_WEIGHT, RecordType.MAX_REPS), event.records.map { it.type })
        assertEquals(listOf(12.5 to 10.0, 10.0 to 8.0), event.records.map { it.value to it.previous })
        assertTrue(event.records.all { it.addedLoad })

        eventCollector.cancel()
    }

    @Test
    fun `logSet emittiert kein NewRecords beim ersten Training einer Uebung`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val logged = exerciseSet(id = 51L, sessionId = sessionId, reps = 10, weightKg = 100.0)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } returnsMany listOf(emptyList(), listOf(logged))
        val vm = createViewModel(stats)
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()

        // Ohne fruehere Bestmarke ist nichts gefallen; die Werte zeigt erst der Abschluss.
        assertEquals(1, workoutRepo.getSetsForSessionList(sessionId).size)
        assertTrue(emitted.isEmpty())

        eventCollector.cancel()
    }

    @Test
    fun `langsamer Event-Collector blockiert das Loggen des naechsten Satzes nicht`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val earlier = exerciseSet(id = 50L, sessionId = 99L, reps = 6, weightKg = 80.0)
        val logged = exerciseSet(id = 51L, sessionId = sessionId, reps = 10, weightKg = 100.0)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } returnsMany listOf(listOf(earlier), listOf(earlier, logged))
        val vm = createViewModel(stats)
        // Wie die Snackbar im Screen: jedes Event haelt den Collector an.
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.events.collect { awaitCancellation() }
        }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, workoutRepo.getSetsForSessionList(sessionId).size)
        assertTrue(vm.uiState.value.logInFlightByExercise.values.none { it > 0 })

        eventCollector.cancel()
    }

    @Test
    fun `logSet emittiert kein NewRecords wenn kein Record verbessert wurde`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val earlier = exerciseSet(id = 50L, sessionId = 99L, reps = 12, weightKg = 120.0)
        val logged = exerciseSet(id = 51L, sessionId = sessionId, reps = 10, weightKg = 100.0)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } returnsMany listOf(listOf(earlier), listOf(earlier, logged))
        val vm = createViewModel(stats)
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(emitted.isEmpty())
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }

        eventCollector.cancel()
    }

    @Test
    fun `logSet fuehrt Mutation aus wenn PR-Snapshot fehlschlaegt`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } throws
            IllegalStateException("stats boom")
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            workoutRepo,
            exerciseRepo,
            stats,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        withMockedAppLoggerWarnings {
            vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
            testDispatcher.scheduler.advanceUntilIdle()
        }

        assertEquals(1, workoutRepo.addSetCallCount)
        assertEquals(1, workoutRepo.getSetsForSessionList(sessionId).size)
        assertTrue(emitted.isEmpty())
        assertNull(vm.uiState.value.error)
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }

        eventCollector.cancel()
    }

    @Test
    fun `Warmup-Satz no PR comparison and no PR write`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            workoutRepo,
            exerciseRepo,
            stats,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 50.0, setType = SetType.WARMUP)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(emitted.isEmpty())
        coVerify(exactly = 0) { stats.getSetsForExerciseList(any()) }
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }

        eventCollector.cancel()
    }

    @Test
    fun `logSet haelt mutationMutex bis der Record-Vergleich abgeschlossen ist`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val comparisonGate = CompletableDeferred<Unit>()
        var statsCallCount = 0
        coEvery { stats.getSetsForExerciseList(testExercise.id) } coAnswers {
            statsCallCount++
            if (statsCallCount == 1) {
                emptyList()
            } else {
                comparisonGate.await()
                emptyList()
            }
        }
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            workoutRepo,
            exerciseRepo,
            stats,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        val addedSetId = workoutRepo.getSetsForSessionList(sessionId).first().id

        // The record comparison is still blocked inside the mutex, so a queued delete
        // must not run before it completes.
        vm.deleteSet(addedSetId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, workoutRepo.deleteSetCallCount)

        comparisonGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.deleteSetCallCount)
        assertTrue(emitted.isEmpty())

        eventCollector.cancel()
    }

    @Test
    fun `Setnummer wird nach Delete monoton fortgesetzt`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        vm.logSet(exerciseId = 1L, reps = 8, weightKg = 85.0)

        val beforeDelete = workoutRepo.getSetsForSessionList(sessionId)
        vm.deleteSet(beforeDelete.first { it.setNumber == 1 }.id)

        vm.logSet(exerciseId = 1L, reps = 6, weightKg = 90.0)

        val after = workoutRepo.getSetsForSessionList(sessionId).sortedBy { it.setNumber }
        assertEquals(listOf(2, 3), after.map { it.setNumber })
    }

    // --- Load distribution ---

    @Test
    fun `logSet mit Lastverteilung speichert die drei Teile und ihre Summe`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 0.0, loadParts = LoadParts(20.0, 20.0, 10.0))

        val set = workoutRepo.getSetsForSessionList(sessionId).single()
        assertEquals(50.0, set.weightKg, 0.0)
        assertEquals(LoadParts(20.0, 20.0, 10.0), set.loadParts)
    }

    @Test
    fun `logSet weist negative Teile der Lastverteilung zurueck`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 0.0, loadParts = LoadParts(20.0, -5.0, 10.0))

        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
    }

    @Test
    fun `updateSet aendert Teile oder verwirft sie bei neuer Summe ohne Teile`() = runTest {
        val vm = createViewModel()
        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 0.0, loadParts = LoadParts(20.0, 20.0, 10.0))
        val logged = workoutRepo.getSetsForSessionList(sessionId).single()

        // Other reps, same total: the distribution stays.
        vm.updateSet(setId = logged.id, reps = 8, weightKg = 50.0)
        assertEquals(LoadParts(20.0, 20.0, 10.0), workoutRepo.getSetsForSessionList(sessionId).single().loadParts)

        vm.updateSet(setId = logged.id, reps = 8, weightKg = 0.0, loadParts = LoadParts(25.0, 20.0, 10.0))
        val corrected = workoutRepo.getSetsForSessionList(sessionId).single()
        assertEquals(55.0, corrected.weightKg, 0.0)
        assertEquals(LoadParts(25.0, 20.0, 10.0), corrected.loadParts)

        // A new total without parts drops the stale distribution.
        vm.updateSet(setId = logged.id, reps = 8, weightKg = 60.0)
        val plain = workoutRepo.getSetsForSessionList(sessionId).single()
        assertEquals(60.0, plain.weightKg, 0.0)
        assertNull(plain.loadParts)
    }

    @Test
    fun `loadDistributionPrefill nimmt den gleichen Satz des letzten Trainings`() {
        val previous = listOf(
            exerciseSet(id = 1, sessionId = 9, reps = 10, weightKg = 50.0)
                .withLoadPartsAndTotal(LoadParts(20.0, 20.0, 10.0)),
            exerciseSet(id = 2, sessionId = 9, reps = 10, weightKg = 40.0).copy(setNumber = 2)
        )

        val first = loadDistributionPrefill(currentSets = emptyList(), previousSets = previous, fallbackTotalKg = 0.0)
        assertEquals(LoadParts(20.0, 20.0, 10.0), first.parts)
        assertEquals(LoadPrefillSource.PREVIOUS_SAME_SET, first.source)

        val second = loadDistributionPrefill(currentSets = previous.take(1), previousSets = previous, fallbackTotalKg = 0.0)
        assertEquals(LoadParts(0.0, 40.0, 0.0), second.parts)
    }

    // --- Update Set ---

    @Test
    fun `updateSet behaelt vorhandenes RPE wenn IntensitySystem aus ist`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "8.5")
        val logged = workoutRepo.getSetsForSessionList(sessionId).first()

        // User switches intensity tracking off before editing the set; the (hidden)
        // intensity UI now sends a blank string, which must not wipe out the RPE.
        prefsRepo.updateIntensitySystem(IntensitySystem.OFF)
        vm.updateSet(setId = logged.id, reps = 12, weightKg = 82.5, intensity = "")

        val updated = workoutRepo.getSetsForSessionList(sessionId).first { it.id == logged.id }
        assertEquals(12, updated.reps)
        assertEquals(82.5, updated.weightKg, 0.01)
        assertEquals(8.5, updated.rpe)
    }

    @Test
    fun `updateSet loescht RPE wenn Intensitaetsfeld absichtlich geleert wird`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, setType = SetType.NORMAL, intensity = "8.5")
        val logged = workoutRepo.getSetsForSessionList(sessionId).first()

        // Intensity tracking stays on, user clears the field intentionally.
        vm.updateSet(setId = logged.id, reps = 10, weightKg = 80.0, intensity = "")

        val updated = workoutRepo.getSetsForSessionList(sessionId).first { it.id == logged.id }
        assertNull(updated.rpe)
    }

    @Test
    fun `updateSet akzeptiert Komma als Dezimaltrennzeichen fuer Intensitaet`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        val logged = workoutRepo.getSetsForSessionList(sessionId).first()

        vm.updateSet(setId = logged.id, reps = 10, weightKg = 80.0, intensity = "9,0")

        val updated = workoutRepo.getSetsForSessionList(sessionId).first { it.id == logged.id }
        assertEquals(9.0, updated.rpe)
    }

    @Test
    fun `updateSet weist ungueltige Intensitaet zurueck und behaelt Bearbeitung`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, intensity = "8.0")
        val logged = workoutRepo.getSetsForSessionList(sessionId).single()

        vm.updateSet(setId = logged.id, reps = 12, weightKg = 82.5, intensity = "NaN")

        val unchanged = workoutRepo.getSetsForSessionList(sessionId).single()
        assertEquals(10, unchanged.reps)
        assertEquals(80.0, unchanged.weightKg, 0.01)
        assertEquals(8.0, unchanged.rpe)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, vm.uiState.value.updateSuccessCountBySet[logged.id] ?: 0)
        assertNotNull(vm.uiState.value.error)
        collector.cancel()
    }

    @Test
    fun `updateSet mit negativem oder nicht-endlichem Gewicht persistiert nicht`() = runTest {
        val vm = createViewModel()
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 901L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL,
                completedAt = LocalDateTime.now()
            )
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.updateSet(setId = 901L, reps = 10, weightKg = -5.0)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.updateSet(setId = 901L, reps = 10, weightKg = Double.POSITIVE_INFINITY)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.updateSet(setId = 901L, reps = 10, weightKg = Double.NaN)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, workoutRepo.updateSetCallCount)
        val stored = workoutRepo.getSetsForSessionList(sessionId).first { it.id == 901L }
        assertEquals(10, stored.reps)
        assertEquals(80.0, stored.weightKg, 0.01)
        assertNotNull(vm.uiState.value.error)

        collector.cancel()
    }

    @Test
    fun `negatives Gewicht wird nur bei Uebungen mit Koerpergewicht gespeichert`() = runTest {
        val assisted = Exercise(id = 2L, name = "Klimmzug", primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.ASSISTIERT)
        exerciseRepo.addExercise(assisted)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = -20.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
        assertNotNull(vm.uiState.value.error)

        vm.logSet(exerciseId = assisted.id, reps = 8, weightKg = -20.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(-20.0, workoutRepo.getSetsForSessionList(sessionId).single().weightKg, 0.0)

        collector.cancel()
    }

    // --- Finish Workout ---

    @Test
    fun `finishWorkout beendet Session`() = runTest {
        val vm = createViewModel()

        vm.finishWorkout()

        val activeSession = workoutRepo.getActiveSession()
        assertTrue(activeSession == null)
    }

    // --- Delete Set ---

    @Test
    fun `deleteSet entfernt Satz`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)

        val sets = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(1, sets.size)

        vm.deleteSet(sets[0].id)

        val setsAfter = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(0, setsAfter.size)
    }

    @Test
    fun `deleteSet meldet SetDeleted und undoDeleteSet stellt den Satz wieder her`() = runTest {
        val vm = createViewModel()
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        val original = workoutRepo.getSetsForSessionList(sessionId).single()

        vm.deleteSet(original.id)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
        assertEquals(WorkoutEvent.SetDeleted(original.id, original.setNumber), emitted.filterIsInstance<WorkoutEvent.SetDeleted>().single())

        vm.undoDeleteSet(original.id)
        testDispatcher.scheduler.advanceUntilIdle()
        val restored = workoutRepo.getSetsForSessionList(sessionId).single()
        assertEquals(original.copy(id = restored.id), restored)

        // Ein zweites Rueckgaengig ohne neues Loeschen legt nichts doppelt an.
        vm.undoDeleteSet(original.id)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, workoutRepo.getSetsForSessionList(sessionId).size)

        eventCollector.cancel()
    }

    @Test
    fun `deleteSet meldet die Nummer der Zeile, auch beim Wiederholen`() = runTest {
        val vm = createViewModel()
        val deleted = mutableListOf<WorkoutEvent.SetDeleted>()
        backgroundScope.launch(testDispatcher) {
            vm.events.collect { if (it is WorkoutEvent.SetDeleted) deleted += it }
        }
        repeat(3) { vm.logSet(exerciseId = 1L, reps = 8, weightKg = 80.0) }
        val sets = workoutRepo.getSetsForSessionList(sessionId)
        // The simple view and plan rows count positions: once set 1 is gone, set 2 is row 1.
        vm.deleteSet(sets[0].id, shownNumber = 1)
        vm.deleteSet(sets[1].id, shownNumber = 1)
        workoutRepo.failDeleteSet = true
        vm.deleteSet(sets[2].id, shownNumber = 1)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.failDeleteSet = false
        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(sets.map { WorkoutEvent.SetDeleted(it.id, 1) }, deleted)
    }

    @Test
    fun `undoDeleteSet stellt den genannten Satz wieder her, auch wenn danach ein weiterer geloescht wurde`() = runTest {
        val vm = createViewModel()
        val deleted = mutableListOf<WorkoutEvent.SetDeleted>()
        backgroundScope.launch(testDispatcher) {
            vm.events.collect { if (it is WorkoutEvent.SetDeleted) deleted += it }
        }
        listOf(80.0, 81.0, 82.0).forEach { vm.logSet(exerciseId = 1L, reps = 8, weightKg = it) }
        testDispatcher.scheduler.advanceUntilIdle()
        val sets = workoutRepo.getSetsForSessionList(sessionId)
        vm.deleteSet(sets[2].id)
        vm.deleteSet(sets[1].id)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(3, 2), deleted.map { it.setNumber })

        // The message about set 3 still shows first; the one about set 2 waits behind it.
        suspend fun weights() = workoutRepo.getSetsForSessionList(sessionId).map { it.weightKg }.sorted()
        vm.undoDeleteSet(deleted[0].setId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(80.0, 82.0), weights())
        vm.undoDeleteSet(deleted[1].setId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(80.0, 81.0, 82.0), weights())
    }

    @Test
    fun `loadCompletionRecords liefert die Saetze aller Einheiten mit ihrem Abschlussstand`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val vm = createViewModel(stats)
        assertNull(vm.completionRecordInputs.value)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)
        val finishedEarlier = 2L
        val unfinishedEarlier = 3L
        workoutRepo.addSession(
            WorkoutSession(id = finishedEarlier, startTime = LocalDateTime.now().minusDays(3), endTime = LocalDateTime.now().minusDays(3).plusHours(1))
        )
        val today = workoutRepo.getSetsForSessionList(sessionId).single()
        val earlier = exerciseSet(id = 50L, sessionId = finishedEarlier, reps = 6, weightKg = 80.0)
        val abandoned = exerciseSet(id = 60L, sessionId = unfinishedEarlier, reps = 6, weightKg = 90.0, setType = SetType.WARMUP)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } returns listOf(today, earlier, abandoned)

        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()

        val inputs = vm.completionRecordInputs.value!!.associateBy { it.id }
        assertEquals(setOf(today.id, 50L, 60L), inputs.keys)
        assertEquals(true, inputs.getValue(today.id).sessionFinished)
        assertEquals(true, inputs.getValue(50L).sessionFinished)
        assertEquals(false, inputs.getValue(60L).sessionFinished)
        assertEquals("WARMUP", inputs.getValue(60L).setType)
        assertEquals(
            today.completedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            inputs.getValue(today.id).completedAtEpochMillis
        )
        coVerify(exactly = 0) { stats.getRecordsForExercisesList(any()) }
    }

    private fun celebrationOf(xp: Long) = com.thrym.shared.gamification.SessionCelebration(
        xp = xp.toInt(),
        entries = listOf(com.thrym.shared.gamification.XpEntry(com.thrym.shared.gamification.XpSource.TRAINING, 1, xp.toInt())),
        before = com.thrym.shared.gamification.LevelCurve.progress(0L),
        after = com.thrym.shared.gamification.LevelCurve.progress(xp),
        levelUp = null
    )

    @Test
    fun `loadCompletionRecords holt die Feier des Trainings nur einmal`() = runTest {
        prefsRepo.updateGamificationEnabled(true)
        val gamification = com.thrym.app.fakes.FakeGamificationRepository(celebration = celebrationOf(100L))
        val vm = createViewModel(gamification = gamification)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)

        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()
        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(100, vm.completionCelebration.value?.xp)
        assertEquals(listOf(sessionId), gamification.celebratedSessions)
    }

    @Test
    fun `nach einem Prozessende geht dieselbe Feier weiter statt einer zweiten ohne Aufstieg`() = runTest {
        prefsRepo.updateGamificationEnabled(true)
        val after = com.thrym.shared.gamification.LevelCurve.progress(340L)
        val first = com.thrym.shared.gamification.SessionCelebration(
            xp = 140,
            entries = listOf(
                com.thrym.shared.gamification.XpEntry(com.thrym.shared.gamification.XpSource.TRAINING, 1, 100),
                com.thrym.shared.gamification.XpEntry(com.thrym.shared.gamification.XpSource.RECORD, 1, 40)
            ),
            before = com.thrym.shared.gamification.LevelCurve.progress(200L),
            after = after,
            levelUp = com.thrym.shared.gamification.LevelUp(com.thrym.shared.gamification.LevelUpKind.TIER, after)
        )
        val gamification = com.thrym.app.fakes.FakeGamificationRepository(celebration = first)
        val handle = SavedStateHandle(mapOf("sessionId" to sessionId))
        val vm = createViewModel(gamification = gamification, savedStateHandle = handle)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)
        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(first, vm.completionCelebration.value)

        // The first call moved the celebrated sum past the level-up, a second one finds none.
        gamification.celebration = first.copy(levelUp = null)
        val restored = createViewModel(
            gamification = gamification,
            savedStateHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        )
        restored.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(first, restored.completionCelebration.value)
        assertEquals(listOf(sessionId), gamification.celebratedSessions)
    }

    @Test
    fun `endet der Prozess vor dem gespeicherten Ergebnis, vergleicht die Feier wieder mit dem alten Stand`() = runTest {
        for (before in listOf(200L, null)) {
            val prefs = object : com.thrym.app.domain.repository.AppPreferencesRepository by prefsRepo {
                var celebrated = before
                override suspend fun readCelebratedXp() = celebrated
            }
            prefs.updateGamificationEnabled(true)
            val gamification = com.thrym.app.fakes.FakeGamificationRepository(celebration = celebrationOf(100L))
            val handle = SavedStateHandle(mapOf("sessionId" to sessionId))
            // The app is left while the celebration is being worked out: this is what was saved.
            var saved = emptyMap<String, Any?>()
            gamification.onCelebrate = {
                saved = handle.keys().associateWith { handle.get<Any?>(it) }
                prefs.celebrated = 340L
            }
            workoutRepo.finishWorkout(sessionId)
            createViewModel(gamification = gamification, savedStateHandle = handle, preferences = prefs).loadCompletionRecords()
            testDispatcher.scheduler.advanceUntilIdle()

            createViewModel(gamification = gamification, savedStateHandle = SavedStateHandle(saved), preferences = prefs).loadCompletionRecords()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(listOf(before, before), gamification.celebratedXp)
        }
    }

    @Test
    fun `ausgeschaltete Spielelemente holen keine Feier`() = runTest {
        prefsRepo.updateGamificationEnabled(false)
        val gamification = com.thrym.app.fakes.FakeGamificationRepository(celebration = celebrationOf(100L))
        val vm = createViewModel(gamification = gamification)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)

        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.completionCelebration.value)
        assertEquals(emptyList<Long>(), gamification.celebratedSessions)
    }

    @Test
    fun `eine fehlgeschlagene Feier laesst die Rekorde laden`() = runTest {
        val gamification = object : com.thrym.app.domain.repository.GamificationRepository by com.thrym.app.fakes.FakeGamificationRepository() {
            override suspend fun celebrate(sessionId: Long, celebratedXp: Long?) = throw IllegalStateException("xp boom")
        }
        val vm = createViewModel(gamification = gamification)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)

        withMockedAppLoggerWarnings {
            vm.loadCompletionRecords()
            testDispatcher.scheduler.advanceUntilIdle()
        }

        assertNull(vm.completionCelebration.value)
        assertNotNull(vm.completionRecordInputs.value)
    }

    @Test
    fun `loadCompletionRecords laedt nichts fuer ein laufendes Training`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val vm = createViewModel(stats)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.loadCompletionRecords()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.completionRecordInputs.value)
    }

    @Test
    fun `init loads exercises from plan when planId is provided`() = runTest {
        // Setup a training plan
        val planId = 99L
        val exercise1 = Exercise(id = 10L, name = "Kniebeugen", primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.LANGHANTEL)
        val exercise2 = Exercise(id = 20L, name = "Beinpresse", primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.MASCHINE)
        exerciseRepo.addExercise(exercise1)
        exerciseRepo.addExercise(exercise2)

        val plan = com.thrym.app.domain.model.TrainingPlan(
            id = planId,
            name = "Leg Day",
            exercises = listOf(
                com.thrym.app.domain.model.PlanExercise(
                    exerciseId = 10L,
                    orderIndex = 0,
                    supersetGroupId = 1,
                    targetSets = 3,
                    targetReps = 10,
                    targetWeightKg = 100.0
                ),
                com.thrym.app.domain.model.PlanExercise(
                    exerciseId = 20L,
                    orderIndex = 1,
                    supersetGroupId = 1,
                    targetSets = 3,
                    targetReps = 12,
                    targetWeightKg = 150.0
                )
            )
        )
        planRepo.savePlan(plan)
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 991L,
                exerciseId = exercise1.id,
                orderIndex = 0,
                planId = planId,
                supersetGroupId = 1,
                reps = 10,
                weightKg = 100.0
            ),
            snapshotTarget(
                id = 992L,
                exerciseId = exercise2.id,
                orderIndex = 1,
                planId = planId,
                supersetGroupId = 1,
                reps = 12,
                weightKg = 150.0
            )
        )

        // Create ViewModel with planId
        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId))
        val vm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)

        val collector = backgroundScope.launch { vm.uiState.collect() }
        testDispatcher.scheduler.advanceUntilIdle()

        // Check if exercises are loaded
        val state = vm.uiState.value
        assertEquals(2, state.exercisesWithSets.size)
        assertEquals("Kniebeugen", state.exercisesWithSets[0].exercise.name)
        assertEquals(3, state.exercisesWithSets[0].planTarget?.target?.sets)
        assertEquals(1, state.exercisesWithSets[0].supersetGroupId)
        assertEquals("Beinpresse", state.exercisesWithSets[1].exercise.name)
        assertEquals(1, state.exercisesWithSets[1].supersetGroupId)
        
        collector.cancel()
    }

    @Test
    fun `uiState shows previous completed session data per exercise`() = runTest {
        val previousSessionId = 99L
        workoutRepo.addSession(
            WorkoutSession(
                id = previousSessionId,
                startTime = LocalDateTime.now().minusDays(2),
                endTime = LocalDateTime.now().minusDays(2).plusHours(1),
                durationSeconds = 3600
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 900L,
                sessionId = previousSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 75.0,
                setType = SetType.WARMUP
            )
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 901L,
                sessionId = previousSessionId,
                exerciseId = testExercise.id,
                setNumber = 2,
                reps = 6,
                weightKg = 90.0,
                setType = SetType.NORMAL
            )
        )

        val vm = createViewModel()
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val exerciseState = vm.uiState.value.exercisesWithSets.first()
        assertNotNull(exerciseState.previousSession)
        assertEquals(previousSessionId, exerciseState.previousSession!!.sessionId)
        assertEquals(90.0, exerciseState.previousSession!!.lastWorkSetWeightKg ?: 0.0, 0.01)
        assertEquals(2, exerciseState.previousSession!!.sets.size)

        collector.cancel()
    }

    @Test
    fun `previous session hint ignores active session and warmup-only history`() = runTest {
        val previousSessionId = 77L
        workoutRepo.addSession(
            WorkoutSession(
                id = previousSessionId,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                durationSeconds = 3600
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 700L,
                sessionId = previousSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 40.0,
                setType = SetType.WARMUP
            )
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 701L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 110.0,
                setType = SetType.NORMAL
            )
        )

        val vm = createViewModel()
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(previousSessionId, previous!!.sessionId)
        assertNull(previous.lastWorkSetWeightKg)

        collector.cancel()
    }

    @Test
    fun `previous session hint prefers last completed session of same plan even if another plan is newer`() = runTest {
        val targetPlanId = 55L
        val otherPlanId = 77L
        val samePlanSessionId = 201L
        val otherPlanSessionId = 202L

        workoutRepo.addSession(
            WorkoutSession(
                id = samePlanSessionId,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                durationSeconds = 3600,
                planId = targetPlanId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 801L,
                sessionId = samePlanSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 82.5,
                setType = SetType.NORMAL
            )
        )

        workoutRepo.addSession(
            WorkoutSession(
                id = otherPlanSessionId,
                startTime = LocalDateTime.now().minusDays(1),
                endTime = LocalDateTime.now().minusDays(1).plusHours(1),
                durationSeconds = 3600,
                planId = otherPlanId
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 802L,
                sessionId = otherPlanSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 5,
                weightKg = 95.0,
                setType = SetType.NORMAL
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to targetPlanId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(samePlanSessionId, previous!!.sessionId)
        assertEquals(82.5, previous.lastWorkSetWeightKg ?: 0.0, 0.01)

        collector.cancel()
    }

    @Test
    fun `previous session hint separates normal plan from meta plan history by default`() = runTest {
        val planId = 55L
        val normalSessionId = 301L
        val metaSessionId = 302L

        workoutRepo.addSession(
            WorkoutSession(
                id = normalSessionId,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = null
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 901L,
                sessionId = normalSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )

        workoutRepo.addSession(
            WorkoutSession(
                id = metaSessionId,
                startTime = LocalDateTime.now().minusDays(1),
                endTime = LocalDateTime.now().minusDays(1).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 902L,
                sessionId = metaSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 6,
                weightKg = 95.0,
                setType = SetType.NORMAL
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf("sessionId" to sessionId, "planId" to planId)
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(normalSessionId, previous!!.sessionId)
        assertEquals(80.0, previous.lastWorkSetWeightKg ?: 0.0, 0.01)

        collector.cancel()
    }

    @Test
    fun `previous session hint picks matching meta plan subcontext by default`() = runTest {
        val planId = 55L
        val metaASessionId = 401L
        val metaBSessionId = 402L

        workoutRepo.addSession(
            WorkoutSession(
                id = metaASessionId,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 911L,
                sessionId = metaASessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 82.5,
                setType = SetType.NORMAL
            )
        )

        workoutRepo.addSession(
            WorkoutSession(
                id = metaBSessionId,
                startTime = LocalDateTime.now().minusDays(1),
                endTime = LocalDateTime.now().minusDays(1).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 501L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 912L,
                sessionId = metaBSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 6,
                weightKg = 95.0,
                setType = SetType.NORMAL
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to planId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(metaASessionId, previous!!.sessionId)
        assertEquals(82.5, previous.lastWorkSetWeightKg ?: 0.0, 0.01)

        collector.cancel()
    }

    @Test
    fun `previous session hint shares history across contexts when setting enabled`() = runTest {
        prefsRepo.updateShareWeightHistoryAcrossContexts(true)
        val planId = 55L
        val normalSessionId = 501L
        val metaSessionId = 502L

        workoutRepo.addSession(
            WorkoutSession(
                id = normalSessionId,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = null
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 921L,
                sessionId = normalSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )

        workoutRepo.addSession(
            WorkoutSession(
                id = metaSessionId,
                startTime = LocalDateTime.now().minusDays(1),
                endTime = LocalDateTime.now().minusDays(1).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 501L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 922L,
                sessionId = metaSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 6,
                weightKg = 95.0,
                setType = SetType.NORMAL
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to planId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(metaSessionId, previous!!.sessionId)
        assertEquals(95.0, previous.lastWorkSetWeightKg ?: 0.0, 0.01)

        collector.cancel()
    }

    @Test
    fun `other preference changes do not reload previous session history`() = runTest {
        val vm = createViewModel()
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val callsBefore = workoutRepo.getPreviousSessionDataForExercisesCallCount
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        prefsRepo.updateUnitSystem(com.thrym.app.domain.model.UnitSystem.IMPERIAL)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(callsBefore, workoutRepo.getPreviousSessionDataForExercisesCallCount)
        collector.cancel()
    }

    @Test
    fun `previous session hint ties equal start times to higher session id`() = runTest {
        val planId = 55L
        val olderSessionId = 601L
        val newerSessionId = 602L
        val sameStartTime = LocalDateTime.now().minusDays(2)

        workoutRepo.addSession(
            WorkoutSession(
                id = olderSessionId,
                startTime = sameStartTime,
                endTime = sameStartTime.plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 931L,
                sessionId = olderSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )

        workoutRepo.addSession(
            WorkoutSession(
                id = newerSessionId,
                startTime = sameStartTime,
                endTime = sameStartTime.plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 932L,
                sessionId = newerSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 6,
                weightKg = 95.0,
                setType = SetType.NORMAL
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to planId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        vm.addExercise(testExercise)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertEquals(newerSessionId, previous!!.sessionId)
        assertEquals(95.0, previous.lastWorkSetWeightKg ?: 0.0, 0.01)

        collector.cancel()
    }

    // --- Previous final-set target indicator ---

    @Test
    fun `lastWorkSetReachedTarget returns true when target was reached`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertTrue(lastWorkSetReachedTarget(target, listOf(previousSet(8, 80.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns true when target was exceeded`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertTrue(lastWorkSetReachedTarget(target, listOf(previousSet(9, 85.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false when reps are below target`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(7, 90.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false when weight is below target`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(8, 79.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false for percentages of a training max`() {
        val target = previousPlanTarget(reps = 5, weightKg = 75.0).copy(
            setTargets = listOf(PlannedSet(reps = 5, weightKg = 75.0, percent = 75.0, trainingMaxKg = 100.0))
        )

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(5, 90.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false when target is missing`() {
        assertFalse(lastWorkSetReachedTarget(null, listOf(previousSet(8, 80.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false when weight target is zero`() {
        val target = previousPlanTarget(reps = 8, weightKg = 0.0)

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(8, 90.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false when reps target is zero`() {
        val target = previousPlanTarget(reps = 0, weightKg = 80.0)

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(8, 90.0))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false for warmup-only history`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertFalse(lastWorkSetReachedTarget(target, listOf(previousSet(8, 80.0, warmup = true))))
    }

    @Test
    fun `lastWorkSetReachedTarget returns false without previous sets`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertFalse(lastWorkSetReachedTarget(target, emptyList()))
    }

    @Test
    fun `lastWorkSetReachedTarget evaluates last non-warmup set even when warmup comes last`() {
        val target = previousPlanTarget(reps = 8, weightKg = 80.0)

        assertTrue(
            lastWorkSetReachedTarget(
                target,
                listOf(previousSet(8, 80.0), previousSet(5, 60.0, warmup = true))
            )
        )
    }

    @Test
    fun `previous session indicator is true when last work set reached current targets`() = runTest {
        val planId = 55L
        val previousSessionId = 701L
        workoutRepo.addSession(
            WorkoutSession(
                id = previousSessionId,
                startTime = LocalDateTime.now().minusDays(2),
                endTime = LocalDateTime.now().minusDays(2).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 951L,
                sessionId = previousSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        planRepo.savePlan(
            com.thrym.app.domain.model.TrainingPlan(
                id = planId,
                name = "Push Day",
                exercises = listOf(
                    com.thrym.app.domain.model.PlanExercise(
                        exerciseId = testExercise.id,
                        orderIndex = 0,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = 80.0
                    )
                )
            )
        )
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 551L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                planId = planId,
                reps = 8,
                weightKg = 80.0
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to planId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertTrue(previous!!.lastWorkSetReachedTarget)

        collector.cancel()
    }

    @Test
    fun `previous session indicator is false when last work set missed current target`() = runTest {
        val planId = 55L
        val previousSessionId = 702L
        workoutRepo.addSession(
            WorkoutSession(
                id = previousSessionId,
                startTime = LocalDateTime.now().minusDays(2),
                endTime = LocalDateTime.now().minusDays(2).plusHours(1),
                durationSeconds = 3600,
                planId = planId,
                metaPlanId = 500L
            ),
            isActive = false
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 952L,
                sessionId = previousSessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 6,
                weightKg = 90.0,
                setType = SetType.NORMAL
            )
        )
        planRepo.savePlan(
            com.thrym.app.domain.model.TrainingPlan(
                id = planId,
                name = "Push Day",
                exercises = listOf(
                    com.thrym.app.domain.model.PlanExercise(
                        exerciseId = testExercise.id,
                        orderIndex = 0,
                        targetSets = 3,
                        targetReps = 8,
                        targetWeightKg = 80.0
                    )
                )
            )
        )
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 551L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                planId = planId,
                reps = 8,
                weightKg = 80.0
            )
        )

        val savedStateHandle = SavedStateHandle(
            mapOf(
                "sessionId" to sessionId,
                "planId" to planId,
                "metaPlanId" to 500L
            )
        )
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val previous = vm.uiState.value.exercisesWithSets.first().previousSession
        assertNotNull(previous)
        assertFalse(previous!!.lastWorkSetReachedTarget)

        collector.cancel()
    }

    @Test
    fun `resuming active workout loads existing exercises from sets`() = runTest {
        // Setup existing set for the active session (simulating a resumed workout)
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 100L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 50.0,
                setType = SetType.NORMAL
            )
        )

        val vm = createViewModel()
        
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, state.exercisesWithSets.size)
        assertEquals(testExercise.id, state.exercisesWithSets[0].exercise.id)
        assertEquals(1, state.exercisesWithSets[0].sets.size)
        
        collector.cancel()
    }

    @Test
    fun `resuming active workout reconciles exercises from sets without duplicates`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 101L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 8,
                weightKg = 70.0,
                setType = SetType.NORMAL
            )
        )

        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val firstIds = vm.uiState.value.exercisesWithSets.map { it.exercise.id }
        testDispatcher.scheduler.advanceUntilIdle()
        val secondIds = vm.uiState.value.exercisesWithSets.map { it.exercise.id }

        assertEquals(listOf(testExercise.id), firstIds)
        assertEquals(firstIds, secondIds)
        assertEquals(secondIds.distinct().size, secondIds.size)

        collector.cancel()
    }

    @Test
    fun `rest timer nutzt Planpause pro Uebung auch ohne feste Dauer`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(false)
        val secondExercise = Exercise(
            id = 2L,
            name = "Rudern",
            primaryMuscleGroup = MuscleGroup.RUECKEN,
            category = ExerciseCategory.KURZHANTEL
        )
        exerciseRepo.addExercise(secondExercise)
        val planId = 88L
        planRepo.savePlan(
            com.thrym.app.domain.model.TrainingPlan(
                id = planId,
                name = "Superset",
                exercises = listOf(
                    com.thrym.app.domain.model.PlanExercise(
                        exerciseId = testExercise.id, orderIndex = 0, supersetGroupId = 1,
                        targetSets = 3, targetReps = 8, targetWeightKg = 80.0, restSeconds = 45
                    ),
                    com.thrym.app.domain.model.PlanExercise(
                        exerciseId = secondExercise.id, orderIndex = 1, supersetGroupId = 1,
                        targetSets = 3, targetReps = 8, targetWeightKg = 30.0
                    )
                )
            )
        )
        progressionTargets.value = listOf(
            snapshotTarget(id = 881L, exerciseId = testExercise.id, orderIndex = 0, planId = planId, supersetGroupId = 1, weightKg = 80.0)
                .copy(restSeconds = 45),
            snapshotTarget(id = 882L, exerciseId = secondExercise.id, orderIndex = 1, planId = planId, supersetGroupId = 1, weightKg = 30.0)
        )

        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId))
        val vm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(key = WorkoutExerciseKey.Planned(881L), exerciseId = testExercise.id, reps = 8, weightKg = 80.0)
        vm.logSet(key = WorkoutExerciseKey.Planned(882L), exerciseId = secondExercise.id, reps = 8, weightKg = 30.0)
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 60.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val timers = vm.uiState.value.restTimers
        // The plan value counts down although the global switch is off.
        assertEquals(45, timers.getValue(WorkoutExerciseKey.Planned(881L)).durationSeconds)
        // The superset partner without its own value follows the global setting (counts up).
        assertEquals(0, timers.getValue(WorkoutExerciseKey.Planned(882L)).durationSeconds)
        // Ad-hoc exercises always follow the global setting.
        assertEquals(0, timers.getValue(WorkoutExerciseKey.AdHoc(testExercise.id)).durationSeconds)

        prefsRepo.updateAutoRestTimerEnabled(true)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.logSet(key = WorkoutExerciseKey.Planned(882L), exerciseId = secondExercise.id, reps = 8, weightKg = 30.0)
        vm.logSet(key = WorkoutExerciseKey.Planned(881L), exerciseId = testExercise.id, reps = 8, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(120, vm.uiState.value.restTimers.getValue(WorkoutExerciseKey.Planned(882L)).durationSeconds)
        assertEquals(45, vm.uiState.value.restTimers.getValue(WorkoutExerciseKey.Planned(881L)).durationSeconds)

        collector.cancel()
    }

    @Test
    fun `rest timer endet nach letztem geplanten Arbeitssatz mit Countdown`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        val planId = 88L
        val plan = com.thrym.app.domain.model.TrainingPlan(
            id = planId,
            name = "Push Day",
            exercises = listOf(
                com.thrym.app.domain.model.PlanExercise(
                    exerciseId = testExercise.id,
                    orderIndex = 0,
                    targetSets = 2,
                    targetReps = 8,
                    targetWeightKg = 80.0
                )
            )
        )
        planRepo.savePlan(plan)
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 881L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                planId = planId,
                sets = 2,
                reps = 8,
                weightKg = 80.0
            )
        )

        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId))
        val vm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(WorkoutExerciseKey.Planned(881L) in vm.uiState.value.restTimers)

        // Reaching the planned count cancels the previous pause.
        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(WorkoutExerciseKey.Planned(881L) !in vm.uiState.value.restTimers)

        // Extra sets beyond the target must not restart a pause.
        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(WorkoutExerciseKey.Planned(881L) !in vm.uiState.value.restTimers)

        collector.cancel()
    }

    @Test
    fun `rest timer endet nach letztem geplanten Arbeitssatz ohne feste Dauer`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(false)
        val planId = 88L
        val plan = com.thrym.app.domain.model.TrainingPlan(
            id = planId,
            name = "Push Day",
            exercises = listOf(
                com.thrym.app.domain.model.PlanExercise(
                    exerciseId = testExercise.id,
                    orderIndex = 0,
                    targetSets = 2,
                    targetReps = 8,
                    targetWeightKg = 80.0
                )
            )
        )
        planRepo.savePlan(plan)
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 881L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                planId = planId,
                sets = 2,
                reps = 8,
                weightKg = 80.0
            )
        )

        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId))
        val vm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(WorkoutExerciseKey.Planned(881L) in vm.uiState.value.restTimers)

        // Reaching the planned count cancels the previous pause.
        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(WorkoutExerciseKey.Planned(881L) !in vm.uiState.value.restTimers)

        // Extra sets beyond the target must not restart a pause.
        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(WorkoutExerciseKey.Planned(881L) !in vm.uiState.value.restTimers)

        collector.cancel()
    }

    @Test
    fun `rest timer counts failure work sets against the deload target`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        prefsRepo.updateDeloadMode(DeloadMode.HALVE_SET_VOLUME)
        val planId = 89L
        progressionTargets.value = listOf(
            snapshotTarget(
                id = 891L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                planId = planId,
                sets = 4
            )
        )

        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId)),
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val key = WorkoutExerciseKey.Planned(891L)
        vm.logSet(key = key, exerciseId = testExercise.id, reps = 8, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(key in vm.uiState.value.restTimers)

        // A set performed to failure still completes one effective work slot.
        vm.logSet(
            key = key,
            exerciseId = testExercise.id,
            reps = 5,
            weightKg = 80.0,
            setType = SetType.FAILURE
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(key !in vm.uiState.value.restTimers)

        collector.cancel()
    }

    @Test
    fun `warmup Satz startet keinen Rest Timer und raeumt bestehenden`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 50.0, setType = SetType.WARMUP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.uiState.value.restTimers.isEmpty())

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0, setType = SetType.NORMAL)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(WorkoutExerciseKey.AdHoc(testExercise.id) in vm.uiState.value.restTimers)

        // A subsequent warmup set cancels the pending timer for the same exercise.
        vm.logSet(exerciseId = testExercise.id, reps = 5, weightKg = 40.0, setType = SetType.WARMUP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(WorkoutExerciseKey.AdHoc(testExercise.id) !in vm.uiState.value.restTimers)

        collector.cancel()
    }

    @Test
    fun `finishWorkout raeumt laufende Rest Timer`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(WorkoutExerciseKey.AdHoc(testExercise.id) in vm.uiState.value.restTimers)

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.restTimers.isEmpty())

        collector.cancel()
    }

    @Test
    fun `hinzugefuegte Uebungen ueberleben Prozesstod ueber SavedStateHandle`() = runTest {
        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId))
        val vm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.addExercise(testExercise)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(testExercise.id), vm.uiState.value.exercisesWithSets.map { it.exercise.id })
        collector.cancel()

        // Simulate process death + recreation: a new ViewModel instance is created
        // with the same (restored) SavedStateHandle, before any sets exist.
        val restoredVm = ActiveWorkoutViewModel(savedStateHandle, workoutRepo, exerciseRepo, statsRepo, progressionRepo, prefsRepo, com.thrym.app.fakes.FakeGamificationRepository(), trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(), strings = com.thrym.app.fakes.TestUiStrings)
        val restoredCollector = backgroundScope.launch { restoredVm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            listOf(testExercise.id),
            restoredVm.uiState.value.exercisesWithSets.map { it.exercise.id }
        )

        restoredCollector.cancel()
    }

    @Test
    fun `rest timer state uses instant and dismisses per exercise independently`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        val secondExercise = Exercise(
            id = 2L,
            name = "Schraegbankdruecken",
            primaryMuscleGroup = MuscleGroup.BRUST,
            category = ExerciseCategory.KURZHANTEL
        )
        exerciseRepo.addExercise(secondExercise)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)
        vm.logSet(exerciseId = secondExercise.id, reps = 12, weightKg = 32.5)
        testDispatcher.scheduler.advanceUntilIdle()

        val restTimers = vm.uiState.value.restTimers
        val firstKey = WorkoutExerciseKey.AdHoc(testExercise.id)
        val secondKey = WorkoutExerciseKey.AdHoc(secondExercise.id)
        assertEquals(setOf(firstKey, secondKey), restTimers.keys)
        val firstTimer: RestTimerUi = restTimers.getValue(firstKey)
        val secondTimer: RestTimerUi = restTimers.getValue(secondKey)
        assertTrue(firstTimer.startTime.epochSecond > 0)
        assertTrue(secondTimer.startTime.epochSecond > 0)
        assertEquals(120, firstTimer.durationSeconds)
        assertEquals(120, secondTimer.durationSeconds)

        vm.dismissRestTimer(firstKey)

        val afterDismiss = vm.uiState.value.restTimers
        assertTrue(firstKey !in afterDismiss)
        assertTrue(secondKey in afterDismiss)

        collector.cancel()
    }

    @Test
    fun `rest timer survives ViewModel recreation through durable preference state`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        prefsRepo.updateDefaultRestTimeSeconds(180)
        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to sessionId))
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        val key = WorkoutExerciseKey.AdHoc(testExercise.id)
        val persistedTimer = vm.uiState.value.restTimers.getValue(key)

        // A new ViewModel models process death while the DataStore-backed preferences object
        // remains available to the recreated activity.
        val restoredVm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val restoredCollector = backgroundScope.launch { restoredVm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        val restoredTimer = restoredVm.uiState.value.restTimers.getValue(key)
        // DataStore persists epoch milliseconds, so nanoseconds from Instant.now() are
        // intentionally normalized at the persistence boundary.
        assertEquals(persistedTimer.startTime.toEpochMilli(), restoredTimer.startTime.toEpochMilli())
        assertEquals(persistedTimer.durationSeconds, restoredTimer.durationSeconds)

        collector.cancel()
        restoredCollector.cancel()
    }

    @Test
    fun `new timer wins when restore cleanup is still waiting`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        val sessionStartEpochMillis = workoutRepo.getSessionById(sessionId)!!
            .startTime
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        // A malformed payload makes restore schedule a durable cleanup. Gate that cleanup so
        // logging can race it; the ViewModel must serialize the cleanup before the new timer.
        prefsRepo.writeRestTimerState(sessionId, "$sessionStartEpochMillis#malformed")
        val readGate = CompletableDeferred<Unit>()
        val clearGate = CompletableDeferred<Unit>()
        prefsRepo.restTimerReadGate = readGate
        prefsRepo.restTimerClearGate = clearGate

        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)

        readGate.complete(Unit)
        testDispatcher.scheduler.runCurrent()
        // Restore is currently waiting inside the durable cleanup. The new timer has not been
        // allowed to mutate state yet, which proves that the same mutex covers both paths.
        assertTrue(vm.uiState.value.restTimers.isEmpty())

        clearGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        val key = WorkoutExerciseKey.AdHoc(testExercise.id)
        assertTrue(key in vm.uiState.value.restTimers)
        assertNotNull(prefsRepo.readRestTimerState(sessionId))
        collector.cancel()
    }

    @Test
    fun `missing session sets phase Missing and clears Loading`() = runTest {
        val savedStateHandle = SavedStateHandle(mapOf("sessionId" to 98765L))
        val vm = ActiveWorkoutViewModel(
            savedStateHandle,
            workoutRepo,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(ActiveWorkoutSessionPhase.Missing, vm.uiState.value.sessionPhase)

        collector.cancel()
    }

    @Test
    fun `logSet failure releases lock and retry persists exactly one set`() = runTest {
        workoutRepo.failAddSet = true
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, submissionId = 321L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.addSetCallCount)
        assertTrue(workoutRepo.getSetsForSessionList(sessionId).isEmpty())
        assertNull(vm.uiState.value.logInFlightByExercise[WorkoutExerciseKey.AdHoc(1L)])
        val error = vm.uiState.value.error
        assertNotNull(error)
        assertTrue(error!!.retry is WorkoutRetryDescriptor.LogSet)
        assertEquals(321L, (error.retry as WorkoutRetryDescriptor.LogSet).submissionId)

        workoutRepo.failAddSet = false
        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, workoutRepo.addSetCallCount)
        val persisted = workoutRepo.getSetsForSessionList(sessionId)
        assertEquals(1, persisted.size)
        assertEquals(10, persisted[0].reps)
        assertEquals(80.0, persisted[0].weightKg, 0.01)
        assertNull(vm.uiState.value.error)
        assertTrue(321L in vm.uiState.value.logSuccessSubmissions)

        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(2, workoutRepo.addSetCallCount)

        collector.cancel()
    }

    @Test
    fun `a set logged again by hand withdraws the retry of its failed save`() = runTest {
        workoutRepo.failAddSet = true
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm.uiState.value.error)

        // Another exercise does not touch the open retry.
        workoutRepo.failAddSet = false
        vm.logSet(exerciseId = 2L, reps = 10, weightKg = 40.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm.uiState.value.error)

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.error)
        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, workoutRepo.getSetsForSessionList(sessionId).count { it.exerciseId == 1L })

        collector.cancel()
    }

    @Test
    fun `updateSet bei reps kleiner gleich 0 persistiert nicht und behaelt Bearbeitung`() = runTest {
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        val logged = workoutRepo.getSetsForSessionList(sessionId).first()

        vm.updateSet(setId = logged.id, reps = 0, weightKg = 90.0, intensity = "")
        testDispatcher.scheduler.advanceUntilIdle()

        // Nothing was persisted...
        assertEquals(0, workoutRepo.updateSetCallCount)
        val unchanged = workoutRepo.getSetsForSessionList(sessionId).first()
        assertEquals(10, unchanged.reps)
        assertEquals(80.0, unchanged.weightKg, 0.01)
        // ...but the user gets an error while the edit row remains open for correction.
        assertNotNull(vm.uiState.value.error)
        assertEquals(0, vm.uiState.value.updateSuccessCountBySet[logged.id] ?: 0)

        collector.cancel()
    }

    @Test
    fun `finishWorkout with zero sets discards session via deleteSession`() = runTest {
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.showFinishDialog()
        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.deleteSessionCallCount)
        assertEquals(0, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, progressionGenerateCalls)
        assertNull(workoutRepo.getSessionById(sessionId))
        assertFalse(vm.uiState.value.showFinishDialog)
        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)

        collector.cancel()
    }

    @Test
    fun `finishing takes over training max increases only with the setting`() = runTest {
        every { progressionRepo.observeReviewItems(any()) } returns MutableStateFlow(emptyList())
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 400L, sessionId = sessionId, exerciseId = testExercise.id, setNumber = 1, reps = 10, weightKg = 80.0
            )
        )
        val trainingMaxes = com.thrym.app.fakes.FakeTrainingMaxRepository()
        prefsRepo.updateAutoApplyProgression(false)
        createViewModel(trainingMaxes = trainingMaxes).finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, trainingMaxes.automaticIncreaseCalls)

        // A finished workout is evaluated again when it is opened.
        prefsRepo.updateAutoApplyProgression(true)
        createViewModel(trainingMaxes = trainingMaxes)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, trainingMaxes.automaticIncreaseCalls)
    }

    @Test
    fun `finishing takes over only suggestions above the plan target`() = runTest {
        fun suggestion(id: Long, orderIndex: Int, proposedKg: Double) = com.thrym.app.domain.model.ProgressionSuggestion(
            id = id,
            sourceTarget = WorkoutPlanTarget(
                id = 30L + orderIndex, sessionId = sessionId, planId = 10L, exerciseId = testExercise.id,
                orderIndex = orderIndex, supersetGroupId = null,
                target = ProgressionTarget(3, 8, 100.0), config = ProgressionConfig.Manual()
            ),
            outcome = com.thrym.app.domain.model.ProgressionOutcome.ProposeChange(
                sourceTarget = ProgressionTarget(3, 8, 100.0),
                proposedTarget = ProgressionTarget(3, 8, proposedKg),
                reasonCode = com.thrym.app.domain.model.ProgressionReasonCode.LOAD_ADVANCED,
                streakEffect = com.thrym.app.domain.model.ProgressionStreakEffect.RESET
            ),
            countedSets = emptyList(),
            status = com.thrym.app.domain.model.ProgressionSuggestionStatus.PENDING,
            wasEdited = false,
            finalTarget = null,
            createdAtEpochMillis = 0L,
            decidedAtEpochMillis = null
        )
        every { progressionRepo.observeReviewItems(any()) } returns MutableStateFlow(
            listOf(suggestion(1L, 0, proposedKg = 82.5), suggestion(2L, 1, proposedKg = 102.5))
        )
        workoutRepo.addSetDirectly(exerciseSet(id = 400L, sessionId = sessionId, reps = 8, weightKg = 80.0))
        prefsRepo.updateAutoApplyProgression(true)

        createViewModel().finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { progressionRepo.acceptSuggestions(mapOf(2L to ProgressionTarget(3, 8, 102.5))) }
    }

    @Test
    fun `finishing offers the training max of this workout and leaves older ones to the meta plan`() = runTest {
        fun open(exerciseId: Long, sourceSessionId: Long) = com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion(
            metaPlanId = null,
            suggestion = com.thrym.shared.trainingmax.TrainingMaxSuggestion(
                exerciseId = exerciseId,
                scheme = "TM_AMRAP",
                currentKg = 80.0,
                suggested = com.thrym.shared.trainingmax.TrainingMaxChange.INCREASE,
                reason = com.thrym.shared.trainingmax.TrainingMaxReason.REPS_REACHED,
                increasedKg = 82.5,
                reducedKg = 72.5,
                decisionNotBefore = 1L,
                sourceSessionId = sourceSessionId,
                topSetReps = 3
            )
        )
        exerciseRepo.addExercise(testExercise.copy(id = 2L, name = "Kniebeuge"))
        workoutRepo.addSetDirectly(exerciseSet(id = 400L, sessionId = sessionId, reps = 3, weightKg = 80.0))
        val trainingMaxes = com.thrym.app.fakes.FakeTrainingMaxRepository().apply {
            suggestions.value = listOf(open(testExercise.id, sessionId), open(2L, sessionId + 1))
        }
        val vm = createViewModel(trainingMaxes = trainingMaxes)
        assertTrue(vm.trainingMaxReview.state.value.isEmpty)

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(testExercise.id), vm.trainingMaxReview.state.value.items.map { it.suggestion.exerciseId })
    }

    @Test
    fun `only the workout that ended the cycle offers its training maxes`() = runTest {
        val program = 7L
        val started = LocalDateTime.now().minusHours(1)
        val startedAt = started.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        suspend fun offeredAfter(workoutId: Long, newCycleStartedAt: Long): List<Long> {
            workoutRepo.addSession(WorkoutSession(id = workoutId, startTime = started, planId = 3L, metaPlanId = program), isActive = true)
            workoutRepo.addSetDirectly(exerciseSet(id = workoutId * 10, sessionId = workoutId, reps = 3, weightKg = 80.0))
            val trainingMaxes = com.thrym.app.fakes.FakeTrainingMaxRepository().apply {
                programs.value = listOf(com.thrym.shared.trainingmax.ProgramStatus(program, 2, 1, 3, emptyList()))
                suggestions.value = listOf(
                    com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion(
                        metaPlanId = program,
                        suggestion = com.thrym.shared.trainingmax.TrainingMaxSuggestion(
                            exerciseId = testExercise.id, scheme = "TM_CYCLE", currentKg = 80.0,
                            suggested = com.thrym.shared.trainingmax.TrainingMaxChange.INCREASE,
                            reason = com.thrym.shared.trainingmax.TrainingMaxReason.CYCLE_COMPLETED,
                            increasedKg = 82.5, reducedKg = 72.5, decisionNotBefore = newCycleStartedAt
                        )
                    )
                )
            }
            val vm = createViewModel(
                trainingMaxes = trainingMaxes, savedStateHandle = SavedStateHandle(mapOf("sessionId" to workoutId))
            )
            vm.finishWorkout()
            testDispatcher.scheduler.advanceUntilIdle()
            return vm.trainingMaxReview.state.value.items.map { it.suggestion.exerciseId }
        }

        assertEquals(listOf(testExercise.id), offeredAfter(50L, newCycleStartedAt = startedAt + 1_000))
        // Postponed there, they wait at the meta plan and not after each workout of the new cycle.
        assertEquals(emptyList<Long>(), offeredAfter(51L, newCycleStartedAt = startedAt))
    }

    @Test
    fun `finishWorkout with sets calls finishWorkout instead of deleteSession`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 400L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, workoutRepo.deleteSessionCallCount)
        assertEquals(1, progressionGenerateCalls)
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `finishWorkout mit pendierenden Vorschlaegen oeffnet das Review`() = runTest {
        progressionGenerationResult = ProgressionGenerationResult(
            insertedCount = 2,
            reviewItemCount = 2,
            pendingCount = 2
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 401L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(WorkoutFinishState.ReviewReady(sessionId), vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `finishWorkout mit nur informativen Outcomes oeffnet das Review statt still zu schliessen`() = runTest {
        // Der Coach hat bewertet (KEEP_TARGET / INSUFFICIENT_DATA) und informative
        // Zeilen eingefuegt, aber es gibt keine Entscheidungen: trotzdem Review zeigen.
        progressionGenerationResult = ProgressionGenerationResult(
            insertedCount = 2,
            reviewItemCount = 0,
            pendingCount = 0
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 402L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(WorkoutFinishState.ReviewReady(sessionId), vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `finishWorkout ohne Outcomes schliesst weiterhin still`() = runTest {
        // Freies Training ohne Plan / bereits generierte Outcomes: kein Review.
        progressionGenerationResult = ProgressionGenerationResult(
            insertedCount = 0,
            reviewItemCount = 0,
            pendingCount = 0
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 403L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `two finish taps while finish is suspended complete and generate exactly once in order`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 405L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        val finishGate = CompletableDeferred<Unit>()
        val callLog = mutableListOf<String>()
        val gatedWorkoutRepo = object : WorkoutRepository by workoutRepo {
            var finishCalls = 0

            override suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput>) {
                finishCalls += 1
                finishGate.await()
                workoutRepo.finishWorkout(sessionId, decisions)
                callLog += "finish:$sessionId"
            }
        }
        var generateCalls = 0
        val gatedProgressionRepo = mockk<ProgressionRepository>(relaxed = true)
        every { gatedProgressionRepo.observeTargetsForSession(any()) } returns MutableStateFlow(emptyList())
        coEvery { gatedProgressionRepo.generateOutcomesForSession(any()) } coAnswers {
            val generatedSessionId = firstArg<Long>()
            generateCalls += 1
            callLog += "generate:$generatedSessionId"
            ProgressionGenerationResult(insertedCount = 0, reviewItemCount = 0, pendingCount = 0)
        }
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            gatedWorkoutRepo,
            exerciseRepo,
            statsRepo,
            gatedProgressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.finishWorkout()
        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, gatedWorkoutRepo.finishCalls)
        assertEquals(0, generateCalls)

        finishGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, gatedWorkoutRepo.finishCalls)
        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertEquals(1, generateCalls)
        assertEquals(listOf("finish:$sessionId", "generate:$sessionId"), callLog)
        collector.cancel()
    }

    @Test
    fun `workout is durably finished before progression generation starts`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 410L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        progressionGenerateGate = CompletableDeferred()
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("finish:$sessionId", "generate:$sessionId"), finishCallLog.take(2))
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        assertEquals(WorkoutFinishState.Generating, vm.uiState.value.finishState)

        progressionGenerateGate?.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()
        collector.cancel()
    }

    @Test
    fun `generation result with review items becomes ReviewReady`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 420L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        progressionGenerationResult = ProgressionGenerationResult(
            insertedCount = 2,
            reviewItemCount = 2,
            pendingCount = 1
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(WorkoutFinishState.ReviewReady(sessionId), vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `generation result without review items becomes CompletedWithoutReview`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 430L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        progressionGenerationResult = ProgressionGenerationResult(
            insertedCount = 0,
            reviewItemCount = 0,
            pendingCount = 0
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `generation failure leaves workout completed and exposes retry plus later state`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 440L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        progressionGenerateError = IOException("disk failure must not be rendered")
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        val state = vm.uiState.value.finishState
        assertTrue(state is WorkoutFinishState.GenerationFailed)
        assertEquals(sessionId, (state as WorkoutFinishState.GenerationFailed).sessionId)
        collector.cancel()
    }

    @Test
    fun `generation retry does not finish workout a second time`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 450L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0
            )
        )
        progressionGenerateError = IOException("disk")
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()
        progressionGenerateError = null
        vm.retryProgressionGeneration()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertEquals(2, progressionGenerateCalls)
        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)
        collector.cancel()
    }

    @Test
    fun `finishWorkout failure keeps dialog and session and retry finishes exactly once`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 500L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        workoutRepo.failFinishWorkout = true
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.showFinishDialog()
        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertTrue(vm.uiState.value.showFinishDialog)
        assertNotNull(workoutRepo.getSessionById(sessionId))
        assertEquals(WorkoutFinishState.Idle, vm.uiState.value.finishState)
        val error = vm.uiState.value.error
        assertNotNull(error)
        assertTrue(error!!.retry is WorkoutRetryDescriptor.FinishWorkout)

        workoutRepo.failFinishWorkout = false
        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, workoutRepo.finishWorkoutCallCount)
        assertFalse(vm.uiState.value.showFinishDialog)
        assertEquals(WorkoutFinishState.CompletedWithoutReview, vm.uiState.value.finishState)
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)

        collector.cancel()
    }

    @Test
    fun `finishWorkout vor logSet verhindert nachtraeglichen Insert`() = runTest {
        val vm = createViewModel()

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.deleteSessionCallCount)
        assertEquals(0, workoutRepo.addSetCallCount)

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0, submissionId = 700L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, workoutRepo.addSetCallCount)
        assertFalse(700L in vm.uiState.value.logSuccessSubmissions)
    }

    @Test
    fun `logSet vor finishWorkout persistiert Satz und beendet normal`() = runTest {
        val vm = createViewModel()

        vm.logSet(exerciseId = 1L, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, workoutRepo.addSetCallCount)

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, workoutRepo.deleteSessionCallCount)
        assertEquals(1, workoutRepo.getSetsForSessionList(sessionId).size)
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
    }

    @Test
    fun `updateSet emittiert verbesserte Records ohne PR-Schreibzugriff`() = runTest {
        val stats = mockk<StatisticsRepository>(relaxed = true)
        val earlier = exerciseSet(id = 50L, sessionId = 99L, reps = 10, weightKg = 100.0)
        val current = exerciseSet(id = 600L, sessionId = sessionId, reps = 10, weightKg = 100.0)
        coEvery {
            stats.getSetsForExerciseList(testExercise.id)
        } returnsMany listOf(listOf(earlier, current), listOf(earlier, current.copy(reps = 12, weightKg = 120.0)))

        workoutRepo.addSetDirectly(current.copy(completedAt = LocalDateTime.now()))
        val vm = createViewModel(stats)
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        vm.updateSet(setId = 600L, reps = 12, weightKg = 120.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val weight = (emitted.single() as WorkoutEvent.NewRecords).records.first { it.type == RecordType.MAX_WEIGHT }
        assertEquals(120.0, weight.value, 0.0)
        // Die Bestmarke vor diesem Training, nicht der Satz vor der Korrektur.
        assertEquals(100.0, weight.previous, 0.0)
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }

        eventCollector.cancel()
    }

    @Test
    fun `updateSet fuehrt Mutation aus wenn PR-Snapshot fehlschlaegt`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 650L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 100.0,
                setType = SetType.NORMAL
            )
        )
        val stats = mockk<StatisticsRepository>(relaxed = true)
        coEvery { stats.getSetsForExerciseList(testExercise.id) } throws
            IllegalStateException("stats boom")
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            workoutRepo,
            exerciseRepo,
            stats,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.events.collect { emitted += it } }

        withMockedAppLoggerWarnings {
            vm.updateSet(setId = 650L, reps = 12, weightKg = 120.0)
            testDispatcher.scheduler.advanceUntilIdle()
        }

        assertEquals(1, workoutRepo.updateSetCallCount)
        val updated = workoutRepo.getSetsForSessionList(sessionId).first()
        assertEquals(12, updated.reps)
        assertEquals(120.0, updated.weightKg, 0.01)
        assertTrue(emitted.isEmpty())
        assertNull(vm.uiState.value.error)
        coVerify(exactly = 0) { stats.checkAndUpdateRecord(any(), any(), any()) }

        eventCollector.cancel()
    }

    @Test
    fun `delete letzter Satz vor finishWorkout fuehrt zu Session-Discard statt empty completed`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 700L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()

        vm.deleteSet(700L)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.deleteSetCallCount)
        assertEquals(1, workoutRepo.deleteSessionCallCount)
        assertEquals(0, workoutRepo.finishWorkoutCallCount)
        assertNull(workoutRepo.getSessionById(sessionId))
        assertTrue(workoutRepo.getAllCompletedSessionsList().isEmpty())
    }

    @Test
    fun `finishWorkout vor update und delete verhindert beide Repo-Mutationen`() = runTest {
        workoutRepo.addSetDirectly(
            com.thrym.app.domain.model.WorkoutSet(
                id = 800L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 80.0,
                setType = SetType.NORMAL
            )
        )
        val vm = createViewModel()
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch { vm.events.collect { emitted += it } }

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        vm.updateSet(setId = 800L, reps = 12, weightKg = 90.0)
        vm.deleteSet(800L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        assertEquals(10, workoutRepo.getSetsForSessionList(sessionId).first().reps)
        assertTrue(vm.uiState.value.updateInFlightBySet.isEmpty())
        assertTrue(emitted.isEmpty())

        eventCollector.cancel()
    }

    @Test
    fun `restored completed session starts one recovery generation and locks all set mutations`() = runTest {
        workoutRepo = FakeWorkoutRepository().also { repository ->
            repository.addSession(
                WorkoutSession(
                    id = sessionId,
                    startTime = LocalDateTime.now().minusHours(1),
                    endTime = LocalDateTime.now(),
                    durationSeconds = 3600
                ),
                isActive = false
            )
            repository.addSetDirectly(
                WorkoutSet(
                    id = 900L,
                    sessionId = sessionId,
                    exerciseId = testExercise.id,
                    setNumber = 1,
                    reps = 10,
                    weightKg = 100.0
                )
            )
        }
        progressionGenerateGate = CompletableDeferred()
        val vm = createViewModel()
        val firstCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }
        val secondCollector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 105.0)
        vm.updateSet(setId = 900L, reps = 12, weightKg = 110.0)
        vm.deleteSet(setId = 900L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, progressionGenerateCalls)
        assertEquals(0, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, workoutRepo.addSetCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        assertEquals(WorkoutFinishState.Generating, vm.uiState.value.finishState)

        progressionGenerateGate?.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()
        firstCollector.cancel()
        secondCollector.cancel()
    }

    @Test
    fun `mutations re-read a newly completed session instead of trusting idle finish state`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 910L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 100.0
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(WorkoutFinishState.Idle, vm.uiState.value.finishState)

        workoutRepo.finishWorkout(sessionId)
        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 105.0)
        vm.updateSet(setId = 910L, reps = 12, weightKg = 110.0)
        vm.deleteSet(setId = 910L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, workoutRepo.addSetCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        assertEquals(10, workoutRepo.getSetsForSessionList(sessionId).single().reps)
        collector.cancel()
    }

    @Test
    fun `mutations re-read a missing session and never call set repositories`() = runTest {
        workoutRepo.addSetDirectly(
            WorkoutSet(
                id = 920L,
                sessionId = sessionId,
                exerciseId = testExercise.id,
                setNumber = 1,
                reps = 10,
                weightKg = 100.0
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            vm.uiState.collect { }
        }
        testDispatcher.scheduler.advanceUntilIdle()

        workoutRepo.deleteSession(sessionId)
        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 105.0)
        vm.updateSet(setId = 920L, reps = 12, weightKg = 110.0)
        vm.deleteSet(setId = 920L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, workoutRepo.addSetCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        collector.cancel()
    }

    @Test
    fun `queued mutations re-read completion only after entering mutation mutex`() = runTest {
        val comparisonGate = CompletableDeferred<Unit>()
        var statisticsReadCount = 0
        val blockingStats = mockk<StatisticsRepository>(relaxed = true)
        coEvery { blockingStats.getSetsForExerciseList(testExercise.id) } coAnswers {
            statisticsReadCount += 1
            if (statisticsReadCount > 1) comparisonGate.await()
            emptyList()
        }
        val secondExercise = testExercise.copy(id = 2L, name = "Schulterdruecken")
        exerciseRepo.addExercise(secondExercise)
        val vm = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId)),
            workoutRepo,
            exerciseRepo,
            blockingStats,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 100.0)
        testDispatcher.scheduler.advanceUntilIdle()
        val persistedSetId = workoutRepo.getSetsForSessionList(sessionId).single().id

        vm.logSet(exerciseId = secondExercise.id, reps = 8, weightKg = 50.0)
        vm.updateSet(setId = persistedSetId, reps = 12, weightKg = 110.0)
        vm.deleteSet(setId = persistedSetId)
        testDispatcher.scheduler.advanceUntilIdle()
        workoutRepo.finishWorkout(sessionId)

        comparisonGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, workoutRepo.addSetCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        assertEquals(10, workoutRepo.getSetsForSessionList(sessionId).single().reps)
    }

    @Test
    fun `duplicate planned exercise positions stay separate and receive only their own sets`() = runTest {
        val exercise = testExercise.copy(id = 7L)
        exerciseRepo.addExercise(exercise)
        val targets = kotlinx.coroutines.flow.MutableStateFlow(
            listOf(
                snapshotTarget(id = 41L, exerciseId = 7L, orderIndex = 0, weightKg = 100.0),
                snapshotTarget(id = 42L, exerciseId = 7L, orderIndex = 1, weightKg = 80.0)
            )
        )
        val progressionRepository = mockk<com.thrym.app.domain.repository.ProgressionRepository>(relaxed = true)
        every { progressionRepository.observeTargetsForSession(sessionId) } returns targets
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))
        workoutRepo.addSetDirectly(snapshotSet(id = 2L, exerciseId = 7L, snapshotId = 42L))
        val viewModel = createSnapshotViewModel(progressionRepository)
        val collector = backgroundScope.launch { viewModel.uiState.collect { } }

        testDispatcher.scheduler.advanceUntilIdle()

        val items = viewModel.uiState.value.exercisesWithSets
        assertEquals(
            listOf(WorkoutExerciseKey.Planned(41L), WorkoutExerciseKey.Planned(42L)),
            items.map { it.key }
        )
        assertEquals(listOf(listOf(1L), listOf(2L)), items.map { row -> row.sets.map { it.id } })
        collector.cancel()
    }

    @Test
    fun `logging against a planned position stores snapshot id and numbers within that position`() = runTest {
        val exercise = testExercise.copy(id = 7L)
        exerciseRepo.addExercise(exercise)
        val targets = kotlinx.coroutines.flow.MutableStateFlow(
            listOf(
                snapshotTarget(id = 41L, exerciseId = 7L, orderIndex = 0),
                snapshotTarget(id = 42L, exerciseId = 7L, orderIndex = 1)
            )
        )
        val progressionRepository = mockk<com.thrym.app.domain.repository.ProgressionRepository>(relaxed = true)
        every { progressionRepository.observeTargetsForSession(sessionId) } returns targets
        workoutRepo.addSetDirectly(
            snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L, setNumber = 1)
        )
        workoutRepo.addSetDirectly(
            snapshotSet(id = 2L, exerciseId = 7L, snapshotId = 42L, setNumber = 7)
        )
        val viewModel = createSnapshotViewModel(progressionRepository)

        viewModel.logSet(
            key = WorkoutExerciseKey.Planned(41L),
            exerciseId = 7L,
            reps = 8,
            weightKg = 100.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val added = workoutRepo.getSetsForSessionList(sessionId).last()
        assertEquals(41L, added.planTargetSnapshotId)
        assertEquals(2, added.setNumber)
    }

    @Test
    fun `logging an added exercise keeps snapshot id null`() = runTest {
        val exercise = testExercise.copy(id = 9L)
        exerciseRepo.addExercise(exercise)
        val progressionRepository = mockk<com.thrym.app.domain.repository.ProgressionRepository>(relaxed = true)
        every { progressionRepository.observeTargetsForSession(sessionId) } returns
            kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        val viewModel = createSnapshotViewModel(progressionRepository, planId = 0L)

        viewModel.logSet(
            key = WorkoutExerciseKey.AdHoc(9L),
            exerciseId = 9L,
            reps = 10,
            weightKg = 20.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(workoutRepo.getSetsForSessionList(sessionId).single().planTargetSnapshotId)
    }

    @Test
    fun `linked set restoration never creates a duplicate ad hoc row`() = runTest {
        val exercise = testExercise.copy(id = 7L)
        exerciseRepo.addExercise(exercise)
        val targets = kotlinx.coroutines.flow.MutableStateFlow(
            listOf(snapshotTarget(id = 41L, exerciseId = 7L, orderIndex = 0))
        )
        val progressionRepository = mockk<com.thrym.app.domain.repository.ProgressionRepository>(relaxed = true)
        every { progressionRepository.observeTargetsForSession(sessionId) } returns targets
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))
        val viewModel = createSnapshotViewModel(progressionRepository)
        val collector = backgroundScope.launch { viewModel.uiState.collect { } }

        testDispatcher.scheduler.advanceUntilIdle()

        val rows = viewModel.uiState.value.exercisesWithSets
        assertEquals(listOf(WorkoutExerciseKey.Planned(41L)), rows.map { it.key })
        collector.cancel()
    }

    @Test
    fun `rpe progression captures canonical rpe even when global intensity tracking is off`() = runTest {
        val exercise = testExercise.copy(id = 7L)
        exerciseRepo.addExercise(exercise)
        prefsRepo.updateIntensitySystem(IntensitySystem.OFF)
        val targets = kotlinx.coroutines.flow.MutableStateFlow(
            listOf(
                snapshotTarget(
                    id = 41L,
                    exerciseId = 7L,
                    orderIndex = 0,
                    config = ProgressionConfig.RpeRir(
                        targetRpe = 8.0,
                        tolerance = 0.5,
                        step = WeightStep(2.5, UnitSystem.METRIC, 2.5)
                    )
                )
            )
        )
        val progressionRepository = mockk<com.thrym.app.domain.repository.ProgressionRepository>(relaxed = true)
        every { progressionRepository.observeTargetsForSession(sessionId) } returns targets
        val viewModel = createSnapshotViewModel(progressionRepository)

        viewModel.logSet(
            key = WorkoutExerciseKey.Planned(41L),
            exerciseId = 7L,
            reps = 8,
            weightKg = 100.0,
            intensity = "8"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(8.0, workoutRepo.getSetsForSessionList(sessionId).single().rpe ?: 0.0, 0.0)
    }

    // --- Uebung ersetzen ---

    private val swapA get() = testExercise.copy(id = 7L)
    private var swapExercisesAdded = false
    private val swapB = Exercise(id = 8L, name = "Kurzhantel-Bankdruecken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.KURZHANTEL)

    /** Slot 41 of A (id 7), replaced by B (id 8) unless [replacement] is null. */
    private fun swapTargets(
        replacement: Long? = 8L,
        counts: Boolean? = replacement?.let { true },
        sets: Int = 3,
        restSeconds: Int? = null,
        alternatives: List<Long> = emptyList()
    ) = listOf(
        snapshotTarget(id = 41L, exerciseId = 7L, orderIndex = 0, sets = sets).copy(
            restSeconds = restSeconds,
            replacementExerciseId = replacement,
            replacementCountsForHistory = counts,
            alternativeExerciseIds = alternatives
        )
    )

    /** A view model of plan 3 with [targets] as the session's snapshots, collecting its state. */
    private fun TestScope.swapViewModel(
        targets: List<WorkoutPlanTarget>,
        repository: WorkoutRepository = workoutRepo
    ): ActiveWorkoutViewModel {
        if (!swapExercisesAdded) {
            exerciseRepo.addExercise(swapA)
            exerciseRepo.addExercise(swapB)
            swapExercisesAdded = true
        }
        progressionTargets.value = targets
        val viewModel = ActiveWorkoutViewModel(
            SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to 3L)),
            repository,
            exerciseRepo,
            statsRepo,
            progressionRepo,
            prefsRepo,
            com.thrym.app.fakes.FakeGamificationRepository(),
            trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
            strings = com.thrym.app.fakes.TestUiStrings
        )
        backgroundScope.launch { viewModel.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        return viewModel
    }

    private fun freeSet(id: Long, exerciseId: Long, setNumber: Int = 1, excluded: Boolean = false) =
        snapshotSet(id = id, exerciseId = exerciseId, snapshotId = null, setNumber = setNumber)
            .copy(excludedFromExerciseHistory = excluded)

    /** A finished workout without a plan in which B did 40 kg x 8. */
    private fun bTrainedOutsideThePlan() {
        workoutRepo.addSession(
            WorkoutSession(
                id = 50L,
                startTime = LocalDateTime.now().minusDays(3),
                endTime = LocalDateTime.now().minusDays(3).plusHours(1)
            )
        )
        workoutRepo.addSetDirectly(
            WorkoutSet(id = 500L, sessionId = 50L, exerciseId = 8L, setNumber = 1, reps = 8, weightKg = 40.0)
        )
    }

    @Test
    fun `ersetzter Platz zeigt B mit Vorher-Saetzen von A und B nicht als Zusatzzeile`() = runTest {
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L))

        val vm = swapViewModel(swapTargets())

        val rows = vm.uiState.value.exercisesWithSets
        assertEquals(listOf(WorkoutExerciseKey.Planned(41L)), rows.map { it.key })
        val row = rows.single()
        assertEquals(8L, row.exercise.id)
        assertEquals(listOf(2L), row.sets.map { it.id })
        assertEquals(7L, row.replaced!!.original.id)
        assertEquals(listOf(1L), row.replaced!!.priorSets.map { it.id })
        assertEquals(ProgressionTarget(2, 8, 0.0), row.planTarget!!.target)
        // A's set fills one of the three planned slots, B's one of the two left.
        assertEquals(1, row.replaced!!.priorSlotCount)
        assertNull(vm.uiState.value.lastAddedExerciseKey)
    }

    @Test
    fun `nach einem Neustart steht B mit Kennzeichen und Saetzen am Platz von A`() = runTest {
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L, excluded = true))
        val targets = swapTargets(counts = false)
        swapViewModel(targets)

        // A fresh view model with an empty SavedStateHandle, as after process death.
        val restored = swapViewModel(targets)

        val row = restored.uiState.value.exercisesWithSets.single()
        assertEquals(WorkoutExerciseKey.Planned(41L), row.key)
        assertEquals(8L, row.exercise.id)
        assertEquals(7L, row.replaced!!.original.id)
        assertFalse(row.replaced!!.countsForHistory)
        assertEquals(listOf(1L), row.replaced!!.priorSets.map { it.id })
        assertEquals(listOf(true), row.sets.map { it.excludedFromExerciseHistory })
    }

    @Test
    fun `Vorbelegung fuer B faellt auf globalen Verlauf zurueck`() = runTest {
        bTrainedOutsideThePlan()

        val vm = swapViewModel(swapTargets())

        assertEquals(40.0, vm.uiState.value.exercisesWithSets.single().previousSession!!.lastWorkSetWeightKg!!, 0.0)
    }

    @Test
    fun `zaehlt nicht laesst die Vorbelegung fuer B leer`() = runTest {
        bTrainedOutsideThePlan()

        val vm = swapViewModel(swapTargets(counts = false))

        assertNull(vm.uiState.value.exercisesWithSets.single().previousSession)
    }

    @Test
    fun `Alternativen erscheinen als Chips`() = runTest {
        exerciseRepo.addExercise(testExercise.copy(id = 9L, name = "Archiviert", isArchived = true))

        val vm = swapViewModel(swapTargets(replacement = null, alternatives = listOf(8L, 9L)))

        assertEquals(listOf(8L), vm.uiState.value.exercisesWithSets.single().swapChips.map { it.exercise.id })
    }

    @Test
    fun `Satzmarken gelten fuer die Saetze von A vor dem Tausch`() = runTest {
        statsRepo.addExerciseSet(exerciseSet(id = 90L, sessionId = 99L, reps = 6, weightKg = 80.0, exerciseId = 7L))
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))

        val vm = swapViewModel(swapTargets())
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.setBadges.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(1L in vm.setBadges.value)
    }

    @Test
    fun `logSet auf ersetztem Platz speichert B ohne Snapshot und nummeriert ab 1`() = runTest {
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L, setNumber = 1))
        val vm = swapViewModel(swapTargets())

        vm.logSet(key = WorkoutExerciseKey.Planned(41L), exerciseId = 8L, reps = 8, weightKg = 20.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val added = workoutRepo.getSetsForSessionList(sessionId).single { it.planTargetSnapshotId != 41L }
        assertEquals(8L, added.exerciseId)
        assertNull(added.planTargetSnapshotId)
        assertEquals(1, added.setNumber)
    }

    @Test
    fun `Pausentimer eines ersetzten Platzes bleibt am Platzschluessel`() = runTest {
        workoutRepo.addSetDirectly(snapshotSet(id = 1L, exerciseId = 7L, snapshotId = 41L))
        val vm = swapViewModel(swapTargets(sets = 3, restSeconds = 90))
        val key = WorkoutExerciseKey.Planned(41L)

        vm.logSet(key = key, exerciseId = 8L, reps = 8, weightKg = 20.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(90, vm.uiState.value.restTimers.getValue(key).durationSeconds)

        vm.logSet(key = key, exerciseId = 8L, reps = 8, weightKg = 20.0)
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(key in vm.uiState.value.restTimers)
    }

    @Test
    fun `undoDeleteSet stellt ueber restoreSet mit Kennzeichen wieder her`() = runTest {
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L, excluded = true))
        val vm = swapViewModel(swapTargets(counts = false))
        val addSetCalls = workoutRepo.addSetCallCount

        vm.deleteSet(2L)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.undoDeleteSet(2L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(workoutRepo.restoredSets.single().excludedFromExerciseHistory)
        assertEquals(addSetCalls, workoutRepo.addSetCallCount)
    }

    private val slot41 = WorkoutExerciseKey.Planned(41L)

    @Test
    fun `Auswahl einer Uebung mit Verlauf stellt die Frage und tauscht erst nach der Antwort`() = runTest {
        workoutRepo.countedHistoryExerciseIds += 8L
        val vm = swapViewModel(swapTargets(replacement = null))

        vm.openReplacePicker(slot41)
        assertEquals(slot41, vm.uiState.value.swap.pickerFor)

        vm.pickReplacement(slot41, swapB)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.swap.pickerFor)
        assertEquals(HistoryQuestionUi(slot41, swapB), vm.uiState.value.swap.historyQuestion)
        assertTrue(workoutRepo.replaceExerciseCalls.isEmpty())

        vm.answerHistoryQuestion(false)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(FakeWorkoutRepository.ReplaceCall(sessionId, 41L, 8L, false)), workoutRepo.replaceExerciseCalls)
        assertNull(vm.uiState.value.swap.historyQuestion)
    }

    @Test
    fun `Frage abbrechen tauscht nicht`() = runTest {
        workoutRepo.countedHistoryExerciseIds += 8L
        val vm = swapViewModel(swapTargets(replacement = null))

        vm.pickReplacement(slot41, swapB)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.dismissHistoryQuestion()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.swap.historyQuestion)
        assertTrue(workoutRepo.replaceExerciseCalls.isEmpty())
    }

    @Test
    fun `Auswahl ohne Verlauf tauscht sofort und zaehlt`() = runTest {
        val vm = swapViewModel(swapTargets(replacement = null))

        vm.openReplacePicker(slot41)
        vm.pickReplacement(slot41, swapB)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(FakeWorkoutRepository.ReplaceCall(sessionId, 41L, 8L, true)), workoutRepo.replaceExerciseCalls)
        assertNull(vm.uiState.value.swap.historyQuestion)
    }

    @Test
    fun `Ersatz meldet den Namen der neuen Uebung fuer den Fokus`() = runTest {
        val vm = swapViewModel(swapTargets(replacement = null))
        val events = mutableListOf<WorkoutEvent>()
        backgroundScope.launch(testDispatcher) { vm.events.collect { events += it } }

        vm.swapToChip(slot41, 8L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(WorkoutEvent.ExerciseFocus(slot41, swapB.name, added = false)), events)
    }

    @Test
    fun `B mit freien Saetzen in dieser Session fragt nicht`() = runTest {
        workoutRepo.countedHistoryExerciseIds += 8L
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L))
        val vm = swapViewModel(swapTargets(replacement = null))

        vm.pickReplacement(slot41, swapB)
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.swap.historyQuestion)
        assertEquals(listOf(FakeWorkoutRepository.ReplaceCall(sessionId, 41L, 8L, true)), workoutRepo.replaceExerciseCalls)
    }

    @Test
    fun `Fehler beim Verlauf-Lesen stellt die Frage lieber`() = runTest {
        val unreadable = object : WorkoutRepository by workoutRepo {
            override suspend fun hasCountedHistory(exerciseId: Long): Boolean = throw IOException("db")
        }
        withMockedAppLoggerWarnings {
            val vm = swapViewModel(swapTargets(replacement = null), repository = unreadable)

            vm.pickReplacement(slot41, swapB)
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(HistoryQuestionUi(slot41, swapB), vm.uiState.value.swap.historyQuestion)
        }
    }

    @Test
    fun `Chip tauscht ohne Frage und Zurueck zu A hebt den Ersatz auf`() = runTest {
        workoutRepo.countedHistoryExerciseIds += 8L
        val vm = swapViewModel(swapTargets(replacement = null, alternatives = listOf(8L)))

        vm.swapToChip(slot41, 8L)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.swapToChip(slot41, null)
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.swap.historyQuestion)
        assertEquals(
            listOf(
                FakeWorkoutRepository.ReplaceCall(sessionId, 41L, 8L, true),
                FakeWorkoutRepository.ReplaceCall(sessionId, 41L, null, null)
            ),
            workoutRepo.replaceExerciseCalls
        )
    }

    @Test
    fun `Fehler beim Tausch zeigt Meldung`() = runTest {
        workoutRepo.failReplaceExercise = true
        val vm = swapViewModel(swapTargets(replacement = null))

        vm.swapToChip(slot41, 8L)
        testDispatcher.scheduler.advanceUntilIdle()

        val error = vm.uiState.value.error!!
        val prefix = com.thrym.app.fakes.TestUiStrings.get(com.thrym.feature.workout.R.string.workout_swap_failed, "").trim()
        assertTrue(error.message.startsWith(prefix))
        assertNull(error.retry)
        assertEquals(1, workoutRepo.replaceExerciseCalls.size)
    }

    @Test
    fun `beendetes Training tauscht nicht mehr`() = runTest {
        val vm = swapViewModel(swapTargets(replacement = null))
        workoutRepo.finishWorkout(sessionId)

        vm.swapToChip(slot41, 8L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(workoutRepo.replaceExerciseCalls.isEmpty())
    }

    @Test
    fun `finishWorkout gibt die Entscheidungen an das Repository und beim Wiederholen erneut`() = runTest {
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L))
        val vm = swapViewModel(swapTargets())
        val decisions = listOf(ReplacementDecisionInput(41L, ReplacementDecision.REMEMBER_AS_ALTERNATIVE))

        workoutRepo.failFinishWorkout = true
        vm.finishWorkout(decisions)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(
            WorkoutRetryDescriptor.FinishWorkout(discardEmptySession = false, decisions = decisions),
            vm.uiState.value.error!!.retry
        )

        workoutRepo.failFinishWorkout = false
        vm.retryLastError()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(decisions, decisions), workoutRepo.finishDecisions)
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        coVerify(exactly = 0) { progressionRepo.reconcileOutstandingSuggestions() }
    }

    @Test
    fun `Ersetzen im Plan gleicht offene Vorschlaege ab`() = runTest {
        workoutRepo.addSetDirectly(freeSet(id = 2L, exerciseId = 8L))
        val vm = swapViewModel(swapTargets())

        vm.finishWorkout(listOf(ReplacementDecisionInput(41L, ReplacementDecision.REPLACE_IN_PLAN)))
        testDispatcher.scheduler.advanceUntilIdle()

        // After the generation: a new suggestion can be outdated by the changed plan as well.
        coVerifyOrder {
            progressionRepo.generateOutcomesForSession(sessionId)
            progressionRepo.reconcileOutstandingSuggestions()
        }
        coVerify(exactly = 1) { progressionRepo.reconcileOutstandingSuggestions() }
        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
    }

    private fun createSnapshotViewModel(
        progressionRepository: com.thrym.app.domain.repository.ProgressionRepository,
        planId: Long = 3L
    ) = ActiveWorkoutViewModel(
        SavedStateHandle(mapOf("sessionId" to sessionId, "planId" to planId)),
        workoutRepo,
        exerciseRepo,
        statsRepo,
        progressionRepository,
        prefsRepo,
        com.thrym.app.fakes.FakeGamificationRepository(),
        trainingMaxRepository = com.thrym.app.fakes.FakeTrainingMaxRepository(),
        strings = com.thrym.app.fakes.TestUiStrings
    )

    private fun snapshotTarget(
        id: Long,
        exerciseId: Long,
        orderIndex: Int,
        planId: Long = 3L,
        supersetGroupId: Int? = null,
        sets: Int = 3,
        reps: Int = 8,
        weightKg: Double = 100.0,
        config: ProgressionConfig = ProgressionConfig.Manual()
    ) = WorkoutPlanTarget(
        id = id,
        sessionId = sessionId,
        planId = planId,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = supersetGroupId,
        target = ProgressionTarget(sets = sets, reps = reps, weightKg = weightKg),
        config = config
    )

    private fun previousPlanTarget(reps: Int, weightKg: Double) = snapshotTarget(
        id = 1L,
        exerciseId = testExercise.id,
        orderIndex = 0,
        reps = reps,
        weightKg = weightKg
    )

    private fun rpeSnapshotTarget(
        id: Long,
        exerciseId: Long,
        orderIndex: Int,
        sets: Int = 3,
        reps: Int = 8,
        weightKg: Double = 100.0,
        targetRpe: Double = 8.0,
        backoffPercent: Double = 10.0
    ) = snapshotTarget(
        id = id,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        sets = sets,
        reps = reps,
        weightKg = weightKg,
        config = ProgressionConfig.RpeRir(
            targetRpe = targetRpe,
            tolerance = 0.5,
            step = WeightStep(originalValue = 2.5, originalUnit = UnitSystem.METRIC, kilograms = 2.5),
            failurePolicy = FailurePolicy(backoffPercent = backoffPercent)
        )
    )

    @Test
    fun `logSet startet hochzaehlenden Rest Timer ohne feste Pausenzeit`() = runTest {
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, vm.uiState.value.restTimers.getValue(WorkoutExerciseKey.AdHoc(testExercise.id)).durationSeconds)

        collector.cancel()
    }

    @Test
    fun `logSet startet Rest Timer mit konfigurierter Standarddauer`() = runTest {
        prefsRepo.updateAutoRestTimerEnabled(true)
        prefsRepo.updateDefaultRestTimeSeconds(180)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val timer = vm.uiState.value.restTimers.getValue(WorkoutExerciseKey.AdHoc(testExercise.id))
        assertEquals(180, timer.durationSeconds)
        assertTrue(timer.startTime.epochSecond > 0)

        collector.cancel()
    }

    // --- Intra-Session Autoregulation (RPE) ---

    @Test
    fun `Ziel-RPE aktiv zeigt Empfehlung fuer naechsten Satz`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        progressionTargets.value = listOf(
            rpeSnapshotTarget(id = 881L, exerciseId = testExercise.id, orderIndex = 0, sets = 2, weightKg = 80.0)
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        // 8.5 RPE bei Ziel-RPE 8.0 -> Delta -0.5 -> -1.25 % -> 79.0 kg
        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0,
            intensity = "8.5"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val key = WorkoutExerciseKey.Planned(881L)
        val recommendation = vm.uiState.value.nextSetRecommendations[key]
        assertNotNull(recommendation)
        assertEquals(79.0, recommendation!!.recommendedWeightKg, 0.01)
        assertEquals(80.0, recommendation.lastWeightKg, 0.01)
        assertEquals(8.5, recommendation.lastRpe, 0.01)
        assertEquals(8.0, recommendation.targetRpe!!, 0.01)
        assertFalse(recommendation.isOvershoot)
        assertNull(recommendation.backoffWeightKg)

        collector.cancel()
    }

    @Test
    fun `Prozentsaetze bekommen keine Empfehlung fuer den naechsten Satz`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        progressionTargets.value = listOf(
            rpeSnapshotTarget(id = 881L, exerciseId = testExercise.id, orderIndex = 0, sets = 2, weightKg = 75.0)
                .copy(setTargets = List(2) { PlannedSet(reps = 5, weightKg = 75.0, percent = 75.0, trainingMaxKg = 100.0) })
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(key = WorkoutExerciseKey.Planned(881L), exerciseId = testExercise.id, reps = 5, weightKg = 75.0, intensity = "9.5")
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.nextSetRecommendations.isEmpty())
        collector.cancel()
    }

    @Test
    fun `Overshoot ohne Ziel-RPE zeigt Reduktion und Backoff-Satz`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 100.0, intensity = "9.5")
        testDispatcher.scheduler.advanceUntilIdle()

        val key = WorkoutExerciseKey.AdHoc(testExercise.id)
        val recommendation = vm.uiState.value.nextSetRecommendations[key]
        assertNotNull(recommendation)
        // 9.5 RPE ohne Ziel => Referenz 9.0 -> -1.25 % -> 98.8 kg
        assertEquals(98.8, recommendation!!.recommendedWeightKg, 0.01)
        assertEquals(9.5, recommendation.lastRpe, 0.01)
        assertTrue(recommendation.isOvershoot)
        assertNull(recommendation.targetRpe)
        // Dedizierter Backoff-Satz: 10 % unter dem Arbeitsgewicht
        assertEquals(90.0, recommendation.backoffWeightKg!!, 0.01)

        collector.cancel()
    }

    @Test
    fun `Overshoot uses configured plan backoff percent`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        progressionTargets.value = listOf(
            rpeSnapshotTarget(
                id = 882L,
                exerciseId = testExercise.id,
                orderIndex = 0,
                sets = 2,
                weightKg = 100.0,
                backoffPercent = 20.0
            )
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(
            key = WorkoutExerciseKey.Planned(882L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 100.0,
            intensity = "9.5"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val recommendation = vm.uiState.value.nextSetRecommendations.getValue(
            WorkoutExerciseKey.Planned(882L)
        )
        assertEquals(20.0, recommendation.backoffPercent, 0.01)
        assertEquals(80.0, recommendation.backoffWeightKg!!, 0.01)

        collector.cancel()
    }

    @Test
    fun `keine Empfehlung ohne Arbeitssatz mit RPE`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        // Aufwaermsaetze zaehlen nie als Basis, fehlende RPE ebenso nicht.
        vm.logSet(exerciseId = testExercise.id, reps = 10, weightKg = 60.0, setType = SetType.WARMUP, intensity = "9")
        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 80.0)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.nextSetRecommendations.isEmpty())

        collector.cancel()
    }

    @Test
    fun `keine Empfehlung bei deaktivierter Intensitaetserfassung`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.OFF)
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(exerciseId = testExercise.id, reps = 8, weightKg = 100.0, intensity = "9.5")
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.nextSetRecommendations.isEmpty())

        collector.cancel()
    }

    @Test
    fun `Empfehlung folgt RPE-Aenderung des letzten Satzes`() = runTest {
        prefsRepo.updateIntensitySystem(IntensitySystem.RPE)
        progressionTargets.value = listOf(
            rpeSnapshotTarget(id = 881L, exerciseId = testExercise.id, orderIndex = 0, sets = 2, weightKg = 80.0)
        )
        val vm = createViewModel()
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.logSet(
            key = WorkoutExerciseKey.Planned(881L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 80.0,
            intensity = "8"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val key = WorkoutExerciseKey.Planned(881L)
        assertEquals(
            80.0,
            vm.uiState.value.nextSetRecommendations.getValue(key).recommendedWeightKg,
            0.01
        )

        // RPE des letzten Satzes nachtraeglich auf 9.5 korrigieren -> Empfehlung sinkt.
        val set = workoutRepo.getSetsForSessionList(sessionId).single()
        vm.updateSet(setId = set.id, reps = 8, weightKg = 80.0, intensity = "9.5")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            77.0,
            vm.uiState.value.nextSetRecommendations.getValue(key).recommendedWeightKg,
            0.01
        )

        collector.cancel()
    }

    // --- Session exercise order ---

    private fun orderExercise(id: Long): Exercise =
        testExercise.copy(id = id, name = "Uebung $id").also { exerciseRepo.addExercise(it) }

    private fun plannedTargets(vararg supersetGroups: Int?): List<WorkoutPlanTarget> =
        supersetGroups.mapIndexed { index, group ->
            val exercise = if (index == 0) testExercise else orderExercise(index + 1L)
            snapshotTarget(
                id = 41L + index,
                exerciseId = exercise.id,
                orderIndex = index,
                supersetGroupId = group
            )
        }

    /** Same row keys as the stored order (`stableListKey` is internal to the feature module). */
    private fun WorkoutExerciseKey.orderKey(): String = when (this) {
        is WorkoutExerciseKey.Planned -> "planned-$snapshotId"
        is WorkoutExerciseKey.AdHoc -> "adhoc-$exerciseId"
    }

    private fun ActiveWorkoutViewModel.displayedKeys(): List<String> =
        uiState.value.exercisesWithSets.map { it.key.orderKey() }

    private fun ActiveWorkoutViewModel.displayedGroupKeys(): List<String> =
        uiState.value.exerciseGroups.map { it.key }

    private suspend fun sessionStartEpochMillis(): Long = workoutRepo.getSessionById(sessionId)!!
        .startTime
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    @Test
    fun `moveExercise aendert nur die Anzeige und schreibt nichts in die Repositories`() = runTest {
        val targets = plannedTargets(null, 1, 1)
        progressionTargets.value = targets
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-41", "planned-42", "planned-43"), vm.displayedKeys())

        vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("planned-42", "planned-43", "planned-41"), vm.displayedKeys())
        // The snapshot keeps its plan-slot identity: orderIndex and superset group are untouched.
        assertEquals(targets, progressionTargets.value)
        val rows = vm.uiState.value.exercisesWithSets.associateBy { it.key }
        targets.forEach { target ->
            val row = rows.getValue(WorkoutExerciseKey.Planned(target.id))
            assertEquals(target.orderIndex, row.originalPlanTarget?.orderIndex)
            assertEquals(target.supersetGroupId, row.originalPlanTarget?.supersetGroupId)
        }
        verify(exactly = 1) { progressionRepo.observeTargetsForSession(sessionId) }
        confirmVerified(progressionRepo)
        assertEquals(0, workoutRepo.addSetCallCount)
        assertEquals(0, workoutRepo.updateSetCallCount)
        assertEquals(0, workoutRepo.deleteSetCallCount)
        assertEquals(0, workoutRepo.finishWorkoutCallCount)
        assertEquals(0, workoutRepo.deleteSessionCallCount)
        assertNotNull(prefsRepo.workoutExerciseOrder)
        collector.cancel()
    }

    @Test
    fun `zwei Moves ohne Emission dazwischen ergeben zwei Schritte`() = runTest {
        progressionTargets.value = plannedTargets(null, null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        testDispatcher.scheduler.advanceUntilIdle()
        // Nobody collects, so no list is built between the taps. The first write is held, so the
        // second tap has to wait for the first one under the store mutex.
        val writeGate = CompletableDeferred<Unit>()
        prefsRepo.workoutExerciseOrderWriteGate = writeGate

        vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
        vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
        assertEquals(1, prefsRepo.workoutExerciseOrderWriteCount)
        writeGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        // Collected on the unconfined dispatcher: advanceUntilIdle skips a late background task.
        val collector = backgroundScope.launch(testDispatcher) { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-42", "planned-43", "planned-41"), vm.displayedKeys())
        assertEquals(2, prefsRepo.workoutExerciseOrderWriteCount)
        collector.cancel()
    }

    @Test
    fun `ein Supersatz bewegt sich als Block und behaelt seinen Gruppen-Key`() = runTest {
        progressionTargets.value = plannedTargets(null, 1, 1, null)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        val supersetKey = "superset-1-planned-42-planned-43"
        assertEquals(
            listOf("single-planned-41", supersetKey, "single-planned-44"),
            vm.displayedGroupKeys()
        )

        // Any member key moves the whole block.
        vm.moveExercise(WorkoutExerciseKey.Planned(43L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            listOf(supersetKey, "single-planned-41", "single-planned-44"),
            vm.displayedGroupKeys()
        )
        val superset = vm.uiState.value.exerciseGroups.first()
        assertEquals(1, superset.supersetGroupId)
        assertEquals(
            listOf(WorkoutExerciseKey.Planned(42L), WorkoutExerciseKey.Planned(43L)),
            superset.exercises.map { it.key }
        )

        vm.moveExercise(WorkoutExerciseKey.Planned(42L), SessionOrderMove.DOWN)
        vm.moveExercise(WorkoutExerciseKey.Planned(42L), SessionOrderMove.DOWN)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            listOf("single-planned-41", "single-planned-44", supersetKey),
            vm.displayedGroupKeys()
        )
        assertEquals(
            listOf("planned-41", "planned-44", "planned-42", "planned-43"),
            vm.displayedKeys()
        )
        collector.cancel()
    }

    @Test
    fun `eine Zusatzuebung laesst sich ueber geplante schieben und eine neue wird angehaengt`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val firstExtra = orderExercise(5L)
        val secondExtra = orderExercise(6L)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.addExercise(firstExtra)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-41", "planned-42", "adhoc-5"), vm.displayedKeys())

        vm.moveExercise(WorkoutExerciseKey.AdHoc(5L), SessionOrderMove.UP)
        vm.moveExercise(WorkoutExerciseKey.AdHoc(5L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("adhoc-5", "planned-41", "planned-42"), vm.displayedKeys())

        vm.addExercise(secondExtra)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("adhoc-5", "planned-41", "planned-42", "adhoc-6"), vm.displayedKeys())
        collector.cancel()
    }

    @Test
    fun `hinzugefuegte Uebungen werden angehaengt und die erste wird fokussiert`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val first = orderExercise(5L)
        val second = orderExercise(6L)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(testDispatcher) { vm.events.collect { emitted += it } }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.addExercises(listOf(first, second))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("planned-41", "planned-42", "adhoc-5", "adhoc-6"), vm.displayedKeys())
        assertEquals(
            listOf(
                WorkoutEvent.ExerciseFocus(
                    key = WorkoutExerciseKey.AdHoc(5L),
                    exerciseName = first.name,
                    added = true
                )
            ),
            emitted
        )
        // The new exercise is in the list once the event arrives, so the screen can scroll to it.
        assertTrue(vm.uiState.value.exercisesWithSets.any { it.key == WorkoutExerciseKey.AdHoc(5L) })
        eventCollector.cancel()
        collector.cancel()
    }

    @Test
    fun `eine schon vorhandene Uebung wird nicht doppelt angelegt aber fokussiert`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val extra = orderExercise(5L)
        val other = orderExercise(6L)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.addExercises(listOf(extra, other))
        vm.moveExercise(WorkoutExerciseKey.AdHoc(5L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-41", "adhoc-5", "planned-42", "adhoc-6"), vm.displayedKeys())

        val emitted = mutableListOf<WorkoutEvent>()
        val eventCollector = backgroundScope.launch(testDispatcher) { vm.events.collect { emitted += it } }
        vm.addExercise(extra)
        testDispatcher.scheduler.advanceUntilIdle()

        // Same place, no second card; the focus goes to the existing one.
        assertEquals(listOf("planned-41", "adhoc-5", "planned-42", "adhoc-6"), vm.displayedKeys())
        assertEquals(
            listOf(WorkoutExerciseKey.AdHoc(5L) to false),
            emitted.filterIsInstance<WorkoutEvent.ExerciseFocus>().map { it.key to it.added }
        )
        eventCollector.cancel()
        collector.cancel()
    }

    @Test
    fun `die Reihenfolge uebersteht ein neues ViewModel und schon die erste Emission hat sie`() = runTest {
        progressionTargets.value = plannedTargets(null, null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.moveExercise(WorkoutExerciseKey.Planned(43L), SessionOrderMove.UP)
        vm.moveExercise(WorkoutExerciseKey.Planned(43L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(prefsRepo.workoutExerciseOrder)

        // Hold the read so the recreated ViewModel has rows but no order yet.
        val readGate = CompletableDeferred<Unit>()
        prefsRepo.workoutExerciseOrderReadGate = readGate
        val restoredVm = createSnapshotViewModel(progressionRepo)
        val emissions = mutableListOf<List<String>>()
        val collector = backgroundScope.launch(testDispatcher) {
            restoredVm.uiState.collect { state ->
                emissions += state.exercisesWithSets.map { it.key.orderKey() }
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(emissions.all { it.isEmpty() })

        readGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        val expected = listOf("planned-43", "planned-41", "planned-42")
        assertEquals(expected, emissions.first { it.isNotEmpty() })
        assertTrue(emissions.filter { it.isNotEmpty() }.all { it == expected })
        collector.cancel()
    }

    @Test
    fun `ein Datensatz einer anderen Session oder Startzeit wird ignoriert und entfernt`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val start = sessionStartEpochMillis()
        val swapped = listOf("planned-42", "planned-41")
        listOf(
            SessionExerciseOrderCodec.encode(sessionId + 1, start, swapped),
            SessionExerciseOrderCodec.encode(sessionId, start + 1, swapped),
            "kein gueltiger Datensatz"
        ).forEach { foreign ->
            prefsRepo.workoutExerciseOrder = foreign
            val vm = createSnapshotViewModel(progressionRepo)
            val collector = backgroundScope.launch { vm.uiState.collect { } }
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(listOf("planned-41", "planned-42"), vm.displayedKeys())
            assertNull(prefsRepo.workoutExerciseOrder)
            collector.cancel()
        }
    }

    @Test
    fun `ein Move auf eine beendete Session wird ignoriert`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        workoutRepo.finishWorkout(sessionId)
        vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("planned-41", "planned-42"), vm.displayedKeys())
        assertEquals(0, prefsRepo.workoutExerciseOrderWriteCount)
        assertNull(prefsRepo.workoutExerciseOrder)
        collector.cancel()
    }

    @Test
    fun `Verwerfen einer leeren Session loescht die Reihenfolge`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(prefsRepo.workoutExerciseOrder)

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(workoutRepo.getSessionById(sessionId))
        assertNull(prefsRepo.workoutExerciseOrder)
        collector.cancel()
    }

    @Test
    fun `normales Beenden behaelt die Reihenfolge fuer den Abschlussbildschirm`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.moveExercise(WorkoutExerciseKey.Planned(42L), SessionOrderMove.UP)
        vm.logSet(
            key = WorkoutExerciseKey.Planned(41L),
            exerciseId = testExercise.id,
            reps = 8,
            weightKg = 100.0
        )
        testDispatcher.scheduler.advanceUntilIdle()

        vm.finishWorkout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(workoutRepo.getSessionById(sessionId)?.endTime)
        assertNotNull(prefsRepo.workoutExerciseOrder)
        assertEquals(listOf("planned-42", "planned-41"), vm.displayedKeys())
        collector.cancel()
    }

    @Test
    fun `eine Zusatzuebung ohne Saetze kommt nach einem Kaltstart zurueck`() = runTest {
        progressionTargets.value = plannedTargets(null)
        val extra = orderExercise(5L)
        val vm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.addExercise(extra)
        vm.moveExercise(WorkoutExerciseKey.AdHoc(5L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("adhoc-5", "planned-41"), vm.displayedKeys())
        collector.cancel()

        // A cold start brings no SavedStateHandle; only the stored order still knows the exercise.
        val restoredVm = createSnapshotViewModel(progressionRepo)
        val restoredCollector = backgroundScope.launch { restoredVm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("adhoc-5", "planned-41"), restoredVm.displayedKeys())
        assertTrue(restoredVm.uiState.value.exercisesWithSets.first().sets.isEmpty())
        restoredCollector.cancel()
    }

    @Test
    fun `eine Zusatzuebung vor dem Laden der Planziele behaelt die gespeicherte Reihenfolge`() = runTest {
        progressionTargets.value = plannedTargets(null, null)
        val vm = createSnapshotViewModel(progressionRepo)
        val firstCollector = backgroundScope.launch { vm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        vm.moveExercise(WorkoutExerciseKey.Planned(42L), SessionOrderMove.UP)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-42", "planned-41"), vm.displayedKeys())
        firstCollector.cancel()

        // Cold start: the stored order is read, but the plan targets arrive late.
        val targetsGate = CompletableDeferred<Unit>()
        every { progressionRepo.observeTargetsForSession(any()) } returns flow {
            targetsGate.await()
            emitAll(progressionTargets)
        }
        val restoredVm = createSnapshotViewModel(progressionRepo)
        val collector = backgroundScope.launch { restoredVm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        restoredVm.addExercise(orderExercise(5L))
        testDispatcher.scheduler.advanceUntilIdle()
        targetsGate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("planned-42", "planned-41", "adhoc-5"), restoredVm.displayedKeys())
        collector.cancel()

        // The durable copy kept the moved plan order as well.
        every { progressionRepo.observeTargetsForSession(any()) } returns progressionTargets
        val nextVm = createSnapshotViewModel(progressionRepo)
        val nextCollector = backgroundScope.launch { nextVm.uiState.collect { } }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf("planned-42", "planned-41", "adhoc-5"), nextVm.displayedKeys())
        nextCollector.cancel()
    }

    @Test
    fun `ein Schreibfehler behaelt die Reihenfolge im Speicher`() = runTest {
        progressionTargets.value = plannedTargets(null, null, null)
        prefsRepo.workoutExerciseOrderWriteError = IOException("Speicher voll")
        mockkObject(AppLogger)
        try {
            every { AppLogger.w(any(), any(), any()) } returns Unit
            val vm = createSnapshotViewModel(progressionRepo)
            val collector = backgroundScope.launch { vm.uiState.collect { } }
            testDispatcher.scheduler.advanceUntilIdle()

            vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
            vm.moveExercise(WorkoutExerciseKey.Planned(41L), SessionOrderMove.DOWN)
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(listOf("planned-42", "planned-43", "planned-41"), vm.displayedKeys())
            assertNull(prefsRepo.workoutExerciseOrder)
            assertNull(vm.uiState.value.error)
            verify(exactly = 2) {
                AppLogger.w(
                    "ActiveWorkoutVM",
                    match { it.startsWith("Uebungsreihenfolge konnte nicht gespeichert werden") },
                    any()
                )
            }
            collector.cancel()
        } finally {
            unmockkObject(AppLogger)
        }
    }

    private fun snapshotSet(
        id: Long,
        exerciseId: Long,
        snapshotId: Long?,
        setNumber: Int = 1
    ) = WorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = setNumber,
        reps = 8,
        weightKg = 100.0,
        planTargetSnapshotId = snapshotId
    )
}

private fun previousSet(
    reps: Int,
    weightKg: Double,
    warmup: Boolean = false
) = WorkoutSet(
    sessionId = 1L,
    exerciseId = 2L,
    setNumber = 1,
    reps = reps,
    weightKg = weightKg,
    setType = if (warmup) SetType.WARMUP else SetType.NORMAL
)
