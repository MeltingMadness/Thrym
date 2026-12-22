package com.thrym.app.fakes

import com.thrym.app.domain.error.ExerciseValidationException
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.repository.ExerciseRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

class FakeExerciseRepository : ExerciseRepository {

    private val exercises = MutableStateFlow<List<Exercise>>(emptyList())
    private var nextId = 1L
    var getExerciseByIdCallCount = 0

    /** When set, [getAllExercises] emits this failure instead of the exercise list. */
    var errorToThrow: Throwable? = null

    /** When set, [deleteCustomExercise] throws this failure instead of deleting/archiving. */
    var deleteErrorToThrow: Throwable? = null

    /** When set, [reactivateExercise] throws this failure instead of reactivating. */
    var reactivateErrorToThrow: Throwable? = null

    /** When set, [addCustomExercise] throws this failure instead of adding. */
    var addErrorToThrow: Throwable? = null

    /**
     * Exercise-IDs, die als referenziert gelten. Real zaehlt die Datenbank
     * plan_exercises, workout_sets, personal_records, progression_suggestions
     * und workout_plan_targets (ExerciseDao.isExerciseReferenced). Referenzierte
     * Uebungen werden beim Loeschen archiviert statt entfernt - wie im echten
     * ExerciseRepositoryImpl. Tests koennen IDs hier ueber [markReferenced] eintragen.
     */
    val referencedExerciseIds = mutableSetOf<Long>()

    fun addExercise(exercise: Exercise) {
        val e = if (exercise.id == 0L) exercise.copy(id = nextId++) else exercise
        exercises.value = exercises.value + e
    }

    /** Markiert die Uebung als referenziert; [deleteCustomExercise] archiviert sie dann. */
    fun markReferenced(exerciseId: Long) {
        referencedExerciseIds += exerciseId
    }

    override fun getAllExercises(): Flow<List<Exercise>> {
        errorToThrow?.let { error -> return flow { throw error } }
        return exercises
    }

    override fun getExercisesByMuscleGroup(muscleGroup: MuscleGroup): Flow<List<Exercise>> =
        exercises.map { list -> list.filter { it.primaryMuscleGroup == muscleGroup } }

    override fun searchExercises(query: String): Flow<List<Exercise>> =
        exercises.map { list -> list.filter { it.name.contains(query, ignoreCase = true) } }

    override suspend fun getExerciseById(id: Long): Exercise? {
        getExerciseByIdCallCount++
        return exercises.value.find { it.id == id }
    }

    override suspend fun getExercisesByIds(ids: List<Long>): List<Exercise> {
        val idSet = ids.toSet()
        return exercises.value.filter { it.id in idSet }
    }

    override suspend fun addCustomExercise(exercise: Exercise): Long {
        addErrorToThrow?.let { throw it }
        val id = nextId++
        exercises.value = exercises.value + exercise.copy(id = id, isCustom = true, isArchived = false)
        return id
    }

    override suspend fun updateCustomExercise(exercise: Exercise) {
        exercises.value = exercises.value.map { current ->
            if (current.id == exercise.id) {
                exercise.copy(isCustom = true, isArchived = current.isArchived)
            } else {
                current
            }
        }
    }

    override suspend fun deleteCustomExercise(id: Long) {
        deleteErrorToThrow?.let { throw it }
        if (id in referencedExerciseIds && exercises.value.any { it.id == id && it.isArchived }) {
            throw ExerciseValidationException(ExerciseValidationException.Reason.ARCHIVED_IN_USE, "dev text")
        }
        exercises.value = exercises.value.mapNotNull { current ->
            if (current.id != id) return@mapNotNull current
            if (!current.isCustom) return@mapNotNull current
            if (id in referencedExerciseIds) current.copy(isArchived = true) else null
        }
    }

    override suspend fun reactivateExercise(id: Long) {
        reactivateErrorToThrow?.let { throw it }
        exercises.value = exercises.value.map { if (it.id == id) it.copy(isArchived = false) else it }
    }

    override suspend fun setLoadDistribution(id: Long, enabled: Boolean) {
        require(exercises.value.any { it.id == id }) { "Exercise $id not found" }
        exercises.value = exercises.value.map { if (it.id == id) it.copy(loadDistribution = enabled) else it }
    }
}
