package com.thrym.app.presentation.workout.lockscreen

import com.thrym.app.presentation.workout.RestTimerUi
import com.thrym.shared.workout.LockScreenRestTimerAction
import com.thrym.shared.workout.LockScreenRestTimerCandidate
import com.thrym.shared.workout.LockScreenRestTimerRules
import com.thrym.shared.workout.LockScreenRestTimerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** The Android side of the lock-screen rest: notification and end-of-rest alarm. */
internal interface LockScreenRestPresenter {
    /** POST_NOTIFICATIONS granted (Android 13+) and notifications of the app not blocked. */
    fun notificationsAllowed(): Boolean
    fun isAppInForeground(): Boolean
    fun show(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot, nowMillis: Long)
    fun hide()
    /** "Pause vorbei" with sound and vibration from its channel. */
    fun alertFinished(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot)
    fun scheduleEnd(state: LockScreenRestTimerState, sessionId: Long)
    fun cancelEnd()
}

internal interface LockScreenRestSnapshotStore {
    fun load(): LockScreenRestSnapshot?
    fun save(snapshot: LockScreenRestSnapshot?)
}

/** Changes a stored rest timer while no workout screen is there to do it. */
internal interface PersistedRestTimerEditor {
    suspend fun edit(sessionId: Long, key: String, transform: (RestTimerUi) -> RestTimerUi?)
}

/** What the workout screen needs from the lock-screen rest; tests use [None]. */
interface RestTimerLockScreenPort {
    /** Buttons for the attached session; the workout screen applies them like its own. */
    val commands: Flow<RestTimerLockScreenCommand>
    fun attach(sessionId: Long)
    fun detach(sessionId: Long)
    suspend fun publish(snapshot: LockScreenRestSnapshot)

    object None : RestTimerLockScreenPort {
        override val commands: Flow<RestTimerLockScreenCommand> = emptyFlow()
        override fun attach(sessionId: Long) = Unit
        override fun detach(sessionId: Long) = Unit
        override suspend fun publish(snapshot: LockScreenRestSnapshot) = Unit
    }
}

/** A notification button for one rest. */
sealed interface RestTimerLockScreenCommand {
    val sessionId: Long
    val key: String

    data class Adjust(override val sessionId: Long, override val key: String, val deltaSeconds: Int) :
        RestTimerLockScreenCommand

    data class Skip(override val sessionId: Long, override val key: String) : RestTimerLockScreenCommand
}

/**
 * Keeps the rest timer on the lock screen in step with the workout. The workout screen
 * [publish]es its timers; the notification buttons arrive through [onCommand], the end-of-rest
 * alarm through [onEndAlarm], and [reconcile] removes everything once no workout runs. Which rest
 * shows and when it starts, changes and ends comes from [LockScreenRestTimerRules] in `:shared`,
 * the same rules the iOS Live Activity follows.
 *
 * No foreground service: the countdown runs in the notification itself (chronometer), the
 * notification times out at the end of the rest, and an alarm brings the end signal.
 */
