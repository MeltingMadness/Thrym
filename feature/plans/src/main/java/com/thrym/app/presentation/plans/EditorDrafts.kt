package com.thrym.app.presentation.plans

import androidx.lifecycle.SavedStateHandle
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.weightStep
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Unsaved input of the plan and meta plan editor for [SavedStateHandle]. Android brings the editor
 * back after it ended the process in the background; without a draft it would be empty.
 *
 * A draft holds only what was entered. Names and other data of the exercises come from the database.
 */
internal val editorDraftJson = Json {
    ignoreUnknownKeys = true
    // A broken weight from an old backup must not break the draft.
    allowSpecialFloatingPointValues = true
}

/**
 * Android ends the app with an error if its whole saved state gets near 1 MB. A plan with twelve
 * weeks takes about 50 kB, so a larger draft than this is given up rather than risked.
 */
internal const val MAX_EDITOR_DRAFT_BYTES = 200_000

/** Null without a draft, and for one that a newer or older version of the app cannot read. */
internal inline fun <reified T : Any> SavedStateHandle.readEditorDraft(key: String): T? =
    get<ByteArray>(key)?.let { bytes ->
        runCatching { editorDraftJson.decodeFromString<T>(bytes.decodeToString()) }.getOrNull()
    }

/** Null, which is an editor without unsaved input, removes the draft. */
internal inline fun <reified T : Any> SavedStateHandle.writeEditorDraft(key: String, draft: T?) {
    // As bytes: a string takes twice the space in the saved state.
    val bytes = draft?.let { editorDraftJson.encodeToString(it).encodeToByteArray() }
    if (bytes != null && bytes.size <= MAX_EDITOR_DRAFT_BYTES) set(key, bytes) else remove<ByteArray>(key)
}

@Serializable
internal data class MetaPlanEditorDraft(
    val metaPlanId: Long? = null,
    val name: String = "",
    val category: String? = null,
    val selectedPlanIds: List<Long> = emptyList()
)

/** Null when nothing would be lost. While saving there is no draft either: the plan would exist twice. */
internal fun MetaPlanEditorUiState.toDraft(): MetaPlanEditorDraft? =
    if (!hasUnsavedChanges || isSaving || isSaved) null
    else MetaPlanEditorDraft(metaPlanId, name, category, selectedPlanIds)

@Serializable
internal data class PlanEditorDraft(
    val name: String = "",
    val category: String? = null,
    val exercises: List<PlanExerciseDraft> = emptyList(),
    /** False when only a form was open over an unchanged plan. */
    val hasUnsavedChanges: Boolean = true,
    val progressionEditor: ProgressionEditorUi? = null,
    val setTargetsEditor: SetTargetsEditorUi? = null
)

@Serializable
internal data class PlanExerciseDraft(
    val id: Long = 0,
    val exerciseId: Long,
    val supersetGroupId: Int? = null,
    val targetSets: Int,
    val targetReps: Int,
    val targetWeightKg: Double = 0.0,
    val progression: ProgressionDraft = ProgressionDraft(),
    val setTargets: List<PlannedSet> = emptyList(),
    val restSeconds: Int? = null,
    val alternativeExerciseIds: List<Long> = emptyList(),
    val setsInput: String,
    val repsInput: String,
    /** Only a typed weight; every other text comes from [targetWeightKg]. */
    val typedWeight: TypedWeightDraft? = null,
    /** Only an edited cardio target; every other one comes from [setTargets]. */
    val cardio: CardioTargetDraft? = null
)

@Serializable
internal data class TypedWeightDraft(val text: String, val unitSystem: UnitSystem, val isAssistance: Boolean = false)

@Serializable
internal data class CardioTargetDraft(
    val hasTarget: Boolean,
    val isInterval: Boolean = false,
    val time: String = "",
    val distance: String = "",
    val rounds: String = "",
    val work: String = "",
    val rest: String = "",
    val unitSystem: UnitSystem,
    val stored: CardioBlock? = null,
    val isMixed: Boolean = false
)

/** All kinds of [ProgressionConfig]; each uses only its own fields. */
@Serializable
internal data class ProgressionDraft(
    val scheme: ProgressionScheme = ProgressionScheme.MANUAL,
    val ruleRevision: Int = 1,
    @Serializable(with = WeightStepSerializer::class)
    val step: WeightStep? = null,
    val stallThreshold: Int = 0,
    val backoffPercent: Double = 0.0,
    val successThreshold: Int = 1,
    val minReps: Int = 0,
    val maxReps: Int = 0,
    val totalReps: Long = 0,
    val targetRpe: Double = 0.0,
    val tolerance: Double = 0.0,
    val invalidReason: String? = null,
    val rawScheme: String? = null
)

internal object WeightStepSerializer : KSerializer<WeightStep> {
    @Serializable
    private data class Fields(val originalValue: Double, val originalUnit: UnitSystem, val kilograms: Double)

    private val fields = Fields.serializer()
    override val descriptor: SerialDescriptor = SerialDescriptor("com.thrym.WeightStep", fields.descriptor)

    override fun serialize(encoder: Encoder, value: WeightStep) =
        encoder.encodeSerializableValue(fields, Fields(value.originalValue, value.originalUnit, value.kilograms))

