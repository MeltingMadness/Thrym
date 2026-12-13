package com.thrym.shared.plans.templates

import com.thrym.shared.plans.templates.PlanTemplateIncrement.LARGE
import com.thrym.shared.plans.templates.PlanTemplateIncrement.SMALL

/**
 * The programs under "Vorlagen", in the order of the list (easiest first).
 *
 * To add one: append it here with a new id, use canonical names of built-in exercises, and add
 * its texts and any new day code on both platforms. An id or day code never changes afterwards;
 * plans that were already created are independent copies.
 */
object PlanTemplateCatalog {
    val templates: List<PlanTemplate> = listOf(
        PlanTemplate(
            id = "ganzkoerper_2",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.BEGINNER,
            minDaysPerWeek = 2,
            maxDaysPerWeek = 2,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "workout_a",
                    exercise("Kniebeuge (Langhantel)", 3, 5..10, 180, LARGE),
                    exercise("Bankdrücken (Langhantel)", 3, 5..10, 180),
                    exercise("Rumänisches Kreuzheben", 3, 5..10, 150, LARGE),
                    exercise("Langhantelrudern", 3, 5..10, 150),
                ),
                workout(
                    "workout_b",
                    exercise("Kreuzheben", 3, 5..10, 180, LARGE),
                    exercise("Schulterdrücken (Langhantel)", 3, 5..10, 180),
                    exercise("Frontkniebeuge", 3, 5..10, 150, LARGE),
                    exercise("Latzug breit", 3, 5..10, 120),
                ),
            ),
        ),
        PlanTemplate(
            id = "ganzkoerper_3",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 3,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "workout_a",
                    exercise("Kniebeuge (Langhantel)", 4, 6..8, 180, LARGE),
                    exercise("Bankdrücken (Langhantel)", 4, 6..8, 180),
                    exercise("Langhantelrudern", 3, 8..10, 120),
                    exercise("Rumänisches Kreuzheben", 3, 8..10, 120, LARGE),
                    exercise("Seitheben (Kurzhantel)", 3, 12..15, 60),
                    exercise("Trizepsdrücken Seil", 2, 10..12, 60),
                ),
                workout(
                    "workout_b",
                    exercise("Klimmzug", 4, 6..8, 150),
                    exercise("Schulterdrücken (Langhantel)", 3, 6..8, 150),
                    exercise("Beinpresse", 3, 10..12, 120, LARGE),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Beinbeuger liegend", 4, 10..12, 90),
                    exercise("Langhantelcurls", 2, 10..12, 60),
                ),
                workout(
                    "workout_c",
                    exercise("Kreuzheben", 3, 5, 180, LARGE),
                    exercise("Bankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Kabelrudern sitzend", 3, 10..12, 90),
                    exercise("Bulgarische Kniebeuge", 3, 8..10, 90),
                    exercise("Seitheben (Kurzhantel)", 2, 12..15, 60),
                    exercise("Trizepsstrecken über Kopf (Kabel)", 2, 10..12, 60),
                    exercise("Wadenheben stehend (Maschine)", 3, 10..12, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "fuenf_mal_fuenf",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.BEGINNER,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 3,
            goals = listOf(PlanTemplateGoal.STRENGTH),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "workout_a",
                    exercise("Kniebeuge (Langhantel)", 5, 5, 180, LARGE),
                    exercise("Bankdrücken (Langhantel)", 5, 5, 180),
                    exercise("Langhantelrudern", 5, 5, 180),
                ),
                workout(
                    "workout_b",
                    exercise("Kniebeuge (Langhantel)", 5, 5, 180, LARGE),
                    exercise("Schulterdrücken (Langhantel)", 5, 5, 180),
                    exercise("Kreuzheben", 1, 5, 180, LARGE),
                ),
            ),
        ),
        PlanTemplate(
            id = "wkm",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.BEGINNER,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 3,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "te_1",
                    exercise("Kniebeuge (Langhantel)", 3, 8..12, 180, LARGE),
                    exercise("Bankdrücken (Langhantel)", 3, 8..12, 180),
                    exercise("Langhantelrudern", 3, 8..12, 180),
                ),
                workout(
                    "te_2",
                    exercise("Kreuzheben", 3, 8..12, 180, LARGE),
                    exercise("Schulterdrücken (Langhantel)", 3, 8..12, 180),
                    exercise("Latzug eng", 3, 8..12, 180),
                ),
            ),
        ),
        PlanTemplate(
            // T1, T2 and T3 of each day. T3 (3 x 15) goes up at 15 + 15 + 25 = 55 reps, the total
            // of the original rule "25 reps in the last set". Until then the coach counts misses,
            // although 3 x 15 is the plan, so T3 waits as long as possible before it backs off.
            id = "gzclp",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.BEGINNER,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.STRENGTH),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "day_1",
                    exercise("Kniebeuge (Langhantel)", 5, 3, 240, LARGE),
                    exercise("Bankdrücken (Langhantel)", 3, 10, 150),
                    exercise("Latzug breit", 3, 15, 90, totalReps = 55),
                ),
                workout(
                    "day_2",
                    exercise("Schulterdrücken (Langhantel)", 5, 3, 240),
                    exercise("Kreuzheben", 3, 10, 150, LARGE),
                    exercise("Kurzhantelrudern", 3, 15, 90, totalReps = 55),
                ),
                workout(
                    "day_3",
                    exercise("Bankdrücken (Langhantel)", 5, 3, 240),
                    exercise("Kniebeuge (Langhantel)", 3, 10, 150, LARGE),
                    exercise("Latzug breit", 3, 15, 90, totalReps = 55),
                ),
                workout(
                    "day_4",
                    exercise("Kreuzheben", 5, 3, 240, LARGE),
                    exercise("Schulterdrücken (Langhantel)", 3, 10, 150),
                    exercise("Kurzhantelrudern", 3, 15, 90, totalReps = 55),
                ),
            ),
        ),
        PlanTemplate(
            // The 5/3/1 wave and 5 x 5 at the weight of its first set in one card, then 50 reps each of
            // a push, a pull and a leg exercise. Those three are only a suggestion.
            id = "fuenf_drei_eins_einsteiger",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.BEGINNER,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 3,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                fiveThreeOneDay("day_1", waveWithFiveByFive("Kniebeuge (Langhantel)", LARGE), waveWithFiveByFive("Bankdrücken (Langhantel)")),
                fiveThreeOneDay("day_2", waveWithFiveByFive("Kreuzheben", LARGE), waveWithFiveByFive("Schulterdrücken (Langhantel)")),
                fiveThreeOneDay("day_3", waveWithFiveByFive("Bankdrücken (Langhantel)"), waveWithFiveByFive("Kniebeuge (Langhantel)", LARGE)),
            ),
        ),
        PlanTemplate(
            id = "ppl_3",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 6,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "push",
                    exercise("Bankdrücken (Langhantel)", 3, 6..10, 150),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Schulterdrücken (Kurzhantel)", 3, 10..12, 120),
                    exercise("Cable Fly", 3, 12..15, 60),
                    exercise("Seitheben (Kurzhantel)", 3, 12..15, 60),
                    exercise("Trizepsdrücken Seil", 3, 12..15, 60),
                ),
                workout(
                    "pull",
                    exercise("Langhantelrudern", 3, 6..10, 150),
                    exercise("Latzug breit", 3, 8..12, 120),
                    exercise("Kabelrudern sitzend", 3, 10..12, 120),
                    exercise("Shrugs (Kurzhantel)", 3, 10..12, 90),
                    exercise("Langhantelcurls", 3, 12..15, 60),
                    exercise("Face Pulls", 3, 15..20, 60),
                ),
                workout(
                    "legs",
                    exercise("Kniebeuge (Langhantel)", 3, 6..10, 180, LARGE),
                    exercise("Rumänisches Kreuzheben (Kurzhantel)", 3, 10..12, 120),
                    exercise("Beinstrecker", 3, 12..15, 90),
                    exercise("Beinbeuger sitzend", 3, 12..15, 90),
                    exercise("Wadenheben sitzend", 3, 12..15, 60),
                    exercise("Cable Crunch", 3, 15..20, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "ppl_kurzhantel",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 6,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.HOME,
            workouts = listOf(
                workout(
                    "push",
                    exercise("Bankdrücken (Kurzhantel)", 3, 8..12, 90),
                    exercise("Fliegende (Kurzhantel)", 3, 8..12, 90),
                    exercise("Arnold Press", 3, 8..12, 90),
                    exercise("Trizepsstrecken über Kopf (Kurzhantel)", 3, 8..12, 90),
                    exercise("Beinheben hängend", 3, 8..12, 90),
                ),
                workout(
                    "pull",
                    exercise("Klimmzug", 3, 8..12, 90),
                    exercise("Kurzhantelrudern", 3, 8..12, 90),
                    exercise("Reverse Fly (Kurzhantel)", 3, 8..12, 90),
                    exercise("Kurzhantelcurls", 3, 8..12, 90),
                    exercise("Shrugs (Kurzhantel)", 3, 8..12, 90),
                    exercise("Beinheben hängend", 3, 8..12, 90),
                ),
                workout(
                    "legs",
                    exercise("Goblet Squat", 3, 8..12, 90),
                    exercise("Ausfallschritte (Kurzhantel)", 3, 8..12, 90),
                    exercise("Rumänisches Kreuzheben einbeinig (Kurzhantel)", 3, 8..12, 90),
                    exercise("Wadenheben stehend (Kurzhantel)", 3, 8..12, 90),
                    exercise("Beinheben hängend", 3, 8..12, 90),
                ),
            ),
        ),
        PlanTemplate(
            id = "bodyweight",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 3,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.HOME,
            workouts = listOf(
                workout(
                    "full_body",
                    exercise("Klimmzug", 3, 5..8, 90, superset = 1),
                    exercise("Kniebeuge (Körpergewicht)", 3, 5..8, 90, superset = 1),
                    exercise("Dips (Brust)", 3, 5..8, 90, superset = 2),
                    exercise("Rumänisches Kreuzheben einbeinig (Kurzhantel)", 3, 5..8, 90, superset = 2),
                    exercise("Rudern im Hang", 3, 5..8, 90, superset = 3),
                    exercise("Liegestütze", 3, 5..8, 90, superset = 3),
                    exercise("Ab-Roller", 3, 8..12, 60),
                    exercise("Beinheben liegend", 3, 8..12, 60),
                    exercise("Hyperextension", 3, 8..12, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "ok_uk_4",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 2,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "lower",
                    exercise("Kniebeuge (Langhantel)", 3, 6..8, 180, LARGE),
                    exercise("Rumänisches Kreuzheben", 3, 6..8, 180, LARGE),
                    exercise("Beinpresse", 2, 10..12, 120, LARGE),
                    exercise("Beinbeuger liegend", 2, 10..12, 120),
                    exercise("Wadenheben stehend (Maschine)", 3, 6..8, 180),
                    exercise("Wadenheben sitzend", 2, 10..12, 120),
                ),
                workout(
                    "upper",
                    exercise("Bankdrücken (Langhantel)", 3, 6..8, 180),
                    exercise("Langhantelrudern", 3, 6..8, 180),
                    exercise("Schrägbankdrücken (Langhantel)", 2, 10..12, 120),
                    exercise("Latzug breit", 2, 10..12, 120),
                    exercise("Trizepsdrücken am Kabel", 2, 12..15, 90),
                    exercise("Langhantelcurls", 2, 12..15, 90),
                ),
            ),
        ),
        PlanTemplate(
            id = "phul",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 4,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "upper_power",
                    exercise("Bankdrücken (Langhantel)", 3, 3..5, 180),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 6..10, 120),
                    exercise("Langhantelrudern", 3, 3..5, 180),
                    exercise("Latzug breit", 3, 6..10, 120),
                    exercise("Schulterdrücken (Langhantel)", 2, 5..8, 120),
                    exercise("Langhantelcurls", 2, 6..10, 90),
                    exercise("French Press (SZ-Stange)", 2, 6..10, 90),
                ),
                workout(
                    "lower_power",
                    exercise("Kniebeuge (Langhantel)", 3, 3..5, 240, LARGE),
                    exercise("Kreuzheben", 3, 3..5, 240, LARGE),
                    exercise("Beinpresse", 3, 10..15, 120, LARGE),
                    exercise("Beinbeuger liegend", 3, 6..10, 90),
                    exercise("Wadenheben stehend (Maschine)", 4, 6..10, 90),
                ),
                workout(
                    "upper_hypertrophy",
                    exercise("Schrägbankdrücken (Langhantel)", 3, 8..12, 120),
                    exercise("Fliegende (Kurzhantel)", 3, 8..12, 90),
                    exercise("Kabelrudern sitzend", 3, 8..12, 90),
                    exercise("Kurzhantelrudern", 3, 8..12, 90),
                    exercise("Seitheben (Kurzhantel)", 3, 8..12, 60),
                    exercise("Schrägbankcurls", 3, 8..12, 60),
                    exercise("Trizepsdrücken am Kabel", 3, 8..12, 60),
                ),
                workout(
                    "lower_hypertrophy",
                    exercise("Frontkniebeuge", 3, 8..12, 120, LARGE),
                    exercise("Ausfallschritte (Langhantel)", 3, 8..12, 120),
                    exercise("Beinstrecker", 3, 10..15, 90),
                    exercise("Beinbeuger sitzend", 3, 10..15, 90),
                    exercise("Wadenheben sitzend", 3, 8..12, 60),
                    exercise("Wadenheben an der Beinpresse", 3, 8..12, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "po_beine_4",
            minLevel = PlanTemplateLevel.BEGINNER,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 4,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "lower_a",
                    exercise("Hip Thrust (Langhantel)", 4, 8..12, 150, LARGE),
                    exercise("Kniebeuge (Langhantel)", 3, 6..10, 150, LARGE),
                    exercise("Bulgarische Kniebeuge", 3, 8..12, 90),
                    exercise("Abduktion (Maschine)", 3, 15..20, 60),
                    exercise("Beinbeuger liegend", 2, 10..15, 60),
                ),
                workout(
                    "upper_a",
                    exercise("Bankdrücken (Kurzhantel)", 3, 8..12, 90),
                    exercise("Latzug breit", 3, 8..12, 90),
                    exercise("Schulterdrücken (Kurzhantel)", 3, 8..12, 90),
                    exercise("Kabelrudern sitzend", 3, 10..15, 90),
                    exercise("Glute Kickback (Kabel)", 2, 12..15, 60),
                ),
                workout(
                    "lower_b",
                    exercise("Rumänisches Kreuzheben", 3, 6..10, 150, LARGE),
                    exercise("Glute Bridge (Langhantel)", 3, 10..15, 90, LARGE),
                    exercise("Ausfallschritte (Kurzhantel)", 3, 10..12, 90),
                    exercise("Hyperextension", 3, 12..15, 60),
                ),
                workout(
                    "upper_b",
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 90),
                    exercise("Klimmzug (assistiert)", 3, 6..10, 120),
                    exercise("Seitheben (Kurzhantel)", 3, 12..15, 60),
                    exercise("Reverse Fly (Kurzhantel)", 2, 12..15, 60),
                    exercise("Cable Pull-Through", 2, 12..15, 60),
                ),
            ),
        ),
        PlanTemplate(
            // Known as "Boring But Big": the 5/3/1 wave, then the same exercise 5 x 10 as a card of its own.
            id = "fuenf_drei_eins_volumen",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 4,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "press",
                    wave("Schulterdrücken (Langhantel)"),
                    fiveByTen("Schulterdrücken (Langhantel)"),
                    exercise("Latzug breit", 5, 10, 90),
                ),
                workout(
                    "deadlift",
                    wave("Kreuzheben", LARGE),
                    fiveByTen("Kreuzheben"),
                    exercise("Cable Crunch", 5, 10, 60),
                ),
                workout(
                    "bench",
                    wave("Bankdrücken (Langhantel)"),
                    fiveByTen("Bankdrücken (Langhantel)"),
                    exercise("Latzug breit", 5, 10, 90),
                ),
                workout(
                    "squat",
                    wave("Kniebeuge (Langhantel)", LARGE),
                    fiveByTen("Kniebeuge (Langhantel)"),
                    exercise("Cable Crunch", 5, 10, 60),
                ),
            ),
        ),
        PlanTemplate(
            // Only the bench press of day 3 decides about its training max, day 1 is volume. The
            // second exercises of day 2 to 4 go by the training max of the related big lift.
            id = "nsuns_4",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 4,
            maxDaysPerWeek = 4,
            goals = listOf(PlanTemplateGoal.STRENGTH),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "day_1",
                    percentSets(
                        "Bankdrücken (Langhantel)", 180,
                        sets(8 to 65, 6 to 75, 4 to 85, 4 to 85, 4 to 85, 5 to 80, 6 to 75, 7 to 70, 8 to 65, amrap = setOf(9)),
                    ),
                    afterEveryWorkout("Schulterdrücken (Langhantel)", 120, secondSets(6 to 50, 5 to 60, top = 70)),
                ),
                workout(
                    "day_2",
                    afterEveryWorkout(
                        "Kniebeuge (Langhantel)", 180,
                        sets(5 to 75, 3 to 85, 1 to 95, 3 to 90, 3 to 85, 3 to 80, 5 to 75, 5 to 70, 5 to 65, amrap = setOf(3, 9)),
                    ),
                    percentSets("Sumo Kreuzheben", 120, secondSets(5 to 50, 5 to 60, top = 70), of = "Kreuzheben"),
                ),
                workout(
                    "day_3",
                    afterEveryWorkout(
                        "Bankdrücken (Langhantel)", 180,
                        sets(5 to 75, 3 to 85, 1 to 95, 3 to 90, 5 to 85, 3 to 80, 5 to 75, 3 to 70, 5 to 65, amrap = setOf(3, 9)),
                    ),
                    percentSets("Enges Bankdrücken", 120, secondSets(6 to 40, 5 to 50, top = 60), of = "Bankdrücken (Langhantel)"),
                ),
                workout(
                    "day_4",
                    afterEveryWorkout(
                        "Kreuzheben", 180,
                        sets(5 to 75, 3 to 85, 1 to 95, 3 to 90, 3 to 85, 3 to 80, 3 to 75, 3 to 70, 3 to 65, amrap = setOf(3, 9)),
                    ),
                    percentSets("Frontkniebeuge", 120, secondSets(5 to 35, 5 to 45, top = 55), of = "Kniebeuge (Langhantel)"),
                ),
            ),
        ),
        PlanTemplate(
            id = "ppl_ok_uk_5",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 5,
            maxDaysPerWeek = 5,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "push",
                    exercise("Bankdrücken (Langhantel)", 3, 6..10, 150),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Cable Fly", 2, 12..15, 60),
                    exercise("Seitheben (Kurzhantel)", 3, 12..15, 60),
                    exercise("Trizepsdrücken Seil", 3, 10..15, 60),
                ),
                workout(
                    "pull",
                    exercise("Langhantelrudern", 3, 6..10, 150),
                    exercise("Latzug breit", 3, 8..12, 120),
                    exercise("Kabelrudern sitzend", 2, 10..12, 90),
                    exercise("Face Pulls", 3, 15..20, 60),
                    exercise("SZ-Curls", 3, 8..12, 60),
                ),
                workout(
                    "legs",
                    exercise("Kniebeuge (Langhantel)", 3, 6..10, 180, LARGE),
                    exercise("Rumänisches Kreuzheben", 3, 8..12, 120, LARGE),
                    exercise("Beinpresse", 2, 10..15, 120, LARGE),
                    exercise("Beinbeuger sitzend", 2, 12..15, 60),
                    exercise("Wadenheben stehend (Maschine)", 3, 10..15, 60),
                ),
                workout(
                    "upper",
                    exercise("Schulterdrücken (Langhantel)", 3, 5..8, 150),
                    exercise("Klimmzug", 3, 6..10, 150),
                    exercise("Bankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Kurzhantelrudern", 3, 8..12, 90),
                    exercise("Hammercurls", 2, 10..12, 60),
                    exercise("Trizepsstrecken über Kopf (Kabel)", 2, 10..12, 60),
                ),
                workout(
                    "lower",
                    exercise("Kreuzheben", 3, 4..6, 180, LARGE),
                    exercise("Frontkniebeuge", 3, 6..10, 150, LARGE),
                    exercise("Beinstrecker", 2, 12..15, 60),
                    exercise("Beinbeuger liegend", 2, 10..15, 60),
                    exercise("Wadenheben sitzend", 3, 12..15, 60),
                    exercise("Beinheben hängend", 3, 10..15, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "phat",
            minLevel = PlanTemplateLevel.ADVANCED,
            maxLevel = PlanTemplateLevel.ADVANCED,
            minDaysPerWeek = 5,
            maxDaysPerWeek = 5,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "upper_power",
                    exercise("Langhantelrudern", 3, 3..5, 180),
                    exercise("Klimmzug", 2, 6..10, 120),
                    exercise("Latzug breit", 2, 6..10, 120),
                    exercise("Bankdrücken (Kurzhantel)", 3, 3..5, 180),
                    exercise("Dips (Brust)", 2, 6..10, 120),
                    exercise("Schulterdrücken (Kurzhantel)", 3, 6..10, 120),
                    exercise("SZ-Curls", 3, 6..10, 90),
                    exercise("French Press (SZ-Stange)", 3, 6..10, 90),
                ),
                workout(
                    "lower_power",
                    exercise("Kniebeuge (Langhantel)", 3, 3..5, 240, LARGE),
                    exercise("Hackenschmidt", 2, 6..10, 120, LARGE),
                    exercise("Beinstrecker", 2, 6..10, 90),
                    exercise("Rumänisches Kreuzheben", 3, 5..8, 150, LARGE),
                    exercise("Beinbeuger liegend", 2, 6..10, 90),
                    exercise("Wadenheben stehend (Maschine)", 3, 6..10, 90),
                    exercise("Wadenheben sitzend", 2, 6..10, 90),
                ),
                workout(
                    "back_shoulders",
                    speedSets("Langhantelrudern"),
                    exercise("Latzug breit", 3, 8..12, 90),
                    exercise("Kabelrudern sitzend", 3, 8..12, 90),
                    exercise("Shrugs (Kurzhantel)", 2, 12..15, 60),
                    exercise("Latzug eng", 2, 15..20, 60),
                    exercise("Schulterdrücken (Kurzhantel)", 3, 8..12, 90),
                    exercise("Aufrechtes Rudern", 2, 12..15, 60),
                    exercise("Seitheben (Kurzhantel)", 3, 12..20, 60),
                ),
                workout(
                    "legs_hypertrophy",
                    speedSets("Kniebeuge (Langhantel)"),
                    exercise("Hackenschmidt", 3, 8..12, 120, LARGE),
                    exercise("Beinpresse", 2, 12..15, 120, LARGE),
                    exercise("Beinstrecker", 3, 15..20, 60),
                    exercise("Rumänisches Kreuzheben", 3, 8..12, 120, LARGE),
                    exercise("Beinbeuger liegend", 2, 12..15, 60),
                    exercise("Beinbeuger sitzend", 2, 15..20, 60),
                    exercise("Wadenheben an der Beinpresse", 4, 10..15, 60),
                    exercise("Wadenheben sitzend", 3, 15..20, 60),
                ),
                workout(
                    "chest_arms",
                    speedSets("Bankdrücken (Kurzhantel)"),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Brustpresse (Maschine)", 3, 12..15, 90),
                    exercise("Cable Fly obere Brust", 2, 15..20, 60),
                    exercise("Preacher Curls (SZ-Stange)", 3, 8..12, 90),
                    exercise("Konzentrationscurls", 2, 12..15, 60),
                    exercise("Kabelcurls", 2, 15..20, 60),
                    exercise("Trizepsstrecken über Kopf (Kurzhantel)", 3, 8..12, 90),
                    exercise("Trizepsdrücken Seil", 2, 12..15, 60),
                    exercise("Kickbacks (Kurzhantel)", 2, 15..20, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "split_5",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 5,
            maxDaysPerWeek = 5,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "chest",
                    exercise("Bankdrücken (Langhantel)", 4, 8..12, 120),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 10..12, 90),
                    exercise("Dips (Brust)", 3, 8..12, 90),
                    exercise("Fliegende (Kurzhantel)", 3, 10..15, 60),
                    exercise("Cable Fly", 3, 12..15, 60),
                ),
                workout(
                    "back",
                    exercise("Kreuzheben", 3, 5..8, 180, LARGE),
                    exercise("Langhantelrudern", 4, 8..12, 120),
                    exercise("Latzug breit", 3, 10..12, 90),
                    exercise("Kabelrudern sitzend", 3, 10..12, 90),
                    exercise("Überzüge (Kurzhantel)", 3, 12..15, 60),
                ),
                workout(
                    "shoulders",
                    exercise("Schulterdrücken (Langhantel)", 4, 8..12, 120),
                    exercise("Arnold Press", 3, 10..12, 90),
                    exercise("Seitheben (Kurzhantel)", 4, 12..15, 60),
                    exercise("Face Pulls", 3, 12..15, 60),
                    exercise("Shrugs (Kurzhantel)", 4, 10..15, 60),
                ),
                workout(
                    "legs",
                    exercise("Kniebeuge (Langhantel)", 4, 8..12, 120, LARGE),
                    exercise("Rumänisches Kreuzheben", 3, 10..12, 90, LARGE),
                    exercise("Beinpresse", 3, 10..15, 90, LARGE),
                    exercise("Beinstrecker", 3, 12..15, 60),
                    exercise("Beinbeuger sitzend", 3, 12..15, 60),
                    exercise("Wadenheben stehend (Maschine)", 4, 12..20, 60),
                ),
                workout(
                    "arms",
                    exercise("Langhantelcurls", 3, 10..12, 60),
                    exercise("French Press (SZ-Stange)", 3, 10..12, 60),
                    exercise("Hammercurls", 3, 10..12, 60),
                    exercise("Trizepsdrücken am Kabel", 3, 10..12, 60),
                    exercise("Preacher Curls (SZ-Stange)", 3, 12..15, 60),
                    exercise("Trizepsstrecken über Kopf (Kurzhantel)", 3, 12..15, 60),
                ),
            ),
        ),
        PlanTemplate(
            // The leg day appears twice because the rotation counts per plan, not per position.
            id = "ppl_6",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 6,
            maxDaysPerWeek = 6,
            goals = listOf(PlanTemplateGoal.STRENGTH, PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "pull_a",
                    exercise("Kreuzheben", 1, 5, 240, LARGE),
                    exercise("Latzug breit", 3, 8..12, 120),
                    exercise("Kabelrudern sitzend", 3, 8..12, 120),
                    exercise("Face Pulls", 5, 15..20, 60),
                    exercise("Hammercurls", 4, 8..12, 60),
                    exercise("Kurzhantelcurls", 4, 8..12, 60),
                ),
                workout(
                    "push_a",
                    exercise("Bankdrücken (Langhantel)", 5, 5, 180),
                    exercise("Schulterdrücken (Langhantel)", 3, 8..12, 120),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Trizepsdrücken am Kabel", 3, 8..12, 60, superset = 1),
                    exercise("Seitheben (Kurzhantel)", 3, 15..20, 60, superset = 1),
                    exercise("Trizepsstrecken über Kopf (Kabel)", 3, 8..12, 60, superset = 2),
                    exercise("Seitheben (Kabel)", 3, 15..20, 60, superset = 2),
                ),
                workout(
                    "legs_a",
                    exercise("Kniebeuge (Langhantel)", 3, 5, 180, LARGE),
                    exercise("Rumänisches Kreuzheben", 3, 8..12, 120, LARGE),
                    exercise("Beinpresse", 3, 8..12, 120, LARGE),
                    exercise("Beinbeuger liegend", 3, 8..12, 90),
                    exercise("Wadenheben stehend (Maschine)", 5, 8..12, 60),
                ),
                workout(
                    "pull_b",
                    exercise("Langhantelrudern", 5, 5, 180),
                    exercise("Latzug breit", 3, 8..12, 120),
                    exercise("Kabelrudern sitzend", 3, 8..12, 120),
                    exercise("Face Pulls", 5, 15..20, 60),
                    exercise("Hammercurls", 4, 8..12, 60),
                    exercise("Kurzhantelcurls", 4, 8..12, 60),
                ),
                workout(
                    "push_b",
                    exercise("Schulterdrücken (Langhantel)", 5, 5, 180),
                    exercise("Bankdrücken (Langhantel)", 3, 8..12, 120),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 8..12, 120),
                    exercise("Trizepsdrücken am Kabel", 3, 8..12, 60, superset = 1),
                    exercise("Seitheben (Kurzhantel)", 3, 15..20, 60, superset = 1),
                    exercise("Trizepsstrecken über Kopf (Kabel)", 3, 8..12, 60, superset = 2),
                    exercise("Seitheben (Kabel)", 3, 15..20, 60, superset = 2),
                ),
                workout(
                    "legs_b",
                    exercise("Kniebeuge (Langhantel)", 3, 5, 180, LARGE),
                    exercise("Rumänisches Kreuzheben", 3, 8..12, 120, LARGE),
                    exercise("Beinpresse", 3, 8..12, 120, LARGE),
                    exercise("Beinbeuger liegend", 3, 8..12, 90),
                    exercise("Wadenheben stehend (Maschine)", 5, 8..12, 60),
                ),
            ),
        ),
        PlanTemplate(
            id = "arnold_6",
            minLevel = PlanTemplateLevel.INTERMEDIATE,
            maxLevel = PlanTemplateLevel.INTERMEDIATE,
            minDaysPerWeek = 3,
            maxDaysPerWeek = 6,
            goals = listOf(PlanTemplateGoal.HYPERTROPHY),
            equipment = PlanTemplateEquipment.GYM,
            workouts = listOf(
                workout(
                    "chest_back",
                    exercise("Bankdrücken (Langhantel)", 4, 8..12, 120),
                    exercise("Schrägbankdrücken (Kurzhantel)", 3, 10..12, 90),
                    exercise("Überzüge (Kurzhantel)", 3, 10..12, 60),
                    exercise("Klimmzug", 4, 8..12, 90),
                    exercise("Langhantelrudern", 4, 10..12, 90),
                    exercise("Kreuzheben", 3, 8..12, 120, LARGE),
                    exercise("Crunch", 3, 12..15, 60),
                ),
                workout(
                    "shoulders_arms",
                    exercise("Schulterdrücken (Langhantel)", 4, 8..12, 120),
                    exercise("Seitheben (Kurzhantel)", 3, 10..15, 60),
                    exercise("Aufrechtes Rudern", 3, 10..12, 60),
                    exercise("Langhantelcurls", 3, 10..12, 60),
                    exercise("Schrägbankcurls", 3, 10..12, 60),
                    exercise("Enges Bankdrücken", 3, 10..12, 90),
                    exercise("French Press (SZ-Stange)", 3, 10..12, 60),
                    exercise("Beinheben liegend", 3, 12..15, 60),
                ),
                workout(
                    "legs",
                    exercise("Kniebeuge (Langhantel)", 4, 8..12, 120, LARGE),
                    exercise("Ausfallschritte (Langhantel)", 3, 10..12, 90),
                    exercise("Good Morning", 3, 10..12, 90),
                    exercise("Rumänisches Kreuzheben", 3, 10..12, 90, LARGE),
                    exercise("Wadenheben stehend (Maschine)", 4, 12..20, 60),
                    exercise("Beinheben hängend", 3, 8..12, 60),
                ),
            ),
        ),
    )

    private val byId: Map<String, PlanTemplate> = templates.associateBy { it.id }

    fun find(id: String): PlanTemplate? = byId[id]
}

