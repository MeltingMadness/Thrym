package com.thrym.app.data.reminder

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.thrym.app.data.reminder.ReminderSchedulerImpl.Companion.toWorkData
import com.thrym.app.domain.model.ReminderConfig
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.util.TimeZone

class TrainingReminderWorkerTest {
    private val savedZone = TimeZone.getDefault()

    @After
    fun tearDown() {
        unmockkAll()
        TimeZone.setDefault(savedZone)
    }

    /** Daily at 19:00, set in Berlin; the phone is in New York when the delay runs out. */
    @Test
    fun `after a flight the reminder waits for the configured local time`() = runTest {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val next = runWorkerAt(LocalDateTime.of(2026, 7, 2, 13, 0))

        verify(exactly = 0) { TrainingReminderNotifier.showReminder(any()) }
        assertEquals(6 * 3_600_000L, next.workSpec.initialDelay)
    }

    @Test
    fun `at the configured time the reminder shows and the next one is planned`() = runTest {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val next = runWorkerAt(LocalDateTime.of(2026, 7, 2, 19, 0))

        verify(exactly = 1) { TrainingReminderNotifier.showReminder(any()) }
        assertEquals(24 * 3_600_000L, next.workSpec.initialDelay)
    }

    private suspend fun runWorkerAt(now: LocalDateTime): OneTimeWorkRequest {
        val config = ReminderConfig(enabled = true, hour = 19, minute = 0, daysOfWeek = DayOfWeek.entries.toSet())
        mockkObject(TrainingReminderNotifier)
        every { TrainingReminderNotifier.ensureChannel(any()) } just Runs
        every { TrainingReminderNotifier.showReminder(any()) } just Runs
        val workManager: WorkManager = mockk()
        val next = slot<OneTimeWorkRequest>()
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any()) } returns workManager
        every { workManager.enqueueUniqueWork(any<String>(), any<ExistingWorkPolicy>(), capture(next)) } returns mockk()
        val params: WorkerParameters = mockk(relaxed = true)
        every { params.inputData } returns config.toWorkData()
        val worker = TrainingReminderWorker(mockk<Context>(relaxed = true), params)

        mockkStatic(LocalDateTime::class)
        every { LocalDateTime.now() } returns now
        worker.doWork()
        return next.captured
    }
}
