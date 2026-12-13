package com.thrym.app.data.seed

import com.thrym.app.data.local.entity.ExerciseEntity

object ExerciseSeedData {

    fun getAll(): List<ExerciseEntity> = listOf(
        // === BRUST ===
        ex("Bankdrücken (Langhantel)", "BRUST", "TRIZEPS,SCHULTERN", "LANGHANTEL"),
        ex("Bankdrücken (Kurzhantel)", "BRUST", "TRIZEPS,SCHULTERN", "KURZHANTEL"),
        ex("Schrägbankdrücken (Langhantel)", "BRUST", "TRIZEPS,SCHULTERN", "LANGHANTEL"),
        ex("Schrägbankdrücken (Kurzhantel)", "BRUST", "TRIZEPS,SCHULTERN", "KURZHANTEL"),
        ex("Negativbankdrücken (Langhantel)", "BRUST", "TRIZEPS", "LANGHANTEL"),
        ex("Fliegende (Kurzhantel)", "BRUST", "", "KURZHANTEL"),
        ex("Cable Fly", "BRUST", "", "KABEL"),
        ex("Cable Fly obere Brust", "BRUST", "SCHULTERN", "KABEL"),
        ex("Butterfly Maschine", "BRUST", "", "MASCHINE"),
        ex("Brustpresse (Maschine)", "BRUST", "TRIZEPS,SCHULTERN", "MASCHINE"),
        ex("Liegestütze", "BRUST", "TRIZEPS,SCHULTERN,CORE", "EIGENGEWICHT"),
        ex("Dips (Brust)", "BRUST", "TRIZEPS,SCHULTERN", "EIGENGEWICHT"),

        // === RÜCKEN ===
        ex("Langhantelrudern", "RUECKEN", "BIZEPS", "LANGHANTEL"),
        ex("Kurzhantelrudern", "RUECKEN", "BIZEPS", "KURZHANTEL"),
        ex("Klimmzug", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
        ex("Klimmzug (Untergriff)", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
        ex("Latzug breit", "RUECKEN", "BIZEPS", "KABEL"),
        ex("Latzug eng", "RUECKEN", "BIZEPS", "KABEL"),
        ex("Kabelrudern sitzend", "RUECKEN", "BIZEPS", "KABEL"),
        ex("T-Bar Rudern", "RUECKEN", "BIZEPS", "LANGHANTEL"),
        ex("Rudermaschine", "RUECKEN", "BIZEPS", "MASCHINE"),
        ex("Kreuzheben", "RUECKEN", "BEINBIZEPS,GESAESS,CORE", "LANGHANTEL"),
        ex("Hyperextension", "RUECKEN", "GESAESS", "EIGENGEWICHT"),
        ex("Face Pulls", "RUECKEN", "SCHULTERN", "KABEL"),
        ex("Einarmiges Kabelziehen", "RUECKEN", "BIZEPS", "KABEL"),

        // === BEINE (Quadrizeps, Beinbizeps; catalog version 3) ===
        ex("Kniebeuge (Langhantel)", "QUADRIZEPS", "GESAESS,CORE", "LANGHANTEL"),
        ex("Frontkniebeuge", "QUADRIZEPS", "CORE,GESAESS", "LANGHANTEL"),
        ex("Rumänisches Kreuzheben", "BEINBIZEPS", "GESAESS,RUECKEN", "LANGHANTEL"),
        ex("Rumänisches Kreuzheben (Kurzhantel)", "BEINBIZEPS", "GESAESS,RUECKEN", "KURZHANTEL"),
        ex("Beinpresse", "QUADRIZEPS", "GESAESS", "MASCHINE"),
        ex("Hackenschmidt", "QUADRIZEPS", "GESAESS", "MASCHINE"),
        ex("Ausfallschritte (Langhantel)", "QUADRIZEPS", "GESAESS", "LANGHANTEL"),
        ex("Ausfallschritte (Kurzhantel)", "QUADRIZEPS", "GESAESS", "KURZHANTEL"),
        ex("Bulgarische Kniebeuge", "QUADRIZEPS", "GESAESS", "KURZHANTEL"),
        ex("Beinstrecker", "QUADRIZEPS", "", "MASCHINE"),
        ex("Beinbeuger liegend", "BEINBIZEPS", "", "MASCHINE"),
        ex("Beinbeuger sitzend", "BEINBIZEPS", "", "MASCHINE"),
        ex("Goblet Squat", "QUADRIZEPS", "GESAESS,CORE", "KURZHANTEL"),
        ex("Sumo Kreuzheben", "GESAESS", "QUADRIZEPS,BEINBIZEPS,RUECKEN", "LANGHANTEL"),

        // === GESÄSS ===
        ex("Hip Thrust (Langhantel)", "GESAESS", "BEINBIZEPS", "LANGHANTEL"),
        ex("Hip Thrust (Maschine)", "GESAESS", "BEINBIZEPS", "MASCHINE"),
        ex("Glute Kickback (Kabel)", "GESAESS", "", "KABEL"),
        ex("Abduktion (Maschine)", "GESAESS", "", "MASCHINE"),

        // === SCHULTERN ===
        ex("Schulterdrücken (Langhantel)", "SCHULTERN", "TRIZEPS", "LANGHANTEL"),
        ex("Schulterdrücken (Kurzhantel)", "SCHULTERN", "TRIZEPS", "KURZHANTEL"),
        ex("Schulterdrücken (Maschine)", "SCHULTERN", "TRIZEPS", "MASCHINE"),
        ex("Seitheben (Kurzhantel)", "SCHULTERN", "", "KURZHANTEL"),
        ex("Seitheben (Kabel)", "SCHULTERN", "", "KABEL"),
        ex("Frontheben", "SCHULTERN", "BRUST", "KURZHANTEL"),
        ex("Aufrechtes Rudern", "SCHULTERN", "BIZEPS", "LANGHANTEL"),
        ex("Arnold Press", "SCHULTERN", "TRIZEPS", "KURZHANTEL"),
        ex("Reverse Fly (Kurzhantel)", "SCHULTERN", "RUECKEN", "KURZHANTEL"),
        ex("Reverse Fly (Maschine)", "SCHULTERN", "RUECKEN", "MASCHINE"),

        // === BIZEPS ===
        ex("Langhantelcurls", "BIZEPS", "UNTERARME", "LANGHANTEL"),
        ex("SZ-Curls", "BIZEPS", "UNTERARME", "LANGHANTEL"),
        ex("Kurzhantelcurls", "BIZEPS", "UNTERARME", "KURZHANTEL"),
        ex("Hammercurls", "BIZEPS", "UNTERARME", "KURZHANTEL"),
        ex("Konzentrationscurls", "BIZEPS", "", "KURZHANTEL"),
        ex("Kabelcurls", "BIZEPS", "UNTERARME", "KABEL"),
        ex("Schrägbankcurls", "BIZEPS", "", "KURZHANTEL"),

        // === TRIZEPS ===
        ex("Trizepsdrücken am Kabel", "TRIZEPS", "", "KABEL"),
        ex("Trizepsdrücken Seil", "TRIZEPS", "", "KABEL"),
        ex("French Press (SZ-Stange)", "TRIZEPS", "", "LANGHANTEL"),
        ex("Stirndrücken (Kurzhantel)", "TRIZEPS", "", "KURZHANTEL"),
        ex("Dips (Trizeps)", "TRIZEPS", "BRUST,SCHULTERN", "EIGENGEWICHT"),
        ex("Kickbacks (Kurzhantel)", "TRIZEPS", "", "KURZHANTEL"),
        ex("Enges Bankdrücken", "TRIZEPS", "BRUST,SCHULTERN", "LANGHANTEL"),

        // === CORE ===
        ex("Plank", "CORE", "", "EIGENGEWICHT"),
        ex("Cable Crunch", "CORE", "", "KABEL"),
        ex("Beinheben hängend", "CORE", "", "EIGENGEWICHT"),
        ex("Beinheben liegend", "CORE", "", "EIGENGEWICHT"),
        ex("Russian Twist", "CORE", "", "EIGENGEWICHT"),
        ex("Ab-Roller", "CORE", "", "EIGENGEWICHT"),
        ex("Seitliches Plank", "CORE", "", "EIGENGEWICHT"),

        // === UNTERARME ===
        ex("Unterarmcurls", "UNTERARME", "", "LANGHANTEL"),
        ex("Reverse Curls", "UNTERARME", "BIZEPS", "LANGHANTEL"),

        // === WADEN ===
        ex("Wadenheben stehend (Maschine)", "WADEN", "", "MASCHINE"),
        ex("Wadenheben sitzend", "WADEN", "", "MASCHINE"),
        ex("Wadenheben an der Beinpresse", "WADEN", "", "MASCHINE"),

        // === NACHTRÄGE ===
        // Later additions go to the end, never into the groups above: a fresh install takes
        // its ids from this order, and they have to match DefaultExerciseCatalog (iOS).
        // Existing installations get them through BuiltInCatalogUpgrades in :shared.
        ex("Antirotations-Kabelzug (einarmig)", "CORE", "RUECKEN", "KABEL"),
        ex("Pallof Press", "CORE", "", "KABEL"),
        ex("Klimmzug (assistiert)", "RUECKEN", "BIZEPS", "ASSISTIERT"),
        ex("Klimmzug (Untergriff, assistiert)", "RUECKEN", "BIZEPS", "ASSISTIERT"),
        ex("Dips (Brust, assistiert)", "BRUST", "TRIZEPS,SCHULTERN", "ASSISTIERT"),
        ex("Dips (Trizeps, assistiert)", "TRIZEPS", "BRUST,SCHULTERN", "ASSISTIERT"),
        ex("Klimmzug (negativ)", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
        ex("Klimmzug (Untergriff, negativ)", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
        ex("Dips (Brust, negativ)", "BRUST", "TRIZEPS,SCHULTERN", "EIGENGEWICHT"),
        ex("Dips (Trizeps, negativ)", "TRIZEPS", "BRUST,SCHULTERN", "EIGENGEWICHT"),
        ex("Liegestütze (negativ)", "BRUST", "TRIZEPS,SCHULTERN,CORE", "EIGENGEWICHT"),
        ex("Schrägbankpresse (Maschine)", "BRUST", "TRIZEPS,SCHULTERN", "MASCHINE"),
        ex("Überzüge (Kurzhantel)", "BRUST", "RUECKEN,TRIZEPS", "KURZHANTEL"),
        ex("Pendlay-Rudern", "RUECKEN", "BIZEPS", "LANGHANTEL"),
        ex("Latdrücken am Kabel", "RUECKEN", "", "KABEL"),
        ex("Rudern im Hang", "RUECKEN", "BIZEPS", "EIGENGEWICHT"),
        ex("Umsetzen", "RUECKEN", "QUADRIZEPS,BEINBIZEPS,GESAESS", "LANGHANTEL"),
        ex("Good Morning", "BEINBIZEPS", "GESAESS,RUECKEN", "LANGHANTEL"),
        ex("Shrugs (Langhantel)", "RUECKEN", "", "LANGHANTEL"),
        ex("Shrugs (Kurzhantel)", "RUECKEN", "", "KURZHANTEL"),
        ex("Push Press", "SCHULTERN", "TRIZEPS,QUADRIZEPS", "LANGHANTEL"),
        ex("Seitheben (Maschine)", "SCHULTERN", "", "MASCHINE"),
        ex("Trizepsstrecken über Kopf (Kurzhantel)", "TRIZEPS", "", "KURZHANTEL"),
        ex("Trizepsstrecken über Kopf (Kabel)", "TRIZEPS", "", "KABEL"),
        ex("Preacher Curls (SZ-Stange)", "BIZEPS", "UNTERARME", "LANGHANTEL"),
        ex("Preacher Curls (Maschine)", "BIZEPS", "UNTERARME", "MASCHINE"),
        ex("Glute Bridge (Langhantel)", "GESAESS", "BEINBIZEPS", "LANGHANTEL"),
        ex("Cable Pull-Through", "GESAESS", "BEINBIZEPS", "KABEL"),
        ex("Adduktion (Maschine)", "GESAESS", "", "MASCHINE"),
        ex("Rumänisches Kreuzheben einbeinig (Kurzhantel)", "BEINBIZEPS", "GESAESS,RUECKEN", "KURZHANTEL"),
        ex("Step-ups (Kurzhantel)", "QUADRIZEPS", "GESAESS", "KURZHANTEL"),
        ex("Kniebeuge (Körpergewicht)", "QUADRIZEPS", "GESAESS,CORE", "EIGENGEWICHT"),
        ex("Nordic Curl", "BEINBIZEPS", "", "EIGENGEWICHT"),
        ex("Wadenheben stehend (Kurzhantel)", "WADEN", "", "KURZHANTEL"),
        ex("Crunch", "CORE", "", "EIGENGEWICHT"),
        ex("Gehen", "QUADRIZEPS", "WADEN,GESAESS", "CARDIO"),
        ex("Steigungsgehen", "GESAESS", "QUADRIZEPS,WADEN,BEINBIZEPS", "CARDIO"),
        ex("Joggen", "QUADRIZEPS", "WADEN,BEINBIZEPS,GESAESS", "CARDIO"),
        ex("Laufband", "QUADRIZEPS", "WADEN,BEINBIZEPS,GESAESS", "CARDIO"),
        ex("Sprintintervalle", "QUADRIZEPS", "BEINBIZEPS,GESAESS,WADEN", "CARDIO"),
        ex("Fahrrad", "QUADRIZEPS", "WADEN,GESAESS", "CARDIO"),
        ex("Ergometer", "QUADRIZEPS", "WADEN,GESAESS", "CARDIO"),
        ex("Air Bike", "QUADRIZEPS", "SCHULTERN,GESAESS,CORE", "CARDIO"),
        ex("Rudergerät", "RUECKEN", "QUADRIZEPS,GESAESS,BIZEPS", "CARDIO"),
        ex("Ski-Ergometer", "RUECKEN", "TRIZEPS,CORE,SCHULTERN", "CARDIO"),
        ex("Crosstrainer", "QUADRIZEPS", "GESAESS,BEINBIZEPS", "CARDIO"),
        ex("Treppensteiger", "QUADRIZEPS", "GESAESS,WADEN", "CARDIO"),
        ex("Seilspringen", "WADEN", "QUADRIZEPS,SCHULTERN", "CARDIO"),
        ex("Schwimmen", "RUECKEN", "SCHULTERN,CORE,TRIZEPS", "CARDIO"),
    )

    private fun ex(
        name: String,
        primary: String,
        secondary: String,
        category: String
    ) = ExerciseEntity(
        name = name,
        primaryMuscleGroup = primary,
        secondaryMuscleGroups = secondary,
        category = category,
        isCustom = false
    )
}