/** The highest value the progression rules accept. */
private const val MAX_STALL_THRESHOLD = 6

private fun workout(dayCode: String, vararg exercises: PlanTemplateExercise) =
    PlanTemplateWorkout(dayCode, exercises.toList())

/** Fixed reps; with [totalReps] the weight goes up by the reps of all sets together. */
private fun exercise(
    name: String,
    sets: Int,
    reps: Int,
    rest: Int,
    increment: PlanTemplateIncrement = SMALL,
    totalReps: Int? = null,
) = PlanTemplateExercise(
    name, sets, reps, reps, rest, increment,
    totalRepsTarget = totalReps,
    stallThreshold = if (totalReps == null) 3 else MAX_STALL_THRESHOLD,
)

/**
 * 6 x 3 at 65 to 70 percent of the strength day. These reps always succeed, so a scheme would
 * add weight after every workout although only the strength day decides it.
 */
private fun speedSets(name: String) = PlanTemplateExercise(name, 6, 3, 3, 90, SMALL, isManual = true)

/** A rep range: first more reps, then more weight. */
private fun exercise(
    name: String,
    sets: Int,
    reps: IntRange,
    rest: Int,
    increment: PlanTemplateIncrement = SMALL,
    superset: Int? = null,
) = PlanTemplateExercise(name, sets, reps.first, reps.last, rest, increment, supersetGroup = superset)

