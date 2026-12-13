package com.thrym.shared.catalog

/**
 * Names of one built-in exercise.
 *
 * [canonicalName] is the German name that the database, the iOS store and every backup store for
 * the exercise. It never changes. [englishName] is the English display name; Android shows it from
 * `exercise_names.xml`, iOS from `Exercises.xcstrings`. A test keeps both resources in sync with
 * this table.
 *
 * [aliases] are further names that refer to the same exercise, for example the spelling another
 * app uses in its export. They only serve to recognize the exercise; they are never stored or
 * shown.
 */
data class BuiltInExerciseName(
    val canonicalName: String,
    val englishName: String,
    val aliases: List<String> = emptyList(),
) {
    /** Every name that identifies this exercise: canonical, English and aliases. */
    val allNames: List<String>
        get() = (listOf(canonicalName, englishName) + aliases).distinct()
}

/**
 * Platform-neutral name table of the built-in exercises, in the order of
 * [com.thrym.shared.store.DefaultExerciseCatalog].
 *
 * Shared logic that has to recognize a built-in exercise by name (the catalog upgrades, a future
 * import from other apps) uses this table instead of the platform resources. A new built-in
 * exercise needs an entry here as well.
 */
object BuiltInExerciseNameTable {
    private val whitespace = Regex("\\s+")

