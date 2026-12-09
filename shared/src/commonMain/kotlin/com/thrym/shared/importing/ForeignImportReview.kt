package com.thrym.shared.importing

import com.thrym.shared.backup.BackupPayloadV1

/**
 * One foreign exercise in the review list: what the export calls it ([sourceName], with the
 * equipment if the source names it separately), how many sets it has and where they go. [targetName] is the stored name of the target (built-in names are translated by
 * the platform) or the name of the exercise the import creates.
 */
data class ForeignImportReviewRow(
    val key: String,
    val sourceName: String,
    val setCount: Int,
    val isAssisted: Boolean,
    val proposedConfidence: ExerciseMatchConfidence,
    val target: ExerciseImportTarget,
    val targetName: String,
    val targetIsCustom: Boolean,
    val isChangedByUser: Boolean,
) {
    val createsExercise: Boolean get() = target is ExerciseImportTarget.NewExercise

    /** A suggestion the user has not confirmed or changed yet: shown as uncertain. */
    val needsCheck: Boolean
        get() = !isChangedByUser && proposedConfidence == ExerciseMatchConfidence.SUGGESTION
}

/**
 * The user's choices on top of a [ForeignImportSession]: which exercise each foreign exercise
 * goes to, and which suggestions they have looked at. Both platforms keep one of these while the
 * review is open, so the rules for what counts as checked live in one place. Not thread-safe;
 * use it from one thread (the UI thread on both platforms).
 */
class ForeignImportReview(val session: ForeignImportSession) {

    var targets: Map<String, ExerciseImportTarget> = session.proposedTargets
        private set
    private var changedKeys: Set<String> = emptySet()

    fun preview(): ForeignImportPreview = session.preview(targets)

    fun rows(): List<ForeignImportReviewRow> {
        val exercises = session.current.exercises.associateBy { it.id }
        return session.mappings.map { mapping ->
            val target = targets[mapping.key] ?: mapping.match.target
            val existing = (target as? ExerciseImportTarget.Existing)?.let { exercises[it.exerciseId] }
            ForeignImportReviewRow(
                key = mapping.key,
                sourceName = mapping.displayName,
                setCount = mapping.setCount,
                isAssisted = mapping.isAssisted,
                proposedConfidence = mapping.match.confidence,
                target = target,
                targetName = existing?.name ?: (target as? ExerciseImportTarget.NewExercise)?.name.orEmpty(),
                targetIsCustom = existing?.isCustom ?: true,
                isChangedByUser = mapping.key in changedKeys,
            )
        }
    }

    /** Sends the sets of [key] to the existing exercise [exerciseId]. False if either is unknown. */
    fun chooseExisting(key: String, exerciseId: Long): Boolean {
        if (session.mappings.none { it.key == key }) return false
        if (session.current.exercises.none { it.id == exerciseId }) return false
        targets = targets + (key to ExerciseImportTarget.Existing(exerciseId))
        changedKeys = changedKeys + key
        return true
    }

    /** Accepts the proposal of [key] as it is, which removes its "check" marker. */
    fun confirmSuggestion(key: String) {
        if (session.mappings.none { it.key == key }) return
        changedKeys = changedKeys + key
    }

    /** The values to prefill the "create as custom exercise" editor of [key] with. */
    fun newExerciseDraft(key: String): ExerciseImportTarget.NewExercise? =
        (targets[key] as? ExerciseImportTarget.NewExercise) ?: session.newExerciseProposal(key)

    /**
     * Creates a new custom exercise for [key] from the editor. Returns why the name cannot be
     * used, and then changes nothing. Values are trimmed; the primary muscle group is not
     * repeated among the secondary ones.
     */
    fun setNewExercise(key: String, exercise: ExerciseImportTarget.NewExercise): NewExerciseNameProblem? {
        if (session.mappings.none { it.key == key }) return null
        session.newExerciseNameProblem(exercise.name)?.let { return it }
        val cleaned = exercise.copy(
            name = exercise.name.trim(),
            notes = exercise.notes.trim(),
            secondaryMuscleGroups = exercise.secondaryMuscleGroups.filter { it != exercise.primaryMuscleGroup }.distinct(),
        )
        targets = targets + (key to cleaned)
        changedKeys = changedKeys + key
        return null
    }

    fun merge(texts: ForeignImportTexts): ForeignImportMergeResult = session.merge(targets, texts)

    /**
     * The same review on top of [newCurrent], after the data changed since it was built. The
     * user's choices carry over where they still work: an existing exercise that is still there,
     * a new exercise whose name is still free. Other rows fall back to the new proposal.
     */
    fun rebasedOn(newCurrent: BackupPayloadV1): ForeignImportReview {
        val rebased = ForeignImportReview(session.rebasedOn(newCurrent))
        val ids = newCurrent.exercises.map { it.id }.toSet()
        for (key in changedKeys) {
            when (val target = targets[key]) {
                is ExerciseImportTarget.Existing -> if (target.exerciseId in ids) rebased.chooseExisting(key, target.exerciseId)
                is ExerciseImportTarget.NewExercise -> rebased.setNewExercise(key, target)
                null -> Unit
            }
            // A confirmed suggestion stays confirmed if it is still the proposal.
            if (rebased.targets[key] == targets[key]) rebased.confirmSuggestion(key)
        }
        return rebased
    }
}