/** 5/3/1 by week: the last of three top sets is open-ended. */
private val fiveThreeOneWave: List<List<PlanTemplateSet>> = listOf(
    sets(5 to 65, 5 to 75, 5 to 85, amrap = setOf(3)),
    sets(3 to 70, 3 to 80, 3 to 90, amrap = setOf(3)),
    sets(5 to 75, 3 to 85, 1 to 95, amrap = setOf(3)),
).mapIndexed { index, week -> week.map { it.copy(week = index + 1) } }

/** The wave alone; its training max goes up after the three weeks. */
private fun wave(name: String, increment: PlanTemplateIncrement = SMALL) =
    afterEveryCycle(name, increment, fiveThreeOneWave.flatten())

/** The wave, each week followed by 5 x 5 at the percentage of its first set. */
private fun waveWithFiveByFive(name: String, increment: PlanTemplateIncrement = SMALL) =
    afterEveryCycle(name, increment, fiveThreeOneWave.flatMap { week -> week + List(5) { week.first().copy(reps = 5) } })

private fun afterEveryCycle(name: String, increment: PlanTemplateIncrement, sets: List<PlanTemplateSet>) =
    percentSets(name, 180, sets).copy(
        increment = increment,
        stallThreshold = 2,
        isManual = false,
        trainingMaxScheme = PlanTemplateScheme.TM_CYCLE,
    )