    val entries: List<BuiltInExerciseName> = listOf(
        entry("Bankdrücken (Langhantel)", "Bench Press (Barbell)"),
        entry("Bankdrücken (Kurzhantel)", "Bench Press (Dumbbell)"),
        entry("Schrägbankdrücken (Langhantel)", "Incline Bench Press (Barbell)"),
        entry("Schrägbankdrücken (Kurzhantel)", "Incline Bench Press (Dumbbell)"),
        entry("Negativbankdrücken (Langhantel)", "Decline Bench Press (Barbell)"),
        entry("Fliegende (Kurzhantel)", "Chest Fly (Dumbbell)"),
        entry("Cable Fly", "Cable Fly"),
        entry("Cable Fly obere Brust", "Cable Fly (Upper Chest)"),
        entry("Butterfly Maschine", "Pec Deck (Machine)"),
        entry("Brustpresse (Maschine)", "Chest Press (Machine)"),
        entry("Liegestütze", "Push-Up"),
        entry("Dips (Brust)", "Chest Dip"),
        entry("Langhantelrudern", "Bent Over Row (Barbell)"),
        entry("Kurzhantelrudern", "Bent Over Row (Dumbbell)"),
        entry("Klimmzug", "Pull-Up"),
        entry("Klimmzug (Untergriff)", "Chin-Up"),
        entry("Latzug breit", "Lat Pulldown (Wide Grip)"),
        entry("Latzug eng", "Lat Pulldown (Close Grip)"),
        entry("Kabelrudern sitzend", "Seated Cable Row"),
        entry("T-Bar Rudern", "T-Bar Row"),
        entry("Rudermaschine", "Seated Row (Machine)"),
        entry("Kreuzheben", "Deadlift"),
        entry("Hyperextension", "Back Extension"),
        entry("Face Pulls", "Face Pull"),
        entry("Einarmiges Kabelziehen", "Single-Arm Cable Row"),
        entry("Kniebeuge (Langhantel)", "Squat (Barbell)"),
        entry("Frontkniebeuge", "Front Squat"),
        entry("Rumänisches Kreuzheben", "Romanian Deadlift"),
        entry("Rumänisches Kreuzheben (Kurzhantel)", "Romanian Deadlift (Dumbbell)"),
        entry("Beinpresse", "Leg Press"),
        entry("Hackenschmidt", "Hack Squat"),
        entry("Ausfallschritte (Langhantel)", "Lunge (Barbell)"),
        entry("Ausfallschritte (Kurzhantel)", "Lunge (Dumbbell)"),
        entry("Bulgarische Kniebeuge", "Bulgarian Split Squat"),
        entry("Beinstrecker", "Leg Extension"),
        entry("Beinbeuger liegend", "Lying Leg Curl"),
        entry("Beinbeuger sitzend", "Seated Leg Curl"),
        entry("Goblet Squat", "Goblet Squat"),
        entry("Sumo Kreuzheben", "Sumo Deadlift"),
        entry("Hip Thrust (Langhantel)", "Hip Thrust (Barbell)"),
        entry("Hip Thrust (Maschine)", "Hip Thrust (Machine)"),
        entry("Glute Kickback (Kabel)", "Glute Kickback (Cable)"),
        entry("Abduktion (Maschine)", "Hip Abduction (Machine)"),
        entry("Schulterdrücken (Langhantel)", "Shoulder Press (Barbell)"),
        entry("Schulterdrücken (Kurzhantel)", "Shoulder Press (Dumbbell)"),
        entry("Schulterdrücken (Maschine)", "Shoulder Press (Machine)"),
        entry("Seitheben (Kurzhantel)", "Lateral Raise (Dumbbell)"),
        entry("Seitheben (Kabel)", "Lateral Raise (Cable)"),
        entry("Frontheben", "Front Raise"),
        entry("Aufrechtes Rudern", "Upright Row"),
        entry("Arnold Press", "Arnold Press"),
        entry("Reverse Fly (Kurzhantel)", "Reverse Fly (Dumbbell)"),
        entry("Reverse Fly (Maschine)", "Reverse Fly (Machine)"),
        entry("Langhantelcurls", "Bicep Curl (Barbell)"),
        entry("SZ-Curls", "EZ Bar Curl"),
        entry("Kurzhantelcurls", "Bicep Curl (Dumbbell)"),
        entry("Hammercurls", "Hammer Curl"),
        entry("Konzentrationscurls", "Concentration Curl"),
        entry("Kabelcurls", "Bicep Curl (Cable)"),
        entry("Schrägbankcurls", "Incline Dumbbell Curl"),
        entry("Trizepsdrücken am Kabel", "Triceps Pushdown"),
        entry("Trizepsdrücken Seil", "Triceps Rope Pushdown"),
        entry("French Press (SZ-Stange)", "Skullcrusher (EZ Bar)"),
        entry("Stirndrücken (Kurzhantel)", "Skullcrusher (Dumbbell)"),
        entry("Dips (Trizeps)", "Triceps Dip"),
        entry("Kickbacks (Kurzhantel)", "Triceps Kickback (Dumbbell)"),
        entry("Enges Bankdrücken", "Close-Grip Bench Press"),
        entry("Plank", "Plank"),
        entry("Cable Crunch", "Cable Crunch"),
        entry("Beinheben hängend", "Hanging Leg Raise"),
        entry("Beinheben liegend", "Lying Leg Raise"),
        entry("Russian Twist", "Russian Twist"),
        entry("Ab-Roller", "Ab Wheel"),
        entry("Seitliches Plank", "Side Plank"),
        entry("Unterarmcurls", "Wrist Curl"),
        entry("Reverse Curls", "Reverse Curl"),
        entry("Wadenheben stehend (Maschine)", "Standing Calf Raise (Machine)"),
        entry("Wadenheben sitzend", "Seated Calf Raise"),
        entry("Wadenheben an der Beinpresse", "Leg Press Calf Raise"),
        entry("Antirotations-Kabelzug (einarmig)", "Single-Arm Anti-Rotation Cable Pull"),
        entry("Pallof Press", "Pallof Press"),
        entry("Klimmzug (assistiert)", "Pull-Up (Assisted)", "Assisted Pull-Up"),
        entry("Klimmzug (Untergriff, assistiert)", "Chin-Up (Assisted)", "Assisted Chin-Up"),
        entry("Dips (Brust, assistiert)", "Chest Dip (Assisted)", "Assisted Chest Dip"),
        entry("Dips (Trizeps, assistiert)", "Triceps Dip (Assisted)", "Assisted Triceps Dip"),
        entry("Klimmzug (negativ)", "Pull-Up (Negative)", "Negative Pull-Up"),
        entry("Klimmzug (Untergriff, negativ)", "Chin-Up (Negative)", "Negative Chin-Up"),
        entry("Dips (Brust, negativ)", "Chest Dip (Negative)", "Negative Chest Dip"),
        entry("Dips (Trizeps, negativ)", "Triceps Dip (Negative)", "Negative Triceps Dip"),
        entry("Liegestütze (negativ)", "Push-Up (Negative)", "Negative Push-Up"),
        entry("Schrägbankpresse (Maschine)", "Incline Chest Press (Machine)", "Schräge Brustpresse (Maschine)"),
        entry("Überzüge (Kurzhantel)", "Pullover (Dumbbell)"),
        entry("Pendlay-Rudern", "Pendlay Row"),
        entry("Latdrücken am Kabel", "Straight-Arm Pulldown", "Straight Arm Pulldown"),
        entry("Rudern im Hang", "Inverted Row"),
        entry("Umsetzen", "Power Clean"),
        entry("Good Morning", "Good Morning"),
        entry("Shrugs (Langhantel)", "Shrug (Barbell)"),
        entry("Shrugs (Kurzhantel)", "Shrug (Dumbbell)"),
        entry("Push Press", "Push Press"),
        entry("Seitheben (Maschine)", "Lateral Raise (Machine)"),
        entry("Trizepsstrecken über Kopf (Kurzhantel)", "Overhead Triceps Extension (Dumbbell)"),
        entry("Trizepsstrecken über Kopf (Kabel)", "Overhead Triceps Extension (Cable)"),
        entry("Preacher Curls (SZ-Stange)", "Preacher Curl (EZ Bar)"),
        entry("Preacher Curls (Maschine)", "Preacher Curl (Machine)"),
        entry("Glute Bridge (Langhantel)", "Glute Bridge (Barbell)"),
        entry("Cable Pull-Through", "Cable Pull-Through"),
        entry("Adduktion (Maschine)", "Hip Adduction (Machine)", "Adduktoren (Maschine)"),
        entry("Rumänisches Kreuzheben einbeinig (Kurzhantel)", "Single-Leg Romanian Deadlift (Dumbbell)"),
        entry("Step-ups (Kurzhantel)", "Step-Up (Dumbbell)"),
        entry("Kniebeuge (Körpergewicht)", "Squat (Bodyweight)", "Air Squat"),
        entry("Nordic Curl", "Nordic Curl"),
        entry("Wadenheben stehend (Kurzhantel)", "Standing Calf Raise (Dumbbell)"),
        entry("Crunch", "Crunch"),
        entry("Gehen", "Walking"),
        entry("Steigungsgehen", "Incline Walking"),
        entry("Joggen", "Jogging"),
        entry("Laufband", "Treadmill"),
        entry("Sprintintervalle", "Sprint Intervals"),
        entry("Fahrrad", "Cycling"),
        entry("Ergometer", "Stationary Bike"),
        entry("Air Bike", "Air Bike"),
        entry("Rudergerät", "Rowing Machine"),
        entry("Ski-Ergometer", "Ski Erg"),
        entry("Crosstrainer", "Elliptical"),
        entry("Treppensteiger", "Stair Climber"),
        entry("Seilspringen", "Jump Rope"),
        entry("Schwimmen", "Swimming"),
    )

