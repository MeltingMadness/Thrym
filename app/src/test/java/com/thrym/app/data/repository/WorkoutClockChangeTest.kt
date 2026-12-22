package com.thrym.app.data.repository

import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ProgressionDao
import com.thrym.app.data.local.dao.WorkoutSessionDao
import com.thrym.app.data.local.dao.WorkoutSetDao
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.domain.model.WorkoutSet
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** In the night of 25 October 2026 the hour from 02:00 to 03:00 happens twice in Berlin. */
class WorkoutClockChangeTest {
    private val savedZone = TimeZone.getDefault()

    private val sessionDao: WorkoutSessionDao = mockk()
    private val setDao: WorkoutSetDao = mockk(relaxed = true)
    private val progressionDao: ProgressionDao = mockk(relaxed = true)
    private val session = slot<WorkoutSessionEntity>()
    private val set = slot<WorkoutSetEntity>()
    private var now = Instant.EPOCH

    private val repository = WorkoutRepositoryImpl(
        sessionDao, setDao, mockk(relaxed = true), mockk(relaxed = true), progressionDao,
        object : TransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
        },
        nowEpochMillis = { now.toEpochMilli() }
    )

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        coEvery { sessionDao.getActiveSession() } returns null
        coEvery { sessionDao.insert(capture(session)) } returns 1L
        coEvery { sessionDao.update(capture(session)) } returns Unit
        coEvery { sessionDao.getSessionById(1L) } answers { session.captured.copy(id = 1L) }
        coEvery { setDao.insert(capture(set)) } returns 5L
        coEvery { setDao.update(capture(set)) } returns Unit
        coEvery { setDao.getSetById(5L) } answers { set.captured.copy(id = 5L) }
    }

    @After
    fun tearDown() = TimeZone.setDefault(savedZone)

    private suspend fun logSet() = repository.addSet(
        WorkoutSet(
            sessionId = 1L, exerciseId = 9L, setNumber = 1, reps = 8, weightKg = 60.0,
            completedAt = LocalDateTime.ofInstant(now, ZoneId.systemDefault())
        )
    )

    @Test
    fun `a workout across the change keeps its real length and its set in between`() = runTest {
        now = Instant.parse("2026-10-25T00:50:00Z") // 02:50 summer time
        repository.startWorkout("Nacht")
        now = Instant.parse("2026-10-25T01:10:00Z") // 02:10 winter time
        logSet()
        now = Instant.parse("2026-10-25T01:20:00Z")
        repository.finishWorkout(1L)

        assertEquals(Instant.parse("2026-10-25T00:50:00Z").toEpochMilli(), session.captured.startTime)
        assertEquals(Instant.parse("2026-10-25T01:20:00Z").toEpochMilli(), session.captured.endTime)
        assertEquals(1_800L, session.captured.durationSeconds)
        assertEquals(Instant.parse("2026-10-25T01:10:00Z").toEpochMilli(), set.captured.completedAt)
    }

    @Test
    fun `a set of the first pass keeps its time`() = runTest {
        now = Instant.parse("2026-10-25T00:10:00Z")
        repository.startWorkout("Nacht")
        logSet()

        assertEquals(Instant.parse("2026-10-25T00:10:00Z").toEpochMilli(), set.captured.completedAt)
    }

    @Test
    fun `a set of the second pass can be edited`() = runTest {
        now = Instant.parse("2026-10-25T01:05:00Z")
        repository.startWorkout("Nacht")
        logSet()
        val stored = set.captured.copy(id = 5L)

        repository.updateSet(stored.toDomain().copy(reps = 9))
        assertEquals(stored.copy(reps = 9), set.captured)

        repository.finishWorkout(1L)
        repository.updateCompletedSet(stored.toDomain().copy(reps = 10))
        assertEquals(stored.copy(reps = 10), set.captured)
    }

    @Test
    fun `a clock set back during the workout ends it at its start`() = runTest {
        now = Instant.parse("2026-07-01T10:00:00Z")
        repository.startWorkout("Uhr")
        now = Instant.parse("2026-07-01T09:00:00Z")
        repository.finishWorkout(1L)

        assertEquals(session.captured.startTime, session.captured.endTime)
        assertEquals(0L, session.captured.durationSeconds)
    }
}
