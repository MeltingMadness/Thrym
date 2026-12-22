package com.thrym.shared.importing

/**
 * One known name of another app and the built-in Thrym exercise it means. [canonicalName] is the
 * stored German name (see `BuiltInExerciseNameTable`). [isCertain] false marks a close but not
 * identical exercise: the preview preselects it and asks the user to check.
 */
data class ForeignExerciseAlias(
    val sourceName: String,
    val canonicalName: String,
    val isCertain: Boolean = true,
)

/**
 * Names that other apps use for Thrym's built-in exercises, per app. Only for recognising
 * exercises during an import; nothing here is stored or shown.
 *
 * Names are compared after [ExerciseNameNormalizer] (case, umlauts, word order, plural endings and
 * equipment words such as Dumbbell/Kurzhantel are folded), so "Barbell Bench Press" already
 * finds "Bench Press (Barbell)" without an entry here. An entry is only needed where the words
 * differ.
 */
object ForeignExerciseAliases {

    /**
     * Liftin, from a real German export: Liftin names its exercises in the app language even
     * though the header is English.
     */
    private val liftin = listOf(
        ForeignExerciseAlias("Rudern sitzend (Maschine)", "Rudermaschine"),
        ForeignExerciseAlias("Kniebeugen", "Kniebeuge (Langhantel)"),
        ForeignExerciseAlias("Schulterpresse (Kurzhantel)", "Schulterdrücken (Kurzhantel)"),
        ForeignExerciseAlias("Schulterpresse (Maschine)", "Schulterdrücken (Maschine)"),
        ForeignExerciseAlias("Schulterpresse (Langhantel)", "Schulterdrücken (Langhantel)"),
        ForeignExerciseAlias("Bankdrücken", "Bankdrücken (Langhantel)"),
        ForeignExerciseAlias("Beinstrecken", "Beinstrecker"),
        ForeignExerciseAlias("Crunch am Kabelzug", "Cable Crunch"),
        ForeignExerciseAlias("Glute Drive", "Hip Thrust (Maschine)"),
        ForeignExerciseAlias("Einarmiges Rudern mit der Kurzhantel", "Kurzhantelrudern"),
        ForeignExerciseAlias("Rudern am Kabelzug im Sitzen", "Kabelrudern sitzend"),
        ForeignExerciseAlias("Langhantel Hip Thrust (Hüftstoß)", "Hip Thrust (Langhantel)"),
        ForeignExerciseAlias("Beinpresse sitzend", "Beinpresse"),
        ForeignExerciseAlias("Latzug", "Latzug breit", isCertain = false),
        ForeignExerciseAlias("Kreuzheben mit gestreckten Beinen", "Rumänisches Kreuzheben", isCertain = false),
        ForeignExerciseAlias("Sitzendes Rudern (Weiter Griff)", "Kabelrudern sitzend", isCertain = false),
        ForeignExerciseAlias("Kurzhantel Rudern auf Schrägbank", "Kurzhantelrudern", isCertain = false),
        ForeignExerciseAlias("Rückenstrecken (Maschine)", "Hyperextension", isCertain = false),
        ForeignExerciseAlias("Rückenstrecken", "Hyperextension"),
        ForeignExerciseAlias("Beinbeuger", "Beinbeuger liegend", isCertain = false),
        ForeignExerciseAlias("Wadenheben", "Wadenheben stehend (Maschine)", isCertain = false),
        ForeignExerciseAlias("Seitheben", "Seitheben (Kurzhantel)"),
        ForeignExerciseAlias("Bizepscurls (Kurzhantel)", "Kurzhantelcurls"),
        ForeignExerciseAlias("Bizepscurls (Langhantel)", "Langhantelcurls"),
        ForeignExerciseAlias("Trizepsdrücken (Kabel)", "Trizepsdrücken am Kabel"),
    )

