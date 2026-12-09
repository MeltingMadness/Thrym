package com.thrym.shared.plans

/**
 * Rest time a plan exercise may set for all of its work sets.
 *
 * `null` in a plan means "use the global setting" (countdown with the default duration when
 * "Use fixed rest duration" is on, otherwise elapsed time counting up). A stored value always
 * starts a countdown, even with the global switch off. Zero is deliberately not a valid plan
 * value: a timer duration of 0 already means "count up", so the editor offers "Default" instead.
 *
 * Both platforms resolve the timer duration through [resolve], so Android and iOS count the same.
 */
object PlanRestTime {
    const val MIN_SECONDS: Int = 15
    const val MAX_SECONDS: Int = 600
    const val STEP_SECONDS: Int = 15

    /** Every value the plan editor offers, ascending: 0:15, 0:30, ... 10:00. */
    val OPTIONS: List<Int> = (MIN_SECONDS..MAX_SECONDS step STEP_SECONDS).toList()

    fun isValid(seconds: Int): Boolean =
        seconds in MIN_SECONDS..MAX_SECONDS && seconds % STEP_SECONDS == 0

    /** A missing value is valid (global setting); a stored one must be one of [OPTIONS]. */
    fun isValidOrDefault(seconds: Int?): Boolean = seconds == null || isValid(seconds)

    /**
     * Duration in seconds for the rest timer after a work set. `0` selects the elapsed-time
     * display that counts up.
     *
     * @param planRestSeconds the snapshot's own rest time, `null` for ad-hoc exercises or plan
     *   rows that use the global setting.
     */
    fun resolve(planRestSeconds: Int?, autoRestTimerEnabled: Boolean, defaultRestSeconds: Int): Int =
        when {
            planRestSeconds != null && isValid(planRestSeconds) -> planRestSeconds
            autoRestTimerEnabled -> defaultRestSeconds.coerceAtLeast(0)
            else -> 0
        }
}
