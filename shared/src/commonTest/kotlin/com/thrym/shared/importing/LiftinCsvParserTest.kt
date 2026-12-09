package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiftinCsvParserTest {

    private val parsed = LiftinCsvParser.parse(ForeignImportFixtures.LIFTIN_CSV)

    @Test
    fun groupsRowsIntoWorkoutsOldestFirst() {
        assertEquals(ForeignImportFormat.LIFTIN_CSV, parsed.format)
        assertEquals(
            listOf(
                LocalDateTime(2024, 1, 8, 18, 30),
                LocalDateTime(2024, 1, 10, 7, 5),
                LocalDateTime(2024, 1, 12, 17, 0),
            ),
            parsed.workouts.map { it.startLocal },
        )
        assertEquals(listOf("Push A", "Pull B", "Legs"), parsed.workouts.map { it.routine })
        assertEquals(listOf(2, 9, 14), parsed.workouts.map { it.sourceLine })
        assertEquals(17, parsed.setCount)
        assertFalse(parsed.workouts.any { it.startIsApproximate })
    }

    @Test
    fun readsDurationsInHoursAndMinutes() {
        assertEquals(listOf(3720L, 2700L, 3600L), parsed.workouts.map { it.durationSeconds })
    }

    @Test
    fun trimsExerciseNamesAndKeepsTheirFirstOrder() {
        assertEquals(
            listOf(
                listOf("Bench Press", "Assisted Dip", "Cable Fly"),
                listOf("Pull-Up", "Barbell Row", "Plank"),
                listOf("Squat", "Leg Press"),
            ),
            parsed.workouts.map { workout -> workout.exercises.map { it.name } },
        )
    }

    @Test
    fun marksWarmupsAndKeepsFileOrderDespiteRestartedSetNumbers() {
        val squat = parsed.workouts[2].exercises[0]
        assertEquals(listOf(true, true, false, false, false), squat.sets.map { it.isWarmup })
        assertEquals(listOf(20.0, 60.0, 100.0, 100.0, 102.5), squat.sets.map { it.weightKg })
        assertEquals(listOf(10, 5, 5, 5, 4), squat.sets.map { it.reps })
        assertEquals(5, squat.targetReps)
    }

    @Test
    fun readsPerceptionAsRpeOrNote() {
        val bench = parsed.workouts[0].exercises[0]
        assertEquals(listOf(null, 8.0, 9.5), bench.sets.map { it.rpe })
        assertEquals(8, bench.targetReps)
        val pullUp = parsed.workouts[1].exercises[0].sets.single()
        assertNull(pullUp.rpe)
        assertEquals("hard", pullUp.note)
    }

    @Test
    fun negativeWeightBecomesAssistance() {
        val dips = parsed.workouts[0].exercises[1].sets
        assertEquals(listOf(20.0, 17.5), dips.map { it.assistedKg })
        assertTrue(dips.all { it.weightKg == null })
    }

    @Test
    fun zeroKilogramsStaysZero() {
        val pullUp = parsed.workouts[1].exercises[0].sets.single()
        assertEquals(0.0, pullUp.weightKg)
        assertNull(pullUp.assistedKg)
        assertEquals(6, pullUp.reps)
    }

    @Test
    fun convertsPoundsToKilograms() {
        val row = parsed.workouts[1].exercises[1].sets
        assertEquals(listOf(61.235, 61.235), row.map { it.weightKg })
    }

    @Test
    fun readsTimesInsteadOfReps() {
        val plank = parsed.workouts[1].exercises[2].sets
        assertEquals(listOf(45, 90), plank.map { it.durationSeconds })
        assertTrue(plank.all { it.reps == null && it.weightKg == null })
    }

    @Test
    fun reportsEverySkippedRowWithLineAndReason() {
        assertEquals(
            listOf(
                ImportWarning(ImportWarningReason.NOT_COMPLETED, 8, "0"),
                ImportWarning(ImportWarningReason.INVALID_REPS, 19, "abc"),
                ImportWarning(ImportWarningReason.INVALID_WEIGHT, 20, "heavy"),
                ImportWarning(ImportWarningReason.WRONG_COLUMN_COUNT, 22, "2024-01-12 17:00;1h;Legs"),
                ImportWarning(ImportWarningReason.INVALID_DATE, 23, "2024-02-30 10:00"),
            ),
            parsed.warnings,
        )
        val legPress = parsed.workouts[2].exercises[1].sets.single()
        assertEquals(21, legPress.sourceLine)
    }

    @Test
    fun findsColumnsByHeaderNameInAnyOrderAndSeparator() {
        val csv = """
            Exercise,Reps/Time,Weight,Date,Warmup
            Curl,12,10 kg,2024-05-01 10:00,
            Curl,10,12 kg,2024-05-01 10:00,x
        """.trimIndent()

        val workout = LiftinCsvParser.parse(csv).workouts.single()

        assertNull(workout.durationSeconds)
        assertNull(workout.routine)
        assertEquals(listOf(10.0, 12.0), workout.exercises.single().sets.map { it.weightKg })
        assertEquals(listOf(false, true), workout.exercises.single().sets.map { it.isWarmup })
    }

    @Test
    fun anUnreadableDurationKeepsTheWorkout() {
        val csv = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2024-05-01 10:00;soon;R;Curl;1;;10 kg;12;;
        """.trimIndent()

        val parsed = LiftinCsvParser.parse(csv)

        assertNull(parsed.workouts.single().durationSeconds)
        assertEquals(listOf(ImportWarning(ImportWarningReason.INVALID_DURATION, 2, "soon")), parsed.warnings)
    }

    @Test
    fun implausibleValuesAreSkipped() {
        val csv = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2024-05-01 10:00;1h;R;Curl;1;;1500 kg;12;;
            2024-05-01 10:00;1h;R;Curl;2;;10 kg;5000;;
            2024-05-01 10:00;1h;R;Curl;3;;10 kg;12;;
        """.trimIndent()

        val parsed = LiftinCsvParser.parse(csv)

        assertEquals(1, parsed.setCount)
        assertEquals(listOf(2, 3), parsed.warnings.map { it.line })
        assertTrue(parsed.warnings.all { it.reason == ImportWarningReason.IMPLAUSIBLE_VALUE })
    }

    @Test
    fun refusesTextWithoutLiftinHeader() {
        assertFailsWith<IllegalArgumentException> { LiftinCsvParser.parse("Date,Exercise,Weight,Reps\n") }
    }
}
