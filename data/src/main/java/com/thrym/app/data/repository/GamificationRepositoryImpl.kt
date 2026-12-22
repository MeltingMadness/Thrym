package com.thrym.app.data.repository

import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.GamificationRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.shared.gamification.GamificationEngine
import com.thrym.shared.gamification.GamificationInput
import com.thrym.shared.gamification.GamificationState
import com.thrym.shared.gamification.SessionCelebration
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.model.WeekStart
import com.thrym.shared.recognition.MilestoneSession
import com.thrym.shared.workout.RecordSetInput
import com.thrym.shared.workout.SetLoad
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class GamificationRepositoryImpl(
    private val workoutRepository: WorkoutRepository,
    private val statisticsRepository: StatisticsRepository,
    private val exerciseRepository: ExerciseRepository,
    private val progressionRepository: ProgressionRepository,
    private val appPreferencesRepository: AppPreferencesRepository
) : GamificationRepository {

    override suspend fun evaluate(): GamificationState {
        val sessions = workoutRepository.getAllCompletedSessionsList()
        val sets = statisticsRepository.getWorkSetsCompletedBetween(0L, Long.MAX_VALUE)
        val exercises = exerciseRepository.getExercisesByIds(sets.map { it.exerciseId }.distinct())
        val increases = progressionRepository.getAcceptedIncreaseSessionIds()
        val preferences = appPreferencesRepository.preferences.first()
        val zone = ZoneId.systemDefault()
        // Sets outside their exercise's history still make the workout count, never a record or mark.
        val (excluded, counted) = sets.partition { it.excludedFromExerciseHistory }
        return withContext(Dispatchers.Default) {
            GamificationEngine.evaluate(
                GamificationInput(
                    sessions = sessions.map { session ->
                        MilestoneSession(
                            id = session.id,
                            epochDay = session.startTime.toLocalDate().toEpochDay(),
                            // Only the order matters, so a fixed offset is enough.
                            orderKey = session.startTime.toInstant(ZoneOffset.UTC).toEpochMilli(),
                            isDeload = session.isDeload
                        )
                    },
                    sets = counted.map { it.toRecordInput(zone) },
                    historyExcludedSets = excluded.map { it.toRecordInput(zone) },
                    categoryByExercise = exercises.associate { it.id to it.category.name },
                    addedLoadExerciseIds = exercises.filter { SetLoad.isRelativeToBody(it.category.name) }.mapTo(HashSet()) { it.id },
                    acceptedIncreaseSessionIds = increases,
                    weekStart = WeekStart.valueOf(preferences.weekStart.name),
                    goalHistory = preferences.weeklyGoalHistory,
                    unitSystem = UnitSystem.valueOf(preferences.unitSystem.name),
                    cardioSessionIds = sets.filter { it.cardio != null }.mapTo(HashSet()) { it.sessionId }
                )
            )
        }
    }

    private fun WorkoutSet.toRecordInput(zone: ZoneId) = RecordSetInput(
        id = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        weightKg = weightKg,
        reps = reps,
        setType = setType.name,
        completedAtEpochMillis = completedAt.atZone(zone).toInstant().toEpochMilli(),
        sessionFinished = true
    )

    override suspend fun celebrate(sessionId: Long, celebratedXp: Long?): SessionCelebration? {
        val celebration = GamificationEngine.celebration(evaluate(), sessionId, celebratedXp) ?: return null
        val celebratedNow = appPreferencesRepository.readCelebratedXp() ?: 0L
        appPreferencesRepository.writeCelebratedXp(maxOf(celebratedNow, celebration.after.totalXp))
        return celebration
    }
}
