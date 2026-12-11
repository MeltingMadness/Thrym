package com.thrym.shared.workout

/**
 * One running rest timer of the active workout, as the workout screen knows it. Both platforms
 * describe their timers like this, so the lock screen (iOS Live Activity, Android notification)
 * shows the same rest on both.
 *
 * @param key stable identity of the exercise row the timer belongs to.
 * @param nextSetNumber number of the set that follows the rest (logged sets + 1).
 * @param durationSeconds length of a countdown; `0` or less counts up (no fixed rest duration).
 */
data class LockScreenRestTimerCandidate(
    val key: String,
    val exerciseName: String,
    val nextSetNumber: Int,
    val startEpochMillis: Long,
    val durationSeconds: Int
) {
    val isCountdown: Boolean get() = durationSeconds > 0

    /** End of a countdown in epoch millis, `null` for a timer that counts up. */
    val endEpochMillis: Long?
        get() = if (isCountdown) startEpochMillis + durationSeconds * 1_000L else null
}

/** What the lock screen shows: one rest, counting down to [endEpochMillis] or up from the start. */
data class LockScreenRestTimerState(
    val key: String,
    val exerciseName: String,
    val nextSetNumber: Int,
    val startEpochMillis: Long,
    /** `null` while the rest counts up. */
    val endEpochMillis: Long?
) {
    val isCountdown: Boolean get() = endEpochMillis != null

    /** Whether a countdown has run out at [nowMillis]; a count-up never runs out. */
    fun hasEnded(nowMillis: Long): Boolean = endEpochMillis != null && endEpochMillis <= nowMillis
}

/** What a platform does with its lock-screen rest after the timers changed. */
sealed class LockScreenRestTimerAction {
    /** Nothing shown yet: show [state]. */
    data class Start(val state: LockScreenRestTimerState) : LockScreenRestTimerAction()

    /** Keep the shown rest and replace its content with [state] (±15/30 s, next rest, skip). */
    data class Update(val state: LockScreenRestTimerState) : LockScreenRestTimerAction()

    /**
     * Remove the shown rest. [finished] is true when the countdown ran out: then the platform
     * shows "Pause vorbei" for [LockScreenRestTimerRules.FINISHED_VISIBLE_SECONDS] before it
     * goes. Otherwise (skipped, workout finished or discarded, switch off) it goes right away.
     */
    data class End(val finished: Boolean) : LockScreenRestTimerAction()

    /** The shown rest is still right. */
    data object None : LockScreenRestTimerAction()
}

/**
 * Lifecycle rules of the rest timer on the lock screen, shared by iOS and Android.
 *
 * - Only one rest is shown. A running countdown wins over count-ups; of several countdowns
 *   (superset) the one that ends first, of several count-ups the newest.
 * - A countdown that has run out no longer counts, even while the app has not removed it yet
 *   (the app is in the background and gets no time).
 * - The shown rest starts with the first rest of the workout, follows every later change
 *   (±15/30 s, a new rest, skip with another rest still running) and ends when no rest runs.
 */
object LockScreenRestTimerRules {
    /** How long "Pause vorbei" stays after a countdown ran out. */
    const val FINISHED_VISIBLE_SECONDS: Int = 15

    /** The lock-screen buttons change a countdown like the pause screen in the app. */
    const val SHORTEN_SECONDS: Int = -15
    const val EXTEND_SECONDS: Int = 30

    /**
     * A countdown removed up to this long before its end still counts as run out: the app's
     * own end-of-rest watcher removes it a moment after the end, never before.
     */
    const val END_TOLERANCE_MILLIS: Long = 1_000L

    fun select(candidates: List<LockScreenRestTimerCandidate>, nowMillis: Long): LockScreenRestTimerState? {
        val countdown = candidates
            .filter { candidate -> candidate.endEpochMillis?.let { it > nowMillis } == true }
            .minWithOrNull(
                compareBy<LockScreenRestTimerCandidate> { it.endEpochMillis }
                    .thenBy { it.startEpochMillis }
                    .thenBy { it.key }
            )
        val chosen = countdown ?: candidates
            .filter { !it.isCountdown }
            .maxWithOrNull(compareBy<LockScreenRestTimerCandidate> { it.startEpochMillis }.thenByDescending { it.key })
        return chosen?.let {
            LockScreenRestTimerState(
                key = it.key,
                exerciseName = it.exerciseName,
                nextSetNumber = it.nextSetNumber,
                startEpochMillis = it.startEpochMillis,
                endEpochMillis = it.endEpochMillis
            )
        }
    }

    /**
     * Decides the next step from the rest shown so far ([shown], `null` when nothing is shown)
     * and the current timers.
     *
     * @param enabled the "Pausentimer auf dem Sperrbildschirm" setting and, on iOS, whether the
     *   system allows Live Activities. Off ends a shown rest right away.
     */
    fun next(
        shown: LockScreenRestTimerState?,
        candidates: List<LockScreenRestTimerCandidate>,
        nowMillis: Long,
        enabled: Boolean
    ): LockScreenRestTimerAction {
        val current = if (enabled) select(candidates, nowMillis) else null
        return when {
            shown == null && current == null -> LockScreenRestTimerAction.None
            shown == null -> LockScreenRestTimerAction.Start(current!!)
            current == null -> LockScreenRestTimerAction.End(
                finished = enabled && hasEnded(shown, candidates, nowMillis)
            )
            current == shown -> LockScreenRestTimerAction.None
            else -> LockScreenRestTimerAction.Update(current)
        }
    }

    /**
     * Whether the rest [shown] so far is over by [nowMillis]: it ran out, or its timer in
     * [candidates] was shortened (−15 s) to or past its end. Either way it counts as "Pause vorbei";
     * a rest that was skipped or that the workout dropped early does not.
     */
    fun hasEnded(
        shown: LockScreenRestTimerState,
        candidates: List<LockScreenRestTimerCandidate>,
        nowMillis: Long
    ): Boolean = hasRunOut(shown, nowMillis) || candidates.any { candidate ->
        candidate.key == shown.key &&
            candidate.endEpochMillis?.let { it <= nowMillis + END_TOLERANCE_MILLIS } == true
    }

    /** Whether [state] ran out by [nowMillis], allowing for [END_TOLERANCE_MILLIS]. */
    fun hasRunOut(state: LockScreenRestTimerState, nowMillis: Long): Boolean {
        val end = state.endEpochMillis ?: return false
        return end <= nowMillis + END_TOLERANCE_MILLIS
    }
}
