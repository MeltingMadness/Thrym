package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.StatisticsRepositoryImpl
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sets with `excludedFromExerciseHistory` (a replacement the user kept separate) stay out of
 * every exercise-specific query, while workout-wide queries keep them.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutSetDaoHistoryExclusionTest {

    private lateinit var database: ThrymDatabase
    private lateinit var setDao: WorkoutSetDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        setDao = database.workoutSetDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun mostRecentQueriesSkipSessionsExcludedFromHistory() = runBlocking {
        val b = seedHistoryOfB()

        assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForExercises(205L, listOf(b)).map { it.weightKg })
        assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForPlanExercises(205L, listOf(b), 3L).map { it.weightKg })
        assertEquals(listOf(70.0), setDao.getMostRecentCompletedSetsForNormalPlanExercises(205L, listOf(b), 3L).map { it.weightKg })
        assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForMetaPlanExercises(205L, listOf(b), 3L, 8L).map { it.weightKg })
    }

    @Test
    fun mixedSessionReturnsOnlyCountedSets() = runBlocking {
        val b = seedHistoryOfB()
        insertSet(204L, b, weightKg = 60.0, completedAt = 4_600L, setNumber = 2)

        assertEquals(listOf(60.0), setDao.getMostRecentCompletedSetsForExercises(205L, listOf(b)).map { it.weightKg })
    }

    @Test
    fun exerciseQueriesIgnoreExcludedSets() = runBlocking {
        val b = seedHistoryOfB()
        val c = exercise("Rudern", "LANGHANTEL")
        insertSession(206L, startTime = 6_000L, planId = null, metaPlanId = null)
        insertSet(206L, c, weightKg = 50.0, completedAt = 6_500L, excluded = true)

        assertEquals(listOf(100.0, 75.0, 70.0), setDao.getSetsForExerciseList(b).map { it.weightKg })
        assertEquals(listOf(75.0, 70.0), setDao.getCompletedSetsForExerciseList(b, 10_000L).map { it.weightKg })
        assertEquals(listOf(100.0, 75.0, 70.0), setDao.getSetsForExercise(b).first().map { it.weightKg })
        assertEquals(100.0, setDao.getMaxWeightForExercise(b)!!, 0.0)
        val summary = setDao.observeExerciseTrainingSummaries().first().single { it.exerciseId == b }
        assertEquals(2, summary.sessionCount)

        assertTrue(setDao.observeExerciseTrainingSummaries().first().none { it.exerciseId == c })
        assertNull(setDao.getMaxRepsForExercise(c))
        assertNull(setDao.getMaxWeightForExercise(c))
    }

    @Test
    fun cardioOfOneExerciseIgnoresExcludedSetsButWeeklyMinutesKeepThem() = runBlocking {
        val run = exercise("Laufen", "CARDIO")
        insertSession(301L, startTime = 1_000L, planId = null, metaPlanId = null)
        val counted = insertSet(301L, run, weightKg = 0.0, completedAt = 1_500L, cardio = CardioBlock(durationSeconds = 600))
        val excluded = insertSet(
            301L, run, weightKg = 0.0, completedAt = 1_600L, excluded = true, setNumber = 2,
            cardio = CardioBlock(durationSeconds = 600)
        )
        val stats = StatisticsRepositoryImpl(database.personalRecordDao(), database.workoutSetDao())

        assertEquals(listOf(counted), stats.getCardioSets(10_000L, run).map { it.setId })
        val all = stats.getCardioSets(10_000L)
        assertEquals(setOf(counted, excluded), all.map { it.setId }.toSet())
        assertEquals(
            mapOf(counted to true, excluded to false),
            all.associate { it.setId to it.countsForExerciseHistory }
        )
    }

    @Test
    fun workoutLevelQueriesKeepExcludedSets() = runBlocking {
        val b = seedHistoryOfB()

        assertEquals(450.0, setDao.getTotalVolumeForSession(202L)!!, 0.0)
        assertEquals(listOf(90.0), setDao.getSetsForSessionList(202L).map { it.weightKg })
        assertTrue(90.0 in setDao.getWorkSetsCompletedBetween(0L, 10_000L).map { it.weightKg })
        assertEquals(listOf(b), setDao.getExerciseIdsForSession(204L))
    }

    /**
     * | Session | start | plan | meta | set of B |
     * | 201 | 1 000 | 3 | null | 70 kg, counts |
     * | 202 | 2 000 | 3 | null | 90 kg, excluded |
     * | 203 | 3 000 | 3 | 8 | 75 kg, counts |
     * | 204 | 4 000 | 3 | 8 | 95 kg, excluded |
     * | 205 | 5 000 | 3 | 8 | running, 100 kg, counts |
     */
    private suspend fun seedHistoryOfB(): Long {
        val b = exercise("Kniebeuge", "LANGHANTEL")
        insertSession(201L, startTime = 1_000L, planId = 3L, metaPlanId = null)
        insertSession(202L, startTime = 2_000L, planId = 3L, metaPlanId = null)
        insertSession(203L, startTime = 3_000L, planId = 3L, metaPlanId = 8L)
        insertSession(204L, startTime = 4_000L, planId = 3L, metaPlanId = 8L)
        insertSession(205L, startTime = 5_000L, planId = 3L, metaPlanId = 8L, ended = false)
        insertSet(201L, b, weightKg = 70.0, completedAt = 1_500L)
        insertSet(202L, b, weightKg = 90.0, completedAt = 2_500L, excluded = true)
        insertSet(203L, b, weightKg = 75.0, completedAt = 3_500L)
        insertSet(204L, b, weightKg = 95.0, completedAt = 4_500L, excluded = true)
        insertSet(205L, b, weightKg = 100.0, completedAt = 5_500L)
        return b
    }

    private suspend fun exercise(name: String, category: String): Long = database.exerciseDao().insert(
        ExerciseEntity(name = name, primaryMuscleGroup = "BEINE", secondaryMuscleGroups = "", category = category, isCustom = true)
    )

    private suspend fun insertSession(id: Long, startTime: Long, planId: Long?, metaPlanId: Long?, ended: Boolean = true) {
        database.workoutSessionDao().insert(
            WorkoutSessionEntity(
                id = id,
                startTime = startTime,
                endTime = if (ended) startTime + 900L else null,
                name = "Session $id",
                planId = planId,
                metaPlanId = metaPlanId
            )
        )
    }

    private suspend fun insertSet(
        sessionId: Long,
        exerciseId: Long,
        weightKg: Double,
        completedAt: Long,
        excluded: Boolean = false,
        setNumber: Int = 1,
        cardio: CardioBlock? = null
    ): Long {
        val row = WorkoutSetEntity(
            sessionId = sessionId,
            exerciseId = exerciseId,
            setNumber = setNumber,
            reps = if (cardio == null) 5 else 0,
            weightKg = weightKg,
            setType = "NORMAL",
            completedAt = completedAt,
            excludedFromExerciseHistory = excluded
        )
        return setDao.insert(if (cardio == null) row else row.withCardio(cardio))
    }
}
