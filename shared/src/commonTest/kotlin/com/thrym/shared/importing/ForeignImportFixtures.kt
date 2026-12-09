package com.thrym.shared.importing

/**
 * Synthetic exports of other apps. They copy the formats, not anyone's data: names, dates and
 * values are made up so every case a parser handles shows up at least once. Line numbers in the
 * tests refer to these texts, so new lines go at the end.
 */
internal object ForeignImportFixtures {

    /**
     * Liftin. Seen in a real export: header, `;`, `kg` with decimal point, negative weights,
     * `x` warm-ups with their own numbering, `38m`/`1h 2m`/`1h`, 0 reps, a name with a trailing
     * space. Assumed (not seen): `lb`/`lbs`, a decimal comma, times in Reps/Time, Perception values.
     */
    val LIFTIN_CSV = """
        Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
        2024-01-08 18:30;1h 2m;Push A;Bench Press;1;x;40 kg;10;;
        2024-01-08 18:30;1h 2m;Push A;Bench Press;1;;62.5 kg;8;8;8
        2024-01-08 18:30;1h 2m;Push A;Bench Press;2;;62.5 kg;7;8;9.5
        2024-01-08 18:30;1h 2m;Push A;Assisted Dip;1;;-20 kg;10;10;
        2024-01-08 18:30;1h 2m;Push A;Assisted Dip;2;;-17.5 kg;8;10;
        2024-01-08 18:30;1h 2m;Push A;Cable Fly ;1;;15 kg;12;12;
        2024-01-08 18:30;1h 2m;Push A;Cable Fly ;2;;15 kg;0;12;
        2024-01-10 07:05;45m;Pull B;Pull-Up;1;;0 kg;6;8;hard
        2024-01-10 07:05;45m;Pull B;Barbell Row;1;;135 lb;8;8;
        2024-01-10 07:05;45m;Pull B;Barbell Row;2;;135 lbs;8;8;
        2024-01-10 07:05;45m;Pull B;Plank;1;;;45s;;
        2024-01-10 07:05;45m;Pull B;Plank;2;;;1:30;;
        2024-01-12 17:00;1h;Legs;Squat;1;x;20 kg;10;;
        2024-01-12 17:00;1h;Legs;Squat;2;x;60 kg;5;;
        2024-01-12 17:00;1h;Legs;Squat;1;;100 kg;5;5;
        2024-01-12 17:00;1h;Legs;Squat;2;;100 kg;5;5;
        2024-01-12 17:00;1h;Legs;Squat;3;;102,5 kg;4;5;
        2024-01-12 17:00;1h;Legs;Leg Press;1;;180 kg;abc;;
        2024-01-12 17:00;1h;Legs;Leg Press;2;;heavy;10;;
        2024-01-12 17:00;1h;Legs;Leg Press;3;;180 kg;12;12;
        2024-01-12 17:00;1h;Legs
        2024-02-30 10:00;30m;Broken;Squat;1;;50 kg;5;;
    """.trimIndent() + "\n"

    /**
     * Alpha Progression, English. Layout from other projects' parsers and fixtures, not from a
     * real export (see docs/features/fremdimport.md): newest workout first, BOM, `+`/`-` weights,
     * `-;-` for a set not done, an LBS table, a cardio table, an unreadable date.
     */
    val ALPHA_PROGRESSION_EN_CSV = "﻿" + """
        "Upper · Day 1 · Week 2 · Hypertrophy Block";"2024-03-05 6:10 pm";"1:04 hr"
        "1. Bench Press · Barbell · 8 reps"
        #;KG;REPS
        1;60;8
        2;62.5;8
        3;-;-
        "2. Dips · Bodyweight · 10 reps"
        #;KG;REPS
        1;+10;10
        2;-15;8
        3;-;12
        "3. Lateral Raise · Dumbbells · 12–15 reps"
        #;LBS;REPS
        1;20;15

        "Cardio · Standalone workout";"2024-03-03 7:00 am";"35 min"
        "1. Treadmill Run · Machine"
        #;KM;MIN.
        1;5,2;30
        "2. Plank · Bodyweight"
        #;SEC;REPS
        1;60;1

        "Garbage · Standalone workout";"2024-02-30 9:00 am";"30 min"
        "1. Squat · Barbell · 5 reps"
        #;KG;REPS
        1;100;5
    """.trimIndent() + "\n"

    /**
     * Alpha Progression, German: `Uhr`, `Std.`/`Min.`, `Wdh.`, decimal commas, both date orders
     * that other projects report.
     */
    val ALPHA_PROGRESSION_DE_CSV = "﻿" + """
        "Beine · Einzelnes Training";"2024-03-07 07:05 Uhr";"1:05 Std."
        "1. Kniebeuge · Langhantel · 5 Wdh."
        #;KG;WDH
        1;80;5
        2;92,5;5
        "2. Klimmzüge · Körpergewicht · 6–8 Wiederholungen"
        #;KG;WDH
        1;+7,5;8

        "Arme · Freies Training";"08.03.2024 18:30 Uhr";"1 Std. 10 Min."
        "1. Bizepscurls · Kurzhanteln · 10 Wdh."
        #;KG;WDH
        1;12,5;10
    """.trimIndent() + "\n"

    /**
     * Boostcamp web-app history, wrapped in `data` as the network tab shows it. Field names from a
     * third-party converter; values made up.
     */
    val BOOSTCAMP_JSON = """
        {"data": {
          "2024-04-01": [{
            "title": "Full Body A", "name": "Week 1 Day 1", "finished_at": "2024-04-01T17:45:00Z",
            "records": [
              {"name": "Bench Press (Barbell)", "equipments": ["Barbell", "Bench"], "target_type": "reps",
               "sets": [
                 {"value": 60, "amount": 8, "weight_unit": "kg", "isWarmup": true},
                 {"value": "80", "amount": "8", "weight_unit": "kg", "rpe": 8},
                 {"value": 80, "amount": 6, "weight_unit": "kg", "skipped": true}
               ]},
              {"name": "Assisted Pull Up", "user_notes": "green band",
               "sets": [{"value": -20, "amount": 8, "weight_unit": "kg"}]},
              {"name": "Plank", "target_type": "time",
               "sets": [
                 {"value": null, "valueEmpty": true, "amount": 60, "time_unit": "sec"},
                 {"amount": 1.5, "time_unit": "min"}
               ]},
              {"name": "Deadlift (Barbell)", "sets": [{"value": 225, "amount": 5, "weight_unit": "lbs"}]}
            ]
          }],
          "2024-04-03": [{
            "title": "Full Body B",
            "records": [{"name": "Squat (Barbell)", "sets": [{"value": 100, "amount": 5}]}]
          }],
          "2024-04-05": [{
            "title": "Nothing done",
            "records": [{"name": "Row", "sets": [{"value": 50, "amount": 0}]}]
          }]
        }}
    """.trimIndent()
}
