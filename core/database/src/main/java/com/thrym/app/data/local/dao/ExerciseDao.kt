package com.thrym.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.thrym.app.data.local.entity.ExerciseEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {

    @Query("SELECT * FROM exercises ORDER BY name ASC")
    fun getAllExercises(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises ORDER BY id ASC")
    suspend fun getAllExercisesList(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE primaryMuscleGroup = :muscleGroup ORDER BY name ASC")
    fun getExercisesByMuscleGroup(muscleGroup: String): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE name LIKE '%' || :query || '%' ORDER BY name ASC")
    fun searchExercises(query: String): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun getExerciseById(id: Long): ExerciseEntity?

    @Query("SELECT * FROM exercises WHERE id IN (:ids)")
    suspend fun getExercisesByIds(ids: List<Long>): List<ExerciseEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(exercises: List<ExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(exercise: ExerciseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(exercises: List<ExerciseEntity>)

    @Update
    suspend fun updateExercise(exercise: ExerciseEntity)

    /** Returns the number of changed rows: 0 if the exercise does not exist. */
    @Query("UPDATE exercises SET loadDistribution = :enabled WHERE id = :id")
    suspend fun setLoadDistribution(id: Long, enabled: Boolean): Int

    /** Switches the load distribution off for every exercise, as after a fresh install. */
    @Query("UPDATE exercises SET loadDistribution = 0 WHERE loadDistribution = 1")
    suspend fun clearAllLoadDistribution()

    @Query("UPDATE exercises SET isArchived = 1 WHERE id = :id AND isCustom = 1")
    suspend fun archiveCustomExercise(id: Long)

    @Query("UPDATE exercises SET isArchived = 0 WHERE id = :id")
    suspend fun reactivateExercise(id: Long)

    @Query("DELETE FROM exercises WHERE id = :id AND isCustom = 1")
    suspend fun deleteCustomExercise(id: Long)

    /**
     * Whether plans, workouts, records or suggestions use [exerciseId], also as an alternative of
     * a plan exercise or a started workout, or as the replacement of a slot. The alternatives are
     * a JSON list; the comparison with commas around every id keeps 7 from matching 17 or 70.
     */
    @Query(
        """
        SELECT CASE WHEN EXISTS(SELECT 1 FROM plan_exercises WHERE exerciseId = :exerciseId)
            OR EXISTS(SELECT 1 FROM workout_sets WHERE exerciseId = :exerciseId)
            OR EXISTS(SELECT 1 FROM personal_records WHERE exerciseId = :exerciseId)
            OR EXISTS(SELECT 1 FROM workout_plan_targets WHERE exerciseId = :exerciseId)
            OR EXISTS(SELECT 1 FROM progression_suggestions WHERE exerciseId = :exerciseId)
            OR EXISTS(SELECT 1 FROM workout_plan_targets WHERE replacementExerciseId = :exerciseId)
            OR EXISTS(
                SELECT 1 FROM plan_exercises
                WHERE ',' || REPLACE(REPLACE(REPLACE(alternativeExerciseIdsJson, ' ', ''), '[', ''), ']', '') || ','
                    LIKE '%,' || :exerciseId || ',%'
            )
            OR EXISTS(
                SELECT 1 FROM workout_plan_targets
                WHERE ',' || REPLACE(REPLACE(REPLACE(alternativeExerciseIdsJson, ' ', ''), '[', ''), ']', '') || ','
                    LIKE '%,' || :exerciseId || ',%'
            )
        THEN 1 ELSE 0 END
        """
    )
    suspend fun isExerciseReferenced(exerciseId: Long): Boolean

    /**
     * The set targets of plans and started workouts that take their weight from the training max
     * of another exercise. [isExerciseReferenced] does not see these references, because the
     * exercise id is inside the JSON.
     */
    @Query(
        """
        SELECT setTargetsJson FROM plan_exercises WHERE setTargetsJson LIKE '%percentOfExerciseId%'
        UNION ALL
        SELECT setTargetsJson FROM workout_plan_targets WHERE setTargetsJson LIKE '%percentOfExerciseId%'
        """
    )
    suspend fun getSetTargetsWithExerciseReference(): List<String>

    @Query(
        """
        SELECT name FROM exercises
        WHERE isArchived = 0
          AND (:excludeId IS NULL OR id != :excludeId)
        ORDER BY name ASC
        """
    )
    suspend fun getActiveExerciseNames(excludeId: Long?): List<String>

    @Query("DELETE FROM exercises WHERE isCustom = 1")
    suspend fun deleteAllCustomExercises()

    @Query("DELETE FROM exercises")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun getCount(): Int
}
