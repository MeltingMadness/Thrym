package com.thrym.shared.store

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaPlanSkip
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.forCurrentPlan
import com.thrym.shared.backup.nextWorkoutSetId
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.SUPPORTED_BACKUP_SET_TYPES
import com.thrym.shared.backup.WARMUP_SET_TYPE
import com.thrym.shared.backup.PersonalRecordRebuilder
import com.thrym.shared.backup.repairLegacySingleRepE1rm
import com.thrym.shared.backup.suggestionDecisionTime
import com.thrym.shared.backup.withDecisionsAfterCreation
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.catalog.BuiltInCatalogVersionStore
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.MetaPlanMember
import com.thrym.shared.plans.MetaPlanMembership
import com.thrym.shared.plans.PlanCategories
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.plans.SupersetGroups
import com.thrym.shared.readinessdata.ReadinessCheckIn
import com.thrym.shared.readinessdata.ReadinessData
import com.thrym.shared.readinessdata.ReadinessDataValidator
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.readinessdata.SetIntentionRecord
import com.thrym.shared.trainingmax.TrainingPrograms
import com.thrym.shared.workout.ExerciseSwapRules
import com.thrym.shared.workout.ReplacementDecision
import com.thrym.shared.workout.ReplacementDecisionInput
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadEditResult
import com.thrym.shared.workout.SessionRecords
import com.thrym.shared.workout.SetContent
import com.thrym.shared.workout.SetLoad
import com.thrym.shared.workout.SetNumbers
import com.thrym.shared.workout.isStrengthSet
import com.thrym.shared.workout.withConsistentLoadDistributions
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock

private const val PROGRESSION_STATUS_PENDING = "PENDING"
private const val PROGRESSION_STATUS_STALE = "STALE"

private fun resolveMetaRotation(
    orderedPlanIds: List<Long>,
    lastEventAtByPlanId: Map<Long, Long>,
): List<Long> = orderedPlanIds
    .withIndex()
    .sortedWith(
        compareBy<IndexedValue<Long>> { lastEventAtByPlanId[it.value] != null }
            .thenBy { lastEventAtByPlanId[it.value] ?: Long.MIN_VALUE }
            .thenBy { it.index },
    )
    .map { it.value }

/** Workouts and rotation events of one meta-plan at one moment. */
private class MetaRotation(
    /** Existing workouts in the order of the meta-plan; a repeated workout appears once. */
    val orderedPlanIds: List<Long>,
    val lastEventAtByPlanId: Map<Long, Long>,
) {
    val nextPlanId: Long? = resolveMetaRotation(orderedPlanIds, lastEventAtByPlanId).firstOrNull()
}

/**
 * Rotation ordering intentionally follows [com.thrym.shared.analytics.SharedTrainingAnalytics]:
 * completed sessions with future start times are ignored, future skip timestamps are ignored,
 * plans without events come first, then the oldest event and finally the current item order.
 */
private fun BackupPayloadV1.metaRotation(metaPlanId: Long, now: Long): MetaRotation {
    val existingPlanIds = trainingPlans.map { it.id }.toSet()
    val lastEventAtByPlanId = mutableMapOf<Long, Long>()
    fun addEvent(planId: Long, eventAt: Long) {
        lastEventAtByPlanId[planId] = maxOf(lastEventAtByPlanId[planId] ?: Long.MIN_VALUE, eventAt)
    }
    workoutSessions
        .filter { it.endTime != null && it.startTime <= now && it.metaPlanId == metaPlanId }
        .forEach { session -> session.planId?.let { addEvent(it, session.startTime) } }
    metaPlanSkips
        .filter { it.metaPlanId == metaPlanId && it.skippedAt <= now }
        .forEach { addEvent(it.trainingPlanId, it.skippedAt) }
    return MetaRotation(
        orderedPlanIds = metaPlanItems
            .filter { it.metaPlanId == metaPlanId && it.trainingPlanId in existingPlanIds }
            .sortedBy { it.orderIndex }
            .map { it.trainingPlanId }
            .distinct(),
        lastEventAtByPlanId = lastEventAtByPlanId,
    )
}

/** A plan leaves with its plan targets, which the running workout still needs. */
private fun BackupPayloadV1.checkNotUsedByRunningWorkout(planIds: Set<Long>) =
    check(workoutSessions.none { it.endTime == null && it.planId in planIds }) { PLAN_IN_USE_MESSAGE }

/**
 * The graph without [planIds]. Sessions and sets stay and only lose their link to the plan; the
 * plans' targets, progression suggestions, meta-plan items and skips go with them.
 */
private fun BackupPayloadV1.withoutTrainingPlans(planIds: Set<Long>): BackupPayloadV1 {
    val targetIds = workoutPlanTargets
        .filter { it.planId in planIds }
        .map { it.id }
        .toSet()
    return copy(
        trainingPlans = trainingPlans.filterNot { it.id in planIds },
        planExercises = planExercises.filterNot { it.planId in planIds },
        metaPlanItems = metaPlanItems.filterNot { it.trainingPlanId in planIds },
        metaPlanSkips = metaPlanSkips.filterNot { it.trainingPlanId in planIds },
        workoutSessions = workoutSessions.map { session ->
            if (session.planId?.let(planIds::contains) == true) session.copy(planId = null) else session
        },
        workoutSets = workoutSets.map { set ->
            if (set.planTargetSnapshotId?.let(targetIds::contains) == true) {
                set.copy(planTargetSnapshotId = null)
            } else {
                set
            }
        },
        workoutPlanTargets = workoutPlanTargets.filterNot { it.planId in planIds },
        progressionSuggestions = progressionSuggestions.filterNot {
            it.planId in planIds || it.sourceTargetSnapshotId in targetIds
        },
    )
}

/**
 * Plans, workouts, percentages of other exercises, alternatives and replacements keep an exercise
 * in use; training maxes alone do not.
 */
private fun BackupPayloadV1.usesExercise(exerciseId: Long): Boolean =
    planExercises.any {
        it.exerciseId == exerciseId ||
            exerciseId in PlannedSets.referencedExerciseIds(it.setTargets) ||
            exerciseId in it.alternativeExerciseIds
    } ||
        workoutSets.any { it.exerciseId == exerciseId } ||
        workoutPlanTargets.any {
            it.exerciseId == exerciseId ||
                exerciseId in PlannedSets.referencedExerciseIds(it.setTargets) ||
                it.replacementExerciseId == exerciseId ||
                exerciseId in it.alternativeExerciseIds
        }

/** The history flags of the free sets (without a plan target) of [exerciseId] in [sessionId]. */
private fun BackupPayloadV1.freeSetFlags(sessionId: Long, exerciseId: Long): List<Boolean> =
    workoutSets
        .filter { it.sessionId == sessionId && it.planTargetSnapshotId == null && it.exerciseId == exerciseId }
        .map { it.excludedFromExerciseHistory }

private fun BackupPayloadV1.withTarget(target: BackupWorkoutPlanTarget): BackupPayloadV1 =
    copy(workoutPlanTargets = workoutPlanTargets.map { if (it.id == target.id) target else it })

/**
 * Applies the finish decisions for replaced slots of [sessionId] to the current plan. A decision
 * is skipped silently when its target is not of this session or not replaced, when the plan no
 * longer has the planned exercise at the slot's position (changed or deleted during the workout),
 * or, for [ReplacementDecision.REPLACE_IN_PLAN], when the snapshot or the plan row works with a
 * training max or percentages. Only the first decision per target counts.
 *
 * REMEMBER_AS_ALTERNATIVE appends the replacement to the row's alternatives; REPLACE_IN_PLAN makes
 * it the row's exercise with all weights at 0, keeping sets, reps, rest, superset and progression
 * rule, and swaps the original into the alternatives; KEEP_PLAN changes nothing.
 */
private fun BackupPayloadV1.withReplacementDecisions(
    sessionId: Long,
    decisions: List<ReplacementDecisionInput>,
): BackupPayloadV1 {
    var rows = planExercises
    decisions.distinctBy { it.targetId }.forEach { input ->
        val target = workoutPlanTargets.firstOrNull { it.id == input.targetId && it.sessionId == sessionId } ?: return@forEach
        val replacement = target.replacementExerciseId ?: return@forEach
        val row = rows.firstOrNull {
            it.planId == target.planId && it.orderIndex == target.orderIndex && it.exerciseId == target.exerciseId
        } ?: return@forEach
        val changed = when (input.decision) {
            ReplacementDecision.KEEP_PLAN -> row
            ReplacementDecision.REMEMBER_AS_ALTERNATIVE -> row.copy(
                alternativeExerciseIds = ExerciseSwapRules.alternativesAfterRemember(row.alternativeExerciseIds, replacement),
            )
            ReplacementDecision.REPLACE_IN_PLAN ->
                if (
                    ExerciseSwapRules.isTrainingMaxOrPercentSlot(target) ||
                    ExerciseSwapRules.isTrainingMaxOrPercentSlot(row.progression.scheme, row.setTargets)
                ) {
                    row
                } else {
                    row.copy(
                        exerciseId = replacement,
                        targetWeightKg = 0.0,
                        setTargets = row.setTargets.map { it.copy(weightKg = 0.0) },
                        alternativeExerciseIds = ExerciseSwapRules.alternativesAfterReplace(
                            row.alternativeExerciseIds,
                            row.exerciseId,
                            replacement,
                        ),
                    )
                }
        }
        if (changed != row) rows = rows.map { if (it.id == row.id) changed else it }
    }
    return copy(planExercises = rows)
}

/** A cardio exercise in a plan: no weight, no reps and nothing that could progress. */
private fun BackupPlanExercise.asCardio(): BackupPlanExercise = copy(
    targetSets = CardioPlan.storedBlockCount(targetSets, setTargets),
    targetReps = CardioPlan.PLACEHOLDER_REPS,
    targetWeightKg = 0.0,
    progression = BackupProgressionConfig(),
)