    /**
     * Common English gym names, as Alpha Progression (English export) and Boostcamp write them.
     * Neither format has been seen in a real export yet; the list follows the names these apps
     * show in their exercise libraries.
     */
    private val commonEnglish = listOf(
        ForeignExerciseAlias("Bench Press", "Bankdrücken (Langhantel)"),
        ForeignExerciseAlias("Flat Bench Press", "Bankdrücken (Langhantel)"),
        ForeignExerciseAlias("Dumbbell Press", "Bankdrücken (Kurzhantel)"),
        ForeignExerciseAlias("Incline Bench Press", "Schrägbankdrücken (Langhantel)"),
        ForeignExerciseAlias("Incline Dumbbell Press", "Schrägbankdrücken (Kurzhantel)"),
        ForeignExerciseAlias("Incline Bench Press (Machine)", "Schrägbankpresse (Maschine)"),
        ForeignExerciseAlias("Incline Machine Press", "Schrägbankpresse (Maschine)"),
        ForeignExerciseAlias("Decline Bench Press", "Negativbankdrücken (Langhantel)"),
        ForeignExerciseAlias("Dumbbell Fly", "Fliegende (Kurzhantel)"),
        ForeignExerciseAlias("Cable Crossover", "Cable Fly"),
        ForeignExerciseAlias("Pec Deck", "Butterfly Maschine"),
        ForeignExerciseAlias("Machine Fly", "Butterfly Maschine"),
        // Rear delts, not the chest machine that has the more similar name.
        ForeignExerciseAlias("Reverse Butterfly (Machine)", "Reverse Fly (Maschine)"),
        ForeignExerciseAlias("Reverse Butterfly", "Reverse Fly (Maschine)", isCertain = false),
        ForeignExerciseAlias("Push Up", "Liegestütze"),
        ForeignExerciseAlias("Pushups", "Liegestütze"),
        ForeignExerciseAlias("Dips", "Dips (Brust)", isCertain = false),
        ForeignExerciseAlias("Barbell Row", "Langhantelrudern"),
        ForeignExerciseAlias("Bent Over Row", "Langhantelrudern"),
        ForeignExerciseAlias("Australian Pull Up", "Rudern im Hang"),
        ForeignExerciseAlias("Bodyweight Row", "Rudern im Hang"),
        ForeignExerciseAlias("Dumbbell Row", "Kurzhantelrudern"),
        ForeignExerciseAlias("One Arm Dumbbell Row", "Kurzhantelrudern"),
        ForeignExerciseAlias("Single Arm Dumbbell Row", "Kurzhantelrudern"),
        ForeignExerciseAlias("Pull Up", "Klimmzug"),
        ForeignExerciseAlias("Pullups", "Klimmzug"),
        ForeignExerciseAlias("Chin Up", "Klimmzug (Untergriff)"),
        ForeignExerciseAlias("Chinups", "Klimmzug (Untergriff)"),
        ForeignExerciseAlias("Lat Pulldown", "Latzug breit", isCertain = false),
        ForeignExerciseAlias("Wide Grip Lat Pulldown", "Latzug breit"),
        ForeignExerciseAlias("Close Grip Lat Pulldown", "Latzug eng"),
        ForeignExerciseAlias("Lat Prayer", "Latdrücken am Kabel"),
        ForeignExerciseAlias("Cable Pullover", "Latdrücken am Kabel", isCertain = false),
        ForeignExerciseAlias("Cable Row", "Kabelrudern sitzend"),
        ForeignExerciseAlias("Seated Row", "Kabelrudern sitzend", isCertain = false),
        ForeignExerciseAlias("Machine Row", "Rudermaschine"),
        ForeignExerciseAlias("Back Extension", "Hyperextension"),
        ForeignExerciseAlias("Hyperextensions", "Hyperextension"),
        ForeignExerciseAlias("Squat", "Kniebeuge (Langhantel)"),
        ForeignExerciseAlias("Back Squat", "Kniebeuge (Langhantel)"),
        ForeignExerciseAlias("Barbell Back Squat", "Kniebeuge (Langhantel)"),
        ForeignExerciseAlias("RDL", "Rumänisches Kreuzheben"),
        ForeignExerciseAlias("Stiff Leg Deadlift", "Rumänisches Kreuzheben", isCertain = false),
        ForeignExerciseAlias("Single Leg RDL", "Rumänisches Kreuzheben einbeinig (Kurzhantel)", isCertain = false),
        ForeignExerciseAlias("Conventional Deadlift", "Kreuzheben"),
        ForeignExerciseAlias("Leg Curl", "Beinbeuger liegend", isCertain = false),
        ForeignExerciseAlias("Nordic Hamstring Curl", "Nordic Curl"),
        ForeignExerciseAlias("Lunges", "Ausfallschritte (Kurzhantel)", isCertain = false),
        ForeignExerciseAlias("Walking Lunge", "Ausfallschritte (Kurzhantel)", isCertain = false),
        ForeignExerciseAlias("Split Squat", "Bulgarische Kniebeuge", isCertain = false),
        ForeignExerciseAlias("Hip Thrust", "Hip Thrust (Langhantel)"),
        ForeignExerciseAlias("Hip Abduction", "Abduktion (Maschine)"),
        ForeignExerciseAlias("Hip Adduction", "Adduktion (Maschine)"),
        ForeignExerciseAlias("Pull Through", "Cable Pull-Through"),
        ForeignExerciseAlias("Overhead Press", "Schulterdrücken (Langhantel)"),
        ForeignExerciseAlias("OHP", "Schulterdrücken (Langhantel)"),
        ForeignExerciseAlias("Military Press", "Schulterdrücken (Langhantel)"),
        ForeignExerciseAlias("Dumbbell Shoulder Press", "Schulterdrücken (Kurzhantel)"),
        ForeignExerciseAlias("Seated Dumbbell Press", "Schulterdrücken (Kurzhantel)", isCertain = false),
        ForeignExerciseAlias("Lateral Raise", "Seitheben (Kurzhantel)"),
        ForeignExerciseAlias("Side Lateral Raise", "Seitheben (Kurzhantel)"),
        ForeignExerciseAlias("Rear Delt Fly", "Reverse Fly (Kurzhantel)"),
        ForeignExerciseAlias("Bicep Curl", "Kurzhantelcurls", isCertain = false),
        ForeignExerciseAlias("Biceps Curl", "Kurzhantelcurls", isCertain = false),
        ForeignExerciseAlias("Dumbbell Curl", "Kurzhantelcurls"),
        ForeignExerciseAlias("Barbell Curl", "Langhantelcurls"),
        ForeignExerciseAlias("EZ Curl", "SZ-Curls"),
        ForeignExerciseAlias("Cable Curl", "Kabelcurls"),
        ForeignExerciseAlias("Preacher Curl", "Preacher Curls (SZ-Stange)", isCertain = false),
        ForeignExerciseAlias("Tricep Pushdown", "Trizepsdrücken am Kabel"),
        ForeignExerciseAlias("Rope Pushdown", "Trizepsdrücken Seil"),
        ForeignExerciseAlias("Tricep Rope Pushdown", "Trizepsdrücken Seil"),
        ForeignExerciseAlias("Skull Crusher", "French Press (SZ-Stange)"),
        ForeignExerciseAlias("Lying Triceps Extension", "French Press (SZ-Stange)", isCertain = false),
        ForeignExerciseAlias("Tricep Dip", "Dips (Trizeps)"),
        ForeignExerciseAlias("Tricep Kickback", "Kickbacks (Kurzhantel)"),
        ForeignExerciseAlias("Calf Raise", "Wadenheben stehend (Maschine)", isCertain = false),
        ForeignExerciseAlias("Standing Calf Raise", "Wadenheben stehend (Maschine)"),
        ForeignExerciseAlias("Dumbbell Calf Raise", "Wadenheben stehend (Kurzhantel)"),
        ForeignExerciseAlias("Ab Rollout", "Ab-Roller"),
        ForeignExerciseAlias("Anti-Rotation Press", "Pallof Press"),
        ForeignExerciseAlias("Wrist Curls", "Unterarmcurls"),
    )

