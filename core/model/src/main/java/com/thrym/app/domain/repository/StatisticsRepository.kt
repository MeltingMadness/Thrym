package com.thrym.app.domain.repository

import com.thrym.app.domain.model.PersonalRecord
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.WorkoutSet
import kotlinx.coroutines.flow.Flow

interface StatisticsRepository {
    suspend fun checkAndUpdateRecord(exerciseId: Long, type: RecordType, value: Double): Boolean
    fun getRecordsForExercise(exerciseId: Long): Flow<List<PersonalRecord>>
    suspend fun getRecordsForExercisesList(exerciseIds: List<Long>): List<PersonalRecord>
    fun getRecentRecords(limit: Int = 5): Flow<List<PersonalRecord>>
    suspend fun getRecentRecordsList(limit: Int = 5): List<PersonalRecord>
    /** Like [getSetsForExerciseList], as a flow. */
    fun getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSet>>

    /** Per-exercise session count and last training time, from completed sessions only. */
    fun observeExerciseTrainingSummaries(): Flow<List<com.thrym.app.domain.model.ExerciseTrainingSummary>>
    /** The exercise's sets including the running session, only sets that count toward its history. */
    suspend fun getSetsForExerciseList(exerciseId: Long): List<WorkoutSet>
    /**
     * Historical exercise statistics: completed sessions and timestamps up to [nowEpochMillis],
     * only sets that count toward the exercise's history.
     */
    suspend fun getCompletedSetsForExerciseList(exerciseId: Long, nowEpochMillis: Long): List<WorkoutSet>
    suspend fun getMaxWeightForExercise(exerciseId: Long): Double?
    suspend fun getMaxRepsForExercise(exerciseId: Long): Int?
    suspend fun getWorkSetsCompletedSince(sinceEpochMillis: Long): List<WorkoutSet>
    /** Analytics-only work sets bounded by both set completion and session start. */
    suspend fun getWorkSetsCompletedBetween(sinceEpochMillis: Long, untilEpochMillis: Long): List<WorkoutSet> =
        getWorkSetsCompletedSince(sinceEpochMillis)

    /**
     * Cardio blocks of finished workouts up to [nowEpochMillis], of one exercise or of all.
     * Of one exercise only blocks that count toward its history; of all every block, with
     * `countsForExerciseHistory` set, so the weekly minutes keep the excluded ones.
     * [com.thrym.shared.cardio.CardioFigures] makes the exercise page and the weekly minutes of them.
     */
    suspend fun getCardioSets(
        nowEpochMillis: Long,
        exerciseId: Long? = null
    ): List<com.thrym.shared.cardio.CardioSetRecord> = emptyList()
}