    private val byCanonicalName: Map<String, BuiltInExerciseName> = entries.associateBy { it.canonicalName }

    private val byMatchKey: Map<String, BuiltInExerciseName> = run {
        val keys = mutableMapOf<String, BuiltInExerciseName>()
        for (entry in entries) {
            for (name in entry.allNames) {
                val previous = keys.put(matchKey(name), entry)
                require(previous == null || previous == entry) {
                    "Built-in exercises ${previous?.canonicalName} and ${entry.canonicalName} share the name \"$name\""
                }
            }
        }
        keys
    }

    /** Entry for a stored German canonical name, or null if [canonicalName] is not built in. */
    fun forCanonicalName(canonicalName: String): BuiltInExerciseName? = byCanonicalName[canonicalName]

    /**
     * Entry whose canonical, English or alias name equals [name], ignoring case and surrounding or
     * repeated whitespace. Null if no built-in exercise goes by that name.
     */
    fun find(name: String): BuiltInExerciseName? = byMatchKey[matchKey(name)]

    /**
     * Comparison key for exercise names: trimmed, inner whitespace collapsed to one space, lower
     * case. Two names with the same key count as the same exercise.
     */
    fun matchKey(name: String): String =
        name.trim().split(whitespace).filter { it.isNotEmpty() }.joinToString(" ").lowercase()

    private fun entry(canonicalName: String, englishName: String, vararg aliases: String) =
        BuiltInExerciseName(canonicalName, englishName, aliases.toList())
}
