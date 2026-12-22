package com.thrym.app.domain.repository

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.MuscleGroup
import kotlinx.coroutines.flow.Flow

interface ExerciseRepository {
    fun getAllExercises(): Flow<List<Exercise>>
    fun getExercisesByMuscleGroup(muscleGroup: MuscleGroup): Flow<List<Exercise>>
    fun searchExercises(query: String): Flow<List<Exercise>>
    suspend fun getExerciseById(id: Long): Exercise?
    suspend fun getExercisesByIds(ids: List<Long>): List<Exercise>
    suspend fun addCustomExercise(exercise: Exercise): Long
    suspend fun updateCustomExercise(exercise: Exercise)
    suspend fun deleteCustomExercise(id: Long)

    /**
     * Makes an archived exercise available again, custom or built-in (iOS archives both, a backup
     * brings them here). Refused when an active exercise has taken its name in the meantime.
     */
    suspend fun reactivateExercise(id: Long)

    /**
     * Switches the load distribution of one exercise, custom or built-in (built-ins are
     * otherwise read-only on Android). Stored distributions of earlier sets stay either way.
     */
    suspend fun setLoadDistribution(id: Long, enabled: Boolean)
}