    /** Common German gym names that differ from the name of the built-in exercise. */
    private val commonGerman = listOf(
        ForeignExerciseAlias("Schrägbankdrücken (Maschine)", "Schrägbankpresse (Maschine)"),
        ForeignExerciseAlias("Australische Klimmzüge", "Rudern im Hang"),
        ForeignExerciseAlias("Latzug mit gestreckten Armen", "Latdrücken am Kabel"),
        ForeignExerciseAlias("Überzüge am Kabel", "Latdrücken am Kabel", isCertain = false),
        ForeignExerciseAlias("Rudern (Langhantel)", "Langhantelrudern"),
        ForeignExerciseAlias("Latzug (Untergriff)", "Latzug eng", isCertain = false),
        ForeignExerciseAlias("Scottcurls", "Preacher Curls (SZ-Stange)", isCertain = false),
    )

    /** The aliases that apply to an export of [format]: the app's own names first. */
    fun forFormat(format: ForeignImportFormat): List<ForeignExerciseAlias> = when (format) {
        ForeignImportFormat.LIFTIN_CSV -> liftin + commonGerman + commonEnglish
        ForeignImportFormat.ALPHA_PROGRESSION_CSV,
        ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV,
        -> commonEnglish + liftin + commonGerman
        ForeignImportFormat.BOOSTCAMP_JSON -> commonEnglish
    }

    /** Every alias of every app, for consistency tests. */
    val all: List<ForeignExerciseAlias> get() = liftin + commonGerman + commonEnglish
}
