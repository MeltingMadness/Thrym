package com.thrym.shared.ios

import com.thrym.shared.importing.ExerciseImportTarget
import com.thrym.shared.importing.ForeignImport
import com.thrym.shared.importing.ForeignImportResult
import com.thrym.shared.importing.ForeignImportReview
import com.thrym.shared.importing.ForeignImportReviewRow
import com.thrym.shared.importing.ForeignImportSession
import com.thrym.shared.importing.ForeignImportTexts
import com.thrym.shared.importing.ForeignPlanImportReview
import com.thrym.shared.importing.ForeignPlanImportSession
import com.thrym.shared.importing.ForeignPlanImportTexts
import com.thrym.shared.store.ProgressionLifecycle
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn

/**
 * iOS bridge for the import from other apps (Liftin, Alpha Progression, Boostcamp). Holds one
 * open review at a time: of workouts ([currentReview]) or, for Alpha Progression's plan export,
 * of plans ([currentPlanReview], the `plan…` functions). The rules for matching, duplicates,
 * checks, plan selection and merging live in `com.thrym.shared.importing`. Failures come back as
 * reason codes ([IosForeignImportFailure]), never as texts, so SwiftUI words them in the app
 * language.
 */
class IosForeignImportFeature {
    private val scope: CoroutineScope = MainScope()
    private var review: ForeignImportReview? = null
    private var planReview: ForeignPlanImportReview? = null

    /**
     * Reads the picked file and opens a review on top of the current training data: a workout
     * review, or for a plan export a plan review (exactly one of the three results is set).
     * [assistedNameSuffix] marks the assisted variant in the name of a new exercise
     * ("assistiert"), in the app language. [localizedBuiltInNames] are the names of the built-in
     * exercises in every app language with their stored names.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun inspect(
        base64Data: String,
        assistedNameSuffix: String,
        localizedBuiltInNames: Map<String, String>,
        onResult: (IosForeignImportReview?, IosForeignPlanImportReview?, IosForeignImportFailure?) -> Unit,
    ) {
        review = null
        planReview = null
        scope.launch {
            val outcome = runCatching {
                val store = IosTrainingStore.current()
                    ?: return@runCatching IosForeignImportFailure(IosForeignImportFailure.STORE_UNAVAILABLE, emptyList())
                val current = store.snapshot()
                val zone = TimeZone.currentSystemDefault()
                withContext(Dispatchers.Default) {
                    when (val parsed = ForeignImport.parse(Base64.decode(base64Data), zone)) {
                        is ForeignImportResult.Failure ->
                            IosForeignImportFailure(parsed.failure.reason.name, parsed.failure.supportedApps)
                        is ForeignImportResult.Success ->
                            ForeignImportReview(
                                ForeignImportSession(current, parsed.import, zone, assistedNameSuffix, localizedBuiltInNames),
                            )
                        is ForeignImportResult.PlansSuccess ->
                            ForeignPlanImportReview(
                                ForeignPlanImportSession(current, parsed.import, assistedNameSuffix, localizedBuiltInNames),
                            )
                    }
                }
            }.getOrElse { IosForeignImportFailure(IosForeignImportFailure.UNREADABLE, emptyList()) }
            when (outcome) {
                is ForeignImportReview -> {
                    review = outcome
                    onResult(outcome.toIos(), null, null)
                }
                is ForeignPlanImportReview -> {
                    planReview = outcome
                    onResult(null, outcome.toIos(), null)
                }
                is IosForeignImportFailure -> onResult(null, null, outcome)
            }
        }
    }

    /** The open review after the user's changes, or null when none is open. */
    fun currentReview(): IosForeignImportReview? = review?.toIos()

    fun chooseExisting(key: String, exerciseId: Long): IosForeignImportReview? {
        review?.chooseExisting(key, exerciseId)
        return currentReview()
    }

    fun confirmSuggestion(key: String): IosForeignImportReview? {
        review?.confirmSuggestion(key)
        return currentReview()
    }

    /** Prefill for "create as custom exercise" of [key]: the current choice or a guess. */
    fun draftForNewExercise(key: String): IosForeignImportNewExercise? =
        review?.newExerciseDraft(key)?.let {
            IosForeignImportNewExercise(it.name, it.primaryMuscleGroup, it.category, it.secondaryMuscleGroups, it.notes)
        }

