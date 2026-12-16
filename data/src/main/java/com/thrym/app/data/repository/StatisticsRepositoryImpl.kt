package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.PersonalRecordDao
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.EpochConverter
import com.thrym.app.domain.model.ExerciseTrainingSummary
import com.thrym.app.data.local.entity.PersonalRecordEntity
import com.thrym.app.domain.model.PersonalRecord
import com.thrym.app.domain.model.RecordType
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.shared.cardio.CardioSetRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime

class StatisticsRepositoryImpl(
    private val personalRecordDao: PersonalRecordDao,
    private val workoutSetDao: WorkoutSetDao
) : StatisticsRepository {

    override suspend fun checkAndUpdateRecord(exerciseId: Long, type: RecordType, value: Double): Boolean {
        val existing = personalRecordDao.getRecord(exerciseId, type.name)
        if (existing == null || value > existing.value) {
            val now = LocalDateTime.now()
            val entity = PersonalRecordEntity(
                id = existing?.id ?: 0,
                exerciseId = exerciseId,
                type = type.name,
                value = value,
                achievedAt = EpochConverter.toLong(now)
            )
            personalRecordDao.insert(entity)
            return true
        }
        return false
    }

    override fun getRecordsForExercise(exerciseId: Long): Flow<List<PersonalRecord>> =
        personalRecordDao.getRecordsForExercise(exerciseId).map { list -> list.map { it.toDomain() } }

    override suspend fun getRecordsForExercisesList(exerciseIds: List<Long>): List<PersonalRecord> {
        if (exerciseIds.isEmpty()) return emptyList()
        return personalRecordDao.getRecordsForExercisesList(exerciseIds).map { it.toDomain() }
    }

    override fun getRecentRecords(limit: Int): Flow<List<PersonalRecord>> =
        personalRecordDao.getRecentRecords(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getRecentRecordsList(limit: Int): List<PersonalRecord> =
        personalRecordDao.getRecentRecordsList(limit).map { it.toDomain() }

    override fun getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSet>> =
        workoutSetDao.getSetsForExercise(exerciseId).map { list -> list.map { it.toDomain() } }

    override fun observeExerciseTrainingSummaries(): Flow<List<ExerciseTrainingSummary>> =
        workoutSetDao.observeExerciseTrainingSummaries().map { rows ->
            rows.map { row ->
                ExerciseTrainingSummary(
                    exerciseId = row.exerciseId,
                    sessionCount = row.sessionCount,
                    lastCompletedAt = EpochConverter.toLocalDateTime(row.lastCompletedAt)
                )
            }
        }

    override suspend fun getSetsForExerciseList(exerciseId: Long): List<WorkoutSet> =
        workoutSetDao.getSetsForExerciseList(exerciseId).map { it.toDomain() }

    override suspend fun getCompletedSetsForExerciseList(
        exerciseId: Long,
        nowEpochMillis: Long
    ): List<WorkoutSet> =
        workoutSetDao.getCompletedSetsForExerciseList(exerciseId, nowEpochMillis)
            .map { it.toDomain() }

    override suspend fun getMaxWeightForExercise(exerciseId: Long): Double? =
        workoutSetDao.getMaxWeightForExercise(exerciseId)

    override suspend fun getMaxRepsForExercise(exerciseId: Long): Int? =
        workoutSetDao.getMaxRepsForExercise(exerciseId)

    override suspend fun getWorkSetsCompletedSince(sinceEpochMillis: Long): List<WorkoutSet> =
        workoutSetDao.getWorkSetsCompletedSince(sinceEpochMillis).map { it.toDomain() }

    override suspend fun getWorkSetsCompletedBetween(
        sinceEpochMillis: Long,
        untilEpochMillis: Long
    ): List<WorkoutSet> = workoutSetDao
        .getWorkSetsCompletedBetween(sinceEpochMillis, untilEpochMillis)
        .map { it.toDomain() }

    override suspend fun getCardioSets(nowEpochMillis: Long, exerciseId: Long?): List<CardioSetRecord> =
        workoutSetDao.getCompletedCardioSets(exerciseId, nowEpochMillis).mapNotNull { row ->
            row.cardio?.let { block ->
                CardioSetRecord(
                    setId = row.id,
                    sessionId = row.sessionId,
                    exerciseId = row.exerciseId,
                    completedAt = row.completedAt,
                    epochDay = EpochConverter.toLocalDateTime(row.completedAt).toLocalDate().toEpochDay(),
                    block = block,
                    countsForExerciseHistory = !row.excludedFromExerciseHistory
                )
            }
        }
}
