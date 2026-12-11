package com.thrym.shared.importing

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlphaProgressionPlanCsvParserTest {

    private fun parse(text: String): ParsedPlanImport =
        AlphaProgressionPlanCsvParser.parse(ImportTextDecoder.decode(text.encodeToByteArray()).text)

    @Test
    fun readsTheGermanExportWithBomAndWindowsLineEnds() {
        val parsed = parse(ForeignPlanImportFixtures.GERMAN_CSV)

        assertEquals(ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV, parsed.format)
        assertEquals(emptyList(), parsed.warnings)
        assertEquals(listOf("Herbstblock", "Sanft A/B", "Probewoche"), parsed.plans.map { it.name })
        assertEquals(listOf(12, 8, 1), parsed.plans.map { it.durationWeeks })
        assertEquals(
            listOf(LocalDate(2026, 9, 10), LocalDate(2026, 7, 28), LocalDate(2025, 4, 13)),
            parsed.plans.map { it.startDate },
        )
        assertEquals(listOf(2, 2, 1), parsed.plans.map { it.days.size })
        assertEquals(listOf(1, 16, 24), parsed.plans.map { it.sourceLine })

        val first = parsed.plans[0].days[0]
        assertEquals(1, first.number)
        assertEquals("Tag 1: SCHWERE BEINE & BRUST", first.name)
        assertEquals(
            ImportedPlanExercise(1, "Kniebeugen", "Langhantel", null, 4, 0, ImportedPlanGoal.Reps(8), 3),
            first.exercises[0],
        )
        assertEquals(listOf(null, null, 1, 1, null), first.exercises.map { it.supersetNumber })
        assertEquals(1, first.exercises[4].sets)
        assertEquals("Körpergewicht", first.exercises[4].equipment)

        val pull = parsed.plans[0].days[1]
        assertEquals(1, pull.exercises[1].dropSets)
        assertEquals(3, pull.exercises[1].sets)
        assertEquals(0, pull.exercises[5].sets)
        assertEquals("A", parsed.plans[1].days[0].name)
        assertEquals(2, parsed.plans[1].days[0].exercises[1].dropSets)
        assertEquals("Tag 1-Oberkörper", parsed.plans[2].days[0].name)
        assertEquals("Schrägbankdrücken 20°", parsed.plans[2].days[0].exercises[0].name)
        assertEquals("Multipresse", parsed.plans[2].days[0].exercises[0].equipment)
    }

    @Test
    fun readsTheEnglishExportWithoutBomQuotesOrWindowsLineEnds() {
        val parsed = parse(ForeignPlanImportFixtures.ENGLISH_CSV)

        assertEquals(emptyList(), parsed.warnings)
        assertEquals(listOf("Push Pull", "Single Day"), parsed.plans.map { it.name })
        assertEquals(listOf(6, 1), parsed.plans.map { it.durationWeeks })
        val push = parsed.plans[0].days[0]
        assertEquals("Push", push.name)
        assertEquals(ImportedPlanGoal.Reps(6, 8), push.exercises[0].goal)
        assertEquals(1, push.exercises[1].dropSets)
        assertEquals(listOf(null, 2, 2), push.exercises.map { it.supersetNumber })
        val pull = parsed.plans[0].days[1]
        assertEquals("Day 2 Pull", pull.name)
        assertEquals(ImportedPlanExercise(1, "Pull-Up", "Bodyweight", null, 3, 0, ImportedPlanGoal.Reps(8), 7), pull.exercises[0])
        assertEquals(ImportedPlanGoal.Seconds(45), pull.exercises[1].goal)
        assertEquals(1, pull.exercises[1].sets)
        assertEquals(2, parsed.plans[1].days.single().exercises.single().dropSets)
    }

    @Test
    fun readsSingularsRangesTimesAndOtherDateForms() {
        val parsed = parse(
            """
            "Block · 1 Woche";10.09.2026
            "Tag 3 · Core"
            "1. Plank · Körpergewicht";"2 Sätze";"30-60 Sek"
            "2. Wandsitzen · Körpergewicht";"1 Satz";"2 Min"
            "3. Crunch · Maschine";"3 Sätze";"10–12 Wdh."
            "4. Farmer Walk · Kurzhanteln";"3 Sätze"
            """.trimIndent(),
        )

        assertEquals(emptyList(), parsed.warnings)
        val plan = parsed.plans.single()
        assertEquals(LocalDate(2026, 9, 10), plan.startDate)
        assertEquals(1, plan.durationWeeks)
        val day = plan.days.single()
        assertEquals(3, day.number)
        assertEquals(
            listOf(ImportedPlanGoal.Seconds(30, 60), ImportedPlanGoal.Seconds(120), ImportedPlanGoal.Reps(10, 12), null),
            day.exercises.map { it.goal },
        )
    }

    @Test
    fun reportsWhatItDoesNotUnderstandWithTheLine() {
        val parsed = parse(
            """
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"
            "Block · 4 Wochen";2026-01-05;"extra"
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh";"RIR 2"
            "2. Bankdrücken · Langhantel";"8 Wdh"
            "3. Rudern · Kabelzug";"500 Sätze";"8 Wdh"
            Irgendwas
            "Ohne Datum · 2 Wochen";morgen
            "Tag 1 · B"
            "1. Latzug · Kabelzug";"3 Sätze";"10 Wdh"
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, 1, "\"1. Kniebeugen · Langhantel\";\"3 Sätze\";\"8 Wdh\""),
                ImportWarning(ImportWarningReason.UNKNOWN_VALUE, 2, "extra"),
                ImportWarning(ImportWarningReason.UNKNOWN_VALUE, 4, "RIR 2"),
                ImportWarning(ImportWarningReason.UNKNOWN_LINE, 5, "\"2. Bankdrücken · Langhantel\";\"8 Wdh\""),
                ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, 6, "\"3. Rudern · Kabelzug\";\"500 Sätze\";\"8 Wdh\""),
                ImportWarning(ImportWarningReason.UNKNOWN_LINE, 7, "Irgendwas"),
                ImportWarning(ImportWarningReason.INVALID_DATE, 8, "morgen"),
            ),
            parsed.warnings,
        )
        assertEquals(listOf("Block", "Ohne Datum"), parsed.plans.map { it.name })
        assertEquals(listOf("Kniebeugen"), parsed.plans[0].days.single().exercises.map { it.name })
        assertNull(parsed.plans[1].startDate)
        // The days of a plan with an unreadable date do not land in the previous plan.
        assertEquals(listOf("Latzug"), parsed.plans[1].days.single().exercises.map { it.name })
    }

    @Test
    fun startsANewPlanForAPlanLineWithoutDate() {
        val parsed = parse(
            """
            "Neu · 6 Wochen";2026-09-10
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"

            "Block · 4 Wochen";""
            "Tag 1 · B"
            "1. Latzug · Kabelzug";"3 Sätze";"10 Wdh"

            "Ohne Feld · 2 Wochen"
            "Tag 1 · C"
            "1. Rudern · Kabelzug";"3 Sätze";"10 Wdh"

            Ganz ohne Dauer
            "Tag 1 · D"
            "1. Dips · Körpergewicht";"3 Sätze";"10 Wdh"
            """.trimIndent(),
        )

        assertEquals(emptyList(), parsed.warnings)
        assertEquals(listOf("Neu", "Block", "Ohne Feld", "Ganz ohne Dauer"), parsed.plans.map { it.name })
        assertEquals(listOf(6, 4, 2, null), parsed.plans.map { it.durationWeeks })
        assertEquals(listOf(LocalDate(2026, 9, 10), null, null, null), parsed.plans.map { it.startDate })
        assertEquals(
            listOf(listOf("Kniebeugen"), listOf("Latzug"), listOf("Rudern"), listOf("Dips")),
            parsed.plans.map { plan -> plan.days.single().exercises.map { it.name } },
        )
    }

    @Test
    fun readsDayLinesInOtherFormsAsNewDays() {
        val parsed = parse(
            """
            "Block · 4 Wochen";2026-01-05
            "Tag 1: Push"
            "1. Bankdrücken · Langhantel";"3 Sätze";"8 Wdh"
            "Tag2 · Pull"
            "1. Latzug · Kabelzug";"3 Sätze";"10 Wdh"
            "Day 3 - Legs";"x"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"
            "Tag 4"
            "1. Plank · Körpergewicht";"3 Sätze";"30 Sek"
            """.trimIndent(),
        )

        assertEquals(listOf(ImportWarning(ImportWarningReason.UNKNOWN_VALUE, 6, "x")), parsed.warnings)
        val days = parsed.plans.single().days
        assertEquals(listOf(1, 2, 3, 4), days.map { it.number })
        assertEquals(listOf("Push", "Pull", "Legs", ""), days.map { it.name })
        assertEquals(
            listOf("Bankdrücken", "Latzug", "Kniebeugen", "Plank"),
            days.map { it.exercises.single().name },
        )
    }

    @Test
    fun doesNotAddExercisesAfterAnUnreadableHeaderToTheDayBefore() {
        val parsed = parse(
            """
            "Block · 4 Wochen";2026-01-05
            "Tag 1 · A"
            "1. Bankdrücken · Langhantel";"3 Sätze";"8 Wdh"
            "Woche 1 · B"
            "1. Latzug · Kabelzug";"3 Sätze";"10 Wdh"
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                ImportWarning(ImportWarningReason.UNKNOWN_LINE, 4, "\"Woche 1 · B\""),
                ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, 5, "\"1. Latzug · Kabelzug\";\"3 Sätze\";\"10 Wdh\""),
            ),
            parsed.warnings,
        )
        assertEquals(listOf("Bankdrücken"), parsed.plans.single().days.single().exercises.map { it.name })
    }

    @Test
    fun recognisesPlanAndExerciseLines() {
        assertTrue(AlphaProgressionPlanCsvParser.isPlanLine("\"Herbstblock · 12 Wochen\";2026-09-10"))
        assertTrue(AlphaProgressionPlanCsvParser.isPlanLine("Push · 1 week;2026-09-10"))
        assertEquals(false, AlphaProgressionPlanCsvParser.isPlanLine("\"Push · Standalone workout\";\"2026-03-14 5:45 pm\";\"42 min\""))
        assertEquals(false, AlphaProgressionPlanCsvParser.isPlanLine("\"Herbstblock\";2026-09-10"))
        assertTrue(AlphaProgressionPlanCsvParser.isPlanExerciseLine("\"1. Kniebeugen · Langhantel\";\"4 Sätze\";\"8 Wdh\""))
        assertEquals(false, AlphaProgressionPlanCsvParser.isPlanExerciseLine("\"1. Overhead Press · Barbell · 6 reps\""))
    }
}