    override fun deserialize(decoder: Decoder): WeightStep =
        decoder.decodeSerializableValue(fields).let { WeightStep(it.originalValue, it.originalUnit, it.kilograms) }
}

/** Null when nothing would be lost. While saving there is no draft either: a new plan would exist twice. */
internal fun PlanEditorUiState.toDraft(): PlanEditorDraft? {
    val hasInput = hasUnsavedChanges || progressionEditor != null || setTargetsEditor != null
    if (!hasInput || isSaving || isSaved) return null
    return PlanEditorDraft(
        name = planName,
        category = category,
        exercises = exercises.map { it.toDraft() },
        hasUnsavedChanges = hasUnsavedChanges,
        progressionEditor = progressionEditor,
        setTargetsEditor = setTargetsEditor
    )
}

private fun PlanExerciseUi.toDraft() = PlanExerciseDraft(
    id = planExercise.id,
    exerciseId = planExercise.exerciseId,
    supersetGroupId = planExercise.supersetGroupId,
    targetSets = planExercise.targetSets,
    targetReps = planExercise.targetReps,
    targetWeightKg = planExercise.targetWeightKg,
    progression = planExercise.progressionConfig.toDraft(),
    setTargets = planExercise.setTargets,
    restSeconds = planExercise.restSeconds,
    alternativeExerciseIds = planExercise.alternativeExerciseIds,
    setsInput = targetSetsInput,
    repsInput = targetRepsInput,
    typedWeight = if (targetWeightInputDirty) {
        TypedWeightDraft(targetWeightInput, targetWeightInputUnit, targetWeightIsAssistance)
    } else {
        null
    },
    cardio = cardio?.takeIf { it.isEdited }?.let {
        CardioTargetDraft(
            hasTarget = it.hasTarget,
            isInterval = it.draft.isInterval,
            time = it.draft.time,
            distance = it.draft.distance,
            rounds = it.draft.rounds,
            work = it.draft.work,
            rest = it.draft.rest,
            unitSystem = it.unitSystem,
            stored = it.stored,
            isMixed = it.isMixed
        )
    }
)

internal fun PlanExerciseDraft.toPlanExercise(exercise: Exercise, orderIndex: Int) = PlanExercise(
    id = id,
    exerciseId = exerciseId,
    exerciseName = exercise.name,
    orderIndex = orderIndex,
    supersetGroupId = supersetGroupId,
    targetSets = targetSets,
    targetReps = targetReps,
    targetWeightKg = targetWeightKg,
    progressionConfig = progression.toConfig(),
    setTargets = setTargets,
    restSeconds = restSeconds,
    alternativeExerciseIds = alternativeExerciseIds
)

internal fun CardioTargetDraft.toUi() = CardioTargetUi(
    hasTarget = hasTarget,
    draft = CardioDraft(isInterval, time, distance, rounds, work, rest),
    unitSystem = unitSystem,
    stored = stored,
    isMixed = isMixed,
    isEdited = true
)

private fun ProgressionConfig.toDraft(): ProgressionDraft {
    val base = ProgressionDraft(scheme = scheme, ruleRevision = ruleRevision, step = weightStep)
    fun ProgressionDraft.with(policy: FailurePolicy) =
        copy(stallThreshold = policy.stallThreshold, backoffPercent = policy.backoffPercent)
    return when (this) {
        is ProgressionConfig.Manual -> base
        is ProgressionConfig.Linear -> base.with(failurePolicy).copy(successThreshold = successThreshold)
        is ProgressionConfig.DoubleProgression -> base.with(failurePolicy).copy(minReps = minReps, maxReps = maxReps)
        is ProgressionConfig.TotalReps -> base.with(failurePolicy).copy(totalReps = targetTotalReps)
        is ProgressionConfig.RpeRir -> base.with(failurePolicy).copy(targetRpe = targetRpe, tolerance = tolerance)
        is ProgressionConfig.TrainingMax -> base.with(failurePolicy)
        is ProgressionConfig.Invalid -> base.copy(invalidReason = storageReason, rawScheme = rawScheme)
    }
}

private fun ProgressionDraft.toConfig(): ProgressionConfig {
    if (invalidReason != null) {
        return ProgressionConfig.Invalid(scheme, ruleRevision, invalidReason, rawScheme ?: scheme.name)
    }
    if (scheme == ProgressionScheme.MANUAL) return ProgressionConfig.Manual(ruleRevision)
    val step = requireNotNull(step) { "$scheme without a step" }
    val policy = FailurePolicy(stallThreshold, backoffPercent)
    return when (scheme) {
        ProgressionScheme.MANUAL -> ProgressionConfig.Manual(ruleRevision)
        ProgressionScheme.LINEAR -> ProgressionConfig.Linear(step, policy, ruleRevision, successThreshold)
        ProgressionScheme.DOUBLE -> ProgressionConfig.DoubleProgression(minReps, maxReps, step, policy, ruleRevision)
        ProgressionScheme.TOTAL_REPS -> ProgressionConfig.TotalReps(totalReps, step, policy, ruleRevision)
        ProgressionScheme.RPE_RIR -> ProgressionConfig.RpeRir(targetRpe, tolerance, step, policy, ruleRevision)
        ProgressionScheme.TM_CYCLE,
        ProgressionScheme.TM_AMRAP -> ProgressionConfig.TrainingMax(scheme, step, policy, ruleRevision)
    }
}