private fun fiveByTen(name: String) = percentSets(name, 90, List(5) { PlanTemplateSet(10, 50.0) })

private fun fiveThreeOneDay(dayCode: String, vararg main: PlanTemplateExercise) = workout(
    dayCode,
    *main,
    fiftyReps("Trizepsdrücken am Kabel"),
    fiftyReps("Latzug breit"),
    fiftyReps("Bulgarische Kniebeuge"),
)

/** Unlike the T3 exercises of GZCLP the planned sets reach the total, so three misses are misses. */
private fun fiftyReps(name: String) = exercise(name, 5, 10, 60, totalReps = 50).copy(stallThreshold = 3)

/** The training max goes up after a workout, by one or two small steps, also for the big lifts. */
private fun afterEveryWorkout(name: String, rest: Int, sets: List<PlanTemplateSet>) =
    percentSets(name, rest, sets).copy(isManual = false, trainingMaxScheme = PlanTemplateScheme.TM_AMRAP)

/** Sets in percent of the training max of the exercise, or of another one, that decide about none. */
private fun percentSets(name: String, rest: Int, sets: List<PlanTemplateSet>, of: String? = null) = PlanTemplateExercise(
    exerciseName = name,
    sets = sets.count { it.week == null || it.week == 1 },
    minReps = sets.first().reps,
    maxReps = sets.first().reps,
    restSeconds = rest,
    increment = SMALL,
    isManual = true,
    setTargets = sets,
    trainingMaxOf = of,
)

/** Reps to percent; [amrap] are the numbers of the open-ended sets, from 1. */
private fun sets(vararg sets: Pair<Int, Int>, amrap: Set<Int> = emptySet()): List<PlanTemplateSet> =
    sets.mapIndexed { index, (reps, percent) -> PlanTemplateSet(reps, percent.toDouble(), index + 1 in amrap) }

/** The second exercise of an nSuns day: two lighter sets, then six with changing reps at [top] percent. */
private fun secondSets(first: Pair<Int, Int>, second: Pair<Int, Int>, top: Int): List<PlanTemplateSet> =
    sets(first, second, 3 to top, 5 to top, 7 to top, 4 to top, 6 to top, 8 to top)
