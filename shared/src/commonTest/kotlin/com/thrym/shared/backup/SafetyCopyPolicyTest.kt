package com.thrym.shared.backup

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SafetyCopyPolicyTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun copy(id: Int, kind: SafetyCopyKind, at: Long, workouts: Int = 5) =
        SafetyCopyInfo(id, kind, at, workouts)

    private fun expired(vararg copies: SafetyCopyInfo<Int>) =
        SafetyCopyPolicy.expired(copies.toList(), TimeZone.UTC).toSet()

    @Test
    fun keepsTheNewestOfEachKind() {
        val changes = (1..5).map { copy(it, SafetyCopyKind.BEFORE_CHANGE, it * 1000L) }
        val upgrades = (11..12).map { copy(it, SafetyCopyKind.BEFORE_UPGRADE, it * 1000L) }
        assertEquals(setOf(1, 2, 11), expired(*(changes + upgrades).toTypedArray()))
    }

    @Test
    fun keepsOneDailyCopyPerDayForFiveDays() {
        val days = (0..6).map { copy(it, SafetyCopyKind.DAILY, it * day + 1000L) }
        val earlierOnTheLastDay = copy(99, SafetyCopyKind.DAILY, 6 * day)
        assertEquals(setOf(0, 1, 99), expired(*(days + earlierOnTheLastDay).toTypedArray()))
    }

    @Test
    fun emptyCopiesNeverPushOutACopyWithWorkouts() {
        val valuable = copy(1, SafetyCopyKind.BEFORE_CHANGE, 1000L)
        val empties = (2..20).map { copy(it, SafetyCopyKind.BEFORE_CHANGE, it * 1000L, workouts = 0) }
        val expired = expired(*(empties + valuable).toTypedArray())
        assertFalse(1 in expired)
        assertEquals((2..19).toSet(), expired)
    }
}
