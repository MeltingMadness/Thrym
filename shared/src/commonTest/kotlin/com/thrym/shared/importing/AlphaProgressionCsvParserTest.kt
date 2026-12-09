package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlphaProgressionCsvParserTest {

    private val english = AlphaProgressionCsvParser.parse(ImportTextDecoder.decode(ForeignImportFixtures.ALPHA_PROGRESSION_EN_CSV.encodeToByteArray()).text)
    private val german = AlphaProgressionCsvParser.parse(ForeignImportFixtures.ALPHA_PROGRESSION_DE_CSV.removePrefix("﻿"))

    @Test
    fun readsWorkoutBlocksAndSortsThemOldestFirst() {
        assertEquals(ForeignImportFormat.ALPHA_PROGRESSION_CSV, english.format)
        assertEquals(
            listOf(LocalDateTime(2024, 3, 3, 7, 0), LocalDateTime(2024, 3, 5, 18, 10)),
            english.workouts.map { it.startLocal },
        )
        assertEquals(listOf(2100L, 3840L), english.workouts.map { it.durationSeconds })
        assertEquals(listOf("Cardio", "Upper"), english.workouts.map { it.name })
        assertEquals(
            listOf("Standalone workout", "Day 1 · Week 2 · Hypertrophy Block"),
            english.workouts.map { it.routine },
        )
        assertEquals(listOf(16, 1), english.workouts.map { it.sourceLine })
    }

    @Test
    fun splitsExerciseTitlesIntoNameEquipmentAndSingleRepGoal() {
        val upper = english.workouts[1].exercises
        assertEquals(listOf("Bench Press", "Dips", "Lateral Raise"), upper.map { it.name })
        assertEquals(listOf("Barbell", "Bodyweight", "Dumbbells"), upper.map { it.equipment })
        assertEquals(listOf(8, 10, null), upper.map { it.targetReps })
        val cardio = english.workouts[0].exercises
        assertEquals(listOf("Treadmill Run", "Plank"), cardio.map { it.name })
        assertEquals(listOf("Machine", "Bodyweight"), cardio.map { it.equipment })
        assertEquals(listOf(null, null), cardio.map { it.targetReps })
    }

    @Test
    fun readsSignedWeightsAsExtraLoadOrAssistance() {
        val dips = english.workouts[1].exercises[1].sets
        assertEquals(listOf(10.0, null, null), dips.map { it.weightKg })
        assertEquals(listOf(null, 15.0, null), dips.map { it.assistedKg })
        assertEquals(listOf(10, 8, 12), dips.map { it.reps })
    }

    @Test
    fun convertsPoundTables() {
        val raise = english.workouts[1].exercises[2].sets.single()
        assertEquals(9.072, raise.weightKg)
        assertEquals(15, raise.reps)
    }

    @Test
    fun readsCardioAndTimedTables() {
        val (run, plank) = english.workouts[0].exercises
        val runSet = run.sets.single()
        assertEquals(5200.0, runSet.distanceMeters)
        assertEquals(1800, runSet.durationSeconds)
        assertNull(runSet.reps)
        assertEquals(60, plank.sets.single().durationSeconds)
        assertEquals(1, plank.sets.single().reps)
    }

    @Test
    fun skipsEmptySetsAndBlocksWithUnreadableDates() {
        assertEquals(
            listOf(
                ImportWarning(ImportWarningReason.NOT_COMPLETED, 6, "3;-;-"),
                ImportWarning(ImportWarningReason.INVALID_DATE, 24, "2024-02-30 9:00 am"),
                ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, 25, "\"1. Squat · Barbell · 5 reps\""),
                ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, 27, "1;100;5"),
            ),
            english.warnings,
        )
        assertEquals(listOf(60.0, 62.5), english.workouts[1].exercises[0].sets.map { it.weightKg })
        assertTrue(english.workouts.flatMap { it.exercises }.flatMap { it.sets }.none { it.isWarmup })
    }

    @Test
    fun readsTheGermanExport() {
        assertEquals(
            listOf(LocalDateTime(2024, 3, 7, 7, 5), LocalDateTime(2024, 3, 8, 18, 30)),
            german.workouts.map { it.startLocal },
        )
        assertEquals(listOf(3900L, 4200L), german.workouts.map { it.durationSeconds })
        assertEquals(listOf("Beine", "Arme"), german.workouts.map { it.name })
        val (squat, chinUp) = german.workouts[0].exercises
        assertEquals("Kniebeuge", squat.name)
        assertEquals("Langhantel", squat.equipment)
        assertEquals(5, squat.targetReps)
        assertEquals(listOf(80.0, 92.5), squat.sets.map { it.weightKg })
        assertEquals("Klimmzüge", chinUp.name)
        assertNull(chinUp.targetReps)
        assertEquals(7.5, chinUp.sets.single().weightKg)
        val curl = german.workouts[1].exercises.single()
        assertEquals(10, curl.targetReps)
        assertEquals(12.5, curl.sets.single().weightKg)
        assertEquals(emptyList(), german.warnings)
    }

    @Test
    fun aGermanExportSavedAsWindows1252ReadsTheSame() {
        val bytes = windows1252(ForeignImportFixtures.ALPHA_PROGRESSION_DE_CSV.removePrefix("﻿"))

        val decoded = ImportTextDecoder.decode(bytes)

        assertEquals(ImportTextEncoding.WINDOWS_1252, decoded.encoding)
        assertEquals(german, AlphaProgressionCsvParser.parse(decoded.text))
    }

    @Test
    fun usesTheLastColumnLineForATableWithoutOne() {
        val csv = """
            "Legs · Standalone workout";"2024-06-01 10:00";"40 min"
            "1. Squat · Barbell · 5 reps"
            #;LB;REPS
            1;100;5
            "2. Lunge · Dumbbells"
            1;20;10
        """.trimIndent()

        val workout = AlphaProgressionCsvParser.parse(csv).workouts.single()

        assertEquals(listOf(45.359, 9.072), workout.exercises.map { it.sets.single().weightKg })
    }

    @Test
    fun readsExerciseLinesPaddedByASpreadsheet() {
        val csv = """
            "Legs · Standalone workout";"2024-06-01 10:00";"40 min";
            "1. Squat · Barbell · 5 reps";;
            #;KG;REPS
            1;100;5
            "2. Lunge · Dumbbells";;
            1;20;10
        """.trimIndent()

        val parsed = AlphaProgressionCsvParser.parse(csv)

        assertEquals(emptyList(), parsed.warnings)
        val exercises = parsed.workouts.single().exercises
        assertEquals(listOf("Squat", "Lunge"), exercises.map { it.name })
        assertEquals(listOf(100.0, 20.0), exercises.map { it.sets.single().weightKg })
    }

    @Test
    fun setsAfterAnUnreadableLineDoNotLandOnThePreviousExercise() {
        val csv = """
            "Legs · Standalone workout";"2024-06-01 10:00";"40 min"
            "1. Squat · Barbell"
            #;KG;REPS
            1;100;5
            "1a. Lunge · Dumbbells";"note";"x"
            1;20;10
            "3. Leg Curl · Machine"
            1;30;12
        """.trimIndent()

        val parsed = AlphaProgressionCsvParser.parse(csv)

        val exercises = parsed.workouts.single().exercises
        assertEquals(listOf("Squat", "Leg Curl"), exercises.map { it.name })
        assertEquals(listOf(listOf(100.0), listOf(30.0)), exercises.map { ex -> ex.sets.map { it.weightKg } })
        assertEquals(
            listOf(ImportWarningReason.UNKNOWN_LINE, ImportWarningReason.ROW_OUTSIDE_WORKOUT),
            parsed.warnings.map { it.reason },
        )
        assertEquals(listOf(5, 6), parsed.warnings.map { it.line })
    }

    @Test
    fun aWorkoutWhoseTitleIsANumberIsStillAWorkout() {
        val csv = """
            "5";"2024-06-01 10:00";"40 min"
            "1. Squat · Barbell"
            #;KG;REPS
            1;100;5
        """.trimIndent()

        val workout = AlphaProgressionCsvParser.parse(csv).workouts.single()

        assertEquals("5", workout.name)
        assertEquals(1, workout.setCount)
    }

    @Test
    fun aWorkoutWithoutSetsIsReportedAndLeftOut() {
        val csv = """
            "Rest · Standalone workout";"2024-06-01 10:00";"5 min"
            "1. Squat · Barbell"
            #;KG;REPS
            1;-;-
        """.trimIndent()

        val parsed = AlphaProgressionCsvParser.parse(csv)

        assertEquals(emptyList(), parsed.workouts)
        assertEquals(
            listOf(ImportWarningReason.NOT_COMPLETED, ImportWarningReason.EMPTY_WORKOUT),
            parsed.warnings.map { it.reason },
        )
        assertEquals(1, parsed.warnings.last().line)
    }

    @Test
    fun quotedNamesMayContainTheSeparator() {
        val csv = """
            "Push · Standalone workout";"2024-06-01 10:00";"40 min"
            "1. Floor Press; Close Grip · Barbell · 8 reps"
            #;KG;REPS
            1;60;8;
        """.trimIndent()

        val exercise = AlphaProgressionCsvParser.parse(csv).workouts.single().exercises.single()

        assertEquals("Floor Press; Close Grip", exercise.name)
        assertEquals(60.0, exercise.sets.single().weightKg)
    }

    @Test
    fun refusesThousandsSeparatorsAndExponents() {
        val csv = """
            "Push · Standalone workout";"2024-06-01 10:00";"40 min"
            "1. Leg Extension · Machine"
            #;KG;REPS
            1;1.234,5;12
            2;40;1e3
            3;40;12
        """.trimIndent()

        val parsed = AlphaProgressionCsvParser.parse(csv)

        assertEquals(1, parsed.setCount)
        assertEquals(
            listOf(ImportWarningReason.INVALID_WEIGHT, ImportWarningReason.INVALID_REPS),
            parsed.warnings.map { it.reason },
        )
    }

    private fun windows1252(text: String): ByteArray {
        val special = mapOf('–' to 0x96, '€' to 0x80)
        return ByteArray(text.length) { index ->
            val char = text[index]
            val code = special[char] ?: char.code.also { require(it < 0x100) { "not in Windows-1252: $char" } }
            code.toByte()
        }
    }
}
