package com.thrym.app.data.repository

import com.thrym.app.domain.model.AppPreferences
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.shared.gamification.GamificationEngine
import com.thrym.shared.gamification.XpSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class GamificationRepositoryImplTest {

    private val monday = LocalDateTime.of(2026, 1, 5, 10, 0)
    private val workoutRepository: WorkoutRepository = mockk {
        coEvery { getAllCompletedSessionsList() } returns listOf(
            WorkoutSession(id = 1L, startTime = monday, endTime = monday.plusHours(1)),
            WorkoutSession(id = 2L, startTime = monday.plusDays(1), endTime = monday.plusDays(1).plusHours(1))
        )
    }
    private val statisticsRepository: StatisticsRepository = mockk {
        coEvery { getWorkSetsCompletedBetween(0L, Long.MAX_VALUE) } returns listOf(
            WorkoutSet(id = 1L, sessionId = 1L, exerciseId = 5L, setNumber = 1, reps = 5, weightKg = 50.0, completedAt = monday),
            WorkoutSet(
                id = 2L, sessionId = 2L, exerciseId = 5L, setNumber = 1, reps = 5, weightKg = 80.0,
                completedAt = monday.plusDays(1), excludedFromExerciseHistory = true
            )
        )
    }
    private val exerciseRepository: ExerciseRepository = mockk {
        coEvery { getExercisesByIds(any()) } returns listOf(
            Exercise(id = 5L, name = "Beinpresse", primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.MASCHINE)
        )
    }
    private val progressionRepository: ProgressionRepository = mockk {
        coEvery { getAcceptedIncreaseSessionIds() } returns emptyList()
    }
    private val appPreferencesRepository: AppPreferencesRepository = mockk {
        every { preferences } returns flowOf(AppPreferences())
    }
    private val repository = GamificationRepositoryImpl(
        workoutRepository,
        statisticsRepository,
        exerciseRepository,
        progressionRepository,
        appPreferencesRepository
    )

    @Test
    fun `evaluate gibt ausgeschlossenen Saetzen Trainings-XP aber keine Rekord-XP`() = runTest {
        assertEquals(listOf(XpSource.TRAINING), repository.evaluate().session(2L)!!.entries.map { it.source })
    }

    @Test
    fun `celebrate vergleicht mit dem uebergebenen Stand und setzt die gefeierte Summe nie zurueck`() = runTest {
        coEvery { appPreferencesRepository.readCelebratedXp() } returns 5_000L
        coEvery { appPreferencesRepository.writeCelebratedXp(any()) } returns Unit
        val again = repository.celebrate(2L, celebratedXp = 0L)!!
        assertEquals(GamificationEngine.celebration(repository.evaluate(), 2L, 0L), again)
        coVerify(exactly = 1) { appPreferencesRepository.writeCelebratedXp(5_000L) }
    }
}
