package com.thrym.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.thrym.app.data.local.entity.WorkoutSetEntity
import kotlinx.coroutines.flow.Flow

/** Aggregated per-exercise training counts for the exercise list. */
data class ExerciseTrainingSummaryRow(
    val exerciseId: Long,
    val sessionCount: Int,
    val lastCompletedAt: Long
)

@Dao
interface WorkoutSetDao {

    @Query("""
        SELECT ws.exerciseId AS exerciseId,
               COUNT(DISTINCT ws.sessionId) AS sessionCount,
               MAX(ws.completedAt) AS lastCompletedAt
        FROM workout_sets ws
        INNER JOIN workout_sessions s ON ws.sessionId = s.id
        WHERE s.endTime IS NOT NULL AND ws.setType != 'WARMUP'
          AND ws.excludedFromExerciseHistory = 0
          AND (ws.reps > 0 OR ws.durationSeconds IS NOT NULL OR ws.distanceMeters IS NOT NULL OR ws.intervalRounds IS NOT NULL)
        GROUP BY ws.exerciseId
    """)
    fun observeExerciseTrainingSummaries(): Flow<List<ExerciseTrainingSummaryRow>>

    @Insert
    suspend fun insert(set: WorkoutSetEntity): Long

    @Query("SELECT MAX(id) FROM workout_sets")
    suspend fun getHighestSetId(): Long?

