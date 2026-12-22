package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.ExerciseCategory
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.workout.SetLoad

/**
 * The exercises of the current data, as both imports (workouts and plans) see them when they
 * propose and create new custom exercises: which names are taken, a free name for a proposal,
 * and the stored row of a new exercise.
 */
internal class ImportExerciseCatalog(
    private val exercises: List<BackupExercise>,
    private val assistedNameSuffix: String,
    localizedBuiltInNames: Set<String> = emptySet(),
) {
    /** Match keys of every stored exercise name, archived ones included. */
    private val takenNameKeys: Set<String> = exercises.map { BuiltInExerciseNameTable.matchKey(it.name) }.toSet()

    /** The built-in names of the other app languages; `BuiltInExerciseNameTable` knows German and English. */
    private val localizedNameKeys: Set<String> = localizedBuiltInNames.map(BuiltInExerciseNameTable::matchKey).toSet()

    /** Null if [name] can be used for a new exercise of an import. */
    fun nameProblem(name: String): NewExerciseNameProblem? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return NewExerciseNameProblem.EMPTY
        return if (isNameTaken(trimmed)) NewExerciseNameProblem.TAKEN else null
    }

    fun isNameTaken(name: String): Boolean {
        val key = BuiltInExerciseNameTable.matchKey(name)
        return key in takenNameKeys || key in localizedNameKeys || BuiltInExerciseNameTable.find(name) != null
    }

    /**
     * The active exercise named [name], if any. Proposals and the user's names are free (see
     * [nameProblem]), so this only guards against creating a second exercise of the same name; it
     * never reaches archived exercises or built-ins by another language.
     */
    fun existingExerciseFor(name: String): BackupExercise? {
        val key = BuiltInExerciseNameTable.matchKey(name)
        return exercises.firstOrNull { !it.isArchived && BuiltInExerciseNameTable.matchKey(it.name) == key }
    }

    /**
     * A name for a new exercise from [sourceName] that no exercise has and that is not in
     * [reserved] (match keys): the source name, else with the equipment or the assisted marker in
     * brackets, else numbered.
     */
    fun freeName(sourceName: String, equipment: String?, isAssisted: Boolean, reserved: Set<String>): String {
        val variants = buildList {
            add(sourceName)
            if (isAssisted) {
                if (!ExerciseMatcher.namesAssistance(sourceName)) add("$sourceName ($assistedNameSuffix)")
                if (equipment != null) add("$sourceName ($equipment, $assistedNameSuffix)")
            } else if (equipment != null) {
                add("$sourceName ($equipment)")
            }
        }
        fun isFree(name: String) = !isNameTaken(name) && BuiltInExerciseNameTable.matchKey(name) !in reserved
        variants.firstOrNull(::isFree)?.let { return it }
        return generateSequence(2) { it + 1 }.map { "${variants.last()} $it" }.first(::isFree)
    }

    companion object {
        /** The key under which new-exercise targets of the same name become one exercise. */
        fun newExerciseKey(target: ExerciseImportTarget.NewExercise): String =
            BuiltInExerciseNameTable.matchKey(target.name)

        /**
         * Only values the editors offer: a selectable muscle group, a known category. Sets with
         * reps and weight never make a cardio exercise, so the workout import passes
         * [allowCardio] false.
         */
        fun sanitize(draft: ExerciseImportTarget.NewExercise, allowCardio: Boolean = true): ExerciseImportTarget.NewExercise {
            // Only groups the editors offer; the legacy BEINE becomes QUADRIZEPS.
            val primary = ExerciseMatcher.selectableMuscle(draft.primaryMuscleGroup) ?: MuscleGroup.BRUST.name
            return draft.copy(
                name = draft.name.trim(),
                primaryMuscleGroup = primary,
                secondaryMuscleGroups = draft.secondaryMuscleGroups
                    .mapNotNull(ExerciseMatcher::selectableMuscle)
                    .filter { it != primary }
                    .distinct()
                    .take(3),
                category = draft.category.takeIf { category -> ExerciseCategory.entries.any { it.name == category } }
                    ?.takeIf { allowCardio || !SetLoad.isCardio(it) }
                    ?: ExerciseCategory.LANGHANTEL.name,
                notes = draft.notes.trim(),
            )
        }

        fun ExerciseImportTarget.NewExercise.toBackupExercise(id: Long) = BackupExercise(
            id = id,
            name = name,
            primaryMuscleGroup = primaryMuscleGroup,
            secondaryMuscleGroups = secondaryMuscleGroups.joinToString(","),
            category = category,
            isCustom = true,
            notes = notes,
            isArchived = false,
        )
    }
}