class RestTimerLockScreen internal constructor(
    private val presenter: LockScreenRestPresenter,
    private val store: LockScreenRestSnapshotStore,
    private val persistedTimers: PersistedRestTimerEditor,
    private val clock: () -> Long = System::currentTimeMillis
) : RestTimerLockScreenPort {
    private val mutex = Mutex()
    private val attachedSessions = mutableMapOf<Long, Int>()
    private val _commands = MutableSharedFlow<RestTimerLockScreenCommand>(extraBufferCapacity = 16)
    private val publishCount = MutableStateFlow(0L)

    /** Buttons for a session whose workout screen is [attach]ed; it applies them itself. */
    override val commands: SharedFlow<RestTimerLockScreenCommand> = _commands.asSharedFlow()

    override fun attach(sessionId: Long) {
        synchronized(attachedSessions) {
            attachedSessions[sessionId] = (attachedSessions[sessionId] ?: 0) + 1
        }
    }

    override fun detach(sessionId: Long) {
        synchronized(attachedSessions) {
            val count = (attachedSessions[sessionId] ?: 0) - 1
            if (count > 0) attachedSessions[sessionId] = count else attachedSessions.remove(sessionId)
        }
    }

    private fun isAttached(sessionId: Long): Boolean = synchronized(attachedSessions) {
        (attachedSessions[sessionId] ?: 0) > 0
    }

    override suspend fun publish(snapshot: LockScreenRestSnapshot) {
        mutex.withLock { apply(snapshot, store.load()) }
        publishCount.value += 1
    }

    suspend fun onCommand(command: RestTimerLockScreenCommand) {
        if (isAttached(command.sessionId)) {
            val before = publishCount.value
            _commands.emit(command)
            // Keeps the broadcast alive until the workout screen has published the change, so
            // the process is not frozen again with the old notification still showing.
            withTimeoutOrNull(COMMAND_TIMEOUT_MILLIS) { publishCount.first { it != before } }
            return
        }
        mutex.withLock {
            val stored = store.load()
            if (stored == null || stored.sessionId != command.sessionId) {
                presenter.hide()
                presenter.cancelEnd()
                return
            }
            val now = clock()
            val transform: (RestTimerUi) -> RestTimerUi? = when (command) {
                is RestTimerLockScreenCommand.Skip -> { _ -> null }
                is RestTimerLockScreenCommand.Adjust -> { timer ->
                    timer.adjustedBy(command.deltaSeconds, Instant.ofEpochMilli(now))
                }
            }
            persistedTimers.edit(command.sessionId, command.key, transform)
            val candidates = stored.candidates.mapNotNull { candidate ->
                if (candidate.key != command.key) {
                    candidate
                } else {
                    transform(candidate.toRestTimer())?.let { candidate.copy(durationSeconds = it.durationSeconds) }
                }
            }
            apply(stored.copy(candidates = candidates), stored)
        }
        publishCount.value += 1
    }

    suspend fun onEndAlarm(sessionId: Long) {
        mutex.withLock {
            val stored = store.load() ?: return
            if (stored.sessionId != sessionId) return
            // The run-out rest no longer counts: [apply] signals its end once and shows the next
            // running rest or nothing. An alarm for a rest changed since is a plain re-check.
            apply(stored, stored)
        }
    }

    /** Removes the lock-screen rest unless it belongs to [activeSessionId], the running workout. */
    suspend fun reconcile(activeSessionId: Long?) {
        mutex.withLock {
            val stored = store.load()
            if (stored == null || stored.sessionId != activeSessionId) {
                presenter.hide()
                presenter.cancelEnd()
                if (stored != null) store.save(null)
            }
        }
    }

    private fun apply(snapshot: LockScreenRestSnapshot, stored: LockScreenRestSnapshot?) {
        if (stored != null && stored.sessionId != snapshot.sessionId) {
            presenter.hide()
            presenter.cancelEnd()
        }
        val shown = stored?.takeIf { it.sessionId == snapshot.sessionId }?.shown
        val now = clock()
        val action = LockScreenRestTimerRules.next(
            shown = shown,
            candidates = snapshot.candidates,
            nowMillis = now,
            enabled = snapshot.enabled && presenter.notificationsAllowed()
        )
        val nowShown = when (action) {
            is LockScreenRestTimerAction.Start -> action.state
            is LockScreenRestTimerAction.Update -> action.state
            is LockScreenRestTimerAction.End -> null
            LockScreenRestTimerAction.None -> shown
        }
        if (shown != null && endsSignalled(action, shown, snapshot, now) && !presenter.isAppInForeground()) {
            // In the app the workout screen gives its own end-of-rest feedback.
            presenter.alertFinished(shown, snapshot)
        }
        when (action) {
            is LockScreenRestTimerAction.Start, is LockScreenRestTimerAction.Update -> {
                val state = nowShown!!
                presenter.show(state, snapshot, now)
                if (state.isCountdown) presenter.scheduleEnd(state, snapshot.sessionId) else presenter.cancelEnd()
            }
            is LockScreenRestTimerAction.End -> {
                presenter.hide()
                presenter.cancelEnd()
            }
            LockScreenRestTimerAction.None -> Unit
        }
        store.save(
            if (snapshot.candidates.isEmpty() && nowShown == null) null else snapshot.copy(shown = nowShown)
        )
    }

    /**
     * Whether [action] replaces the countdown [shown] because it is over: run out, or shortened
     * to or past its end. Either the end alarm or
     * the workout screen, whose watcher drops a timer at its end, gets here first; the other
     * then finds nothing shown, so the end sounds once.
     */
    private fun endsSignalled(
        action: LockScreenRestTimerAction,
        shown: LockScreenRestTimerState,
        snapshot: LockScreenRestSnapshot,
        now: Long
    ): Boolean {
        val end = shown.endEpochMillis ?: return false
        val ranOut = when (action) {
            is LockScreenRestTimerAction.End -> action.finished
            is LockScreenRestTimerAction.Update -> LockScreenRestTimerRules.hasEnded(shown, snapshot.candidates, now)
            else -> false
        }
        return ranOut && now - end <= LATE_ALERT_LIMIT_MILLIS
    }

    private fun LockScreenRestTimerCandidate.toRestTimer() =
        RestTimerUi(startTime = Instant.ofEpochMilli(startEpochMillis), durationSeconds = durationSeconds)

    internal companion object {
        const val COMMAND_TIMEOUT_MILLIS = 3_000L

        /** An end signal more than this late (inexact alarm, device asleep) is left out. */
        const val LATE_ALERT_LIMIT_MILLIS = 5 * 60_000L
    }
}
