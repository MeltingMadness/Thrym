package com.thrym.app.presentation.workout.lockscreen

import com.thrym.app.presentation.workout.RestTimerUi
import com.thrym.app.presentation.workout.WorkoutExerciseKey
import com.thrym.shared.workout.LockScreenRestTimerCandidate
import com.thrym.shared.workout.LockScreenRestTimerState
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RestTimerLockScreenTest {
    private var now = 1_000_000L
    private val presenter = FakePresenter()
    private val store = FakeStore()
    private val editor = FakeEditor()
    private var settingEnabled = true
    private val lockScreen = newLockScreen()

    /** A lock-screen rest as after an app start: same store, nothing in memory. */
    private fun newLockScreen() =
        RestTimerLockScreen(presenter, store, editor, enabledSetting = { settingEnabled }) { now }

    private fun candidate(key: String = "planned-1", startOffsetSeconds: Int = 0, durationSeconds: Int = 90) =
        LockScreenRestTimerCandidate(
            key = key,
            exerciseName = "Bankdrücken",
            nextSetNumber = 2,
            startEpochMillis = now + startOffsetSeconds * 1_000L,
            durationSeconds = durationSeconds
        )

    private fun snapshot(vararg candidates: LockScreenRestTimerCandidate, enabled: Boolean = true, sessionId: Long = 7L) =
        LockScreenRestSnapshot(sessionId, planId = 3L, metaPlanId = 0L, enabled = enabled, candidates = candidates.toList())

    @Test
    fun firstRestShowsTheNotificationAndSchedulesItsEnd() = runBlocking {
        lockScreen.publish(snapshot(candidate()))

        assertEquals("planned-1", presenter.shown?.key)
        assertEquals(now + 90_000L, presenter.scheduledEnd)
        assertEquals("planned-1", store.saved?.shown?.key)
    }

    @Test
    fun countUpShowsWithoutAnEndAlarm() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 0)))

        assertNull(presenter.shown?.endEpochMillis)
        assertNull(presenter.scheduledEnd)
    }

    @Test
    fun noRestLeftHidesTheNotificationAndForgetsTheSnapshot() = runBlocking {
        lockScreen.publish(snapshot(candidate()))
        lockScreen.publish(snapshot())

        assertNull(presenter.shown)
        assertNull(presenter.scheduledEnd)
        assertNull(store.saved)
    }

    @Test
    fun switchedOffOrBlockedNotificationsShowNothing() = runBlocking {
        lockScreen.publish(snapshot(candidate(), enabled = false))
        assertNull(presenter.shown)

        presenter.allowed = false
        lockScreen.publish(snapshot(candidate()))
        assertNull(presenter.shown)
    }

    @Test
    fun buttonWithoutWorkoutScreenChangesTheStoredTimerAndTheNotification() = runBlocking {
        lockScreen.publish(snapshot(candidate(startOffsetSeconds = -10)))

        lockScreen.onCommand(RestTimerLockScreenCommand.Adjust(7L, "planned-1", 30))

        assertEquals(now - 10_000L + 120_000L, presenter.shown?.endEpochMillis)
        assertEquals(120, editor.timers[WorkoutExerciseKey.Planned(1)]?.durationSeconds)
    }

    @Test
    fun skipWithoutWorkoutScreenRemovesTheTimer() = runBlocking {
        lockScreen.publish(snapshot(candidate()))

        lockScreen.onCommand(RestTimerLockScreenCommand.Skip(7L, "planned-1"))

        assertNull(presenter.shown)
        assertFalse(editor.timers.containsKey(WorkoutExerciseKey.Planned(1)))
    }

    @Test
    fun buttonWithWorkoutScreenGoesToItAndWaitsForItsPublish() = runBlocking {
        lockScreen.publish(snapshot(candidate()))
        lockScreen.attach(7L)
        val received = async { lockScreen.commands.first() }
        yield()

        val command = RestTimerLockScreenCommand.Skip(7L, "planned-1")
        val handled = async { lockScreen.onCommand(command) }
        assertEquals(command, received.await())
        lockScreen.publish(snapshot())
        handled.await()

        assertNull(presenter.shown)
        assertTrue(editor.timers.containsKey(WorkoutExerciseKey.Planned(1)))
    }

    @Test
    fun endAlarmInTheBackgroundSignalsRestOverAndMovesOn() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60), candidate(key = "planned-2", durationSeconds = 120)))
        now += 60_000L

        lockScreen.onEndAlarm(7L)

        assertEquals("planned-1", presenter.finishedAlert?.key)
        assertEquals("planned-2", presenter.shown?.key)
    }

    @Test
    fun endAlarmWhileTheWorkoutScreenIsVisibleLeavesTheSignalToIt() = runBlocking {
        lockScreen.setScreenVisible(7L, true)
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 60_000L

        lockScreen.onEndAlarm(7L)

        assertNull(presenter.finishedAlert)
        assertNull(presenter.shown)
    }

    @Test
    fun workoutScreenDroppingTheRunOutRestSignalsOnceInTheBackground() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 60_500L

        // The app's end-of-rest watcher removes the timer before the alarm arrives.
        lockScreen.publish(snapshot())
        lockScreen.onEndAlarm(7L)

        assertEquals("planned-1", presenter.finishedAlert?.key)
        assertEquals(1, presenter.finishedAlerts)
        assertNull(presenter.shown)
        assertNull(presenter.scheduledEnd)
    }

    @Test
    fun endAlarmAfterTheSignalDoesNotRepeatIt() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 60_000L

        lockScreen.onEndAlarm(7L)
        lockScreen.publish(snapshot())

        assertEquals(1, presenter.finishedAlerts)
    }

    @Test
    fun shorteningPastTheEndFromTheLockScreenSignalsRestOver() = runBlocking {
        lockScreen.publish(snapshot(candidate(startOffsetSeconds = -80, durationSeconds = 90)))
        editor.timers[WorkoutExerciseKey.Planned(1)] = RestTimerUi(Instant.ofEpochMilli(now - 80_000L), 90)

        lockScreen.onCommand(RestTimerLockScreenCommand.Adjust(7L, "planned-1", -15))

        assertEquals("planned-1", presenter.finishedAlert?.key)
        assertNull(presenter.shown)
        assertNull(presenter.scheduledEnd)
    }

    @Test
    fun skippedRestDoesNotSignal() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 30_000L

        lockScreen.publish(snapshot())

        assertNull(presenter.finishedAlert)
    }

    @Test
    fun muchTooLateEndDoesNotSignal() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 60_000L + RestTimerLockScreen.LATE_ALERT_LIMIT_MILLIS + 1L

        lockScreen.onEndAlarm(7L)

        assertNull(presenter.finishedAlert)
        assertNull(presenter.shown)
    }

    @Test
    fun endWhileAnotherAppScreenIsOpenSignals() = runBlocking {
        // Dashboard, history or settings: the workout screen is not there to give feedback.
        lockScreen.setScreenVisible(7L, true)
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        lockScreen.setScreenVisible(7L, false)
        now += 60_000L

        lockScreen.onEndAlarm(7L)

        assertEquals("planned-1", presenter.finishedAlert?.key)
    }

    @Test
    fun grantingNotificationsLaterShowsTheRunningRest() = runBlocking {
        presenter.allowed = false
        lockScreen.publish(snapshot(candidate()))
        assertNull(presenter.shown)

        presenter.allowed = true
        lockScreen.refresh()

        assertEquals("planned-1", presenter.shown?.key)
        assertEquals(now + 90_000L, presenter.scheduledEnd)
    }

    @Test
    fun switchingOffWithoutWorkoutScreenRemovesTheRestAndItsSignal() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))

        settingEnabled = false
        lockScreen.reconcile(7L)

        assertNull(presenter.shown)
        assertNull(presenter.scheduledEnd)
        now += 60_000L
        lockScreen.onEndAlarm(7L)
        assertNull(presenter.finishedAlert)
    }

    @Test
    fun endAlarmFollowsTheSwitchAsItIsNow() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        settingEnabled = false
        now += 60_000L

        lockScreen.onEndAlarm(7L)

        assertNull(presenter.finishedAlert)
        assertNull(presenter.shown)
    }

    @Test
    fun appStartPostsTheRunningRestAgain() = runBlocking {
        lockScreen.publish(snapshot(candidate()))
        // Restart or force stop: notification and alarm are gone, the stored state is not.
        presenter.shown = null
        presenter.scheduledEnd = null
        now += 10_000L

        newLockScreen().reconcile(7L)

        assertEquals("planned-1", presenter.shown?.key)
        assertEquals(now - 10_000L + 90_000L, presenter.scheduledEnd)
        assertNull(presenter.finishedAlert)
    }

    @Test
    fun appStartRightAfterTheEndSignalsItOnce() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        now += 61_000L

        val restarted = newLockScreen()
        restarted.reconcile(7L)
        restarted.refresh()

        assertEquals(1, presenter.finishedAlerts)
        assertNull(presenter.shown)
    }

    @Test
    fun staleEndAlarmDoesNotSignal() = runBlocking {
        lockScreen.publish(snapshot(candidate(durationSeconds = 60)))
        lockScreen.publish(snapshot(candidate(durationSeconds = 90)))
        now += 60_000L

        lockScreen.onEndAlarm(7L)

        assertNull(presenter.finishedAlert)
        assertEquals("planned-1", presenter.shown?.key)
    }

    @Test
    fun reconcileRemovesTheRestOfAFinishedOrOtherWorkout() = runBlocking {
        lockScreen.publish(snapshot(candidate()))

        lockScreen.reconcile(7L)
        assertEquals("planned-1", presenter.shown?.key)

        lockScreen.reconcile(null)
        assertNull(presenter.shown)
        assertNull(presenter.scheduledEnd)
        assertNull(store.saved)
    }

    @Test
    fun snapshotSurvivesTheCodec() {
        val original = snapshot(candidate(), candidate(key = "adhoc-4", durationSeconds = 0)).copy(
            shown = LockScreenRestTimerState("planned-1", "Bank\u001Fdrücken", 2, now, now + 90_000L)
        )

        val decoded = LockScreenRestSnapshotCodec.decode(LockScreenRestSnapshotCodec.encode(original))

        assertEquals(original.copy(shown = original.shown!!.copy(exerciseName = "Bankdrücken")), decoded)
        assertNull(LockScreenRestSnapshotCodec.decode("garbage"))
    }

    @Test
    fun keysMapBackToExercises() {
        assertEquals(WorkoutExerciseKey.Planned(12), workoutExerciseKeyOf("planned-12"))
        assertEquals(WorkoutExerciseKey.AdHoc(7), workoutExerciseKeyOf("adhoc-7"))
        assertNull(workoutExerciseKeyOf("other-1"))
    }

    private class FakePresenter : LockScreenRestPresenter {
        var allowed = true
        var shown: LockScreenRestTimerState? = null
        var scheduledEnd: Long? = null
        var finishedAlert: LockScreenRestTimerState? = null
        var finishedAlerts = 0

        override fun notificationsAllowed() = allowed
        override fun show(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot, nowMillis: Long) {
            shown = state
        }
        override fun hide() {
            shown = null
        }
        override fun alertFinished(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot) {
            finishedAlert = state
            finishedAlerts += 1
        }
        override fun scheduleEnd(state: LockScreenRestTimerState, sessionId: Long) {
            scheduledEnd = state.endEpochMillis
        }
        override fun cancelEnd() {
            scheduledEnd = null
        }
    }

    private class FakeStore : LockScreenRestSnapshotStore {
        var saved: LockScreenRestSnapshot? = null
        override fun load() = saved
        override fun save(snapshot: LockScreenRestSnapshot?) {
            saved = snapshot
        }
    }

    private inner class FakeEditor : PersistedRestTimerEditor {
        val timers = mutableMapOf<WorkoutExerciseKey, RestTimerUi>(
            WorkoutExerciseKey.Planned(1) to RestTimerUi(Instant.ofEpochMilli(now - 10_000L), 90)
        )

        override suspend fun edit(sessionId: Long, key: String, transform: (RestTimerUi) -> RestTimerUi?) {
            val exerciseKey = workoutExerciseKeyOf(key) ?: return
            val timer = timers[exerciseKey] ?: return
            val updated = transform(timer)
            if (updated == null) timers.remove(exerciseKey) else timers[exerciseKey] = updated
        }
    }
}
