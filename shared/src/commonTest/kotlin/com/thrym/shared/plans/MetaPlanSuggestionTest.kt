package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaPlanSuggestionTest {

    private val now = 1_000L

    private fun candidate(id: Long, createdAt: Long, lastEventAt: Long? = null, hasWorkouts: Boolean = true) =
        MetaPlanCandidate(id, createdAt, hasWorkouts, lastEventAt)

    private fun suggested(vararg candidates: MetaPlanCandidate) =
        MetaPlanSuggestion.suggestedMetaPlanId(candidates.toList(), now)

    @Test
    fun theMostRecentEventWinsOverANewerMetaPlan() {
        assertEquals(
            1L,
            suggested(candidate(1L, 10L, 900L), candidate(2L, 20L, 800L), candidate(3L, 30L)),
        )
    }

    @Test
    fun anEventRightNowCountsButAFutureOneDoesNot() {
        assertEquals(1L, suggested(candidate(1L, 10L, now), candidate(2L, 20L, now + 1L)))
        assertEquals(2L, suggested(candidate(1L, 10L, now + 5L), candidate(2L, 20L)))
    }

    @Test
    fun withoutEventsTheNewestThenTheHigherIdWins() {
        assertEquals(1L, suggested(candidate(1L, 30L), candidate(2L, 20L)))
        assertEquals(2L, suggested(candidate(2L, 20L), candidate(1L, 20L)))
    }

    @Test
    fun metaPlansWithoutWorkoutsAreNeverSuggested() {
        assertEquals(2L, suggested(candidate(1L, 30L, 900L, hasWorkouts = false), candidate(2L, 20L)))
        assertNull(suggested(candidate(1L, 30L, 900L, hasWorkouts = false)))
        assertNull(suggested())
    }
}