    /** Null on success; otherwise the reason code of `NewExerciseNameProblem` (EMPTY, TAKEN). */
    fun setNewExercise(
        key: String,
        name: String,
        primaryMuscleGroup: String,
        category: String,
        secondaryMuscleGroups: List<String>,
        notes: String,
    ): String? {
        val current = review ?: return null
        return current.setNewExercise(
            key,
            ExerciseImportTarget.NewExercise(name, primaryMuscleGroup, category, secondaryMuscleGroups, notes),
        )?.name
    }

    /**
     * Merges the review into the training data after saving a recovery point, then lets the
     * progression evidence catch up like after a backup import. The error is [DATA_CHANGED] when
     * the data changed since the review was built; the review is then built again on the current
     * data with the user's choices kept where possible ([currentReview]). Otherwise it is a
     * message of the store (German, translated with `ilSharedMessage`) or null with a generic
     * failure.
     */
    fun importReview(
        sourceNote: String,
        onResult: (IosForeignImportSummary?, String?) -> Unit,
    ) {
        val current = review ?: return onResult(null, null)
        scope.launch {
            runCatching {
                val store = IosTrainingStore.current()
                    ?: throw IllegalStateException(
                        IosTrainingStore.currentError() ?: "Trainingsdaten konnten nicht geladen werden."
                    )
                val merged = withContext(Dispatchers.Default) {
                    current.merge(ForeignImportTexts(sourceNote))
                }
                store.mergeIfUnchangedWithRecovery(merged.payload, current.session.current) { recovery ->
                    // Runs under the store's transaction mutex: only persist the snapshot.
                    IosTrainingStore.saveRecovery(recovery)
                }
                // A failure here does not undo the import; the user is told, as on Android.
                val progressionRecovered = runCatching {
                    val lifecycle = ProgressionLifecycle(store)
                    lifecycle.generateMissingOutcomes()
                    lifecycle.reconcileOutstandingSuggestions()
                }.isSuccess
                IosForeignImportSummary(
                    merged.workoutCount,
                    merged.setCount,
                    merged.createdExerciseCount,
                    progressionRecoveryFailed = !progressionRecovered,
                )
            }.onSuccess { summary ->
                review = null
                onResult(summary, null)
            }.onFailure { error ->
                if (rebaseIfChanged(current)) onResult(null, DATA_CHANGED) else onResult(null, error.message)
            }
        }
    }

    /** Builds [stale] again on the current data if that changed since; true if it did. */
    private suspend fun rebaseIfChanged(stale: ForeignImportReview): Boolean {
        if (review !== stale) return false
        val rebased = runCatching {
            val store = IosTrainingStore.current() ?: return false
            val now = store.snapshot()
            if (now == stale.session.current) return false
            withContext(Dispatchers.Default) { stale.rebasedOn(now) }
        }.getOrNull() ?: return false
        if (review !== stale) return false
        review = rebased
        return true
    }

    /** The open plan review after the user's changes, or null when none is open. */
    fun currentPlanReview(): IosForeignPlanImportReview? = planReview?.toIos()

    /** Selects or deselects the plan [index]; the exercise rows follow the selection. */
    fun togglePlan(index: Int): IosForeignPlanImportReview? {
        planReview?.togglePlan(index)
        return currentPlanReview()
    }

    fun planChooseExisting(key: String, exerciseId: Long): IosForeignPlanImportReview? {
        planReview?.chooseExisting(key, exerciseId)
        return currentPlanReview()
    }

    fun planConfirmSuggestion(key: String): IosForeignPlanImportReview? {
        planReview?.confirmSuggestion(key)
        return currentPlanReview()
    }

    /** Prefill for "create as custom exercise" of [key] in the plan review. */
    fun planDraftForNewExercise(key: String): IosForeignImportNewExercise? =
        planReview?.newExerciseDraft(key)?.let {
            IosForeignImportNewExercise(it.name, it.primaryMuscleGroup, it.category, it.secondaryMuscleGroups, it.notes)
        }

