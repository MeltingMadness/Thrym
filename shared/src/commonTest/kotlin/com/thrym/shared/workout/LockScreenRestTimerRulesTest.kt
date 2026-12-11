package com.thrym.shared.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LockScreenRestTimerRulesTest {

    private val now = 1_000_000L

    private fun timer(
        key: String,
        startOffsetSeconds: Int = 0,
        durationSeconds: Int = 90,
        name: String = "Bankdrücken",
        nextSet: Int = 2
    ) = LockScreenRestTimerCandidate(
        key = key,
        exerciseName = name,
        nextSetNumber = nextSet,
        startEpochMillis = now + startOffsetSeconds * 1_000L,
        durationSeconds = durationSeconds
    )

    private fun shownOf(candidate: LockScreenRestTimerCandidate) =
        LockScreenRestTimerRules.select(listOf(candidate), candidate.startEpochMillis)!!

    @Test
    fun noTimerShowsNothing() {
        assertNull(LockScreenRestTimerRules.select(emptyList(), now))
        assertEquals(
            LockScreenRestTimerAction.None,
            LockScreenRestTimerRules.next(shown = null, candidates = emptyList(), nowMillis = now, enabled = true)
        )
    }

    @Test
    fun firstRestStartsWithExerciseNextSetAndEnd() {
        val action = LockScreenRestTimerRules.next(null, listOf(timer("a", nextSet = 3)), now, enabled = true)

        val start = action as LockScreenRestTimerAction.Start
        assertEquals("a", start.state.key)
        assertEquals("Bankdrücken", start.state.exerciseName)
        assertEquals(3, start.state.nextSetNumber)
        assertEquals(now, start.state.startEpochMillis)
        assertEquals(now + 90_000L, start.state.endEpochMillis)
        assertTrue(start.state.isCountdown)
    }

    @Test
    fun countdownEndingFirstWinsOverLaterCountdownAndCountUp() {
        val chosen = LockScreenRestTimerRules.select(
            listOf(
                timer("long", startOffsetSeconds = -10, durationSeconds = 180),
                timer("up", durationSeconds = 0),
                timer("short", startOffsetSeconds = -30, durationSeconds = 60)
            ),
            now
        )
        assertEquals("short", chosen?.key)
    }

    @Test
    fun runOutCountdownNoLongerCountsAndTheNextRestTakesOver() {
        val chosen = LockScreenRestTimerRules.select(
            listOf(
                timer("ended", startOffsetSeconds = -120, durationSeconds = 60),
                timer("running", startOffsetSeconds = -20, durationSeconds = 120)
            ),
            now
        )
        assertEquals("running", chosen?.key)
    }

    @Test
    fun newestCountUpIsShownWhenNoCountdownRuns() {
        val chosen = LockScreenRestTimerRules.select(
            listOf(
                timer("old", startOffsetSeconds = -300, durationSeconds = 0),
                timer("new", startOffsetSeconds = -20, durationSeconds = 0)
            ),
            now
        )
        assertEquals("new", chosen?.key)
        assertNull(chosen?.endEpochMillis)
        assertFalse(chosen!!.hasEnded(now + 3_600_000L))
    }

    @Test
    fun extendingTheShownRestUpdatesIt() {
        val original = timer("a", startOffsetSeconds = -30)
        val shown = shownOf(original)

        val action = LockScreenRestTimerRules.next(shown, listOf(original.copy(durationSeconds = 120)), now, true)

        assertEquals(now + 90_000L, (action as LockScreenRestTimerAction.Update).state.endEpochMillis)
    }

    @Test
    fun aNewRestReplacesTheShownOne() {
        val shown = shownOf(timer("a", startOffsetSeconds = -100, durationSeconds = 60))

        val action = LockScreenRestTimerRules.next(shown, listOf(timer("a", nextSet = 3)), now, true)

        val update = action as LockScreenRestTimerAction.Update
        assertEquals(now, update.state.startEpochMillis)
        assertEquals(3, update.state.nextSetNumber)
    }

    @Test
    fun unchangedTimersKeepTheShownRest() {
        val candidate = timer("a", startOffsetSeconds = -10)
        assertEquals(
            LockScreenRestTimerAction.None,
            LockScreenRestTimerRules.next(shownOf(candidate), listOf(candidate), now, true)
        )
    }

    @Test
    fun skippingWhileAnotherRestRunsMovesToIt() {
        val a = timer("a", startOffsetSeconds = -10, durationSeconds = 60)
        val b = timer("b", startOffsetSeconds = -5, durationSeconds = 90, name = "Rudern")

        val action = LockScreenRestTimerRules.next(shownOf(a), listOf(b), now, true)

        assertEquals("Rudern", (action as LockScreenRestTimerAction.Update).state.exerciseName)
    }

    @Test
    fun skippingTheLastRestEndsRightAway() {
        val shown = shownOf(timer("a", startOffsetSeconds = -10, durationSeconds = 60))

        assertEquals(
            LockScreenRestTimerAction.End(finished = false),
            LockScreenRestTimerRules.next(shown, emptyList(), now, true)
        )
    }

    @Test
    fun runningOutEndsWithPauseOver() {
        val shown = shownOf(timer("a", startOffsetSeconds = -60, durationSeconds = 60))

        assertEquals(
            LockScreenRestTimerAction.End(finished = true),
            LockScreenRestTimerRules.next(shown, emptyList(), now, true)
        )
    }

    @Test
    fun runOutCountdownStillListedEndsWithPauseOver() {
        // The app was in the background and has not removed the timer yet.
        val candidate = timer("a", startOffsetSeconds = -61, durationSeconds = 60)
        val shown = shownOf(candidate)

        assertEquals(
            LockScreenRestTimerAction.End(finished = true),
            LockScreenRestTimerRules.next(shown, listOf(candidate), now, true)
        )
    }

    @Test
    fun shorteningToTheEndEndsWithPauseOver() {
        // −15 s with 10 s left: the app clamps the rest to the time already elapsed.
        val running = timer("a", startOffsetSeconds = -80, durationSeconds = 90)
        val shortened = timer("a", startOffsetSeconds = -80, durationSeconds = 80)

        assertEquals(
            LockScreenRestTimerAction.End(finished = true),
            LockScreenRestTimerRules.next(shownOf(running), listOf(shortened), now, true)
        )
        assertTrue(LockScreenRestTimerRules.hasEnded(shownOf(running), listOf(shortened), now))
    }

    @Test
    fun shorteningOneRestOfASupersetPastItsEndCountsAsEnded() {
        val running = timer("a", startOffsetSeconds = -80, durationSeconds = 90)
        val shortened = timer("a", startOffsetSeconds = -80, durationSeconds = 80)
        val other = timer("b", startOffsetSeconds = -5, durationSeconds = 90)

        val action = LockScreenRestTimerRules.next(shownOf(running), listOf(shortened, other), now, true)

        assertEquals("b", (action as LockScreenRestTimerAction.Update).state.key)
        assertTrue(LockScreenRestTimerRules.hasEnded(shownOf(running), listOf(shortened, other), now))
        assertFalse(LockScreenRestTimerRules.hasEnded(shownOf(running), listOf(other), now))
    }

    @Test
    fun removalMomentsBeforeTheEndStillCountsAsRunOut() {
        val shown = shownOf(timer("a", startOffsetSeconds = -59, durationSeconds = 60))
        assertTrue(LockScreenRestTimerRules.hasRunOut(shown, now + 500L))
        assertFalse(LockScreenRestTimerRules.hasRunOut(shown, now - 5_000L))
    }

    @Test
    fun endingACountUpNeverShowsPauseOver() {
        val shown = shownOf(timer("a", startOffsetSeconds = -600, durationSeconds = 0))

        assertEquals(
            LockScreenRestTimerAction.End(finished = false),
            LockScreenRestTimerRules.next(shown, emptyList(), now, true)
        )
    }

    @Test
    fun switchingOffEndsTheShownRestRightAwayAndStartsNothing() {
        val candidate = timer("a", startOffsetSeconds = -60, durationSeconds = 60)
        assertEquals(
            LockScreenRestTimerAction.End(finished = false),
            LockScreenRestTimerRules.next(shownOf(candidate), listOf(candidate), now, enabled = false)
        )
        assertEquals(
            LockScreenRestTimerAction.None,
            LockScreenRestTimerRules.next(null, listOf(timer("b")), now, enabled = false)
        )
    }

    @Test
    fun adjustmentsMatchThePauseScreen() {
        assertEquals(-15, LockScreenRestTimerRules.SHORTEN_SECONDS)
        assertEquals(30, LockScreenRestTimerRules.EXTEND_SECONDS)
    }
}
