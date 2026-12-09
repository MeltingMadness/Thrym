package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime

/** Collects the sets of one workout while a parser walks the file. */
internal class WorkoutBuilder(
    private val startLocal: LocalDateTime,
    private val durationSeconds: Long?,
    private val routine: String?,
    private val sourceLine: Int?,
    private val name: String? = null,
    private val note: String? = null,
    private val startIsApproximate: Boolean = false,
) {
    private class ExerciseBuilder(
        val name: String,
        val equipment: String?,
        var targetReps: Int?,
        val note: String?,
    ) {
        val sets = mutableListOf<ImportedSet>()
    }

    private val exercises = mutableListOf<ExerciseBuilder>()
    private val byName = mutableMapOf<String, ExerciseBuilder>()

    val isEmpty: Boolean get() = exercises.none { it.sets.isNotEmpty() }

    /** Adds [set] to the exercise called [exerciseName], creating it on first use. */
    fun add(exerciseName: String, targetReps: Int?, set: ImportedSet) {
        val exercise = byName.getOrPut(exerciseName) {
            ExerciseBuilder(exerciseName, equipment = null, targetReps = targetReps, note = null).also { exercises += it }
        }
        if (exercise.targetReps == null) exercise.targetReps = targetReps
        exercise.sets += set
    }

    /**
     * Starts a new exercise block, even if one of the same name exists (Alpha Progression lists
     * each exercise once per workout, Boostcamp may repeat one). Sets go to it via [addToLast].
     */
    fun startExercise(name: String, equipment: String?, targetReps: Int?, note: String? = null) {
        exercises += ExerciseBuilder(name, equipment, targetReps, note)
    }

    fun addToLast(set: ImportedSet) {
        exercises.last().sets += set
    }

    val hasExercise: Boolean get() = exercises.isNotEmpty()

    /** The workout without exercises that ended up without sets. */
    fun build(): ImportedWorkout = ImportedWorkout(
        startLocal = startLocal,
        durationSeconds = durationSeconds,
        name = name,
        routine = routine,
        exercises = exercises
            .filter { it.sets.isNotEmpty() }
            .map { ImportedExercise(it.name, it.sets.toList(), it.equipment, it.targetReps, it.note) },
        note = note,
        startIsApproximate = startIsApproximate,
        sourceLine = sourceLine,
    )
}
