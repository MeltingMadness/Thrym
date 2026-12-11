package com.thrym.app.presentation.workout

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.app.presentation.workout.lockscreen.LockScreenRestSnapshot
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreen
import com.thrym.app.presentation.workout.lockscreen.RestTimerNotificationChannels
import com.thrym.feature.workout.R
import com.thrym.shared.workout.LockScreenRestTimerCandidate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * The rest timer notification as the system really posts it: countdown chronometer, public on
 * the lock screen, the buttons and its removal when the rest is skipped or the workout ends.
 */
@RunWith(AndroidJUnit4::class)
class RestTimerLockScreenNotificationTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lockScreen: RestTimerLockScreen = GlobalContext.get().get()

    @Before
    fun setUp() {
        // ThrymTestRunner grants the notification permission. The app clears the rest of a
        // missing workout once at start; let that pass first.
        SystemClock.sleep(1_000)
        runBlocking { lockScreen.reconcile(activeSessionId = null) }
    }

    @After
    fun tearDown() {
        runBlocking { lockScreen.reconcile(activeSessionId = null) }
    }

    @Test
    fun countdownShowsAsPublicChronometerWithButtonsAndGoesAwayWhenSkipped() {
        val start = System.currentTimeMillis()
        runBlocking { lockScreen.publish(snapshot(start, durationSeconds = 90)) }

        val notification = awaitRunning()
        assertNotNull("Keine Pausen-Benachrichtigung", notification)
        notification!!
        assertEquals(RestTimerNotificationChannels.RUNNING, notification.channelId)
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(start + 90_000, notification.`when`)
        assertEquals(
            context.getString(R.string.rest_lock_title_countdown),
            notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
        assertEquals(
            context.getString(R.string.rest_lock_next_set, "Bankdrücken", 3),
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        )
        assertEquals(3, notification.actions.size)
        assertNotNull(notification.contentIntent)

        runBlocking { lockScreen.publish(snapshot(start, durationSeconds = 90, candidates = false)) }
        assertNull("Benachrichtigung blieb nach dem Überspringen", awaitGone())
    }

    @Test
    fun countUpHasOnlySkipAndEndsWithTheWorkout() {
        val start = System.currentTimeMillis()
        runBlocking { lockScreen.publish(snapshot(start, durationSeconds = 0)) }

        val notification = awaitRunning()
        assertNotNull(notification)
        notification!!
        assertTrue(!notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(1, notification.actions.size)

        runBlocking { lockScreen.reconcile(activeSessionId = null) }
        assertNull("Benachrichtigung blieb ohne Training", awaitGone())
    }

    @Test
    fun notificationGoneAfterARestartComesBackOnReturnToTheApp() {
        runBlocking { lockScreen.publish(snapshot(System.currentTimeMillis(), durationSeconds = 90)) }
        assertNotNull(awaitRunning())

        // As after a force stop or a swipe from the recents on some devices.
        notifications.cancelAll()
        assertNull(awaitGone())

        runBlocking { lockScreen.reconcile(activeSessionId = SESSION_ID) }
        assertNotNull("Benachrichtigung kam nicht wieder", awaitRunning())
    }

    @Test
    fun switchedOffSettingShowsNothing() {
        runBlocking { lockScreen.publish(snapshot(System.currentTimeMillis(), durationSeconds = 90, enabled = false)) }
        SystemClock.sleep(500)
        assertNull(running())
    }

    private fun snapshot(
        start: Long,
        durationSeconds: Int,
        enabled: Boolean = true,
        candidates: Boolean = true
    ) = LockScreenRestSnapshot(
        sessionId = SESSION_ID,
        planId = 0,
        metaPlanId = 0,
        enabled = enabled,
        candidates = if (candidates) {
            listOf(
                LockScreenRestTimerCandidate(
                    key = "planned-1",
                    exerciseName = "Bankdrücken",
                    nextSetNumber = 3,
                    startEpochMillis = start,
                    durationSeconds = durationSeconds
                )
            )
        } else {
            emptyList()
        }
    )

    private fun running(): Notification? = notifications.activeNotifications
        .firstOrNull { it.notification.channelId == RestTimerNotificationChannels.RUNNING }
        ?.notification

    private fun awaitRunning(): Notification? {
        repeat(50) {
            running()?.let { return it }
            SystemClock.sleep(100)
        }
        return null
    }

    private fun awaitGone(): Notification? {
        repeat(50) {
            if (running() == null) return null
            SystemClock.sleep(100)
        }
        return running()
    }

    private companion object {
        const val SESSION_ID = 987_654L
    }
}
