package com.thrym.shared.importing

import com.thrym.shared.backup.BackupPayloadV1

/**
 * The user's choices on top of a [ForeignPlanImportSession]: which plans to import (at first the
 * newest), which exercise each foreign exercise of those plans goes to, and which suggestions they
 * have looked at. Both platforms keep one of these while the review is open, like
 * [ForeignImportReview] for workouts, and show the same [ForeignImportReviewRow]s. A choice for an
 * exercise stays when its plan is deselected and selected again. Not thread-safe; use it from one
 * thread (the UI thread on both platforms).
 */
class ForeignPlanImportReview(val session: ForeignPlanImportSession) {

    var selection: Set<Int> = session.defaultSelection
        private set

    /** The user's own choices by mapping key; other keys use the proposal. */
    private var chosen: Map<String, ExerciseImportTarget> = emptyMap()
    private var changedKeys: Set<String> = emptySet()
    private var cachedSelection: Set<Int>? = null
    private var cachedMappings: List<ForeignExerciseMapping> = emptyList()

    /** The foreign exercises of the selected plans with their proposals. */
    fun mappings(): List<ForeignExerciseMapping> {
        if (cachedSelection != selection) {
            cachedMappings = session.mappings(selection)
            cachedSelection = selection
        }
        return cachedMappings
    }

    /** The target of every exercise of the selected plans. */
    val targets: Map<String, ExerciseImportTarget>
        get() = mappings().associate { it.key to (chosen[it.key] ?: it.match.target) }

    /** Every importable plan of the file, in file order, with whether it is selected. */
    fun plans(): List<ForeignPlanImportPlanRow> = session.plans.map { plan ->
        ForeignPlanImportPlanRow(
            index = plan.index,
            name = plan.name,
            durationWeeks = plan.durationWeeks,
            startDate = plan.startDate,
            dayCount = plan.dayCount,
            exerciseCount = plan.exerciseCount,
            isSelected = plan.index in selection,
        )
    }

    /** Selects or deselects the plan [index]. False if there is no such plan. */
    fun togglePlan(index: Int): Boolean = setPlanSelected(index, index !in selection)

    fun setPlanSelected(index: Int, selected: Boolean): Boolean {
        if (session.plans.none { it.index == index }) return false
        selection = if (selected) selection + index else selection - index
        return true
    }

    fun preview(): ForeignPlanImportPreview = session.preview(selection, targets)

    fun rows(): List<ForeignImportReviewRow> {
        val exercises = session.current.exercises.associateBy { it.id }
        return mappings().map { mapping ->
            val target = chosen[mapping.key] ?: mapping.match.target
            val existing = (target as? ExerciseImportTarget.Existing)?.let { exercises[it.exerciseId] }
            ForeignImportReviewRow(
                key = mapping.key,
                sourceName = mapping.displayName,
                setCount = mapping.setCount,
                isAssisted = false,
                proposedConfidence = mapping.match.confidence,
                target = target,
                targetName = existing?.name ?: (target as? ExerciseImportTarget.NewExercise)?.name.orEmpty(),
                targetIsCustom = existing?.isCustom ?: true,
                isChangedByUser = mapping.key in changedKeys,
            )
        }
    }

    /** Sends [key] to the existing exercise [exerciseId]. False if either is unknown. */
    fun chooseExisting(key: String, exerciseId: Long): Boolean {
        if (mappings().none { it.key == key }) return false
        if (session.current.exercises.none { it.id == exerciseId }) return false
        chosen = chosen + (key to ExerciseImportTarget.Existing(exerciseId))
        changedKeys = changedKeys + key
        return true
    }

    /** Accepts the proposal of [key] as it is, which removes its "check" marker. */
    fun confirmSuggestion(key: String) {
        if (mappings().none { it.key == key }) return
        changedKeys = changedKeys + key
    }

    /** The values to prefill the "create as custom exercise" editor of [key] with. */
    fun newExerciseDraft(key: String): ExerciseImportTarget.NewExercise? =
        (targets[key] as? ExerciseImportTarget.NewExercise) ?: session.newExerciseProposal(selection, key)

    /**
     * Creates a new custom exercise for [key] from the editor. Returns why the name cannot be
     * used, and then changes nothing.
     */
    fun setNewExercise(key: String, exercise: ExerciseImportTarget.NewExercise): NewExerciseNameProblem? {
        if (mappings().none { it.key == key }) return null
        session.newExerciseNameProblem(exercise.name)?.let { return it }
        val cleaned = exercise.copy(
            name = exercise.name.trim(),
            notes = exercise.notes.trim(),
            secondaryMuscleGroups = exercise.secondaryMuscleGroups.filter { it != exercise.primaryMuscleGroup }.distinct(),
        )
        chosen = chosen + (key to cleaned)
        changedKeys = changedKeys + key
        return null
    }

    fun merge(texts: ForeignPlanImportTexts, nowMillis: Long): ForeignPlanImportMergeResult =
        session.merge(selection, targets, texts, nowMillis)

    /**
     * The same review on top of [newCurrent], after the data changed since it was built. The
     * selection stays; the user's exercise choices carry over where they still work.
     */
    fun rebasedOn(newCurrent: BackupPayloadV1): ForeignPlanImportReview {
        val rebased = ForeignPlanImportReview(session.rebasedOn(newCurrent))
        rebased.selection = selection
        val ids = newCurrent.exercises.map { it.id }.toSet()
        val keysOfSelection = mappings().map { it.key }.toSet()
        for (key in changedKeys) {
            when (val target = chosen[key]) {
                is ExerciseImportTarget.Existing -> if (target.exerciseId in ids) {
                    rebased.chosen = rebased.chosen + (key to target)
                    rebased.changedKeys = rebased.changedKeys + key
                }
                is ExerciseImportTarget.NewExercise -> if (rebased.session.newExerciseNameProblem(target.name) == null) {
                    rebased.chosen = rebased.chosen + (key to target)
                    rebased.changedKeys = rebased.changedKeys + key
                }
                null -> if (key in keysOfSelection) {
                    // A confirmed suggestion stays confirmed if it is still the proposal.
                    val before = mappings().first { it.key == key }.match.target
                    val after = rebased.mappings().firstOrNull { it.key == key }?.match?.target
                    if (before == after) rebased.changedKeys = rebased.changedKeys + key
                }
            }
        }
        return rebased
    }
}