    /** Null on success; otherwise the reason code of `NewExerciseNameProblem` (EMPTY, TAKEN). */
    fun planSetNewExercise(
        key: String,
        name: String,
        primaryMuscleGroup: String,
        category: String,
        secondaryMuscleGroups: List<String>,
        notes: String,
    ): String? {
        val current = planReview ?: return null
        return current.setNewExercise(
            key,
            ExerciseImportTarget.NewExercise(name, primaryMuscleGroup, category, secondaryMuscleGroups, notes),
        )?.name
    }

    /**
     * Creates the selected plans with their meta-plans and new exercises in one write after a
     * recovery point, all or nothing. [dayLabel] is the word for a training day in the app
     * language ("Tag", "Day"), for names like "Push Pull · Tag 1: A". Errors as in
     * [importReview]: [DATA_CHANGED] (the plan review is then built again,
     * [currentPlanReview]), a store message or null.
     */
    fun importPlans(
        dayLabel: String,
        onResult: (IosForeignPlanImportSummary?, String?) -> Unit,
    ) {
        val current = planReview ?: return onResult(null, null)
        if (current.selection.isEmpty()) return onResult(null, null)
        scope.launch {
            runCatching {
                val store = IosTrainingStore.current()
                    ?: throw IllegalStateException(
                        IosTrainingStore.currentError() ?: "Trainingsdaten konnten nicht geladen werden."
                    )
                val now = Clock.System.now().toEpochMilliseconds()
                val merged = withContext(Dispatchers.Default) {
                    current.merge(ForeignPlanImportTexts(dayLabel), now)
                }
                store.mergeIfUnchangedWithRecovery(merged.payload, current.session.current) { recovery ->
                    // Runs under the store's transaction mutex: only persist the snapshot.
                    IosTrainingStore.saveRecovery(recovery)
                }
                IosForeignPlanImportSummary(merged.trainingPlanCount, merged.metaPlanCount, merged.createdExerciseCount)
            }.onSuccess { summary ->
                planReview = null
                onResult(summary, null)
            }.onFailure { error ->
                if (rebasePlansIfChanged(current)) onResult(null, DATA_CHANGED) else onResult(null, error.message)
            }
        }
    }

    /** Builds [stale] again on the current data if that changed since; true if it did. */
    private suspend fun rebasePlansIfChanged(stale: ForeignPlanImportReview): Boolean {
        if (planReview !== stale) return false
        val rebased = runCatching {
            val store = IosTrainingStore.current() ?: return false
            val now = store.snapshot()
            if (now == stale.session.current) return false
            withContext(Dispatchers.Default) { stale.rebasedOn(now) }
        }.getOrNull() ?: return false
        if (planReview !== stale) return false
        planReview = rebased
        return true
    }

    fun cancel() {
        review = null
        planReview = null
    }

    fun close() {
        scope.cancel()
    }

    companion object {
        /** Error of [importReview]: the data changed since the review, which now shows the new state. */
        const val DATA_CHANGED = "DATA_CHANGED"
    }
}

/** Why a file cannot be imported: a `ForeignImportFailureReason` name or one of the codes here. */
class IosForeignImportFailure(
    val reason: String,
    val supportedApps: List<String>,
) {
    companion object {
        const val STORE_UNAVAILABLE = "STORE_UNAVAILABLE"
        const val UNREADABLE = "UNREADABLE"
    }
}

class IosForeignImportReview(
    val appName: String,
    /** 0 when the import has no workout. */
    val firstWorkoutStartMillis: Long,
    val lastWorkoutStartMillis: Long,
    val workoutCount: Int,
    val setCount: Int,
    val duplicateWorkoutCount: Int,
    val newExerciseCount: Int,
    val skipped: List<IosForeignImportSkip>,
    val rows: List<IosForeignImportRow>,
)

/** [reason] is a `ForeignImportSkipReason` name. */
class IosForeignImportSkip(val reason: String, val count: Int)

class IosForeignImportRow(
    val key: String,
    val sourceName: String,
    val setCount: Int,
    val isAssisted: Boolean,
    /** `ExerciseMatchConfidence` name of the proposal: CERTAIN, SUGGESTION or NONE. */
    val proposedConfidence: String,
    /** -1 when the import creates the exercise. */
    val targetExerciseId: Long,
    val targetName: String,
    val targetIsCustom: Boolean,
    val createsExercise: Boolean,
    val needsCheck: Boolean,
)

class IosForeignImportNewExercise(
    val name: String,
    val primaryMuscleGroup: String,
    val category: String,
    val secondaryMuscleGroups: List<String>,
    val notes: String,
)

