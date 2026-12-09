package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoostcampParserTest {

    private val parsed = BoostcampParser.parse(ForeignImportFixtures.BOOSTCAMP_JSON, TimeZone.UTC)

    @Test
    fun readsSessionsWithApproximateStartTimes() {
        assertEquals(ForeignImportFormat.BOOSTCAMP_JSON, parsed.format)
        assertEquals(
            listOf(LocalDateTime(2024, 4, 1, 17, 45), LocalDateTime(2024, 4, 3, 0, 0)),
            parsed.workouts.map { it.startLocal },
        )
        assertTrue(parsed.workouts.all { it.startIsApproximate && it.durationSeconds == null && it.sourceLine == null })
        assertEquals(listOf("Full Body A", "Full Body B"), parsed.workouts.map { it.name })
        assertEquals(listOf("Week 1 Day 1", null), parsed.workouts.map { it.routine })
    }

    @Test
    fun convertsTheFinishTimeToTheGivenTimeZone() {
        val berlin = BoostcampParser.parse(ForeignImportFixtures.BOOSTCAMP_JSON, TimeZone.of("Europe/Berlin"))

        assertEquals(LocalDateTime(2024, 4, 1, 19, 45), berlin.workouts.first().startLocal)
    }

    @Test
    fun readsSetsWarmupsRpeAndStringNumbers() {
        val bench = parsed.workouts[0].exercises[0]
        assertEquals("Bench Press (Barbell)", bench.name)
        assertEquals("Barbell, Bench", bench.equipment)
        assertEquals(listOf(60.0, 80.0), bench.sets.map { it.weightKg })
        assertEquals(listOf(8, 8), bench.sets.map { it.reps })
        assertEquals(listOf(true, false), bench.sets.map { it.isWarmup })
        assertEquals(listOf(null, 8.0), bench.sets.map { it.rpe })
    }

    @Test
    fun readsAssistanceTimesAndPounds() {
        val (_, pullUp, plank, deadlift) = parsed.workouts[0].exercises
        assertEquals(20.0, pullUp.sets.single().assistedKg)
        assertNull(pullUp.sets.single().weightKg)
        assertEquals("green band", pullUp.note)
        assertEquals(listOf(60, 90), plank.sets.map { it.durationSeconds })
        assertTrue(plank.sets.all { it.reps == null && it.weightKg == null })
        assertEquals(102.058, deadlift.sets.single().weightKg)
    }

    @Test
    fun reportsSkippedSetsAndEmptySessions() {
        assertEquals(
            listOf(
                ImportWarning(ImportWarningReason.NOT_COMPLETED, detail = "2024-04-01 Full Body A · Bench Press (Barbell)"),
                ImportWarning(ImportWarningReason.NOT_COMPLETED, detail = "2024-04-05 Nothing done · Row"),
                ImportWarning(ImportWarningReason.EMPTY_WORKOUT, detail = "2024-04-05 Nothing done"),
            ),
            parsed.warnings,
        )
    }

    @Test
    fun acceptsAPlainArrayOfSessionsWithEpochMillis() {
        val json = """
            [{"title": "Push", "finished_at": 1717236000000,
              "records": [{"name": "Dip", "sets": [{"value": 0, "amount": 10}]}]}]
        """.trimIndent()

        val workout = BoostcampParser.parse(json, TimeZone.UTC).workouts.single()

        assertEquals(LocalDateTime(2024, 6, 1, 10, 0), workout.startLocal)
        assertEquals(0.0, workout.exercises.single().sets.single().weightKg)
    }

    @Test
    fun aSessionWithoutAnyDateIsSkipped() {
        val json = """[{"title": "Push", "records": [{"name": "Dip", "sets": [{"amount": 10}]}]}]"""

        val parsed = BoostcampParser.parse(json, TimeZone.UTC)

        assertEquals(emptyList(), parsed.workouts)
        assertEquals(listOf(ImportWarning(ImportWarningReason.INVALID_DATE, detail = "Push")), parsed.warnings)
    }
}
