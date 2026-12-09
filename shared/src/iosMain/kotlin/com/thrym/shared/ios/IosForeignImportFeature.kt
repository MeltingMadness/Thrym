package com.thrym.shared.ios

import com.thrym.shared.importing.ExerciseImportTarget
import com.thrym.shared.importing.ForeignImport
import com.thrym.shared.importing.ForeignImportResult
import com.thrym.shared.importing.ForeignImportReview
import com.thrym.shared.importing.ForeignImportSession
import com.thrym.shared.importing.ForeignImportTexts
import com.thrym.shared.store.ProgressionLifecycle
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

/**
 * iOS bridge for the import from other apps (Liftin, Alpha Progression, Boostcamp). Holds one
 * open review at a time; the rules for matching, duplicates, checks and merging live in
 * `com.thrym.shared.importing`. Failures come back as reason codes ([IosForeignImportFailure]),
 * never as texts, so SwiftUI words them in the app language.
 */
class IosForeignImportFeature {
    private val scope: CoroutineScope = MainScope()
    private var review: ForeignImportReview? = null

    /**
     * Reads the picked file and opens a review on top of the current training data.
     * [assistedNameSuffix] marks the assisted variant in the name of a new exercise
     * ("assistiert"), in the app language.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun inspect(
        base64Data: String,
        assistedNameSuffix: String,
        onResult: (IosForeignImportReview?, IosForeignImportFailure?) -> Unit,
    ) {
        review = null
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
                            ForeignImportReview(ForeignImportSession(current, parsed.import, zone, assistedNameSuffix))
                    }
                }
            }.getOrElse { IosForeignImportFailure(IosForeignImportFailure.UNREADABLE, emptyList()) }
            when (outcome) {
                is ForeignImportReview -> {
                    review = outcome
                    onResult(outcome.toIos(), null)
                }
                is IosForeignImportFailure -> onResult(null, outcome)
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
        assistanceLabel: String,
        decimalSeparator: String,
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
                    current.merge(ForeignImportTexts(sourceNote, assistanceLabel, decimalSeparator))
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

    fun cancel() {
        review = null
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

/** [progressionRecoveryFailed]: imported, but the progression evidence could not catch up yet. */
class IosForeignImportSummary(
    val workoutCount: Int,
    val setCount: Int,
    val createdExerciseCount: Int,
    val progressionRecoveryFailed: Boolean,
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
        rows = rows().map { row ->
            IosForeignImportRow(
                key = row.key,
                sourceName = row.sourceName,
                setCount = row.setCount,
                isAssisted = row.isAssisted,
                proposedConfidence = row.proposedConfidence.name,
                targetExerciseId = (row.target as? ExerciseImportTarget.Existing)?.exerciseId ?: -1L,
                targetName = row.targetName,
                targetIsCustom = row.targetIsCustom,
                createsExercise = row.createsExercise,
                needsCheck = row.needsCheck,
            )
        },
    )
}
