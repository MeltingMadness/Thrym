package com.thrym.app.presentation.workout

import com.thrym.shared.trainingmax.TrainingPrograms
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.plans.PlanRestTime
import com.thrym.app.presentation.common.toSharedWeekStart
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.shared.gamification.SessionCelebration
import com.thrym.shared.recognition.CompletionFacts
import com.thrym.shared.recognition.StrengthMarks
import com.thrym.shared.recognition.MilestoneSession
import com.thrym.shared.recognition.TrainingMilestones
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.UserMessageException
import com.thrym.app.presentation.common.exerciseName
import com.thrym.app.presentation.common.labelRes
import com.thrym.app.presentation.common.toUserDetail
import com.thrym.app.presentation.common.tracksAddedLoad
import com.thrym.app.presentation.trainingmax.TrainingMaxReview
import com.thrym.feature.workout.R as UxR
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionOutcome
import com.thrym.app.domain.model.ProgressionSuggestionStatus
import com.thrym.app.domain.model.PreviousExerciseSession
import com.thrym.app.domain.model.PreviousSessionScope
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutLoggingStyle
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.GamificationRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.progression.ProgressionAutoApply
import com.thrym.shared.progression.ProgressionTargetInput
import com.thrym.app.domain.util.RpeAutoregulation
import com.thrym.app.domain.util.WorkoutNumericValidation
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.ExerciseSwapRules
import com.thrym.shared.workout.RecordSetInput
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import com.thrym.shared.workout.SessionExerciseOrder
import com.thrym.shared.workout.SessionOrderMove
import com.thrym.shared.workout.SessionRecords
import com.thrym.shared.workout.SessionSetBadge
import com.thrym.shared.workout.SessionSetBadges
import com.thrym.shared.workout.LockScreenRestTimerCandidate
import com.thrym.app.presentation.workout.lockscreen.LockScreenRestSnapshot
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreenCommand
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreenPort
import com.thrym.app.presentation.workout.lockscreen.workoutExerciseKeyOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ActiveWorkoutViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val statisticsRepository: StatisticsRepository,
    private val progressionRepository: ProgressionRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    private val gamificationRepository: GamificationRepository,
    private val trainingMaxRepository: TrainingMaxRepository,
    private val strings: UiStrings,
    private val lockScreen: RestTimerLockScreenPort = RestTimerLockScreenPort.None
) : ViewModel() {

    private val sessionId: Long = savedStateHandle["sessionId"] ?: -1L
    private val planId: Long = savedStateHandle["planId"] ?: 0L
    private val metaPlanId: Long = savedStateHandle["metaPlanId"] ?: 0L

    private val showExercisePicker = MutableStateFlow(false)
    private val showFinishDialog = MutableStateFlow(false)
    private val swapState = MutableStateFlow(ExerciseSwapUiState())
    private val addedExercises = MutableStateFlow<List<Exercise>>(emptyList())
    private val _error = MutableStateFlow<WorkoutErrorUi?>(null)
    private val restTimers = WorkoutRestTimerStore(sessionId, workoutRepository, appPreferencesRepository)
    private val restTimersRestored = MutableStateFlow(false)
    private val exerciseOrder = WorkoutExerciseOrderStore(sessionId, workoutRepository, appPreferencesRepository)
    private val operationState = MutableStateFlow(OperationUiState())
    private var errorSequence = 0L
    private val mutationMutex = Mutex()
    /** Deleted sets by id. Undo messages queue up, so each one needs its own set back. */
    private val deletedSets = mutableMapOf<Long, Pair<WorkoutSet, SetIntention>>()
    private val _completionRecordInputs = MutableStateFlow<List<RecordSetInput>?>(null)
    private val _completionCelebration = MutableStateFlow(
        savedStateHandle.get<String>(KEY_COMPLETION_CELEBRATION)?.let(::celebrationFromSavedState)
    )

    /**
     * XP and level-up of the finished workout; null until loaded, without XP or when switched off.
     * Kept in the saved state: `celebrate` moves the celebrated sum forward, so asking again after
     * process death would return the same workout without its level-up.
     */
    val completionCelebration: StateFlow<SessionCelebration?> = _completionCelebration.asStateFlow()

    /**
     * Every set of the finished session's exercises, from all sessions, loaded once the session
     * is finished; null until then. The completion screen derives the records from them in the
     * workout's display order, see [SessionRecords.summarize].
     */
    val completionRecordInputs: StateFlow<List<RecordSetInput>?> = _completionRecordInputs.asStateFlow()

    private val _completionFacts = MutableStateFlow<CompletionFacts?>(null)

    /**
     * Workout number, weekly goal, jubilee and comeback of the finished session, see
     * [TrainingMilestones.completionFacts]; null until loaded.
     */
    val completionFacts: StateFlow<CompletionFacts?> = _completionFacts.asStateFlow()

    /** The suggestions for new training maxes after this workout, see [reviewTrainingMaxes]. */
    val trainingMaxReview = TrainingMaxReview(trainingMaxRepository, progressionRepository, exerciseRepository, viewModelScope)

    private val _completionLoaded = MutableStateFlow(false)

    /**
     * True once [loadCompletionRecords] has finished, also after a failure. The celebration waits
     * for it, so it neither flashes the summary first nor waits forever.
     */
    val completionLoaded: StateFlow<Boolean> = _completionLoaded.asStateFlow()

    private val sessionPhase = workoutRepository.observeSessionById(sessionId)
        .map<WorkoutSession?, ActiveWorkoutSessionPhase> { session ->
            if (session != null) {
                ActiveWorkoutSessionPhase.Active(session)
            } else {
                ActiveWorkoutSessionPhase.Missing
            }
        }
        .onStart { emit(ActiveWorkoutSessionPhase.Loading) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ActiveWorkoutSessionPhase.Loading)

    private val sessionSets = workoutRepository.getSetsForSession(sessionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Plan target snapshots of this session, null until the first list has arrived. An order
     * computed before that would drop the stored planned rows, see [awaitPlanTargets].
     */
    private val planTargets: StateFlow<List<WorkoutPlanTarget>?> =
        progressionRepository.observeTargetsForSession(sessionId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val shareWeightHistoryAcrossContexts =
        appPreferencesRepository.preferences
            .map { it.shareWeightHistoryAcrossContexts }
            .distinctUntilChanged()

    /** With the unit of the app, in which a deload rounds its percentages; without a deload it does not matter. */
    private val deloadMode =
        appPreferencesRepository.preferences
            .map { it.deloadMode to if (it.deloadMode == null) UnitSystem.METRIC else it.unitSystem }
            .distinctUntilChanged()

    private val exercisesWithSets = combine(
        sessionSets,
        addedExercises,
        planTargets,
        shareWeightHistoryAcrossContexts,
        deloadMode
    ) { sets, added, targets, shareAcrossContexts, (activeDeloadMode, unitSystem) ->
        val orderedTargets = targets.orEmpty().sortedWith(
            compareBy(WorkoutPlanTarget::orderIndex, WorkoutPlanTarget::id)
        )
        // An exercise replacing a slot shows there and not as an added exercise of its own.
        val activeReplacementIds = orderedTargets.mapNotNullTo(LinkedHashSet()) { it.replacementExerciseId }
        val countedReplacementIds = orderedTargets
            .filter { it.replacementCountsForHistory == true }
            .mapNotNull { it.replacementExerciseId }
        val adHocExercises = added.distinctBy { it.id }.filterNot { it.id in activeReplacementIds }
        val exerciseIds = (
            orderedTargets.map { it.exerciseId } + adHocExercises.map { it.id } + countedReplacementIds
        ).distinct()
        val referenceIds = orderedTargets.flatMap { target -> target.setTargets.mapNotNull { it.percentOfExerciseId } }
        val swapIds = activeReplacementIds + orderedTargets.flatMap { it.alternativeExerciseIds }
        val exercisesById = exerciseRepository.getExercisesByIds((exerciseIds + referenceIds + swapIds).distinct())
            .associateBy { it.id }
        val scope = previousSessionScope(
            planId = planId,
            // A plan can also start in its program without being opened from the meta plan.
            metaPlanId = metaPlanId.takeIf { it > 0L }
                ?: workoutRepository.getSessionById(sessionId)?.metaPlanId ?: 0L,
            shareAcrossContexts = shareAcrossContexts
        )
        val scopedPreviousSessions = previousSessionData(exerciseIds, scope)
        // A replacement from another plan has nothing in this plan's scope, so its own history
        // anywhere fills in; otherwise "use my numbers" would mostly stay empty.
        val missingReplacementIds = countedReplacementIds.filter { it !in scopedPreviousSessions }
        val previousSessionsByExercise = if (missingReplacementIds.isEmpty() || scope == PreviousSessionScope.Global) {
            scopedPreviousSessions
        } else {
            previousSessionData(missingReplacementIds, PreviousSessionScope.Global) + scopedPreviousSessions
        }

        val previousSessions = orderedTargets.associate { target ->
            target.id to previousSessionsByExercise[target.exerciseId]?.let { atPlanPosition(target, it) }
        }
        val parts = cardParts(orderedTargets)
        val plannedRows = orderedTargets.mapNotNull { target ->
            val replacementId = target.replacementExerciseId
            if (replacementId != null) {
                return@mapNotNull replacedSlotRow(
                    target = target,
                    replacementId = replacementId,
                    sets = sets,
                    exercisesById = exercisesById,
                    previous = previousSessionsByExercise[replacementId],
                    blockedIds = activeReplacementIds - replacementId
                )
            }
            val exercise = exercisesById[target.exerciseId] ?: return@mapNotNull null
            val previousSession = previousSessions[target.id]
            ExerciseWithSets(
                key = WorkoutExerciseKey.Planned(target.id),
                exercise = exercise,
                sets = sets.filter { it.planTargetSnapshotId == target.id }
                    .sortedBy { it.setNumber },
                // Cardio is done as planned also in a deload.
                planTarget = if (exercise.category.isCardio) target else applyDeloadToTarget(target, activeDeloadMode, unitSystem),
                part = parts[target.id],
                trainingMaxOf = target.setTargets.firstNotNullOfOrNull { it.percentOfExerciseId }?.let(exercisesById::get),
                originalPlanTarget = target,
                previousSession = previousSession?.let {
                    PreviousExerciseSessionUi(
                        sessionId = it.sessionId,
                        sessionStart = it.sessionStart,
                        sets = it.sets,
                        lastWorkSetWeightKg = it.lastWorkSetWeightKg,
                        lastWorkSetReachedTarget = lastWorkSetReachedTarget(
                            planTarget = target,
                            previousSets = it.sets
                        )
                    )
                },
                swapChips = swapChips(target, exercisesById, activeReplacementIds)
            )
        }
        val adHocRows = adHocExercises.mapNotNull { exercise ->
            val resolvedExercise = exercisesById[exercise.id] ?: exercise
            val previousSession = previousSessionsByExercise[exercise.id]
            ExerciseWithSets(
                key = WorkoutExerciseKey.AdHoc(exercise.id),
                exercise = resolvedExercise,
                sets = sets.filter {
                    it.exerciseId == exercise.id && it.planTargetSnapshotId == null
                }.sortedBy { it.setNumber },
                previousSession = previousSession?.let {
                    PreviousExerciseSessionUi(
                        sessionId = it.sessionId,
                        sessionStart = it.sessionStart,
                        sets = it.sets,
                        lastWorkSetWeightKg = it.lastWorkSetWeightKg
                    )
                }
            )
        }
        plannedRows + adHocRows
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private suspend fun previousSessionData(
        exerciseIds: List<Long>,
        scope: PreviousSessionScope
    ): Map<Long, PreviousExerciseSession> = try {
        workoutRepository.getPreviousSessionDataForExercises(
            currentSessionId = sessionId,
            exerciseIds = exerciseIds,
            scope = scope
        )
    } catch (e: Exception) {
        AppLogger.w("ActiveWorkoutVM", "Vorherige Sessiondaten konnten nicht geladen werden: ${e.message}", e)
        emptyMap()
    }

    /**
     * The slot [target] done with [replacementId] (B): B's free sets of this session, the target A
     * left open, and A's sets before the swap. B's previous workout only when this workout counts
     * for it. Null while one of the two exercises is not loaded.
     */
    private fun replacedSlotRow(
        target: WorkoutPlanTarget,
        replacementId: Long,
        sets: List<WorkoutSet>,
        exercisesById: Map<Long, Exercise>,
        previous: PreviousExerciseSession?,
        blockedIds: Set<Long>
    ): ExerciseWithSets? {
        val original = exercisesById[target.exerciseId] ?: return null
        val replacement = exercisesById[replacementId] ?: return null
        val priorSets = sets.filter { it.planTargetSnapshotId == target.id }.sortedBy { it.setNumber }
        val derived = replacementTarget(target, priorSets)
        val countsForHistory = target.replacementCountsForHistory != false
        return ExerciseWithSets(
            key = WorkoutExerciseKey.Planned(target.id),
            exercise = replacement,
            sets = sets.filter { it.planTargetSnapshotId == null && it.exerciseId == replacementId }
                .sortedBy { it.setNumber },
            planTarget = derived,
            originalPlanTarget = target,
            previousSession = previous?.takeIf { countsForHistory }?.let {
                PreviousExerciseSessionUi(
                    sessionId = it.sessionId,
                    sessionStart = it.sessionStart,
                    sets = it.sets,
                    lastWorkSetWeightKg = it.lastWorkSetWeightKg
                )
            },
            replaced = ReplacedSlotUi(
                original = original,
                countsForHistory = countsForHistory,
                priorSets = priorSets,
                priorSlotCount = target.loggingSlots().size - derived.loggingSlots().size
            ),
            swapChips = swapChips(target, exercisesById, blockedIds)
        )
    }

    /**
     * [exercisesWithSets] in the display order of this session. Waits for the stored order, so
     * the first list the screen gets is already arranged and never jumps after a restart.
     */
    private val exerciseGroups = combine(
        exercisesWithSets,
        exerciseOrder.keys.filterNotNull()
    ) { rows, storedKeys ->
        arrangeExerciseGroups(rows, storedKeys)
    }

    /**
     * Real-time next-set load hints: built from the last work set of each
     * exercise and its RPE_RIR target (when present). Updates whenever a set
     * is logged, edited or deleted through [exercisesWithSets], so the chip
     * always reflects the newest RPE.
     */
    private val nextSetRecommendations = combine(
        exercisesWithSets,
        appPreferencesRepository.preferences
    ) { rows, prefs ->
        rows.mapNotNull { row ->
            if (row.exercise.category.isCardio) return@mapNotNull null
            if (TrainingPrograms.usesPercent(row.planTarget?.setTargets.orEmpty())) return@mapNotNull null
            if (
                effectiveRowIntensitySystem(prefs.intensitySystem, row.planTarget) ==
                IntensitySystem.OFF
            ) {
                return@mapNotNull null
            }
            val lastWorkSet = row.sets
                .filter { it.setType == SetType.NORMAL || it.setType == SetType.FAILURE }
                .sortedBy { it.setNumber }
                .lastOrNull()
                ?: return@mapNotNull null
            val lastRpe = lastWorkSet.rpe ?: return@mapNotNull null
            val targetRpe = (row.planTarget?.config as? ProgressionConfig.RpeRir)?.targetRpe
            val recommended = RpeAutoregulation.recommendNextSetWeightKg(
                lastWeightKg = lastWorkSet.weightKg,
                lastRpe = lastRpe,
                targetRpe = targetRpe
            ) ?: return@mapNotNull null
            row.key to NextSetRecommendationUi(
                recommendedWeightKg = recommended,
                lastWeightKg = lastWorkSet.weightKg,
                lastRpe = lastRpe,
                targetRpe = targetRpe,
                backoffPercent = configuredBackoffPercent(row.planTarget?.config)
            )
        }.toMap()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Sets of earlier workouts per exercise for the record markers; they do not change during the workout. */
    private val markerHistory = MutableStateFlow<Map<Long, List<RecordSetInput>>>(emptyMap())
    private val markerHistoryRequested = HashSet<Long>()

    /**
     * Record markers of this workout's sets, keyed by set id, see [SessionSetBadges]. The sets
     * of earlier workouts load once per exercise; the markers then follow every log, edit and
     * deletion, so a marker disappears when an edit takes the record away.
     */
    val setBadges: StateFlow<Map<Long, SessionSetBadge>> = combine(
        exercisesWithSets,
        markerHistory,
        appPreferencesRepository.preferences.map { it.unitSystem }.distinctUntilChanged()
    ) { rows, history, unitSystem ->
        // A replaced slot holds the sets of two exercises: A's before the swap and B's.
        val byExercise = rows.flatMap { row ->
            listOfNotNull(row.exercise to row.sets, row.replaced?.let { it.original to it.priorSets })
        }.groupBy { (exercise, _) -> exercise.id }
        val missing = byExercise.filter { (id, group) ->
            id !in history && group.any { (_, sets) -> sets.any { it.reps > 0 } }
        }.keys.filter { markerHistoryRequested.add(it) }
        if (missing.isNotEmpty()) loadMarkerHistory(missing)
        byExercise.flatMap { (exerciseId, group) ->
            val earlier = history[exerciseId] ?: return@flatMap emptyList()
            val exercise = group.first().first
            // A set outside the exercise's history never earns a mark.
            val current = group.flatMap { (_, sets) -> sets }.distinctBy { it.id }
                .filterNot { it.excludedFromExerciseHistory }
                .map { it.toRecordInput(sessionFinished = false) }
            SessionSetBadges.forExercise(
                sessionId = sessionId,
                sets = earlier + current,
                category = exercise.category.name,
                unitSystem = unitSystem.toSharedUnit(),
                addedLoad = exercise.tracksAddedLoad
            )
        }.associateBy { it.setId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * The previous workout of an exercise with percentages holds only the sets of this very card:
     * 5-3-1 and the 5 × 10 after it have nothing to tell each other. Null when there are none.
     */
    private suspend fun atPlanPosition(
        target: WorkoutPlanTarget,
        previous: PreviousExerciseSession
    ): PreviousExerciseSession? {
        if (!TrainingPrograms.usesPercent(target.setTargets)) return previous
        val previousTargets = progressionRepository.observeTargetsForSession(previous.sessionId).first()
        val sets = setsAtPlanPosition(target, previousTargets, previous.sets)
        if (sets.isEmpty()) return null
        return previous.copy(sets = sets, lastWorkSetWeightKg = sets.lastOrNull { !it.isWarmup }?.weightKg)
    }

    private fun loadMarkerHistory(exerciseIds: List<Long>) {
        viewModelScope.launch {
            val loaded = exerciseIds.mapNotNull { exerciseId ->
                try {
                    exerciseId to statisticsRepository.getSetsForExerciseList(exerciseId)
                        .filter { it.sessionId != sessionId }
                        .map { it.toRecordInput(sessionFinished = true) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Without history the exercise simply shows no markers; the next change retries.
                    markerHistoryRequested.remove(exerciseId)
                    AppLogger.w("ActiveWorkoutVM", "Verlauf fuer Rekord-Marker nicht geladen: ${e.message}", e)
                    null
                }
            }
            if (loaded.isNotEmpty()) markerHistory.update { it + loaded }
        }
    }

    internal fun previousSessionScope(
        planId: Long,
        metaPlanId: Long,
        shareAcrossContexts: Boolean
    ): PreviousSessionScope = when {
        planId <= 0L -> PreviousSessionScope.Global
        shareAcrossContexts -> PreviousSessionScope.SharedPlan(planId)
        metaPlanId > 0L -> PreviousSessionScope.MetaPlan(planId, metaPlanId)
        else -> PreviousSessionScope.NormalPlan(planId)
    }

    // Buffered so emit() never waits for the UI: the screen shows each NewRecords as a
    // suspending snackbar, and logSet emits while holding mutationMutex and the
    // per-exercise in-flight lock. An unbuffered flow kept the exercise locked for
    // several seconds after a set that improved more than one record.
    private val _events = MutableSharedFlow<WorkoutEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events = _events.asSharedFlow()

    private val chromeState = combine(
        showExercisePicker,
        showFinishDialog,
        restTimers.timers,
        _error,
        swapState
    ) { pickerVisible, finishDialogVisible, restTimers, error, swap ->
        ActiveWorkoutChromeState(
            showExercisePicker = pickerVisible,
            showFinishDialog = finishDialogVisible,
            restTimers = restTimers,
            error = error,
            swap = swap
        )
    }

    /**
     * The stored intention per durable set id plus whether that read actually succeeded.
     * The loaded/failed pair is what keeps an unread or unreadable channel from being
     * presented as "no answer", which would silently erase a stored intention on edit.
     */
    private data class IntentionSnapshot(
        val bySetId: Map<Long, SetIntention> = emptyMap(),
        val loaded: Boolean = false,
        val failed: Boolean = false
    )

    private val intentions: StateFlow<IntentionSnapshot> =
        workoutRepository.observeSetIntentions()
            .map { IntentionSnapshot(bySetId = it, loaded = true) }
            .catch { error ->
                // A corrupt readiness row degrades the picker instead of crashing the
                // workout screen; the UI shows a note rather than faking UNKNOWN.
                AppLogger.w(
                    "ActiveWorkoutVM",
                    "Satzabsichten konnten nicht geladen werden: ${error.message}",
                    error
                )
                emit(IntentionSnapshot(failed = true))
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                IntentionSnapshot()
            )

    val uiState: StateFlow<ActiveWorkoutUiState> = combine(
        sessionPhase,
        combine(exerciseGroups, intentions, addedExercises, ::Triple),
        nextSetRecommendations,
        chromeState,
        operationState
    ) { phase, exerciseState, recommendations, chrome, operation ->
        val (groups, intentionSnapshot, added) = exerciseState
        val rows = groups.flatMap { it.exercises }
        val replacementIds = rows.activeReplacementIds()
        ActiveWorkoutUiState(
            sessionPhase = phase,
            exercisesWithSets = rows,
            exerciseGroups = groups,
            lastAddedExerciseKey = added.lastOrNull { it.id !in replacementIds }
                ?.let { WorkoutExerciseKey.AdHoc(it.id).stableListKey() },
            nextSetRecommendations = recommendations,
            showExercisePicker = chrome.showExercisePicker,
            showFinishDialog = chrome.showFinishDialog,
            restTimers = chrome.restTimers,
            error = chrome.error,
            logInFlightByExercise = operation.logInFlightByExercise,
            logSuccessSubmissions = operation.logSuccessSubmissions,
            updateInFlightBySet = operation.updateInFlightBySet,
            updateSuccessCountBySet = operation.updateSuccessCountBySet,
            setIntentions = intentionSnapshot.bySetId,
            setIntentionsLoaded = intentionSnapshot.loaded,
            setIntentionsFailed = intentionSnapshot.failed,
            finishState = operation.finishState,
            swap = chrome.swap
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ActiveWorkoutUiState())

    init {
        restoreAddedExercises()
        persistAddedExerciseIds()
        viewModelScope.launch {
            restTimers.restore()
            restTimersRestored.value = true
        }
        viewModelScope.launch { exerciseOrder.restore(::restoreOrderedAdHocExercises) }
        observeExerciseReconciliation()
        recoverCompletedSession()
        observeLockScreenRest()
    }

    /**
     * Mirrors the rest timers onto the lock screen (`RestTimerLockScreen`) and applies its
     * buttons like the pause screen's. Starts only after the stored timers are restored, so a
     * restart of the screen does not end and restart a rest that is still showing.
     */
    private fun observeLockScreenRest() {
        if (sessionId <= 0L) return
        lockScreen.attach(sessionId)
        viewModelScope.launch {
            combine(
                restTimersRestored,
                restTimers.timers,
                exercisesWithSets,
                appPreferencesRepository.preferences
                    .map { it.lockScreenRestTimerEnabled to (it.workoutLoggingStyle == WorkoutLoggingStyle.SIMPLE) }
                    .distinctUntilChanged()
            ) { restored, timers, rows, (enabled, simpleView) ->
                if (!restored) null else lockScreenRestSnapshot(timers, rows, enabled, simpleView)
            }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { snapshot ->
                    runCatching { lockScreen.publish(snapshot) }.onFailure { e ->
                        if (e is CancellationException) throw e
                        AppLogger.w("ActiveWorkoutVM", "Pausentimer auf dem Sperrbildschirm: ${e.message}", e)
                    }
                }
        }
        viewModelScope.launch {
            lockScreen.commands.collect { command ->
                if (command.sessionId != sessionId) return@collect
                val key = workoutExerciseKeyOf(command.key) ?: return@collect
                when (command) {
                    is RestTimerLockScreenCommand.Adjust -> adjustRestTimer(key, command.deltaSeconds)
                    is RestTimerLockScreenCommand.Skip -> dismissRestTimer(key)
                }
            }
        }
    }

    /** `null` while the exercises of running timers are still loading. */
    private fun lockScreenRestSnapshot(
        timers: Map<WorkoutExerciseKey, RestTimerUi>,
        rows: List<ExerciseWithSets>,
        enabled: Boolean,
        simpleView: Boolean
    ): LockScreenRestSnapshot? {
        if (timers.isNotEmpty() && rows.isEmpty()) return null
        val rowsByKey = rows.associateBy { it.key }
        return LockScreenRestSnapshot(
            sessionId = sessionId,
            planId = planId,
            metaPlanId = metaPlanId,
            enabled = enabled,
            candidates = timers.map { (key, timer) ->
                val row = rowsByKey[key]
                LockScreenRestTimerCandidate(
                    key = key.stableListKey(),
                    exerciseName = row?.let { strings.exerciseName(it.exercise) }
                        ?: strings.get(UxR.string.workout_glass_pause),
                    nextSetNumber = row?.nextSetNumber(simpleView) ?: 1,
                    startEpochMillis = timer.startTime.toEpochMilli(),
                    durationSeconds = timer.durationSeconds
                )
            }.sortedBy { it.key }
        )
    }

    /** The workout screen is on screen (`true`) or not; see [RestTimerLockScreenPort.setScreenVisible]. */
    fun setWorkoutScreenVisible(visible: Boolean) {
        if (sessionId > 0L) lockScreen.setScreenVisible(sessionId, visible)
    }

    /** After the notification permission question: shows the running rest if now allowed. */
    fun refreshLockScreenRest() {
        viewModelScope.launch {
            runCatching { lockScreen.refresh() }.onFailure { e ->
                if (e is CancellationException) throw e
                AppLogger.w("ActiveWorkoutVM", "Pausentimer auf dem Sperrbildschirm: ${e.message}", e)
            }
        }
    }

    override fun onCleared() {
        if (sessionId > 0L) {
            lockScreen.setScreenVisible(sessionId, false)
            lockScreen.detach(sessionId)
        }
        super.onCleared()
    }

    /**
     * Restores exercises added to this session (e.g. via the exercise picker) after
     * process death, using the exercise IDs persisted in [savedStateHandle].
     */
    private fun restoreAddedExercises() {
        val savedIds: List<Long> = savedStateHandle[KEY_ADDED_EXERCISE_IDS] ?: emptyList()
        if (savedIds.isEmpty()) return
        viewModelScope.launch {
            try {
                val restored = exerciseRepository.getExercisesByIds(savedIds)
                if (restored.isEmpty()) return@launch
                val restoredById = restored.associateBy { it.id }
                val orderedRestored = savedIds.mapNotNull { restoredById[it] }
                addedExercises.update { current ->
                    val currentIds = current.map { it.id }.toSet()
                    (orderedRestored.filterNot { it.id in currentIds } + current).distinctBy { it.id }
                }
            } catch (e: Exception) {
                AppLogger.w("ActiveWorkoutVM", "Hinzugefuegte Uebungen konnten nicht wiederhergestellt werden: ${e.message}", e)
            }
        }
    }

    private fun persistAddedExerciseIds() {
        viewModelScope.launch {
            addedExercises.collect { exercises ->
                savedStateHandle[KEY_ADDED_EXERCISE_IDS] = exercises.map { it.id }
            }
        }
    }

    /**
     * Rest timers are runtime UI state, but losing one during an Android process restart is
     * surprising while the workout session itself remains active. The app preferences DataStore
     * provides durable storage, keyed by session, so the timer can be reconstructed in a fresh
     * ViewModel. The payload stays opaque to the preferences repository.
     */
    private fun observeExerciseReconciliation() {
        viewModelScope.launch {
            sessionSets.collect { sets ->
                val knownIds = addedExercises.value.map { it.id }.toSet()
                val missingExercises = sets
                    .filter { it.planTargetSnapshotId == null }
                    .map { it.exerciseId }
                    .distinct()
                    .filterNot { it in knownIds }
                    .mapNotNull { exerciseRepository.getExerciseById(it) }

                if (missingExercises.isNotEmpty()) {
                    addedExercises.update { current ->
                        val currentIds = current.map { it.id }.toSet()
                        current + missingExercises.filterNot { it.id in currentIds }
                    }
                }
            }
        }
    }

    /**
     * Brings back the ad-hoc exercises listed in the stored order. The SavedStateHandle only
     * survives process death; after a cold start an added exercise without sets would otherwise
     * be gone.
     */
    private suspend fun restoreOrderedAdHocExercises(exerciseIds: List<Long>) {
        val knownIds = addedExercises.value.map { it.id }.toSet()
        val missingIds = exerciseIds.filterNot { it in knownIds }
        if (missingIds.isEmpty()) return
        val restoredById = exerciseRepository.getExercisesByIds(missingIds).associateBy { it.id }
        val restored = missingIds.mapNotNull { restoredById[it] }
        if (restored.isEmpty()) return
        addedExercises.update { current ->
            val currentIds = current.map { it.id }.toSet()
            current + restored.filterNot { it.id in currentIds }
        }
    }

    fun addExercise(exercise: Exercise) = addExercises(listOf(exercise))

    /**
     * Adds [exercises] from the picker in their order. An exercise already in the workout as an
     * added exercise is not added twice. Afterwards [WorkoutEvent.ExerciseFocus] makes the first
     * of them the active exercise, also when it was already there.
     */
    fun addExercises(exercises: List<Exercise>) {
        val picked = exercises.distinctBy { it.id }
        val first = picked.firstOrNull() ?: return
        val alreadyAdded = addedExercises.value.any { it.id == first.id }
        addedExercises.update { current ->
            val currentIds = current.map { it.id }.toSet()
            current + picked.filterNot { it.id in currentIds }
        }
        val keys = picked.map { WorkoutExerciseKey.AdHoc(it.id).stableListKey() }
        viewModelScope.launch {
            awaitPlanTargets()
            // Stored with the order, so the exercise survives a cold start even without sets.
            exerciseOrder.update { storedKeys ->
                if (keys.all { it in storedKeys }) return@update null
                val arranged = SessionExerciseOrder.arrange(currentOrderRows(), storedKeys)
                    .flatMap { it.memberKeys }
                arranged + keys.filterNot { it in arranged }
            }
            _events.emit(
                WorkoutEvent.ExerciseFocus(
                    key = WorkoutExerciseKey.AdHoc(first.id),
                    exerciseName = strings.exerciseName(first),
                    added = !alreadyAdded
                )
            )
        }
    }

    /**
     * Moves the exercise or superset block containing [key] one place up or down. Only the
     * display order of this session changes; plan targets, their `orderIndex` and superset
     * groups stay as they are. The step is computed on the order in memory under the store
     * mutex, so two quick taps move two places. It waits for the plan targets, like
     * [addExercise].
     */
    fun moveExercise(key: WorkoutExerciseKey, direction: SessionOrderMove) {
        viewModelScope.launch {
            awaitPlanTargets()
            exerciseOrder.update(precondition = ::sessionAllowsReorder) { storedKeys ->
                SessionExerciseOrder.move(
                    arranged = SessionExerciseOrder.arrange(currentOrderRows(), storedKeys),
                    key = key.stableListKey(),
                    direction = direction
                )
            }
        }
    }

    private fun currentOrderRows() = sessionOrderRows(planTargets.value.orEmpty(), addedExercises.value)

    /**
     * Suspends until the first target list is in [planTargets]. A StateFlow sets its value before
     * a collector sees it, so the caller reads the loaded list whatever dispatcher resumes it.
     */
    private suspend fun awaitPlanTargets() {
        planTargets.first { it != null }
    }

    private suspend fun sessionAllowsReorder(): Boolean = try {
        sessionIsMutable()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w("ActiveWorkoutVM", "Session fuer das Verschieben nicht lesbar: ${e.message}", e)
        false
    }

    fun showExercisePicker() {
        showExercisePicker.value = true
    }

    fun dismissExercisePicker() {
        showExercisePicker.value = false
    }

    fun showFinishDialog() {
        showFinishDialog.value = true
    }

    /** Opens the picker for an exercise that does the plan slot [key] in this workout. */
    fun openReplacePicker(key: WorkoutExerciseKey.Planned) {
        swapState.update { it.copy(pickerFor = key) }
    }

    fun dismissReplacePicker() {
        swapState.update { it.copy(pickerFor = null) }
    }

    /**
     * [exercise] was picked for the slot [key]. When it was trained before and has no free sets in
     * this workout yet, the history question comes first; otherwise it takes the slot and counts.
     * A failed history read asks rather than counting silently.
     */
    fun pickReplacement(key: WorkoutExerciseKey.Planned, exercise: Exercise) {
        swapState.update { it.copy(pickerFor = null) }
        viewModelScope.launch {
            val freeSets = sessionSets.value.any { it.exerciseId == exercise.id && it.planTargetSnapshotId == null }
            val counted = try {
                workoutRepository.hasCountedHistory(exercise.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("ActiveWorkoutVM", "Verlauf der Ersatzuebung nicht lesbar: ${e.message}", e)
                true
            }
            if (ExerciseSwapRules.asksHistoryQuestion(viaAlternativeChip = false, existingFreeSetsInSession = freeSets, hasCountedHistory = counted)) {
                swapState.update { it.copy(historyQuestion = HistoryQuestionUi(key, exercise)) }
            } else {
                replaceExercise(key, exercise.id, countsForHistory = true)
            }
        }
    }

    /** The answer to "use the history?": the picked exercise takes the slot with it. */
    fun answerHistoryQuestion(countsForHistory: Boolean) {
        val question = swapState.value.historyQuestion ?: return
        swapState.update { it.copy(historyQuestion = null) }
        viewModelScope.launch { replaceExercise(question.key, question.exercise.id, countsForHistory) }
    }

    /** The question was dismissed: nothing is swapped. */
    fun dismissHistoryQuestion() {
        swapState.update { it.copy(historyQuestion = null) }
    }

    /**
     * A chip under the slot [key]: an alternative takes the slot without the question and counts,
     * [exerciseId] null goes back to the planned exercise.
     */
    fun swapToChip(key: WorkoutExerciseKey.Planned, exerciseId: Long?) {
        viewModelScope.launch { replaceExercise(key, exerciseId, countsForHistory = exerciseId?.let { true }) }
    }

    /**
     * Stores the swap and focuses the slot under the name of the exercise now doing it, so the
     * screen reader hears it. Rest timer and expansion stay with the slot's key.
     */
    private suspend fun replaceExercise(key: WorkoutExerciseKey.Planned, exerciseId: Long?, countsForHistory: Boolean?) {
        try {
            mutationMutex.withLock {
                if (!sessionIsMutable()) return
                workoutRepository.replaceExercise(sessionId, key.snapshotId, exerciseId, countsForHistory)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setError(message = strings.get(UxR.string.workout_swap_failed, e.toUserDetail(strings)))
            return
        }
        // The swap is stored; without the name there is only no announcement.
        val shownId = exerciseId ?: planTargets.value.orEmpty().find { it.id == key.snapshotId }?.exerciseId
        val shownName = try {
            shownId?.let { exerciseRepository.getExerciseById(it) }?.let(strings::exerciseName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("ActiveWorkoutVM", "Name der getauschten Uebung nicht lesbar: ${e.message}", e)
            null
        }
        shownName?.let { _events.emit(WorkoutEvent.ExerciseFocus(key, it, added = false)) }
    }

    fun dismissFinishDialog() {
        showFinishDialog.value = false
    }

    /**
     * Logs a set. With [loadParts] (an exercise with load distribution, see
     * [com.thrym.app.domain.model.Exercise.loadDistribution]) the set stores the three parts and
     * their sum as its weight; [weightKg] is then ignored. Without, the set has a total only.
     * With [cardio] it is a block of a cardio exercise, see [logCardio].
     */
    fun logSet(
        exerciseId: Long,
        reps: Int,
        weightKg: Double,
        setType: SetType = SetType.NORMAL,
        intensity: String = "",
        submissionId: Long = nextSubmissionId(),
        key: WorkoutExerciseKey = WorkoutExerciseKey.AdHoc(exerciseId),
        intention: SetIntention = SetIntention.UNKNOWN,
        loadParts: LoadParts? = null,
        cardio: CardioBlock? = null
    ) {
        val weightKg = loadParts?.totalKg ?: weightKg
        viewModelScope.launch {
            if ((operationState.value.logInFlightByExercise[key] ?: 0) > 0) return@launch
            operationState.update {
                it.copy(logInFlightByExercise = incrementCounter(it.logInFlightByExercise, key))
            }
            var persisted = false
            try {
                mutationMutex.withLock {
                    if (!sessionIsMutable()) return@withLock
                    if (cardio == null) {
                        requireValidSetInput(reps, weightKg, loadParts, allowsAssistance = allowsAssistance(exerciseId, weightKg))
                    }
                    require(key !is WorkoutExerciseKey.AdHoc || key.exerciseId == exerciseId) {
                        "Ad-hoc exercise key does not match exercise"
                    }
                    val plannedTarget = (key as? WorkoutExerciseKey.Planned)?.let { planned ->
                        planTargets.value.orEmpty().find { it.id == planned.snapshotId }
                    }
                    // On a replaced slot B logs free sets of its own, numbered from 1.
                    val replacedSlot = plannedTarget?.takeIf { it.replacementExerciseId != null }
                    val replacementId = replacedSlot?.replacementExerciseId
                    require(replacementId == null || replacementId == exerciseId) {
                        "Exercise does not replace this plan slot"
                    }
                    val sessionSetsNow = workoutRepository.getSetsForSessionList(sessionId)
                    val persistedSets = sessionSetsNow.filter { existing ->
                        when {
                            replacementId != null ->
                                existing.exerciseId == replacementId && existing.planTargetSnapshotId == null
                            key is WorkoutExerciseKey.Planned ->
                                existing.planTargetSnapshotId == key.snapshotId
                            else ->
                                existing.exerciseId == exerciseId && existing.planTargetSnapshotId == null
                        }
                    }
                    val setNumber = (persistedSets.maxOfOrNull { it.setNumber } ?: 0) + 1
                    val prefs = appPreferencesRepository.preferences.first()
                    val parsedRpe = computeIntensity(
                        intensity,
                        // Cardio has no reps in reserve, its effort is always an RPE.
                        if (cardio != null) IntensitySystem.RPE else effectiveIntensitySystem(prefs.intensitySystem, key)
                    )
                    val completedAtInstant = Instant.now()

                    val set = WorkoutSet(
                        sessionId = sessionId,
                        exerciseId = exerciseId,
                        setNumber = setNumber,
                        reps = reps,
                        weightKg = weightKg,
                        setType = setType,
                        completedAt = LocalDateTime.ofInstant(
                            completedAtInstant,
                            ZoneId.systemDefault()
                        ),
                        rpe = parsedRpe,
                        planTargetSnapshotId = (key as? WorkoutExerciseKey.Planned)?.snapshotId
                            ?.takeIf { replacementId == null },
                        cardio = cardio
                    ).withLoadParts(loadParts)
                    // The repository owns record recalculation and does it inside the same
                    // transaction as the insert. The ViewModel only compares the sets before and
                    // after and must stay inside mutationMutex until that comparison is done, so
                    // a concurrent delete/update cannot interleave with it.
                    // Best-effort snapshot: a statistics-read failure must never block the
                    // repository mutation. Without a snapshot no NewRecords event is emitted,
                    // because an unknown baseline could otherwise produce false positives.
                    val setsBefore = if (setType != SetType.WARMUP && cardio == null) snapshotRecordSets(exerciseId) else null
                    workoutRepository.addSet(set, intention)
                    persisted = true
                    if (setsBefore != null) {
                        emitImprovedRecords(exerciseId, setsBefore)
                    }
                    // A zero duration selects the elapsed-time display. Count only NORMAL sets
                    // against the deload-adjusted target for this exact planned row. A rest time
                    // stored in the plan always counts down, also with the global switch off;
                    // every superset member keeps its own value. B fills what A left open, like
                    // an added exercise without a deload.
                    val exerciseComplete = if (replacedSlot != null) {
                        isPlannedExerciseComplete(
                            planTarget = replacementTarget(
                                replacedSlot,
                                sessionSetsNow.filter { it.planTargetSnapshotId == replacedSlot.id }
                            ),
                            deloadMode = null,
                            previousSets = persistedSets,
                            newSetType = setType,
                            unitSystem = prefs.unitSystem
                        )
                    } else {
                        isPlannedExerciseComplete(
                            planTarget = plannedTarget,
                            deloadMode = prefs.deloadMode,
                            previousSets = persistedSets,
                            newSetType = setType,
                            unitSystem = prefs.unitSystem
                        )
                    }
                    restTimers.replace { currentTimers ->
                        // After a cardio block no rest starts by itself.
                        if (setType == SetType.WARMUP || cardio != null || exerciseComplete) {
                            currentTimers - key
                        } else {
                            currentTimers + (
                                key to RestTimerUi(
                                    startTime = completedAtInstant,
                                    durationSeconds = PlanRestTime.resolve(
                                        planRestSeconds = plannedTarget?.restSeconds,
                                        autoRestTimerEnabled = prefs.autoRestTimerEnabled,
                                        defaultRestSeconds = prefs.defaultRestTimeSeconds
                                    )
                                )
                            )
                        }
                    }
                }
                if (!persisted) return@launch

                operationState.update {
                    it.copy(logSuccessSubmissions = it.logSuccessSubmissions + submissionId)
                }
                // Logged again by hand after a failure: the offered retry would store it twice.
                _error.update { error ->
                    error?.takeUnless { (it.retry as? WorkoutRetryDescriptor.LogSet)?.key == key }
                }
            } catch (e: Exception) {
                setError(
                    message = strings.get(UxR.string.workout_set_save_failed, e.toUserDetail(strings)),
                    retry = WorkoutRetryDescriptor.LogSet(
                        key = key,
                        exerciseId = exerciseId,
                        reps = reps,
                        weightKg = weightKg,
                        setType = setType,
                        intensity = intensity,
                        submissionId = submissionId,
                        intention = intention,
                        loadParts = loadParts,
                        cardio = cardio
                    )
                )
            } finally {
                operationState.update {
                    it.copy(
                        logInFlightByExercise = decrementCounter(
                            it.logInFlightByExercise,
                            key
                        )
                    )
                }
            }
        }
    }

    /** Logs a block of a cardio exercise: a normal set without reps and weight. [rpe] as typed, blank without. */
    fun logCardio(
        exerciseId: Long,
        block: CardioBlock,
        rpe: String = "",
        submissionId: Long = nextSubmissionId(),
        key: WorkoutExerciseKey = WorkoutExerciseKey.AdHoc(exerciseId)
    ) = logSet(
        exerciseId = exerciseId,
        reps = 0,
        weightKg = 0.0,
        intensity = rpe,
        submissionId = submissionId,
        key = key,
        cardio = block
    )

    fun dismissRestTimer(key: WorkoutExerciseKey) {
        viewModelScope.launch {
            mutationMutex.withLock {
                restTimers.replace { current ->
                    current - key
                }
            }
        }
    }

    /** Lengthens or shortens a running countdown (Liquid Glass pause: "−15 s" / "+30 s"). */
    fun adjustRestTimer(key: WorkoutExerciseKey, deltaSeconds: Int) {
        viewModelScope.launch {
            mutationMutex.withLock {
                restTimers.replace { current ->
                    val timer = current[key] ?: return@replace current
                    current + (key to timer.adjustedBy(deltaSeconds, Instant.now()))
                }
            }
        }
    }

    private fun effectiveIntensitySystem(
        configured: IntensitySystem,
        key: WorkoutExerciseKey
    ): IntensitySystem {
        if (configured != IntensitySystem.OFF || key !is WorkoutExerciseKey.Planned) {
            return configured
        }
        // B in a replaced slot has no coach, so no RPE target turns the scale on.
        val target = planTargets.value.orEmpty().find { it.id == key.snapshotId }
            ?.takeIf { it.replacementExerciseId == null }
        return effectiveRowIntensitySystem(configured, target)
    }

    private fun effectiveRowIntensitySystem(
        configured: IntensitySystem,
        planTarget: WorkoutPlanTarget?
    ): IntensitySystem = if (
        configured == IntensitySystem.OFF && planTarget?.config is ProgressionConfig.RpeRir
    ) {
        IntensitySystem.RPE
    } else {
        configured
    }

    private fun computeIntensity(intensity: String, intensitySystem: IntensitySystem): Double? {
        if (intensity.isBlank()) return null
        val rawVal = parseDecimal(intensity)
            ?: throw UserMessageException(strings.get(UxR.string.workout_intensity_invalid, strings.get(intensitySystem.labelRes())))
        return WorkoutNumericValidation.storedRpe(rawVal, intensitySystem)
    }

    /** Only an exercise that counts from the body weight takes assistance, a negative weight. */
    private suspend fun allowsAssistance(exerciseId: Long, weightKg: Double): Boolean =
        weightKg < 0.0 && exerciseRepository.getExerciseById(exerciseId)?.tracksAddedLoad == true

    private fun requireValidSetInput(reps: Int, weightKg: Double, loadParts: LoadParts?, allowsAssistance: Boolean) {
        if (!WorkoutNumericValidation.isValidReps(reps)) {
            throw UserMessageException(strings.get(UxR.string.workout_reps_invalid))
        }
        if (!WorkoutNumericValidation.isValidInputWeightKg(weightKg, allowsAssistance) || loadParts?.isValid == false) {
            throw UserMessageException(strings.get(UxR.string.workout_weight_invalid))
        }
    }

    /**
     * Emits one NewRecords event for the records a successful repository mutation beat, by the
     * shared rule [SessionRecords.liveImprovements]: an earlier best of another workout must
     * fall, so the first workout of an exercise, a tie and a lowered edit stay quiet. A
     * bodyweight exercise counts its weight as an added load, so it has no e1RM record. The
     * repository owns record recalculation, so this never writes a record itself.
     */
    private suspend fun emitImprovedRecords(exerciseId: Long, setsBefore: List<RecordSetInput>) {
        try {
            val exercise = exerciseRepository.getExerciseById(exerciseId) ?: return
            val addedLoad = exercise.tracksAddedLoad
            val setsAfter = statisticsRepository.getSetsForExerciseList(exerciseId)
                .map { it.toRecordInput(sessionFinished = false) }
            val records = SessionRecords.liveImprovements(sessionId, setsBefore, setsAfter, addedLoad).mapNotNull { line ->
                val type = recordTypeOf(line.type) ?: return@mapNotNull null
                // Live lines always have an earlier best; the rule drops them otherwise.
                val previous = line.previous ?: return@mapNotNull null
                LiveRecordUi(type = type, value = line.value, previous = previous, addedLoad = addedLoad)
            }
            if (records.isEmpty()) return
            // A mark always comes with a weight or reps record of the same set, so it rides along.
            val unitSystem = appPreferencesRepository.preferences.first().unitSystem
            val mark = StrengthMarks.liveMark(sessionId, setsBefore, setsAfter, exercise.category.name, unitSystem.toSharedUnit())
            _events.emit(WorkoutEvent.NewRecords(strings.exerciseName(exercise), records, mark))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("ActiveWorkoutVM", "PR-Pruefung nach Mutation fehlgeschlagen: ${e.message}", e)
        }
    }

    /**
     * Loads every set of the exercise, from all workouts, as the comparison baseline before a
     * repository mutation. Volume is never live, so no set needs its finished flag. Best-effort
     * by design: when statistics are temporarily unavailable the mutation still proceeds and
     * the caller simply skips NewRecords emission.
     */
    private suspend fun snapshotRecordSets(exerciseId: Long): List<RecordSetInput>? =
        try {
            statisticsRepository.getSetsForExerciseList(exerciseId)
                .map { it.toRecordInput(sessionFinished = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("ActiveWorkoutVM", "PR-Snapshot konnte nicht geladen werden: ${e.message}", e)
            null
        }

    /** [shownNumber]: the number the row shows, for the message; without it the stored one. */
    fun deleteSet(setId: Long, shownNumber: Int? = null) {
        viewModelScope.launch {
            mutationMutex.withLock {
                if (!sessionIsMutable()) return@withLock
                try {
                    // Keep a copy so the snackbar can undo the deletion.
                    val sets = runCatching { workoutRepository.getSetsForSessionList(sessionId) }.getOrNull().orEmpty()
                    val deleted = sets.firstOrNull { it.id == setId }
                    val deletedIntention = intentions.value.bySetId[setId] ?: SetIntention.UNKNOWN
                    workoutRepository.deleteSet(setId)
                    if (deleted != null) {
                        deletedSets[setId] = deleted to deletedIntention
                        _events.emit(WorkoutEvent.SetDeleted(setId, shownNumber ?: deleted.setNumber, sets.cardioBlockNumber(deleted)))
                    }
                } catch (e: Exception) {
                    setError(
                        message = strings.get(UxR.string.workout_set_delete_failed, e.toUserDetail(strings)),
                        retry = WorkoutRetryDescriptor.DeleteSet(setId = setId, shownNumber = shownNumber)
                    )
                }
            }
        }
    }

    /**
     * Loads the sets the completion screen derives the records from: every set of this finished
     * session's exercises, from all sessions, each marked with whether its session has ended.
     * The stored records keep no earlier value, so the gain over the best before this workout
     * can only come from the sets.
     */
    fun loadCompletionRecords() {
        viewModelScope.launch {
            try {
                val session = workoutRepository.getSessionById(sessionId) ?: return@launch
                if (session.endTime == null) return@launch
                val completedSessions = workoutRepository.getAllCompletedSessionsList()
                val preferences = appPreferencesRepository.preferences.first()
                _completionFacts.value = TrainingMilestones.completionFacts(
                    sessionId = sessionId,
                    sessions = completedSessions.map { it.toMilestoneSession() },
                    weekStart = preferences.weekStart.toSharedWeekStart(),
                    goalHistory = preferences.weeklyGoalHistory.takeIf { preferences.weeklyGoalEnabled }
                )
                if (preferences.gamificationEnabled && _completionCelebration.value == null) {
                    try {
                        val celebratedXp = celebratedXpBeforeWorkout()
                        // Increases applied automatically count, so they wait until the coach is done.
                        withTimeoutOrNull(COACH_WAIT_MILLIS) {
                            operationState.first {
                                it.finishState != WorkoutFinishState.Completing && it.finishState != WorkoutFinishState.Generating
                            }
                        }
                        val celebration = gamificationRepository.celebrate(sessionId, celebratedXp)
                        savedStateHandle[KEY_COMPLETION_CELEBRATION] = celebration?.toSavedState()
                        _completionCelebration.value = celebration
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        AppLogger.w("ActiveWorkoutVM", "XP nicht berechnet: ${e.message}", e)
                    }
                }
                val exerciseIds = workoutRepository.getSetsForSessionList(sessionId)
                    // Cardio has no records.
                    .filter { it.reps > 0 }
                    .map { it.exerciseId }
                    .distinct()
                if (exerciseIds.isEmpty()) return@launch
                val finishedSessionIds = completedSessions.mapTo(HashSet()) { it.id }
                _completionRecordInputs.value = exerciseIds
                    .flatMap { statisticsRepository.getSetsForExerciseList(it) }
                    .map { it.toRecordInput(sessionFinished = it.sessionId in finishedSessionIds) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.w("ActiveWorkoutVM", "Rekorde fuer die Zusammenfassung nicht geladen: ${e.message}", e)
            } finally {
                _completionLoaded.value = true
            }
        }
    }

    /**
     * The XP sum celebrated before this workout. It is saved before anything waits: when the user
     * leaves meanwhile, the state is saved without the celebration, and after a process death
     * only this sum still brings the level-up.
     */
    private suspend fun celebratedXpBeforeWorkout(): Long? {
        val saved = savedStateHandle.get<Long>(KEY_CELEBRATED_XP_BEFORE)
            ?: (appPreferencesRepository.readCelebratedXp() ?: NOTHING_CELEBRATED).also { savedStateHandle[KEY_CELEBRATED_XP_BEFORE] = it }
        return saved.takeIf { it != NOTHING_CELEBRATED }
    }

    /** Restores the set [deleteSet] removed (snackbar "Rückgängig"), once per deletion. */
    fun undoDeleteSet(setId: Long) {
        viewModelScope.launch {
            mutationMutex.withLock {
                val (set, intention) = deletedSets.remove(setId) ?: return@withLock
                if (!sessionIsMutable()) return@withLock
                try {
                    // Brings back whether the set counted for the exercise's history.
                    workoutRepository.restoreSet(set.copy(id = 0), intention)
                } catch (e: Exception) {
                    setError(message = strings.get(UxR.string.workout_set_restore_failed, e.toUserDetail(strings)))
                }
            }
        }
    }

    /**
     * Corrects a set of the running workout. With [loadParts] the set gets these parts and their
     * sum as its weight ([weightKg] is ignored). Without, a stored distribution stays while the
     * total is unchanged and is dropped when [weightKg] differs (shared rule
     * `LoadDistribution.reconcileEdit`, applied by the repository). With [cardio] the set is a
     * cardio block and gets these values, see [updateCardio].
     */
    fun updateSet(
        setId: Long,
        reps: Int,
        weightKg: Double,
        intensity: String = "",
        intention: SetIntention? = null,
        loadParts: LoadParts? = null,
        cardio: CardioBlock? = null
    ) {
        val weightKg = loadParts?.totalKg ?: weightKg
        viewModelScope.launch {
            operationState.update {
                it.copy(updateInFlightBySet = incrementCounter(it.updateInFlightBySet, setId))
            }
            try {
                mutationMutex.withLock {
                    if (!sessionIsMutable()) return@withLock
                    // Failed validation must leave the edit row open so the user's values can be
                    // corrected in place. The retry descriptor below also keeps the submitted
                    // values available when the repository is temporarily unavailable.
                    val sets = workoutRepository.getSetsForSessionList(sessionId)
                    val set = sets.find { it.id == setId } ?: return@withLock
                    if (cardio == null) {
                        requireValidSetInput(
                            reps,
                            weightKg,
                            loadParts,
                            allowsAssistance = set.weightKg < 0.0 || allowsAssistance(set.exerciseId, weightKg)
                        )
                    }

                    val prefs = appPreferencesRepository.preferences.first()
                    // When intensity tracking is OFF, the intensity UI is hidden and the
                    // incoming string is always blank — preserve the existing RPE instead
                    // of wiping it out. When intensity tracking is on, a blank string means
                    // the user intentionally cleared the field.
                    val intensitySystem = effectiveIntensitySystem(
                        configured = prefs.intensitySystem,
                        key = set.planTargetSnapshotId?.let { WorkoutExerciseKey.Planned(it) }
                            ?: WorkoutExerciseKey.AdHoc(set.exerciseId)
                    )
                    val newRpe = if (intensitySystem == IntensitySystem.OFF) {
                        set.rpe
                    } else {
                        computeIntensity(intensity, if (cardio != null) IntensitySystem.RPE else intensitySystem)
                    }

                    val updatedSet = set.copy(
                        reps = reps,
                        weightKg = weightKg,
                        rpe = newRpe,
                        cardio = cardio
                    ).let { edited -> if (loadParts != null) edited.withLoadParts(loadParts) else edited }
                    val setsBefore = if (cardio == null) snapshotRecordSets(updatedSet.exerciseId) else null
                    workoutRepository.updateSet(updatedSet, intention)
                    if (setsBefore != null) {
                        emitImprovedRecords(updatedSet.exerciseId, setsBefore)
                    }
                    operationState.update {
                        it.copy(
                            updateSuccessCountBySet = incrementCounter(
                                it.updateSuccessCountBySet,
                                setId
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                setError(
                    message = strings.get(UxR.string.workout_set_update_failed, e.toUserDetail(strings)),
                    retry = WorkoutRetryDescriptor.UpdateSet(
                        setId = setId,
                        reps = reps,
                        weightKg = weightKg,
                        intensity = intensity,
                        intention = intention,
                        loadParts = loadParts,
                        cardio = cardio
                    )
                )
            } finally {
                operationState.update {
                    it.copy(updateInFlightBySet = decrementCounter(it.updateInFlightBySet, setId))
                }
            }
        }
    }

    /** Corrects a block of a cardio exercise in the running workout. [rpe] as typed, blank removes it. */
    fun updateCardio(setId: Long, block: CardioBlock, rpe: String = "") =
        updateSet(setId = setId, reps = 0, weightKg = 0.0, intensity = rpe, cardio = block)

    /**
     * Finishes the workout. [decisions] say what happens to the plan for each replaced slot; the
     * repository applies them in the same transaction and skips those that no longer fit.
     */
    fun finishWorkout(decisions: List<ReplacementDecisionInput> = emptyList()) {
        viewModelScope.launch {
            var generateAfterFinish = false
            var planChanged = false
            mutationMutex.withLock {
                if (operationState.value.finishState != WorkoutFinishState.Idle) {
                    return@withLock
                }
                operationState.update { it.copy(finishState = WorkoutFinishState.Completing) }
                var discardEmptySession = false
                try {
                    val session = workoutRepository.getSessionById(sessionId)
                    when {
                        session == null -> {
                            showFinishDialog.value = false
                            operationState.update {
                                it.copy(finishState = WorkoutFinishState.CompletedWithoutReview)
                            }
                            // No session left to rest between sets of.
                            restTimers.clear()
                        }
                        session.endTime != null -> {
                            showFinishDialog.value = false
                            operationState.update {
                                it.copy(finishState = WorkoutFinishState.Generating)
                            }
                            generateAfterFinish = true
                            // The session is over; pending rest timers must not linger.
                            restTimers.clear()
                        }
                        else -> {
                            discardEmptySession =
                                workoutRepository.getSetCountForSession(sessionId) == 0
                            if (discardEmptySession) {
                                workoutRepository.deleteSession(sessionId)
                                showFinishDialog.value = false
                                operationState.update {
                                    it.copy(
                                        finishState = WorkoutFinishState.CompletedWithoutReview
                                    )
                                }
                                restTimers.clear()
                                // A discarded session has no summary that could show the order.
                                exerciseOrder.clear()
                            } else {
                                workoutRepository.finishWorkout(sessionId, decisions)
                                planChanged = decisions.any { it.decision == ReplacementDecision.REPLACE_IN_PLAN }
                                showFinishDialog.value = false
                                operationState.update {
                                    it.copy(finishState = WorkoutFinishState.Generating)
                                }
                                generateAfterFinish = true
                                // The session is over; pending rest timers must not linger.
                                restTimers.clear()
                            }
                        }
                    }
                } catch (e: Exception) {
                    setError(
                        message = strings.get(UxR.string.workout_finish_failed, e.toUserDetail(strings)),
                        retry = WorkoutRetryDescriptor.FinishWorkout(
                            discardEmptySession = discardEmptySession,
                            decisions = decisions
                        )
                    )
                    operationState.update { it.copy(finishState = WorkoutFinishState.Idle) }
                }
            }
            if (generateAfterFinish) {
                generateProgression(sessionId, planChanged)
            }
        }
    }

    /**
     * A slot of the plan got another exercise: open suggestions for the old one no longer fit it.
     * A failure leaves them for the next reconciliation and never fails the finish.
     */
    private suspend fun reconcileAfterPlanChange() {
        try {
            progressionRepository.reconcileOutstandingSuggestions()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("ActiveWorkoutVM", "Offene Vorschlaege nach Planaenderung nicht abgeglichen: ${e.message}", e)
        }
    }

    fun retryProgressionGeneration() {
        viewModelScope.launch {
            var retrySessionId: Long? = null
            mutationMutex.withLock {
                val failed = operationState.value.finishState as? WorkoutFinishState.GenerationFailed
                    ?: return@withLock
                retrySessionId = failed.sessionId
                operationState.update { it.copy(finishState = WorkoutFinishState.Generating) }
            }
            retrySessionId?.let { generateProgression(it) }
        }
    }

    private fun recoverCompletedSession() {
        viewModelScope.launch {
            var completedSessionId: Long? = null
            try {
                mutationMutex.withLock {
                    if (operationState.value.finishState != WorkoutFinishState.Idle) {
                        return@withLock
                    }
                    val session = workoutRepository.getSessionById(sessionId)
                    if (session?.endTime != null) {
                        completedSessionId = session.id
                        restTimers.clear()
                        operationState.update { it.copy(finishState = WorkoutFinishState.Generating) }
                    }
                }
                completedSessionId?.let { generateProgression(it) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                runCatching {
                    AppLogger.w(
                        "ActiveWorkoutVM",
                        "Recovery-Pruefung fuer beendetes Training fehlgeschlagen: ${e.message}",
                        e
                    )
                }
            }
        }
    }

    private suspend fun generateProgression(completedSessionId: Long, planChanged: Boolean = false) {
        try {
            val result = try {
                progressionRepository.generateOutcomesForSession(completedSessionId)
            } finally {
                // Afterwards, so it also covers the new suggestions, as on iOS.
                if (planChanged) reconcileAfterPlanChange()
            }
            autoApplyIncreases(completedSessionId)
            reviewTrainingMaxes(completedSessionId)
            operationState.update {
                it.copy(
                    finishState = if (result.reviewItemCount > 0 || result.insertedCount > 0) {
                        // Fresh outcomes exist: either decisions are pending or the coach
                        // evaluated the session and recorded informational results
                        // (KEEP_TARGET / INSUFFICIENT_DATA). Both deserve the review
                        // screen instead of a silent close without feedback.
                        WorkoutFinishState.ReviewReady(completedSessionId)
                    } else {
                        WorkoutFinishState.CompletedWithoutReview
                    }
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            reviewTrainingMaxes(completedSessionId)
            operationState.update {
                it.copy(
                    finishState = WorkoutFinishState.GenerationFailed(
                        sessionId = completedSessionId,
                        message = GENERATION_FAILURE_MESSAGE
                    )
                )
            }
            runCatching {
                AppLogger.w(
                    "ActiveWorkoutVM",
                    "Progressionsvorschlaege konnten nicht erzeugt werden: ${e.message}",
                    e
                )
            }
        }
    }

    /**
     * Offers what this workout suggests for the training max: the result of its own top set, and at
     * the end of a cycle every exercise of its program. Older suggestions wait at the meta plan, so
     * a workout that already belongs to the new cycle does not show those of the last one again.
     */
    private suspend fun reviewTrainingMaxes(completedSessionId: Long) {
        val session = runCatching { workoutRepository.getSessionById(completedSessionId) }.getOrNull()
        val program = session?.metaPlanId
        val startedAt = session?.startTime?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
        trainingMaxReview.observe(waitsAtMetaPlan = program != null) { open ->
            open.suggestion.sourceSessionId == completedSessionId ||
                (program != null && open.metaPlanId == program && startedAt < open.suggestion.decisionNotBefore)
        }
    }

    /**
     * "Steigerungen automatisch übernehmen": the session's increases go into the plan as with
     * "Alle sicheren übernehmen" ([ProgressionAutoApply]); backoffs wait in the review. The same
     * goes for increases of a training max. A failure leaves the suggestions pending, so the
     * athlete can still decide them there.
     */
    private suspend fun autoApplyIncreases(completedSessionId: Long) {
        try {
            if (!appPreferencesRepository.preferences.first().autoApplyProgression) return
            val selected = progressionRepository.observeReviewItems(completedSessionId).first()
                .filter { suggestion ->
                    val outcome = suggestion.outcome
                    suggestion.sourceTarget.sessionId == completedSessionId &&
                        suggestion.status == ProgressionSuggestionStatus.PENDING &&
                        ProgressionAutoApply.appliesWithoutReview(
                            outcome.type.name,
                            outcome.reasonCode.name,
                            source = outcome.sourceTarget.let { ProgressionTargetInput(it.sets, it.reps, it.weightKg) },
                            proposed = (outcome as? ProgressionOutcome.ProposeChange)?.proposedTarget
                                ?.let { ProgressionTargetInput(it.sets, it.reps, it.weightKg) }
                        )
                }
                .distinctBy { Triple(it.sourceTarget.planId, it.sourceTarget.exerciseId, it.sourceTarget.orderIndex) }
                .mapNotNull { suggestion ->
                    (suggestion.outcome as? ProgressionOutcome.ProposeChange)?.let { suggestion.id to it.proposedTarget }
                }
                .toMap()
            if (selected.isNotEmpty()) {
                progressionRepository.acceptSuggestions(selected)
                progressionRepository.reconcileOutstandingSuggestions()
            }
            trainingMaxReview.applyAutomaticIncreases()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            runCatching {
                AppLogger.w(
                    "ActiveWorkoutVM",
                    "Steigerungen konnten nicht automatisch uebernommen werden: ${e.message}",
                    e
                )
            }
        }
    }

    private suspend fun sessionIsMutable(): Boolean {
        val session = workoutRepository.getSessionById(sessionId)
        return session != null && session.endTime == null
    }

    fun retryLastError() {
        val retry = _error.value?.retry ?: return
        _error.value = null
        when (retry) {
            is WorkoutRetryDescriptor.LogSet -> logSet(
                key = retry.key,
                exerciseId = retry.exerciseId,
                reps = retry.reps,
                weightKg = retry.weightKg,
                setType = retry.setType,
                intensity = retry.intensity,
                submissionId = retry.submissionId,
                intention = retry.intention,
                loadParts = retry.loadParts,
                cardio = retry.cardio
            )
            is WorkoutRetryDescriptor.UpdateSet -> updateSet(
                setId = retry.setId,
                reps = retry.reps,
                weightKg = retry.weightKg,
                intensity = retry.intensity,
                intention = retry.intention,
                loadParts = retry.loadParts,
                cardio = retry.cardio
            )
            is WorkoutRetryDescriptor.DeleteSet -> deleteSet(retry.setId, retry.shownNumber)
            is WorkoutRetryDescriptor.FinishWorkout -> finishWorkout(retry.decisions)
        }
    }

    fun clearError() {
        _error.value = null
    }

    /**
     * Surfaces picker-level failures (loading or creating exercises) through the regular
     * error snackbar. Method reference is stable across recompositions, so the picker's
     * exercise flow is not restarted on every recomposition.
     */
    fun reportPickerError(message: String) {
        setError(message = message)
    }

    private fun setError(message: String, retry: WorkoutRetryDescriptor? = null) {
        _error.value = WorkoutErrorUi(
            message = message,
            retry = retry,
            id = errorSequence++
        )
    }

    private fun <K> incrementCounter(counter: Map<K, Int>, key: K): Map<K, Int> =
        counter + (key to ((counter[key] ?: 0) + 1))

    private fun <K> decrementCounter(counter: Map<K, Int>, key: K): Map<K, Int> {
        val next = (counter[key] ?: 0) - 1
        return if (next <= 0) counter - key else counter + (key to next)
    }

    companion object {
        private const val KEY_ADDED_EXERCISE_IDS = "addedExerciseIds"
        private const val KEY_COMPLETION_CELEBRATION = "completionCelebration"
        private const val KEY_CELEBRATED_XP_BEFORE = "celebratedXpBefore"

        /** Stands for "nothing celebrated yet" in the saved state; a sum is never negative. */
        private const val NOTHING_CELEBRATED = -1L
        private const val GENERATION_FAILURE_MESSAGE = "progression_generation_failed"
    }
}

private const val COACH_WAIT_MILLIS = 3_000L

/** The place of a cardio [set] on its card, from 1; null for a strength set. */
private fun List<WorkoutSet>.cardioBlockNumber(set: WorkoutSet): Int? = if (set.cardio == null) null else {
    filter { it.exerciseId == set.exerciseId && it.planTargetSnapshotId == set.planTargetSnapshotId }
        .sortedBy { it.setNumber }
        .indexOfFirst { it.id == set.id } + 1
}

private fun WorkoutSession.toMilestoneSession(): MilestoneSession = MilestoneSession(
    id = id,
    epochDay = startTime.toLocalDate().toEpochDay(),
    // Only the order matters, so a fixed offset is enough.
    orderKey = startTime.toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
    isDeload = isDeload
)
