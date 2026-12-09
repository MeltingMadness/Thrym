package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImportValuesTest {

    @Test
    fun decimalsTakePointOrCommaButNoThousandsOrExponent() {
        assertEquals(57.5, ImportValues.decimal("57.5"))
        assertEquals(57.5, ImportValues.decimal(" 57,5 "))
        assertEquals(-14.0, ImportValues.decimal("-14"))
        assertEquals(10.0, ImportValues.decimal("+10"))
        assertNull(ImportValues.decimal("1.234,5"))
        assertNull(ImportValues.decimal("1e3"))
        assertNull(ImportValues.decimal(""))
        assertEquals(8, ImportValues.wholeNumber("8.0"))
        assertNull(ImportValues.wholeNumber("7.5"))
        assertNull(ImportValues.wholeNumber("-3"))
    }

    @Test
    fun readsTheDateFormatsOfTheExports() {
        val expected = LocalDateTime(2026, 3, 14, 17, 45)
        listOf(
            "2026-03-14 17:45",
            "2026-03-14T17:45",
            "2026-03-14 17:45:00",
            "2026-03-14 5:45 pm",
            "2026-03-14 5:45 PM",
            "2026-03-14 17:45 Uhr",
            "14.03.2026 17:45",
            "14.03.2026 17:45 Uhr",
        ).forEach { assertEquals(expected, ImportValues.localDateTime(it), it) }
        assertEquals(LocalDateTime(2026, 2, 5, 0, 5), ImportValues.localDateTime("2026-02-05 12:05 am"))
        assertEquals(LocalDateTime(2026, 3, 1, 12, 10), ImportValues.localDateTime("2026-03-01 12:10 pm"))
    }

    @Test
    fun refusesImpossibleOrZonedDates() {
        listOf(
            "2026-02-30 09:00",
            "2026-04-02 16:41 pm",
            "2026-04-02 0:30 am",
            "2026-04-02 25:00",
            "2026-04-02",
            "2026-04-02 10:00 +02:00",
            "3/14/2026 5:45 PM",
            "05/03/2026 18:10",
            "yesterday",
        ).forEach { assertNull(ImportValues.localDateTime(it), it) }
    }

    @Test
    fun readsWorkoutDurations() {
        mapOf(
            "38m" to 38 * 60L,
            "1h 2m" to 62 * 60L,
            "1h" to 3600L,
            "42 min" to 42 * 60L,
            "42 Min." to 42 * 60L,
            "1:12 hr" to 72 * 60L,
            "1:05 Std." to 65 * 60L,
            "1 Std. 10 Min." to 70 * 60L,
            "1 hr 5 min" to 65 * 60L,
            "1:02:30" to 3750L,
        ).forEach { (text, seconds) -> assertEquals(seconds, ImportValues.workoutDurationSeconds(text), text) }
        listOf("about an hour", "25 hr", "0m", "", "42", "1:75").forEach {
            assertNull(ImportValues.workoutDurationSeconds(it), it)
        }
    }

    @Test
    fun readsSetTimes() {
        mapOf(
            "45s" to 45L,
            "1:30" to 90L,
            "1m 30s" to 90L,
            "90 sec" to 90L,
            "2 min" to 120L,
            "1,5 min" to 90L,
        ).forEach { (text, seconds) -> assertEquals(seconds, ImportValues.setDurationSeconds(text), text) }
        listOf("12", "abc", "1:30 s").forEach { assertNull(ImportValues.setDurationSeconds(it), it) }
    }
}
