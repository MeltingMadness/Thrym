package com.thrym.shared.importing

/**
 * Synthetic plan exports of Alpha Progression, written after the layout of a real German export.
 * Plan names, days and the order of the plans are made up; the shapes are those of the real file:
 * BOM and CRLF, quoted fields, the newest plan first, "Tag n · Tag n: NAME", "Tag n · A",
 * "Tag n · Tag n-Oberkörper", drop sets, 0 sets, "1 Satz", supersets and digits in names.
 */
object ForeignPlanImportFixtures {

    private val GERMAN_LINES = listOf(
        "\"Herbstblock · 12 Wochen\";2026-09-10",
        "\"Tag 1 · Tag 1: SCHWERE BEINE & BRUST\"",
        "\"1. Kniebeugen · Langhantel\";\"4 Sätze\";\"8 Wdh\"",
        "\"2. Schräge Brustpresse · Maschine\";\"3 Sätze\";\"10 Wdh\"",
        "\"3. Seitheben · Maschine · Superset 1\";\"3 Sätze\";\"15 Wdh\"",
        "\"4. Wadenheben im Stehen · Maschine · Superset 1\";\"3 Sätze\";\"12 Wdh\"",
        "\"5. Wadenheben im Stehen · Körpergewicht\";\"1 Satz\";\"10 Wdh\"",
        "\"Tag 2 · Tag 2: ZIEHEN\"",
        "\"1. Kreuzheben · Langhantel\";\"4 Sätze\";\"5 Wdh\"",
        "\"2. Rudern mit Brustauflage weit · Maschine\";\"3 Sätze\";\"1 Dropset\";\"8 Wdh\"",
        "\"3. Butterfly Reverse · Maschine · Superset 1\";\"3 Sätze\";\"12 Wdh\"",
        "\"4. Beinheben · Körpergewicht · Superset 1\";\"3 Sätze\";\"15 Wdh\"",
        "\"5. Hammer Curls · Kurzhanteln · Superset 1\";\"3 Sätze\";\"10 Wdh\"",
        "\"6. Beinpresse dual · Maschine\";\"0 Sätze\";\"15 Wdh\"",
        "",
        "\"Sanft A/B · 8 Wochen\";2026-07-28",
        "\"Tag 1 · A\"",
        "\"1. Beinpresse · Maschine\";\"4 Sätze\";\"12 Wdh\"",
        "\"2. Brustpresse · Maschine\";\"3 Sätze\";\"2 Dropsets\";\"10 Wdh\"",
        "\"Tag 2 · B\"",
        "\"1. Latzug · Kabelzug\";\"3 Sätze\";\"10 Wdh\"",
        "\"2. Hyperextensions · Körpergewicht\";\"3 Sätze\";\"12 Wdh\"",
        "",
        "\"Probewoche · 1 Woche\";2025-04-13",
        "\"Tag 1 · Tag 1-Oberkörper\"",
        "\"1. Schrägbankdrücken 20° · Multipresse\";\"5 Sätze\";\"8 Wdh\"",
        "\"2. Klimmzüge · Körpergewicht\";\"0 Sätze\";\"8 Wdh\"",
        "",
    )

    /** Three plans: 2 + 2 + 1 days, 10 + 4 + 1 exercises with sets, 2 with 0 sets, 2 with drop sets. */
    val GERMAN_CSV: String = "﻿" + GERMAN_LINES.joinToString("\r\n")

    /** English export: no BOM, LF, fields partly without quotes, ranges, times and singular units. */
    val ENGLISH_CSV: String = """
        "Push Pull · 6 weeks";2026-02-01
        "Day 1 · Push"
        "1. Bench Press · Barbell";"4 sets";"6-8 reps"
        "2. Cable Fly · Cable · Superset 2";"3 sets";"1 drop set";"12 reps"
        "3. Triceps Pushdown · Cable · Superset 2";"3 sets";"15 reps"
        "Day 2 · Day 2 Pull"
        1. Pull-Up · Bodyweight;3 sets;8 reps
        2. Plank · Bodyweight;1 set;45 sec

        "Single Day · 1 week";2025-12-24
        "Day 1 · Full body"
        "1. Deadlift · Barbell";"2 sets";"2 dropsets";"5 reps"
    """.trimIndent() + "\n"
}