/**
 * The review of a plan export. [plans] lists every importable plan of the file in file order;
 * at first only the newest is selected. The counts are those of the selected plans: Thrym plans
 * (one per day), meta-plans (one per plan with several days), exercises in those plans and new
 * custom exercises. [notes] say what is left out or changed ([IosForeignImportSkip.reason] is a
 * `ForeignPlanImportNoteReason` name). [rows] is the exercise assignment of the selected plans.
 */
class IosForeignPlanImportReview(
    val appName: String,
    val plans: List<IosForeignImportPlan>,
    val selectedPlanCount: Int,
    val trainingPlanCount: Int,
    val metaPlanCount: Int,
    val planExerciseCount: Int,
    val newExerciseCount: Int,
    val notes: List<IosForeignImportSkip>,
    val rows: List<IosForeignImportRow>,
)

/**
 * One plan of a plan export. [index] identifies it for [IosForeignImportFeature.togglePlan].
 * [durationWeeks] is -1 when the file names none. [startDate] is the ISO date (`2026-09-10`) or
 * null; [startEpochMillis] the same day at local midnight, 0 without a date. [dayCount] and
 * [exerciseCount] count the days and exercises the import would create.
 */
class IosForeignImportPlan(
    val index: Int,
    val name: String,
    val durationWeeks: Int,
    val startDate: String?,
    val startEpochMillis: Long,
    val dayCount: Int,
    val exerciseCount: Int,
    val isSelected: Boolean,
)

class IosForeignPlanImportSummary(
    val trainingPlanCount: Int,
    val metaPlanCount: Int,
    val createdExerciseCount: Int,
)

/** [progressionRecoveryFailed]: imported, but the progression evidence could not catch up yet. */
class IosForeignImportSummary(
    val workoutCount: Int,
    val setCount: Int,
    val createdExerciseCount: Int,
    val progressionRecoveryFailed: Boolean,
)

private fun ForeignPlanImportReview.toIos(): IosForeignPlanImportReview {
    val preview = preview()
    val zone = TimeZone.currentSystemDefault()
    return IosForeignPlanImportReview(
        appName = session.format.appName,
        plans = plans().map { plan ->
            IosForeignImportPlan(
                index = plan.index,
                name = plan.name,
                durationWeeks = plan.durationWeeks ?: -1,
                startDate = plan.startDate?.toString(),
                startEpochMillis = plan.startDate?.atStartOfDayIn(zone)?.toEpochMilliseconds() ?: 0L,
                dayCount = plan.dayCount,
                exerciseCount = plan.exerciseCount,
                isSelected = plan.isSelected,
            )
        },
        selectedPlanCount = preview.selectedPlanCount,
        trainingPlanCount = preview.trainingPlanCount,
        metaPlanCount = preview.metaPlanCount,
        planExerciseCount = preview.planExerciseCount,
        newExerciseCount = preview.newExerciseCount,
        notes = preview.notes.map { IosForeignImportSkip(it.reason.name, it.count) },
        rows = rows().map { it.toIos() },
    )
}

private fun ForeignImportReviewRow.toIos() = IosForeignImportRow(
    key = key,
    sourceName = sourceName,
    setCount = setCount,
    isAssisted = isAssisted,
    proposedConfidence = proposedConfidence.name,
    targetExerciseId = (target as? ExerciseImportTarget.Existing)?.exerciseId ?: -1L,
    targetName = targetName,
    targetIsCustom = targetIsCustom,
    createsExercise = createsExercise,
    needsCheck = needsCheck,
)

private fun ForeignImportReview.toIos(): IosForeignImportReview {
    val preview = preview()
    return IosForeignImportReview(
        appName = session.format.appName,
        firstWorkoutStartMillis = preview.firstWorkoutStartMillis ?: 0L,
        lastWorkoutStartMillis = preview.lastWorkoutStartMillis ?: 0L,
        workoutCount = preview.workoutCount,
        setCount = preview.setCount,
        duplicateWorkoutCount = preview.duplicateWorkoutCount,
        newExerciseCount = preview.newExerciseCount,
        skipped = preview.skipped.map { IosForeignImportSkip(it.reason.name, it.count) },
        rows = rows().map { it.toIos() },
    )
}