/** Shown to the user; iOS looks the translation up by this text (`ilSharedMessage`). */
internal const val NEWER_SCHEMA_MESSAGE =
    "Diese Daten stammen aus einer neueren App-Version. Aktualisiere die App, um sie zu verwenden."

/** Data of a newer app version. It is not damaged: an app update makes it readable. */
class NewerSchemaException : IllegalArgumentException(NEWER_SCHEMA_MESSAGE)

internal const val CARDIO_CATEGORY_LOCKED_MESSAGE =
    "Zwischen Kraft und Cardio kannst du nicht wechseln, solange es Sätze oder Pläne zu dieser Übung gibt."
internal const val PLAN_IN_USE_MESSAGE =
    "Dein laufendes Training nutzt diesen Plan. Beende es zuerst, dann kannst du den Plan löschen."

private fun Long.incrementIfSafe(): Long =
    if (this == Long.MAX_VALUE) Long.MAX_VALUE else this + 1L

/**
 * Canonical backup decoding shared by the durable store and the staged iOS import preview.
 *
 * Keeping this operation outside [SharedStateStore] construction is important for recovery: an
 * unreadable on-disk file means no store can be created, but Settings still has to validate a
 * candidate backup before offering it as a recovery action.
 */
private object SharedBackupPayloadCodec {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }
    private val probeJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class SchemaProbe(val schemaVersion: Int)

    /**
     * A payload of a newer app usually fails on the first unknown field, which tells the user
     * nothing. So its version is read first. The message is fixed: iOS translates it by its text.
     */
    private fun rejectNewerSchema(serialized: String) {
        val probe = runCatching { probeJson.decodeFromString<SchemaProbe>(serialized) }.getOrNull() ?: return
        if (probe.schemaVersion > CURRENT_BACKUP_SCHEMA_VERSION) throw NewerSchemaException()
    }

    fun decodeAndUpgrade(serialized: String): BackupPayloadV1 {
        rejectNewerSchema(serialized)
        val decoded = runCatching {
            json.decodeFromString<BackupPayloadV1>(serialized)
        }.getOrElse { error ->
            throw IllegalArgumentException("Malformed workout state", error)
        }.withConsistentLoadDistributions().withDecisionsAfterCreation()
        validateOrThrow(decoded)
        // Older iOS builds stored a single rep's e1RM by plain Epley. The repair is idempotent, so
        // the local state is repaired and written once on the next launch, an IronLog backup when
        // it is imported.
        val upgraded = canonicalize(
            decoded.copy(
                schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
                appVersion = "",
                exportedAtEpochMillis = 0L,
                planExercises = decoded.planExercises.map { it.copy(progression = it.progression.forCurrentPlan()) },
                workoutSets = decoded.workoutSets.map { set ->
                    set.copy(
                        setType = set.resolvedSetType(),
                        isWarmup = null,
                    )
                },
            ).repairLegacySingleRepE1rm(),
        )
        validateOrThrow(upgraded)
        return upgraded
    }

    fun canonicalize(payload: BackupPayloadV1): BackupPayloadV1 = payload.copy(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0L,
        exercises = payload.exercises.map { it.copy() }.toList(),
        workoutSessions = payload.workoutSessions.toList(),
        workoutSets = payload.workoutSets.map { it.copy(isWarmup = null) }.toList(),
        trainingPlans = payload.trainingPlans.toList(),
        planExercises = payload.planExercises.toList(),
        personalRecords = payload.personalRecords.toList(),
        metaTrainingPlans = payload.metaTrainingPlans.toList(),
        metaPlanItems = payload.metaPlanItems.toList(),
        metaPlanSkips = payload.metaPlanSkips.toList(),
        workoutPlanTargets = payload.workoutPlanTargets.toList(),
        progressionSuggestions = payload.progressionSuggestions.toList(),
        readinessData = canonicalReadiness(payload.readinessData),
        trainingMaxes = payload.trainingMaxes.sortedWith(compareBy({ it.recordedAt }, { it.id })),
    )

    /**
     * Deterministic ordering for the readiness side channel.
     *
     * The store persists the whole payload as one JSON document; a stable order keeps repeated
     * writes byte-identical and therefore keeps the "unchanged on disk" and stale-preview
     * comparisons meaningful. Values are copied unchanged, never repaired.
     */
    fun canonicalReadiness(readinessData: ReadinessData): ReadinessData = readinessData.copy(
        checkIns = readinessData.checkIns.sortedBy { it.localDate },
        setIntentions = readinessData.setIntentions.sortedBy { it.setId },
    )

    fun validateOrThrow(payload: BackupPayloadV1) {
        val validation = BackupPayloadValidator.validate(payload, CURRENT_BACKUP_SCHEMA_VERSION)
        require(validation.isValid) {
            "Invalid workout state: ${validation.errors.joinToString("; ")}"
        }
    }

    fun encodeCanonical(payload: BackupPayloadV1): String =
        json.encodeToString(canonicalize(payload))
}

/**
 * Synchronous platform storage used by [SharedStateStore].
 *
 * The store owns transaction ordering and validation. A platform implementation only has to
 * replace the destination atomically (for iOS this is a temporary file followed by a rename),
 * so a failed write never becomes visible through [SharedStateStore.state].
 */
interface SharedStatePersistence {
    fun read(): String?

    fun writeAtomically(serialized: String)
}

/**
 * Exact canonical graph used by the backup recovery boundary.
 *
 * The serialized form is intentionally carried alongside the decoded payload.  A recovery
 * adapter must persist the bytes that were validated under the store mutex; re-encoding in the
 * platform layer could otherwise change defaults or ordering between the guard and the write.
 *
 * [catalogVersion] is the built-in catalog version the graph had when it was saved (see
 * [BuiltInCatalogUpgrades]). It belongs to the device's recovery metadata, never to the graph or a
 * backup. A restore runs only the catalog steps above it; null (a recovery point saved before the
 * version was recorded, or by a store without a version store) means the baseline.
 */
data class RecoverySnapshot(
    val payload: BackupPayloadV1,
    val serialized: String,
    val catalogVersion: Int? = null,
)

/**
 * A small, platform-neutral transactional store for the workout domain.
 *
 * The persisted graph deliberately uses [BackupPayloadV1] itself. This keeps the local iOS
 * state and the user-visible backup on one schema and preserves target snapshots and progression
 * evidence instead of introducing a second, subtly different set of records. Mutations are
 * serialized by a [Mutex]; the new JSON is written and validated before the StateFlow publishes
 * it. Consequently observers never see a state that the platform could not persist.
 *
 * Mutating methods are suspend functions because the common mutex is suspendable. The synchronous
 * persistence interface is intentional: platform file/database adapters should perform the
 * actual atomic replace in one call, while the store still serializes callers safely.
 *
 * With a [catalogVersionStore], loading the persisted graph brings its built-in exercises up to
 * the current catalog once per catalog version (see [BuiltInCatalogUpgrades]). Without one (an
 * in-memory staging store, tests) the persisted graph loads unchanged. Imports and restores
 * always run the catalog upgrade.
 *
 * Before loading rewrites an older file (new schema, new catalog, repaired values), [saveOriginal]
 * gets its exact bytes. While that copy or the rewrite fails, the file keeps its old bytes: the
 * store still opens, and the next write repeats both steps before it replaces the file.
 */