    @Update
    suspend fun update(set: WorkoutSetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(sets: List<WorkoutSetEntity>)

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY completedAt ASC")
    fun getSetsForSession(sessionId: Long): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY completedAt ASC")
    suspend fun getSetsForSessionList(sessionId: Long): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets WHERE sessionId IN (:sessionIds)")
    suspend fun getSetsForSessions(sessionIds: List<Long>): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets WHERE id IN (:ids) ORDER BY setNumber, completedAt, id")
    suspend fun getSetsByIds(ids: List<Long>): List<WorkoutSetEntity>

    /** The exercise's history including the running session, without sets that do not count toward it. */
    @Query("SELECT * FROM workout_sets WHERE exerciseId = :exerciseId AND excludedFromExerciseHistory = 0 ORDER BY completedAt DESC")
    fun getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSetEntity>>

    /**
     * The exercise's history including the running session, but only sets that count toward it
     * (`excludedFromExerciseHistory = 0`).
     */
    @Query("SELECT * FROM workout_sets WHERE exerciseId = :exerciseId AND excludedFromExerciseHistory = 0 ORDER BY completedAt DESC")
    suspend fun getSetsForExerciseList(exerciseId: Long): List<WorkoutSetEntity>

    /** A join instead of a list of ids: before Android 12, SQLite binds at most 999 values. */
    @Query(
        """
        SELECT DISTINCT ws.sessionId FROM workout_sets ws
        JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId = :exerciseId AND s.endTime IS NOT NULL
        """
    )
    suspend fun getCompletedSessionIdsForExercise(exerciseId: Long): List<Long>

    /**
     * Returns only sets that are valid for historical exercise statistics: finished sessions,
     * and only sets that count toward the exercise's history.
     *
     * Keep this separate from [getSetsForExerciseList]: the latter is also used
     * while a workout is active and must continue to expose the current session.
     * The upper timestamp bound mirrors the shared analytics projection and
     * prevents future-dated imported rows from changing the chart.
     */
    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId = :exerciseId
          AND ws.excludedFromExerciseHistory = 0
          AND s.endTime IS NOT NULL
          AND s.startTime <= :nowEpochMillis
          AND ws.completedAt <= :nowEpochMillis
        ORDER BY ws.completedAt DESC, ws.id DESC
        """
    )
    suspend fun getCompletedSetsForExerciseList(
        exerciseId: Long,
        nowEpochMillis: Long
    ): List<WorkoutSetEntity>

    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId IN (:exerciseIds)
          AND ws.excludedFromExerciseHistory = 0
          AND ws.sessionId != :currentSessionId
          AND s.endTime IS NOT NULL
          AND ws.sessionId = (
              SELECT ws2.sessionId
              FROM workout_sets ws2
              INNER JOIN workout_sessions s2 ON s2.id = ws2.sessionId
              WHERE ws2.exerciseId = ws.exerciseId
                AND ws2.excludedFromExerciseHistory = 0
                AND ws2.sessionId != :currentSessionId
                AND s2.endTime IS NOT NULL
              ORDER BY s2.startTime DESC, ws2.sessionId DESC
              LIMIT 1
          )
        ORDER BY ws.exerciseId ASC, ws.setNumber ASC
    """
    )
    suspend fun getMostRecentCompletedSetsForExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>
    ): List<WorkoutSetEntity>

    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId IN (:exerciseIds)
          AND ws.excludedFromExerciseHistory = 0
          AND ws.sessionId != :currentSessionId
          AND s.endTime IS NOT NULL
          AND s.planId = :planId
          AND ws.sessionId = (
              SELECT ws2.sessionId
              FROM workout_sets ws2
              INNER JOIN workout_sessions s2 ON s2.id = ws2.sessionId
              WHERE ws2.exerciseId = ws.exerciseId
                AND ws2.excludedFromExerciseHistory = 0
                AND ws2.sessionId != :currentSessionId
                AND s2.endTime IS NOT NULL
                AND s2.planId = :planId
              ORDER BY s2.startTime DESC, ws2.sessionId DESC
              LIMIT 1
          )
        ORDER BY ws.exerciseId ASC, ws.setNumber ASC
    """
    )
    suspend fun getMostRecentCompletedSetsForPlanExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>,
        planId: Long
    ): List<WorkoutSetEntity>

    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId IN (:exerciseIds)
          AND ws.excludedFromExerciseHistory = 0
          AND ws.sessionId != :currentSessionId
          AND s.endTime IS NOT NULL
          AND s.planId = :planId AND s.metaPlanId IS NULL
          AND ws.sessionId = (
              SELECT ws2.sessionId
              FROM workout_sets ws2
              INNER JOIN workout_sessions s2 ON s2.id = ws2.sessionId
              WHERE ws2.exerciseId = ws.exerciseId
                AND ws2.excludedFromExerciseHistory = 0
                AND ws2.sessionId != :currentSessionId
                AND s2.endTime IS NOT NULL
                AND s2.planId = :planId AND s2.metaPlanId IS NULL
              ORDER BY s2.startTime DESC, ws2.sessionId DESC
              LIMIT 1
          )
        ORDER BY ws.exerciseId ASC, ws.setNumber ASC
    """
    )
    suspend fun getMostRecentCompletedSetsForNormalPlanExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>,
        planId: Long
    ): List<WorkoutSetEntity>

    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON s.id = ws.sessionId
        WHERE ws.exerciseId IN (:exerciseIds)
          AND ws.excludedFromExerciseHistory = 0
          AND ws.sessionId != :currentSessionId
          AND s.endTime IS NOT NULL
          AND s.planId = :planId AND s.metaPlanId = :metaPlanId
          AND ws.sessionId = (
              SELECT ws2.sessionId
              FROM workout_sets ws2
              INNER JOIN workout_sessions s2 ON s2.id = ws2.sessionId
              WHERE ws2.exerciseId = ws.exerciseId
                AND ws2.excludedFromExerciseHistory = 0
                AND ws2.sessionId != :currentSessionId
                AND s2.endTime IS NOT NULL
                AND s2.planId = :planId AND s2.metaPlanId = :metaPlanId
              ORDER BY s2.startTime DESC, ws2.sessionId DESC
              LIMIT 1
          )
        ORDER BY ws.exerciseId ASC, ws.setNumber ASC
    """
    )
    suspend fun getMostRecentCompletedSetsForMetaPlanExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>,
        planId: Long,
        metaPlanId: Long
    ): List<WorkoutSetEntity>

    /** The sets of [ProgressionDao.getTrainingMaxTargets]. */
    @Query(
        """
        SELECT w.* FROM workout_sets w
        JOIN workout_plan_targets t ON t.id = w.planTargetSnapshotId
        WHERE t.progressionScheme IN ('TM_CYCLE', 'TM_AMRAP')
        ORDER BY w.id
        """
    )
    suspend fun getSetsOfTrainingMaxTargets(): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets ORDER BY id ASC")
    suspend fun getAllSetsList(): List<WorkoutSetEntity>

    @Query("DELETE FROM workout_sets WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("SELECT * FROM workout_sets WHERE id = :id LIMIT 1")
    suspend fun getSetById(id: Long): WorkoutSetEntity?

    @Query("SELECT exerciseId FROM workout_sets WHERE id = :id")
    suspend fun getExerciseIdForSet(id: Long): Long?

    @Query("DELETE FROM workout_sets")
    suspend fun deleteAll()

    @Query("SELECT DISTINCT exerciseId FROM workout_sets WHERE sessionId = :sessionId")
    suspend fun getExerciseIdsForSession(sessionId: Long): List<Long>

    @Query("SELECT COUNT(*) FROM workout_sets WHERE sessionId = :sessionId")
    suspend fun getSetCountForSession(sessionId: Long): Int

    /** Assistance (a negative weight) adds no volume, see `SetLoad.volumeKg`. */
    @Query("SELECT SUM(MAX(weightKg, 0) * reps) FROM workout_sets WHERE sessionId = :sessionId AND setType != 'WARMUP'")
    suspend fun getTotalVolumeForSession(sessionId: Long): Double?

    /** A cardio set has no weight, only strength sets count here. */
    @Query("""
        SELECT MAX(weightKg) FROM workout_sets
        WHERE exerciseId = :exerciseId AND setType != 'WARMUP' AND excludedFromExerciseHistory = 0
          AND durationSeconds IS NULL AND distanceMeters IS NULL AND intervalRounds IS NULL
    """)
    suspend fun getMaxWeightForExercise(exerciseId: Long): Double?

    @Query("SELECT MAX(reps) FROM workout_sets WHERE exerciseId = :exerciseId AND setType != 'WARMUP' AND reps > 0 AND excludedFromExerciseHistory = 0")
    suspend fun getMaxRepsForExercise(exerciseId: Long): Int?

    /**
     * Cardio sets of finished workouts, oldest first; [exerciseId] null means every exercise.
     * For one exercise only sets that count toward its history; for every exercise (weekly
     * minutes) all sets, also those excluded from their exercise's history.
     */
    @Query("""
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON ws.sessionId = s.id
        WHERE (ws.durationSeconds IS NOT NULL OR ws.distanceMeters IS NOT NULL OR ws.intervalRounds IS NOT NULL)
          AND (:exerciseId IS NULL OR ws.exerciseId = :exerciseId)
          AND (:exerciseId IS NULL OR ws.excludedFromExerciseHistory = 0)
          AND ws.completedAt <= :untilEpochMillis
          AND s.startTime <= :untilEpochMillis
          AND s.endTime IS NOT NULL
        ORDER BY ws.completedAt ASC, ws.id ASC
    """)
    suspend fun getCompletedCardioSets(exerciseId: Long?, untilEpochMillis: Long): List<WorkoutSetEntity>

    @Query("""
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON ws.sessionId = s.id
        WHERE ws.completedAt >= :sinceEpochMillis AND s.endTime IS NOT NULL AND ws.setType != 'WARMUP'
        ORDER BY s.startTime ASC
    """)
    suspend fun getWorkSetsCompletedSince(sinceEpochMillis: Long): List<WorkoutSetEntity>

    @Query("""
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON ws.sessionId = s.id
        WHERE ws.completedAt >= :sinceEpochMillis
          AND ws.completedAt <= :untilEpochMillis
          AND s.startTime <= :untilEpochMillis
          AND s.endTime IS NOT NULL
          AND ws.setType != 'WARMUP'
        ORDER BY s.startTime ASC
    """)
    suspend fun getWorkSetsCompletedBetween(
        sinceEpochMillis: Long,
        untilEpochMillis: Long
    ): List<WorkoutSetEntity>

    /**
     * Whether [exerciseId] has a set of a finished workout that counts toward its history, of
     * any set type. Decides whether the workout asks "use the history of X?" after a swap; the
     * iOS store uses the same rule.
     */
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM workout_sets ws JOIN workout_sessions s ON s.id = ws.sessionId
            WHERE ws.exerciseId = :exerciseId AND ws.excludedFromExerciseHistory = 0 AND s.endTime IS NOT NULL
        )
    """)
    suspend fun hasCountedCompletedSets(exerciseId: Long): Boolean
}