class SharedStateStore(
    private val persistence: SharedStatePersistence,
    seedExercises: List<BackupExercise> = DefaultExerciseCatalog.exercises(),
    /** Written into exports only. Empty means unknown; the app must pass its version. */
    private val appVersion: String = "",
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val catalogVersionStore: BuiltInCatalogVersionStore? = null,
    private val saveOriginal: (StoredOriginal) -> Unit = {},
) {
    /**
     * The file as an older app wrote it: its bytes, its workouts and the catalog version recorded
     * for it. See [RecoverySnapshot.catalogVersion].
     */
    class StoredOriginal(val serialized: String, val workoutCount: Int, val catalogVersion: Int?)

    companion object {
        /** Decodes and upgrades a backup without opening the local persistence adapter. */
        fun decodeAndUpgradeForPreview(serialized: String): BackupPayloadV1 =
            SharedBackupPayloadCodec.decodeAndUpgrade(serialized)
    }

    private val mutex = Mutex()
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }
    private val seedExercises = seedExercises.map(::copyExercise).toList()

    /** Set while the file on disk is still the older one that has to be copied first. */
    private var unsavedOriginal: StoredOriginal? = null

    /** True while the file on disk has not reached the current catalog version yet. */
    private var catalogVersionPending = false
    private val mutableState = MutableStateFlow(loadInitialState())

    /** The last successfully persisted canonical snapshot. */
    val state: StateFlow<BackupPayloadV1> = mutableState.asStateFlow()

    /** Returns the current immutable snapshot without starting a coroutine. */
    fun snapshot(): BackupPayloadV1 = mutableState.value

    /**
     * Applies one graph transformation atomically.
     *
     * The callback must return the complete next [BackupPayloadV1]. It runs while the store
     * transaction is held, so callers should keep it deterministic and free of suspension. The
     * result is canonicalized, validated, persisted, then published.
     */
    suspend fun transact(transform: (BackupPayloadV1) -> BackupPayloadV1): BackupPayloadV1 =
        mutex.withLock {
            val candidate = canonicalize(transform(snapshot()))
            persistAndPublish(candidate)
        }

    /** The current graph as a restore point, with the bytes the store would write for it. */
    fun recoverySnapshot(): RecoverySnapshot = recoverySnapshot(snapshot())

    /**
     * Exports a validated payload with user-facing metadata. Export does not mutate local state;
     * the canonical in-app snapshot keeps empty metadata so repeated writes stay deterministic.
     */
    fun exportJson(): String {
        val export = snapshot().copy(
            appVersion = appVersion,
            exportedAtEpochMillis = nowEpochMillis(),
        )
        validateOrThrow(export)
        return json.encodeToString(export)
    }

    /**
     * Imports and upgrades a V1 JSON payload. Legacy schema 11 warmup flags are resolved to the
     * current setType field before the payload becomes local state. The backup is authoritative
     * with one exception: built-in exercises added to the catalog after the backup was written
     * are appended (see [BuiltInCatalogUpgrades.upgradeImported]). Rows of the backup keep their
     * ids and contents, and an exercise whose name the backup already uses is not added.
     */
    suspend fun importJson(serialized: String): BackupPayloadV1 =
        mutex.withLock {
            persistAndPublish(decodeForImport(serialized))
        }

    /**
     * Imports a validated backup only if the local graph is still the snapshot the caller
     * inspected. The equality check and the write are part of the same mutex transaction, so a
     * workout mutation cannot slip between a settings preview and its destructive replacement.
     *
     * A mismatch is reported before any write and leaves both the in-memory StateFlow and the
     * persistence adapter untouched. Callers should surface this as a stale preview and ask the
     * user to inspect the backup again.
     */
    suspend fun importJsonIfUnchanged(
        serialized: String,
        expectedSnapshot: BackupPayloadV1,
    ): BackupPayloadV1 = mutex.withLock {
        val upgraded = decodeForImport(serialized)
        check(snapshot() == expectedSnapshot) {
            "Trainingsdaten wurden zwischen Vorschau und Import geändert. Bitte Backup erneut prüfen."
        }
        persistAndPublish(upgraded)
    }

    /**
     * Saves an exact recovery copy of the inspected local graph before replacing it with an
     * imported backup.  Decoding, the preview guard, recovery callback and import write all run
     * under this store's transaction mutex.  A callback failure therefore leaves the local graph
     * untouched and the imported candidate is never published.
     *
     * [saveRecovery] must only persist the supplied snapshot and must not call back into this
     * store; re-entering the mutex would deadlock.  The callback is intentionally suspendable so
     * an iOS file adapter can perform its verified atomic replace before the destructive import.
     */
    suspend fun importJsonIfUnchangedWithRecovery(
        serialized: String,
        expectedSnapshot: BackupPayloadV1,
        saveRecovery: suspend (RecoverySnapshot) -> Unit,
    ): BackupPayloadV1 = mutex.withLock {
        val upgraded = decodeForImport(serialized)
        check(snapshot() == expectedSnapshot) {
            "Trainingsdaten wurden zwischen Vorschau und Import geändert. Bitte Backup erneut prüfen."
        }
        saveRecovery(recoverySnapshot(snapshot()))
        persistAndPublish(upgraded)
    }

    /**
     * Saves [merged], built on top of [expectedSnapshot] (the import from other apps adds its
     * workouts to the inspected graph), after a recovery copy of the current graph. Like
     * [importJsonIfUnchangedWithRecovery], the snapshot check, the recovery callback and the write
     * run under the store mutex: a change since the preview or a failed recovery write leaves the
     * store untouched. The same rules for [saveRecovery] apply.
     */
    suspend fun mergeIfUnchangedWithRecovery(
        merged: BackupPayloadV1,
        expectedSnapshot: BackupPayloadV1,
        saveRecovery: suspend (RecoverySnapshot) -> Unit,
    ): BackupPayloadV1 = mutex.withLock {
        check(snapshot() == expectedSnapshot) {
            "Trainingsdaten wurden zwischen Vorschau und Import geändert. Bitte Backup erneut prüfen."
        }
        val candidate = canonicalize(merged)
        validateOrThrow(candidate)
        saveRecovery(recoverySnapshot(snapshot()))
        persistAndPublish(candidate)
    }

    /**
     * Restores a previously persisted recovery graph while first safeguarding the graph currently
     * visible to the caller.  The candidate bytes are decoded and compared with the payload
     * carried by [RecoverySnapshot] so a platform adapter cannot silently restore a different
     * document than the one it inspected.  A stale current graph or a failed recovery write
     * leaves this store unchanged.  The restored graph gets the catalog steps above
     * [RecoverySnapshot.catalogVersion] (a recovery point may predate a catalog version). A
     * recovery point that records the version therefore comes back exactly as it was saved, even
     * if the user had renamed a built-in exercise in it.
     */
    suspend fun restoreWithRecovery(
        candidate: RecoverySnapshot,
        expectedCurrent: BackupPayloadV1,
        saveRecovery: suspend (RecoverySnapshot) -> Unit,
    ): BackupPayloadV1 = mutex.withLock {
        val decodedCandidate = decodeAndUpgradeForPreview(candidate.serialized)
        check(decodedCandidate == candidate.payload) {
            "Recovery-Snapshot ist inkonsistent oder wurde verändert."
        }
        check(snapshot() == expectedCurrent) {
            "Trainingsdaten wurden seit der Recovery-Vorschau geändert. Bitte erneut prüfen."
        }
        saveRecovery(recoverySnapshot(snapshot()))
        persistAndPublish(BuiltInCatalogUpgrades.upgradeImported(decodedCandidate, candidate.catalogVersion))
    }

    /**
     * Deletes user-created data while restoring the supplied initial exercise catalog. This
     * mirrors Android's reset semantics: built-in exercises survive, all workout and plan rows
     * (including progression evidence) are removed. If [saveRecovery] fails, nothing is deleted;
     * the same rules for it apply as in [importJsonIfUnchangedWithRecovery].
     */
    suspend fun resetUserData(
        saveRecovery: suspend (RecoverySnapshot) -> Unit,
    ): BackupPayloadV1 = mutex.withLock {
        val reset = emptyPayload(seedExercises)
        validateOrThrow(reset)
        saveRecovery(recoverySnapshot(snapshot()))
        persistAndPublish(reset)
    }

    suspend fun saveExercise(exercise: BackupExercise): Long = mutex.withLock {
        require(exercise.name.isNotBlank()) { "Exercise name must not be blank" }
        val id = exercise.id.takeIf { it > 0L } ?: nextId(snapshot().exercises.map { it.id })
        val current = snapshot()
        if (exercise.id > 0L && current.exercises.none { it.id == exercise.id }) {
            throw IllegalArgumentException("Exercise ${exercise.id} does not exist")
        }
        val saved = copyExercise(exercise).copy(id = id)
        current.exercises.firstOrNull { it.id == id }?.let { stored ->
            require(SetLoad.isCardio(stored.category) == SetLoad.isCardio(saved.category) || !current.usesExercise(id)) {
                CARDIO_CATEGORY_LOCKED_MESSAGE
            }
        }
        val exercises = current.exercises
            .filterNot { it.id == id }
            .plus(saved)
            .sortedBy { it.id }
        persistAndPublish(current.copy(exercises = exercises))
        id
    }

    /**
     * Switches the load distribution of one exercise, custom or built-in, without touching
     * anything else of it. Stored distributions of earlier sets stay either way.
     */
    suspend fun setExerciseLoadDistribution(exerciseId: Long, enabled: Boolean) = mutex.withLock {
        val current = snapshot()
        val stored = current.exercises.firstOrNull { it.id == exerciseId }
            ?: throw IllegalArgumentException("Exercise $exerciseId does not exist")
        if (stored.loadDistribution == enabled) return@withLock current
        persistAndPublish(
            current.copy(
                exercises = current.exercises.map { if (it.id == exerciseId) it.copy(loadDistribution = enabled) else it },
            ),
        )
    }

    suspend fun deleteExercise(exerciseId: Long) = mutex.withLock {
        require(exerciseId > 0L) { "Exercise id must be positive" }
        val current = snapshot()
        require(current.exercises.any { it.id == exerciseId }) {
            "Exercise $exerciseId does not exist"
        }
        require(
            !current.usesExercise(exerciseId) &&
                current.personalRecords.none { it.exerciseId == exerciseId } &&
                current.progressionSuggestions.none { it.exerciseId == exerciseId },
        ) { "Exercise $exerciseId is still referenced" }
        persistAndPublish(
            current.copy(
                exercises = current.exercises.filterNot { it.id == exerciseId },
                trainingMaxes = current.trainingMaxes.filterNot { it.exerciseId == exerciseId },
            ),
        )
    }

    /** Saves a plan and replaces its ordered exercise rows in one transaction. */
    suspend fun saveTrainingPlan(
        plan: BackupTrainingPlan,
        exercises: List<BackupPlanExercise>,
    ): Long = mutex.withLock {
        val current = snapshot()
        val planId = when {
            plan.id == 0L -> nextId(current.trainingPlans.map { it.id })
            current.trainingPlans.any { it.id == plan.id } -> plan.id
            else -> throw IllegalArgumentException("Training plan ${plan.id} does not exist")
        }
        require(plan.name.isNotBlank()) { "Training plan name must not be blank" }
        val createdAt = if (plan.id == 0L) {
            plan.createdAt.takeIf { it > 0L } ?: nowEpochMillis()
        } else {
            current.trainingPlans.first { it.id == plan.id }.createdAt
        }
        val usedPlanExerciseIds = current.planExercises.map { it.id }.toMutableSet()
        val supersetGroups = SupersetGroups.normalized(exercises.map { it.supersetGroupId })
        val normalizedExercises = exercises.mapIndexed { index, exercise ->
            require(exercise.exerciseId in current.exercises.map { it.id }) {
                "Plan exercise references missing exercise ${exercise.exerciseId}"
            }
            val exerciseId = if (exercise.id > 0L) {
                when {
                    current.planExercises.any { it.id == exercise.id && it.planId == planId } ->
                        exercise.id
                    current.planExercises.any { it.id == exercise.id } ->
                        throw IllegalArgumentException("Plan exercise ${exercise.id} belongs to another plan")
                    else ->
                        throw IllegalArgumentException("Plan exercise ${exercise.id} does not exist")
                }
            } else {
                nextId(usedPlanExerciseIds.toList()).also(usedPlanExerciseIds::add)
            }
            usedPlanExerciseIds.add(exerciseId)
            val isCardio = SetLoad.isCardio(current.exercises.first { it.id == exercise.exerciseId }.category)
            exercise.alternativeExerciseIds.forEach { alternativeId ->
                val alternative = current.exercises.firstOrNull { it.id == alternativeId }
                    ?: throw IllegalArgumentException("Plan exercise references missing alternative $alternativeId")
                require(SetLoad.isCardio(alternative.category) == isCardio) {
                    "Alternative $alternativeId has another kind than exercise ${exercise.exerciseId}"
                }
            }
            exercise.copy(
                id = exerciseId,
                planId = planId,
                orderIndex = index,
                supersetGroupId = supersetGroups[index],
                setTargets = PlannedSets.withoutOwnReference(
                    CardioPlan.fittingSetTargets(isCardio, exercise.setTargets),
                    exercise.exerciseId,
                ),
                alternativeExerciseIds = exercise.alternativeExerciseIds.distinct() - exercise.exerciseId,
            ).let { if (isCardio) it.asCardio() else it }
        }
        val category = PlanCategories.resolve(
            plan.category,
            current.trainingPlans.filterNot { it.id == planId }.map { it.category },
        )
        val updated = current.copy(
            trainingPlans = current.trainingPlans
                .filterNot { it.id == planId }
                .plus(plan.copy(id = planId, createdAt = createdAt, category = category))
                .sortedBy { it.id },
            planExercises = current.planExercises
                .filterNot { it.planId == planId }
                .plus(normalizedExercises),
        )
        persistAndPublish(updated.withAdvancedWeeks())
        planId
    }

    /** Assigns only the category of a plan, null removes it; nothing else of the plan changes. */
    suspend fun setTrainingPlanCategory(planId: Long, category: String?) = mutex.withLock {
        val current = snapshot()
        require(current.trainingPlans.any { it.id == planId }) { "Training plan $planId does not exist" }
        val resolved = PlanCategories.resolve(category, current.trainingPlans.filterNot { it.id == planId }.map { it.category })
        persistAndPublish(
            current.copy(trainingPlans = current.trainingPlans.map { if (it.id == planId) it.copy(category = resolved) else it }),
        )
    }

    /** As [setTrainingPlanCategory], for a meta-plan; week and cycle stay. */
    suspend fun setMetaTrainingPlanCategory(metaPlanId: Long, category: String?) = mutex.withLock {
        val current = snapshot()
        require(current.metaTrainingPlans.any { it.id == metaPlanId }) { "Meta-training plan $metaPlanId does not exist" }
        val resolved = PlanCategories.resolve(
            category,
            current.metaTrainingPlans.filterNot { it.id == metaPlanId }.map { it.category },
        )
        persistAndPublish(
            current.copy(
                metaTrainingPlans = current.metaTrainingPlans.map { if (it.id == metaPlanId) it.copy(category = resolved) else it },
            ),
        )
    }

    /** Renames a category of the plans in one step, see [PlanCategories.renamed]. Meta-plans have their own. */
    suspend fun renameTrainingPlanCategory(from: String, to: String) = mutex.withLock {
        val current = snapshot()
        val categories = PlanCategories.renamed(current.trainingPlans.map { it.category }, from, to)
        persistAndPublish(
            current.copy(trainingPlans = current.trainingPlans.mapIndexed { index, plan -> plan.copy(category = categories[index]) }),
        )
    }

    /** Renames a category of the meta-plans in one step, see [PlanCategories.renamed]. */
    suspend fun renameMetaTrainingPlanCategory(from: String, to: String) = mutex.withLock {
        val current = snapshot()
        val categories = PlanCategories.renamed(current.metaTrainingPlans.map { it.category }, from, to)
        persistAndPublish(
            current.copy(
                metaTrainingPlans = current.metaTrainingPlans.mapIndexed { index, plan -> plan.copy(category = categories[index]) },
            ),
        )
    }

    suspend fun applyPerformedSetTargets(sessionId: Long) = mutex.withLock {
        val current = snapshot()
        val session = current.workoutSessions.firstOrNull { it.id == sessionId } ?: error("Training nicht gefunden")
        check(session.endTime != null) { "Bitte Training zuerst beenden" }
        val targets = current.workoutPlanTargets.filter { it.sessionId == sessionId }
        check(targets.isNotEmpty()) { "Kein Plan für dieses Training vorhanden" }
        // A replaced slot was not trained as planned, so its values stay.
        val updates = targets.filter { it.replacementExerciseId == null && PlannedSets.takesPerformedValues(it.setTargets) }.mapNotNull { target ->
            val recorded = current.workoutSets.filter { it.planTargetSnapshotId == target.id && it.reps > 0 }.sortedWith(compareBy({ it.setNumber }, { it.id }))
            if (recorded.isEmpty()) return@mapNotNull null
            val original = target.setTargets.ifEmpty { List(target.target.sets) { com.thrym.shared.plans.PlannedSet(reps = target.target.reps, weightKg = target.target.weightKg) } }
            val merged = com.thrym.shared.plans.PlannedSets.mergePerformed(original, recorded.map {
                com.thrym.shared.plans.PlannedSet(it.setType ?: if (it.isWarmup == true) "WARMUP" else "NORMAL", it.reps, it.weightKg)
            })
            // Nothing to take over, so it does not matter whether the plan changed.
            if (merged == original) return@mapNotNull null
            val plan = current.planExercises.firstOrNull { it.planId == target.planId && it.exerciseId == target.exerciseId && it.orderIndex == target.orderIndex }
                ?: error("Plan wurde geändert. Bitte im Editor prüfen.")
            val planTarget = BackupProgressionTarget(plan.targetSets, plan.targetReps, plan.targetWeightKg)
            val sameSettings = plan.setTargets == target.setTargets && plan.progression == target.progression &&
                SupersetGroups.sameKind(plan.supersetGroupId, target.supersetGroupId)
            // The accepted coach step of this workout already answers the performed sets.
            val coachStepApplied = current.progressionSuggestions.any {
                it.sourceTargetSnapshotId == target.id && it.status == "ACCEPTED" && it.finalTarget == planTarget
            }
            if (sameSettings && coachStepApplied) return@mapNotNull null
            check(sameSettings && planTarget == target.target) {
                "Plan wurde seit dem Training geändert. Bitte im Editor prüfen."
            }
            // A logged set has no upper limit for its reps, a plan has one.
            check(PlannedSets.valid(merged)) {
                "Ein Satz im Plan darf höchstens 1000 Wiederholungen haben. Bitte korrigiere das Training im Verlauf."
            }
            val work = merged.filter { it.kind != "WARMUP" }
            plan.copy(setTargets = merged, targetSets = work.size, targetReps = work.first().reps, targetWeightKg = work.first().weightKg,
                progression = com.thrym.shared.backup.BackupProgressionConfig())
        }.associateBy { it.id }
        persistAndPublish(current.copy(planExercises = current.planExercises.map { updates[it.id] ?: it }))
    }

    /**
     * Deletes a plan; its finished workouts stay in the history without the link to it.
     *
     * The plan of the running workout stays: its plan targets would be deleted along, and every
     * exercise without a set would vanish from the workout.
     */
    suspend fun deleteTrainingPlan(planId: Long) = mutex.withLock {
        val current = snapshot()
        require(current.trainingPlans.any { it.id == planId }) {
            "Training plan $planId does not exist"
        }
        current.checkNotUsedByRunningWorkout(setOf(planId))
        persistAndPublish(current.withoutTrainingPlans(setOf(planId)).withAdvancedWeeks())
    }

    /** Saves a meta-plan and replaces its ordered sub-plan rows in one transaction. */
    suspend fun saveMetaTrainingPlan(
        plan: BackupMetaTrainingPlan,
        items: List<BackupMetaPlanItem>,
    ): Long = mutex.withLock {
        val current = snapshot()
        val metaPlanId = when {
            plan.id == 0L -> nextId(current.metaTrainingPlans.map { it.id })
            current.metaTrainingPlans.any { it.id == plan.id } -> plan.id
            else -> throw IllegalArgumentException("Meta-training plan ${plan.id} does not exist")
        }
        require(plan.name.isNotBlank()) { "Meta-training plan name must not be blank" }
        // Week and cycle of a program come from the store, never from the caller: an editor that was
        // opened before the last workout must not turn the week back.
        val stored = current.metaTrainingPlans.firstOrNull { it.id == plan.id }
        val base = stored ?: BackupMetaTrainingPlan(
            id = metaPlanId,
            name = plan.name,
            createdAt = plan.createdAt.takeIf { it > 0L } ?: nowEpochMillis(),
        )
        val usedIds = current.metaPlanItems.map { it.id }.toMutableSet()
        val normalizedItems = items.mapIndexed { index, item ->
            require(item.trainingPlanId in current.trainingPlans.map { it.id }) {
                "Meta-plan item references missing training plan ${item.trainingPlanId}"
            }
            val itemId = item.id.takeIf { it > 0L } ?: nextId(usedIds.toList()).also(usedIds::add)
            if (item.id > 0L && current.metaPlanItems.any { it.id == item.id && it.metaPlanId != metaPlanId }) {
                throw IllegalArgumentException("Meta-plan item ${item.id} belongs to another meta-plan")
            }
            item.copy(id = itemId, metaPlanId = metaPlanId, orderIndex = index)
        }
        val updated = current.copy(
            metaTrainingPlans = current.metaTrainingPlans
                .filterNot { it.id == metaPlanId }
                .plus(
                    base.copy(
                        name = plan.name,
                        category = PlanCategories.resolve(
                            plan.category,
                            current.metaTrainingPlans.filterNot { it.id == metaPlanId }.map { it.category },
                        ),
                    ),
                )
                .sortedBy { it.id },
            metaPlanItems = current.metaPlanItems
                .filterNot { it.metaPlanId == metaPlanId }
                .plus(normalizedItems),
        )
        persistAndPublish(updated.withAdvancedWeeks())
        metaPlanId
    }

    /**
     * Deletes a meta-plan; its sessions stay in the history without the link to it.
     *
     * Its training plans stay as standalone plans. With [deletePlans] the plans that no other
     * meta-plan uses are deleted in the same write, with the consequences of
     * [deleteTrainingPlan] for each of them.
     */
    suspend fun deleteMetaTrainingPlan(
        metaPlanId: Long,
        deletePlans: Boolean = false,
    ) = mutex.withLock {
        val current = snapshot()
        require(current.metaTrainingPlans.any { it.id == metaPlanId }) {
            "Meta-training plan $metaPlanId does not exist"
        }
        val planIdsToDelete = if (deletePlans) {
            MetaPlanMembership.exclusivePlanIds(
                metaPlanId = metaPlanId,
                members = current.metaPlanItems.map { MetaPlanMember(it.metaPlanId, it.trainingPlanId) },
            ).toSet()
        } else {
            emptySet()
        }
        current.checkNotUsedByRunningWorkout(planIdsToDelete)
        val remaining = current.withoutTrainingPlans(planIdsToDelete)
        persistAndPublish(
            remaining.copy(
                metaTrainingPlans = remaining.metaTrainingPlans.filterNot { it.id == metaPlanId },
                metaPlanItems = remaining.metaPlanItems.filterNot { it.metaPlanId == metaPlanId },
                metaPlanSkips = remaining.metaPlanSkips.filterNot { it.metaPlanId == metaPlanId },
                workoutSessions = remaining.workoutSessions.map { session ->
                    if (session.metaPlanId == metaPlanId) session.copy(metaPlanId = null) else session
                },
            ).withAdvancedWeeks(),
        )
    }

    /**
     * Records a rotation skip only when the expected sub-plan is still current.
     *
     * The complete read/resolve/insert operation runs under the same mutex as every other state
     * mutation. This mirrors Android's Room transaction: stale dashboard state, a concurrent
     * plan edit, a second tap, and an active workout all fail without writing a skip row.
     */
    suspend fun skipMetaPlan(
        metaPlanId: Long,
        expectedTrainingPlanId: Long,
    ): Boolean = mutex.withLock {
        val current = snapshot()
        if (current.workoutSessions.any { it.endTime == null }) return@withLock false

        val metaPlan = current.metaTrainingPlans.firstOrNull { it.id == metaPlanId }
            ?: return@withLock false
        val now = nowEpochMillis().coerceAtLeast(0L)
        val rotation = current.metaRotation(metaPlan.id, now)
        if (rotation.orderedPlanIds.size < 2 || rotation.nextPlanId != expectedTrainingPlanId) {
            return@withLock false
        }

        val greatestAnchor = rotation.lastEventAtByPlanId.values.maxOrNull()
        val effectiveSkippedAt = if (greatestAnchor != null && now <= greatestAnchor) {
            greatestAnchor.incrementIfSafe()
        } else {
            now
        }
        val skip = BackupMetaPlanSkip(
            id = nextId(current.metaPlanSkips.map { it.id }),
            metaPlanId = metaPlan.id,
            trainingPlanId = expectedTrainingPlanId,
            skippedAt = effectiveSkippedAt,
        )
        persistAndPublish(current.copy(metaPlanSkips = current.metaPlanSkips + skip).withAdvancedWeeks())
        true
    }

    /**
     * Starts or reuses the single active session, including immutable plan target snapshots.
     *
     * A caller without plan context is the generic "resume" action and keeps returning the
     * active session. A caller that names a plan or meta-plan may resume it only when every
     * supplied identifier still describes that session. Starting a different requested workout
     * while one is active is rejected before any mutation so a stale iOS command cannot silently
     * switch the user into another plan.
     *
     * A new session for a meta-plan without a named plan starts the next workout of the rotation,
     * the one [skipMetaPlan] would skip. Without its plan the session would have no targets and
     * the rotation would not advance. It is named after that workout if [name] is blank or only
     * repeats the meta-plan. A meta-plan without workouts still starts an empty session.
     *
     * The targets are frozen with the weights of this moment: percentages in [unit], of a program
     * only the current week ([TrainingPrograms.resolveStart]). A plan that belongs to exactly one
     * program starts in it, also without [metaPlanId]. [week] is the choice for a plan with weeks
     * outside of a program. [TrainingPrograms.prepareStart] tells beforehand what is missing.
     *
     * With [autoApplyTrainingMaxes] the workout already uses the increases nobody has to be asked
     * for. [applyAutomaticTrainingMaxIncreases] after the last workout misses those of a cycle that
     * ended without one: by a skip, or because a plan was deleted or taken out.
     *
     * @throws com.thrym.shared.trainingmax.ProgramException if a training max or a choice is missing;
     * nothing is written then
     */
    suspend fun startWorkout(
        name: String = "",
        planId: Long? = null,
        metaPlanId: Long? = null,
        isDeload: Boolean? = null,
        unit: UnitSystem = UnitSystem.METRIC,
        week: Int? = null,
        autoApplyTrainingMaxes: Boolean = false,
    ): Long = mutex.withLock {
        val current = snapshot()
        if (planId != null) {
            require(current.trainingPlans.any { it.id == planId }) {
                "Training plan $planId does not exist"
            }
        }
        if (metaPlanId != null) {
            require(current.metaTrainingPlans.any { it.id == metaPlanId }) {
                "Meta-training plan $metaPlanId does not exist"
            }
        }
        current.workoutSessions.firstOrNull { it.endTime == null }?.let { active ->
            val requestedWorkoutMatches =
                (planId == null || active.planId == planId) &&
                    (metaPlanId == null || active.metaPlanId == metaPlanId)
            check(requestedWorkoutMatches) {
                "Es ist bereits ein anderes Training aktiv. Bitte setze es fort oder beende es zuerst."
            }
            // Resuming keeps the session's own record. A caller that now knows a
            // deload is active may only ever escalate null/false to true.
            if (isDeload == true && active.isDeload != true) {
                persistAndPublish(
                    current.copy(
                        workoutSessions = current.workoutSessions.map {
                            if (it.id == active.id) it.copy(isDeload = true) else it
                        },
                    ),
                )
            }
            return@withLock active.id
        }
        val sessionId = nextId(current.workoutSessions.map { it.id })
        val start = currentTime()
        val rotationPlanId = metaPlanId
            ?.takeIf { planId == null }
            ?.let { current.metaRotation(it, start).nextPlanId }
        val startedPlanId = planId ?: rotationPlanId
        val metaPlanName = current.metaTrainingPlans.firstOrNull { it.id == metaPlanId }?.name
        val sessionName = if (rotationPlanId != null && (name.isBlank() || name == metaPlanName)) {
            current.trainingPlans.first { it.id == rotationPlanId }.name
        } else {
            name
        }
        val advanced = TrainingPrograms.withAdvancedWeeks(current, start).let {
            if (autoApplyTrainingMaxes && startedPlanId != null) {
                it.withTrainingMaxes(TrainingPrograms.automaticIncreases(it, unit), start)
            } else {
                it
            }
        }
        val resolved = startedPlanId?.let {
            TrainingPrograms.resolveStart(advanced, it, metaPlanId, week, unit, start)
        }
        val session = com.thrym.shared.backup.BackupWorkoutSession(
            id = sessionId,
            startTime = start,
            endTime = null,
            durationSeconds = 0L,
            name = sessionName,
            notes = "",
            planId = startedPlanId,
            metaPlanId = resolved?.metaPlanId ?: metaPlanId,
            isDeload = isDeload,
        )
        var nextTargetId = nextId(current.workoutPlanTargets.map { it.id })
        val targets = resolved?.exercises.orEmpty().map { exercise ->
            BackupWorkoutPlanTarget(
                id = nextTargetId++,
                sessionId = sessionId,
                planId = requireNotNull(startedPlanId),
                exerciseId = exercise.exerciseId,
                orderIndex = exercise.orderIndex,
                supersetGroupId = exercise.supersetGroupId,
                target = BackupProgressionTarget(
                    sets = exercise.targetSets,
                    reps = exercise.targetReps,
                    weightKg = exercise.targetWeightKg,
                ),
                progression = exercise.progression,
                setTargets = exercise.setTargets,
                restSeconds = exercise.restSeconds,
                alternativeExerciseIds = exercise.alternativeExerciseIds,
            )
        }
        persistAndPublish(
            advanced.copy(
                workoutSessions = current.workoutSessions + session,
                workoutPlanTargets = current.workoutPlanTargets + targets,
            ),
        )
        sessionId
    }

    /**
     * Conservatively records that a session happened under a deload.
     *
     * Only `true` is written: activating the deload mode after the session started
     * must not lose that context, while deactivating it later must not rewrite
     * history. Legacy sessions without the flag are upgraded from `null` to `true`
     * only through this explicit call, never from current settings.
     */
    suspend fun markSessionDeload(sessionId: Long) = mutex.withLock {
        val current = snapshot()
        val session = current.workoutSessions.firstOrNull { it.id == sessionId }
            ?: throw IllegalArgumentException("Workout session $sessionId does not exist")
        if (session.isDeload == true) return@withLock
        persistAndPublish(
            current.copy(
                workoutSessions = current.workoutSessions.map {
                    if (it.id == sessionId) it.copy(isDeload = true) else it
                },
            ),
        )
    }

    /**
     * Replaces the exercise of a plan slot in the running workout with [replacementExerciseId], or
     * goes back to the planned exercise with `null`. The slot keeps its planned exercise; the
     * replacement and whether its sets count toward its history are stored on the target.
     *
     * [countsForHistory] is the answer to "use the history of X?", `null` when nobody was asked
     * (counts). Free sets of X already in this session decide instead, so every exercise has one
     * flag per workout ([ExerciseSwapRules.countsForHistoryOnSwap]). No set changes, so the
     * records stay.
     */
    suspend fun replaceExercise(
        sessionId: Long,
        targetId: Long,
        replacementExerciseId: Long?,
        countsForHistory: Boolean?,
    ) = mutex.withLock {
        val current = snapshot()
        require(current.workoutSessions.any { it.id == sessionId && it.endTime == null }) {
            "Workout session $sessionId is not active"
        }
        val target = current.workoutPlanTargets.firstOrNull { it.id == targetId && it.sessionId == sessionId }
            ?: throw IllegalArgumentException("Plan target $targetId does not belong to session $sessionId")
        if (replacementExerciseId == null) {
            if (target.replacementExerciseId == null) return@withLock
            persistAndPublish(
                current.withTarget(target.copy(replacementExerciseId = null, replacementCountsForHistory = null)),
            )
            return@withLock
        }
        require(replacementExerciseId != target.exerciseId) {
            "Exercise $replacementExerciseId is the planned exercise of target $targetId"
        }
        val replacement = current.exercises.firstOrNull { it.id == replacementExerciseId }
            ?: throw IllegalArgumentException("Exercise $replacementExerciseId does not exist")
        require(!replacement.isArchived) { "Exercise $replacementExerciseId is archived" }
        val original = current.exercises.first { it.id == target.exerciseId }
        require(SetLoad.isCardio(replacement.category) == SetLoad.isCardio(original.category)) {
            "Exercise $replacementExerciseId has another kind than exercise ${target.exerciseId}"
        }
        require(
            current.workoutPlanTargets.none {
                it.sessionId == sessionId && it.id != targetId && it.replacementExerciseId == replacementExerciseId
            },
        ) { "Exercise $replacementExerciseId already replaces another exercise in session $sessionId" }
        if (target.replacementExerciseId == replacementExerciseId) return@withLock
        val counts = ExerciseSwapRules.countsForHistoryOnSwap(
            current.freeSetFlags(sessionId, replacementExerciseId),
            countsForHistory ?: true,
        )
        persistAndPublish(
            current.withTarget(
                target.copy(replacementExerciseId = replacementExerciseId, replacementCountsForHistory = counts),
            ),
        )
    }

    /**
     * Finishing is idempotent; a retry cannot move the completion timestamp and ignores its
     * [decisions]. The decisions for replaced slots change the current plan in the same write,
     * see [withReplacementDecisions].
     *
     * A workout without a single set is discarded, as on Android: it must not count for the
     * weekly goal, the rotation of a meta-plan or the week of a program.
     */
    suspend fun finishWorkout(
        sessionId: Long,
        decisions: List<ReplacementDecisionInput> = emptyList(),
    ) = mutex.withLock {
        val current = snapshot()
        val session = current.workoutSessions.firstOrNull { it.id == sessionId }
            ?: return@withLock
        if (session.endTime != null) return@withLock
        if (current.workoutSets.none { it.sessionId == sessionId }) {
            persistAndPublish(removeSession(current, sessionId))
            return@withLock
        }
        val end = nowEpochMillis().coerceAtLeast(session.startTime)
        val duration = ((end - session.startTime) / 1_000L).coerceAtLeast(0L)
        val updated = current.copy(
            workoutSessions = current.workoutSessions.map {
                if (it.id == sessionId) it.copy(endTime = end, durationSeconds = duration) else it
            },
        ).withReplacementDecisions(sessionId, decisions)
        val affectedExerciseIds = current.workoutSets
            .filter { it.sessionId == sessionId }
            .map { it.exerciseId }
            .toSet()
        persistAndPublish(rebuildPersonalRecords(updated, affectedExerciseIds).withAdvancedWeeks())
    }

    /**
     * Writes one training max per exercise: the first one, a correction, or the decision on a
     * suggestion, also "unchanged". A workout that is running keeps its weights.
     *
     * @throws com.thrym.shared.trainingmax.ProgramException for a value out of range; nothing is
     * written then
     */
    suspend fun setTrainingMaxes(valuesKg: Map<Long, Double>) = mutex.withLock {
        val current = snapshot()
        valuesKg.keys.forEach { exerciseId ->
            require(current.exercises.any { it.id == exerciseId }) { "Exercise $exerciseId does not exist" }
        }
        persistAndPublish(current.withTrainingMaxes(valuesKg))
        Unit
    }

    /**
     * Takes over the suggested increases for which nobody has to be asked
     * ([TrainingPrograms.automaticIncreases]) and returns the new training max per exercise.
     */
    suspend fun applyAutomaticTrainingMaxIncreases(unit: UnitSystem): Map<Long, Double> = mutex.withLock {
        val current = snapshot()
        val increases = TrainingPrograms.automaticIncreases(current, unit)
        if (increases.isNotEmpty()) persistAndPublish(current.withTrainingMaxes(increases))
        increases
    }

    /** "Woche ändern": the week [week] of the current cycle begins now. */
    suspend fun setProgramWeek(metaPlanId: Long, week: Int) = mutex.withLock {
        val current = snapshot()
        val changed = TrainingPrograms.inWeek(current, metaPlanId, week, currentTime())
        persistAndPublish(
            current.copy(metaTrainingPlans = current.metaTrainingPlans.map { if (it.id == metaPlanId) changed else it }),
        )
        Unit
    }

    private fun BackupPayloadV1.withTrainingMaxes(
        valuesKg: Map<Long, Double>,
        now: Long = currentTime(),
    ): BackupPayloadV1 {
        if (valuesKg.isEmpty()) return this
        var nextId = nextId(trainingMaxes.map { it.id })
        val entries = valuesKg.map { (exerciseId, valueKg) ->
            TrainingPrograms.trainingMaxEntry(this, exerciseId, valueKg, now).copy(id = nextId++)
        }
        return copy(trainingMaxes = trainingMaxes + entries)
    }

    private fun BackupPayloadV1.withAdvancedWeeks(): BackupPayloadV1 =
        TrainingPrograms.withAdvancedWeeks(this, currentTime())

    private fun currentTime(): Long = nowEpochMillis().coerceAtLeast(0L)

    /**
     * Updates only the editable session fields. Identity, timing and plan references are
     * intentionally immutable once the session exists, so a Swift caller cannot move history
     * between plans by sending a stale full DTO.
     */
    suspend fun updateSession(session: BackupWorkoutSession) = mutex.withLock {
        val current = snapshot()
        val stored = current.workoutSessions.firstOrNull { it.id == session.id }
            ?: throw IllegalArgumentException("Workout session ${session.id} does not exist")
        require(
            session.startTime == stored.startTime &&
                session.endTime == stored.endTime &&
                session.durationSeconds == stored.durationSeconds &&
                session.planId == stored.planId &&
                session.metaPlanId == stored.metaPlanId,
        ) { "Workout session identity, timing and plan fields cannot be changed" }
        persistAndPublish(
            current.copy(
                workoutSessions = current.workoutSessions.map {
                    if (it.id == session.id) it.copy(name = session.name, notes = session.notes.trim()) else it
                },
            ),
        )
    }

    /** Deletes a completed session and all graph rows whose provenance is that session. */
    suspend fun deleteSession(sessionId: Long) = mutex.withLock {
        val current = snapshot()
        val session = current.workoutSessions.firstOrNull { it.id == sessionId }
            ?: throw IllegalArgumentException("Workout session $sessionId does not exist")
        require(session.endTime != null) {
            "Active workout session $sessionId must be cancelled instead of deleted"
        }
        persistAndPublish(removeSession(current, sessionId))
    }

    /**
     * Cancels the active session. The session, its sets, immutable target snapshots and
     * suggestions are removed together, while plans themselves remain intact. The UI must ask
     * for confirmation before invoking this destructive operation.
     */
    suspend fun cancelWorkout(sessionId: Long) = mutex.withLock {
        val current = snapshot()
        val session = current.workoutSessions.firstOrNull { it.id == sessionId }
            ?: throw IllegalArgumentException("Workout session $sessionId does not exist")
        require(session.endTime == null) {
            "Completed workout session $sessionId cannot be cancelled"
        }
        persistAndPublish(removeSession(current, sessionId))
    }

    /**
     * Adds a work set and, when supplied, its intention in the same transaction.
     *
     * The intention lives in the readiness side channel keyed by the durable set id, so it is
     * persisted together with the set instead of in a second, separately observable write.
     * [SetIntention.UNKNOWN] records nothing: a legacy set stays unknown rather than pretending
     * to carry an answer.
     *
     * The store decides whether the set counts toward its exercise's history; the caller's flag
     * is ignored. A set of a plan slot always counts, a free set follows
     * [ExerciseSwapRules.historyExclusionForNewFreeSet]. [restoredExcludedFromExerciseHistory] is
     * the flag of a set brought back by undo. When the first free set of an exercise that
     * currently replaces a slot gets another flag than the slot's answer, the slot follows it in
     * the same write, so every exercise keeps one flag per workout.
     *
     * A set number that is already taken gives way to the next free one, see [SetNumbers.freeNumber].
     */
    suspend fun addSet(
        set: BackupWorkoutSet,
        intention: SetIntention = SetIntention.UNKNOWN,
        restoredExcludedFromExerciseHistory: Boolean? = null,
    ): Long = mutex.withLock {
        val current = snapshot()
        require(set.id == 0L) { "New workout set must have id 0" }
        // Undo brings an imported set back as it was.
        validateSetValues(set, stored = set.takeIf { restoredExcludedFromExerciseHistory != null })
        require(current.workoutSessions.any { it.id == set.sessionId && it.endTime == null }) {
            "Workout session ${set.sessionId} is not active"
        }
        validateTargetLink(current, set)
        val replacedTarget = current.workoutPlanTargets.firstOrNull {
            it.sessionId == set.sessionId && it.replacementExerciseId == set.exerciseId
        }
        val freeFlags = current.freeSetFlags(set.sessionId, set.exerciseId)
        val excluded = set.planTargetSnapshotId == null && ExerciseSwapRules.historyExclusionForNewFreeSet(
            existingFreeSetFlags = freeFlags,
            activeReplacementCountsForHistory = replacedTarget?.replacementCountsForHistory,
            restoredFlag = restoredExcludedFromExerciseHistory,
        )
        val withTarget = if (
            set.planTargetSnapshotId == null && freeFlags.isEmpty() && replacedTarget != null &&
            replacedTarget.replacementCountsForHistory != !excluded
        ) {
            current.withTarget(replacedTarget.copy(replacementCountsForHistory = !excluded))
        } else {
            current
        }
        val id = current.nextWorkoutSetId()
        val setNumber = SetNumbers.freeNumber(
            wanted = set.setNumber,
            taken = current.workoutSets.filter {
                it.sessionId == set.sessionId && it.exerciseId == set.exerciseId &&
                    it.planTargetSnapshotId == set.planTargetSnapshotId
            }.map { it.setNumber },
        )
        val updated = withTarget.copy(
            workoutSets = current.workoutSets +
                set.copy(id = id, setNumber = setNumber, excludedFromExerciseHistory = excluded),
            readinessData = current.readinessData.withIntention(id, intention, note = ""),
        )
        persistAndPublish(rebuildPersonalRecords(updated, setOf(set.exerciseId)))
        id
    }

    /**
     * Updates an existing set's editable values.
     *
     * [intention] is tri-state: `null` leaves the stored intention untouched (the default, used
     * by callers that only edit reps/weight), otherwise the record is set - or removed for
     * [SetIntention.UNKNOWN].
     *
     * The load distribution follows [LoadDistribution.reconcileEdit]: a set sent without parts
     * keeps the stored ones while they still add up to its weight, so a client that edits only
     * reps or RPE (or does not know the distribution) loses nothing; a changed total drops them.
     */
    suspend fun updateSet(
        set: BackupWorkoutSet,
        intention: SetIntention? = null,
    ) = mutex.withLock {
        val current = snapshot()
        require(set.id > 0L) { "Workout set id must be positive" }
        val stored = current.workoutSets.firstOrNull { it.id == set.id }
            ?: throw IllegalArgumentException("Workout set ${set.id} does not exist")
        val owner = current.workoutSessions.firstOrNull { it.id == stored.sessionId }
            ?: throw IllegalArgumentException("Workout session ${stored.sessionId} does not exist")
        validateSetValues(set.withLoadParts(null), stored = stored)
        require(
            set.sessionId == stored.sessionId &&
                set.exerciseId == stored.exerciseId &&
                set.setNumber == stored.setNumber &&
                set.setType == stored.setType &&
                set.completedAt == stored.completedAt &&
                set.planTargetSnapshotId == stored.planTargetSnapshotId &&
                (set.cardio == null) == (stored.cardio == null),
        ) { "Workout set identity fields cannot be changed" }
        validateTargetLink(current, set)
        // The history flag is the store's: a client without the field keeps it, none can change it.
        val reconciledSet = when (
            val load = LoadDistribution.reconcileEdit(stored.loadParts(), set.weightKg, set.loadParts())
        ) {
            is LoadEditResult.Accepted -> set.withLoadParts(load.parts)
            is LoadEditResult.Rejected -> throw IllegalArgumentException(load.reason)
        }.copy(excludedFromExerciseHistory = stored.excludedFromExerciseHistory)
        validateSetValues(reconciledSet, stored = stored)
        val updated = current.copy(
            workoutSets = current.workoutSets.map { if (it.id == set.id) reconciledSet else it },
            readinessData = intention?.let { current.readinessData.withIntention(set.id, it, "") }
                ?: current.readinessData,
        )
        val changed = reconciledSet != stored
        // Cardio never counts for the progression, so no suggestion rests on it.
        val reconciled = if (owner.endTime != null && changed && stored.isStrengthSet) {
            markPendingProgressionSuggestionsStale(updated, owner.id)
        } else {
            updated
        }
        persistAndPublish(rebuildPersonalRecords(reconciled, setOf(set.exerciseId)))
    }

    suspend fun deleteSet(setId: Long) = mutex.withLock {
        val current = snapshot()
        val stored = current.workoutSets.firstOrNull { it.id == setId }
            ?: return@withLock
        val owner = current.workoutSessions.firstOrNull { it.id == stored.sessionId }
            ?: throw IllegalArgumentException("Workout session ${stored.sessionId} does not exist")
        // The set's intention is keyed by set id and would otherwise dangle; drop it in the same
        // transaction so no orphaned readiness row survives a deletion.
        val updated = current.copy(
            workoutSets = current.workoutSets.filterNot { it.id == setId },
            readinessData = current.readinessData.copy(
                setIntentions = current.readinessData.setIntentions.filterNot { it.setId == setId },
            ),
        )
        val reconciled = if (owner.endTime != null && stored.isStrengthSet) {
            markPendingProgressionSuggestionsStale(updated, owner.id)
        } else {
            updated
        }
        persistAndPublish(rebuildPersonalRecords(reconciled, setOf(stored.exerciseId)))
    }

    /**
     * Creates or replaces the check-in for exactly one local date.
     *
     * The date is part of the identity, so an "edit" is an upsert for that day; there is no
     * implicit "today". Values are validated by the backup boundary inside [persistAndPublish]:
     * scale 1..5, no duplicates, no negative timestamps, and nothing is clamped or invented.
     *
     * An entirely empty check-in is rejected: it carries no information, and an emptied form must
     * call [deleteCheckIn] instead so the stored day is removed rather than replaced by an
     * unanswered shell.
     */
    suspend fun upsertCheckIn(checkIn: ReadinessCheckIn) = mutex.withLock {
        require(checkIn.hasAnyAnswer()) {
            "An entirely empty check-in is not useful; delete the check-in for " +
                "${checkIn.localDate} instead."
        }
        val current = snapshot()
        val existing = current.readinessData.checkIns.firstOrNull { it.localDate == checkIn.localDate }
        val normalized = checkIn.copy(
            recordedAtEpochMillis = checkIn.recordedAtEpochMillis
                ?: existing?.recordedAtEpochMillis
                ?: nowEpochMillis().coerceAtLeast(0L),
            updatedAtEpochMillis = if (existing == null) {
                checkIn.updatedAtEpochMillis
            } else {
                nowEpochMillis().coerceAtLeast(existing.recordedAtEpochMillis ?: 0L)
            },
        )
        persistAndPublish(
            current.copy(
                readinessData = current.readinessData.copy(
                    checkIns = current.readinessData.checkIns
                        .filterNot { it.localDate == checkIn.localDate }
                        .plus(normalized),
                ),
            ),
        )
    }

    /** Removes the check-in for exactly one local date; an absent date is a no-op. */
    suspend fun deleteCheckIn(localDate: LocalDate) = mutex.withLock {
        val current = snapshot()
        if (current.readinessData.checkIns.none { it.localDate == localDate }) return@withLock
        persistAndPublish(
            current.copy(
                readinessData = current.readinessData.copy(
                    checkIns = current.readinessData.checkIns.filterNot { it.localDate == localDate },
                ),
            ),
        )
    }

    /**
     * Sets or clears the intention of an existing set.
     *
     * [SetIntention.UNKNOWN] deletes the record instead of storing a meaningless row, so legacy
     * and unclassified sets are byte-identical to sets that were never touched.
     */
    suspend fun updateSetIntention(
        setId: Long,
        intention: SetIntention,
        note: String = "",
    ) = mutex.withLock {
        val current = snapshot()
        require(current.workoutSets.any { it.id == setId }) {
            "Workout set $setId does not exist"
        }
        val readiness = current.readinessData.withIntention(setId, intention, note)
        if (readiness == current.readinessData) return@withLock
        persistAndPublish(current.copy(readinessData = readiness))
    }

    /**
     * Pure intention mutation used by the set and check-in entry points.
     *
     * [SetIntention.UNKNOWN] removes the record. A known value replaces any previous record for
     * the same set, so there is never more than one row per set.
     */
    private fun ReadinessData.withIntention(
        setId: Long,
        intention: SetIntention,
        note: String,
    ): ReadinessData {
        val withoutSet = setIntentions.filterNot { it.setId == setId }
        return when (intention) {
            SetIntention.UNKNOWN -> copy(setIntentions = withoutSet)
            else -> copy(
                setIntentions = withoutSet + SetIntentionRecord(
                    setId = setId,
                    intention = intention,
                    recordedAtEpochMillis = nextIntentionTimestamp(),
                    note = note,
                ),
            )
        }
    }

    /** Monotonic, collision-free timestamp for intention rows written in one session. */
    private fun nextIntentionTimestamp(): Long {
        val now = nowEpochMillis().coerceAtLeast(0L)
        val greatest = snapshot().readinessData.setIntentions
            .mapNotNull { it.recordedAtEpochMillis }
            .maxOrNull()
        return if (greatest != null && now <= greatest) greatest.incrementIfSafe() else now
    }

    /**
     * A completed session is immutable evidence for an already reviewed progression outcome.
     * Editing its sets invalidates only unresolved review rows; accepted, rejected and
     * informational rows remain historical records.  Their source target/configuration snapshots
     * and evidence ids are deliberately retained, even when a deleted set is no longer present.
     */
    private fun markPendingProgressionSuggestionsStale(
        state: BackupPayloadV1,
        sessionId: Long,
    ): BackupPayloadV1 {
        val decisionTime = nowEpochMillis()
        return state.copy(
            progressionSuggestions = state.progressionSuggestions.map { suggestion ->
                if (suggestion.sourceSessionId == sessionId &&
                    suggestion.status == PROGRESSION_STATUS_PENDING
                ) {
                    suggestion.copy(
                        status = PROGRESSION_STATUS_STALE,
                        decidedAtEpochMillis = suggestionDecisionTime(decisionTime, suggestion.createdAtEpochMillis),
                    )
                } else {
                    suggestion
                }
            },
        )
    }

    /** Removes a session graph and rebuilds records for every exercise touched by its sets. */
    private fun removeSession(state: BackupPayloadV1, sessionId: Long): BackupPayloadV1 {
        val targetIds = state.workoutPlanTargets
            .filter { it.sessionId == sessionId }
            .map { it.id }
            .toSet()
        val removedSetIds = state.workoutSets
            .filter { it.sessionId == sessionId }
            .map { it.id }
            .toSet()
        val affectedExerciseIds = state.workoutSets
            .filter { it.sessionId == sessionId }
            .map { it.exerciseId }
            .toSet()
        val remaining = state.copy(
            workoutSessions = state.workoutSessions.filterNot { it.id == sessionId },
            workoutSets = state.workoutSets.filterNot { it.sessionId == sessionId },
            workoutPlanTargets = state.workoutPlanTargets.filterNot { it.sessionId == sessionId },
            progressionSuggestions = state.progressionSuggestions.filterNot {
                it.sourceSessionId == sessionId || it.sourceTargetSnapshotId in targetIds
            },
            // Intentions are keyed by set id; removing their sets would otherwise leave
            // dangling readiness rows behind.
            readinessData = state.readinessData.copy(
                setIntentions = state.readinessData.setIntentions.filterNot { it.setId in removedSetIds },
            ),
        )
        return rebuildPersonalRecords(remaining, affectedExerciseIds)
    }

    private fun rebuildPersonalRecords(
        state: BackupPayloadV1,
        affectedExerciseIds: Set<Long>,
    ): BackupPayloadV1 = PersonalRecordRebuilder.rebuild(state, affectedExerciseIds)

    private fun loadInitialState(): BackupPayloadV1 {
        require(seedExercises.isNotEmpty()) { "At least one seed exercise is required" }
        val persisted = persistence.read()
        if (persisted == null) {
            val empty = emptyPayload(seedExercises)
            validateOrThrow(empty)
            // Seed the first launch through the same atomic path as all later mutations. This
            // keeps a crash between app startup and the first user action from losing the catalog.
            // The seed is the current catalog; no upgrade step may run on it later.
            catalogVersionPending = catalogUpgradePending(catalogVersionStore?.readVersion())
            write(encodeCanonical(empty))
            return empty
        }
        val recordedCatalogVersion = catalogVersionStore?.readVersion()
        val decoded = decodeAndUpgradeForPreview(persisted)
        val upgraded = if (catalogVersionStore != null && catalogUpgradePending(recordedCatalogVersion)) {
            val result = BuiltInCatalogUpgrades.upgradeInstalled(decoded.exercises, recordedCatalogVersion)
            if (result.changed) canonicalize(decoded.copy(exercises = result.exercises)) else decoded
        } else {
            decoded
        }
        validateOrThrow(upgraded)
        val upgradedSerialized = encodeCanonical(upgraded)
        catalogVersionPending = catalogUpgradePending(recordedCatalogVersion)
        if (upgradedSerialized == persisted) {
            recordCatalogVersion()
        } else {
            unsavedOriginal = StoredOriginal(persisted, decoded.workoutSessions.size, recordedCatalogVersion)
            // A full disk must not lock the user out: the graph is readable, and [write] catches up.
            runCatching { write(upgradedSerialized) }
        }
        return upgraded
    }

    /** The only way to the file: an older one is copied before its first replacement. */
    private fun write(serialized: String) {
        unsavedOriginal?.let(saveOriginal)
        unsavedOriginal = null
        persistence.writeAtomically(serialized)
        // Recorded only after the upgraded graph is on disk. A crash in between repeats the
        // upgrade on the next launch, which finds the exercises by name and adds nothing.
        recordCatalogVersion()
    }

    private fun catalogUpgradePending(recorded: Int?): Boolean =
        recorded == null || recorded < BuiltInCatalogUpgrades.currentVersion

    private fun recordCatalogVersion() {
        if (!catalogVersionPending) return
        catalogVersionStore?.writeVersion(BuiltInCatalogUpgrades.currentVersion)
        catalogVersionPending = false
    }

    /** Decodes a backup for import: schema upgrade, then the built-in catalog upgrade. */
    private fun decodeForImport(serialized: String): BackupPayloadV1 =
        BuiltInCatalogUpgrades.upgradeImported(decodeAndUpgradeForPreview(serialized))

    private fun emptyPayload(exercises: List<BackupExercise>): BackupPayloadV1 = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0L,
        exercises = exercises.map(::copyExercise),
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = emptyList(),
        metaTrainingPlans = emptyList(),
        metaPlanItems = emptyList(),
        metaPlanSkips = emptyList(),
        workoutPlanTargets = emptyList(),
        progressionSuggestions = emptyList(),
    )

    private fun canonicalize(payload: BackupPayloadV1): BackupPayloadV1 =
        SharedBackupPayloadCodec.canonicalize(payload)

    private fun validateOrThrow(payload: BackupPayloadV1) =
        SharedBackupPayloadCodec.validateOrThrow(payload)

    private fun persistAndPublish(candidate: BackupPayloadV1): BackupPayloadV1 {
        val canonical = canonicalize(candidate)
        validateOrThrow(canonical)
        write(encodeCanonical(canonical))
        mutableState.value = canonical
        return canonical
    }

    private fun encodeCanonical(payload: BackupPayloadV1): String =
        SharedBackupPayloadCodec.encodeCanonical(payload)

    private fun recoverySnapshot(payload: BackupPayloadV1): RecoverySnapshot {
        val canonical = canonicalize(payload)
        validateOrThrow(canonical)
        return RecoverySnapshot(
            payload = canonical,
            serialized = encodeCanonical(canonical),
            // The local graph has the recorded version: loading upgrades it, and imports,
            // restores and resets leave it at the current catalog.
            catalogVersion = catalogVersionStore?.readVersion(),
        )
    }

    /** [stored] is the set before an edit or its deletion. Imported repetitions and RPE outside of the range may stay. */
    private fun validateSetValues(set: BackupWorkoutSet, stored: BackupWorkoutSet? = null) {
        require(set.sessionId > 0L) { "Workout set session id must be positive" }
        require(set.exerciseId > 0L) { "Workout set exercise id must be positive" }
        require(set.setNumber > 0) { "Workout set number must be positive" }
        require(SetLoad.isValidWeightKg(set.weightKg)) {
            "Workout set weight is out of range"
        }
        require(set.completedAt >= 0L) { "Workout set timestamp must be non-negative" }
        require(set.setType != null && set.setType in SUPPORTED_BACKUP_SET_TYPES) {
            "Workout set type must be one of ${SUPPORTED_BACKUP_SET_TYPES.sorted()}"
        }
        require(set.isWarmup == null) { "Legacy warmup flag is not accepted for local state" }
        require(LoadDistribution.isConsistent(set)) {
            "Workout set load parts must all be set, non-negative and add up to the weight"
        }
        require(set.cardio != null || SetContent.isValidReps(set.setType, set.reps) || set.reps == stored?.reps) {
            "Workout set reps must be positive"
        }
        require(SetContent.isValidRpe(set.rpe) || set.rpe == stored?.rpe) {
            "Workout set RPE must be between ${SetContent.MIN_RPE} and ${SetContent.MAX_RPE}"
        }
        require(SetContent.isConsistent(set.setType, set.reps, set.weightKg, set.cardio)) {
            "Cardio sets need a valid duration, distance or interval and have no reps and no weight"
        }
    }

    private fun validateTargetLink(state: BackupPayloadV1, set: BackupWorkoutSet) {
        set.planTargetSnapshotId?.let { targetId ->
            val target = state.workoutPlanTargets.firstOrNull { it.id == targetId }
                ?: throw IllegalArgumentException("Plan target $targetId does not exist")
            require(target.sessionId == set.sessionId && target.exerciseId == set.exerciseId) {
                "Plan target $targetId does not belong to session ${set.sessionId} and exercise ${set.exerciseId}"
            }
        }
        require(state.exercises.any { it.id == set.exerciseId }) {
            "Exercise ${set.exerciseId} does not exist"
        }
    }

    private fun nextId(ids: Collection<Long>): Long {
        val maximum = ids.maxOrNull() ?: 0L
        require(maximum < Long.MAX_VALUE) { "No free id remains" }
        return maximum + 1L
    }

    private fun copyExercise(exercise: BackupExercise): BackupExercise = exercise.copy(
        secondaryMuscleGroups = exercise.secondaryMuscleGroups,
        notes = exercise.notes,
    )

}
