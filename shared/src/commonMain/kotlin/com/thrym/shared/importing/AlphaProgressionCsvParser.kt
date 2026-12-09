package com.thrym.shared.importing

/**
 * Reads the "Workouts" CSV from Alpha Progression's "Export training data".
 *
 * The format is a report, not one row per set. No real export was available; the layout below
 * follows two independent parsers of other projects and the synthetic fixtures of a third (see
 * `docs/features/fremdimport.md`):
 *
 * ```
 * "Push · Standalone workout";"2026-03-14 5:45 pm";"42 min"      workout: title; start; duration
 * "1. Overhead Press · Barbell · 6 reps"                           exercise: n. name · equipment · goal
 * #;KG;REPS                                                         columns of the table below
 * 1;40;8                                                            one set per row
 * 2;-;-                                                             "-" = no value; both empty = not done
 * ```
 *
 * German exports write `"Oberkörper · Einzelnes Training";"2025-03-10 07:05 Uhr";"1:05 Std."`,
 * `"1. Kreuzheben · Langhantel · 5 Wdh."`, `#;KG;WDH` and decimal commas. Weights of bodyweight
 * exercises carry a sign: `+10` is extra load, `-20` assistance. Columns this parser knows:
 * KG, LB/LBS, REPS/WDH, SEC/SEK, MIN, KM, MI, M, RPE. Rows of an exercise without its own column
 * line use the last column line of the file, or KG and REPS. Alpha Progression does not mark
 * warm-ups, so every set is a work set. The file starts with a BOM and lists the newest workout
 * first; the result is sorted oldest first.
 */
object AlphaProgressionCsvParser {

    private const val DELIMITER = ';'
    private val EXERCISE_TITLE = Regex("""^(\d+)\.\s*(.+)$""")
    private val TITLE_SEPARATOR = Regex("""\s*·\s*""")
    private val SET_INDEX = Regex("""^\d+$""")
    private val GOAL = Regex(
        """^(\d+)(?:\s*[-–]\s*(\d+))?\s*(reps?|wdh\.?|wiederholungen|wiederholung|sec|sek\.?|s|min\.?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val REPS_GOAL_UNITS = setOf("rep", "reps", "wdh", "wdh.", "wiederholung", "wiederholungen")

    private enum class Column { WEIGHT_KG, WEIGHT_LB, REPS, SECONDS, MINUTES, KILOMETERS, MILES, METERS, RPE, UNKNOWN }

    private val COLUMN_NAMES: Map<String, Column> = mapOf(
        "kg" to Column.WEIGHT_KG,
        "lb" to Column.WEIGHT_LB,
        "lbs" to Column.WEIGHT_LB,
        "reps" to Column.REPS,
        "rep" to Column.REPS,
        "wdh" to Column.REPS,
        "wdh." to Column.REPS,
        "wiederholungen" to Column.REPS,
        "sec" to Column.SECONDS,
        "sek" to Column.SECONDS,
        "sek." to Column.SECONDS,
        "s" to Column.SECONDS,
        "min" to Column.MINUTES,
        "min." to Column.MINUTES,
        "km" to Column.KILOMETERS,
        "mi" to Column.MILES,
        "m" to Column.METERS,
        "rpe" to Column.RPE,
    )
    private val DEFAULT_COLUMNS = listOf(Column.WEIGHT_KG, Column.REPS)

    /** True for a column line such as `#;KG;REPS` or `#;KG;WDH`. */
    internal fun isColumnLine(line: String): Boolean {
        val fields = splitCsvLine(line.trim(), DELIMITER).map { it.trim() }
        return fields.size >= 2 && fields[0] == "#" && fields.drop(1).any { it.lowercase() in COLUMN_NAMES }
    }

    /** True for a workout line: a start time in the second field. */
    internal fun isWorkoutLine(line: String): Boolean {
        val fields = splitCsvLine(line.trim(), DELIMITER).map { it.trim() }
        return fields.size >= 2 && ImportValues.localDateTime(fields[1]) != null
    }

    fun parse(text: String): ParsedForeignImport {
        val warnings = mutableListOf<ImportWarning>()
        val workouts = mutableListOf<WorkoutBuilder>()
        var workout: WorkoutBuilder? = null
        var workoutLine = 0
        var columns: List<Column>? = null
        var lastColumns: List<Column> = DEFAULT_COLUMNS
        var exerciseOpen = false

        fun closeWorkout() {
            val current = workout ?: return
            if (current.isEmpty) {
                warnings += ImportWarning(ImportWarningReason.EMPTY_WORKOUT, workoutLine)
            } else {
                workouts += current
            }
            workout = null
            exerciseOpen = false
        }

        text.lines().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.all { it == DELIMITER }) return@forEachIndexed
            val lineNumber = index + 1
            val fields = splitCsvLine(line, DELIMITER).map { it.trim() }
            val filled = fields.filter { it.isNotEmpty() }
            val first = fields[0]

            // A start time in the second field makes a workout line, even when the title is a number.
            val start = fields.getOrNull(1)?.let(ImportValues::localDateTime)
            when {
                first == "#" -> {
                    val parsed = fields.drop(1).filter { it.isNotEmpty() }
                        .map { COLUMN_NAMES[it.lowercase()] ?: Column.UNKNOWN }
                    if (parsed.none { it != Column.UNKNOWN }) {
                        warnings += ImportWarning(ImportWarningReason.UNKNOWN_LINE, lineNumber, rawLine)
                    } else {
                        columns = parsed
                        lastColumns = parsed
                    }
                }

                fields.size >= 2 && (start != null || looksLikeWorkoutLine(fields)) -> {
                    closeWorkout()
                    if (start == null) {
                        warnings += ImportWarning(ImportWarningReason.INVALID_DATE, lineNumber, fields[1])
                    } else {
                        val rawDuration = fields.getOrNull(2).orEmpty()
                        val duration = ImportValues.workoutDurationSeconds(rawDuration)
                        if (duration == null && rawDuration.isNotEmpty()) {
                            warnings += ImportWarning(ImportWarningReason.INVALID_DURATION, lineNumber, rawDuration)
                        }
                        val titleParts = fields[0].split(TITLE_SEPARATOR).filter { it.isNotEmpty() }
                        workout = WorkoutBuilder(
                            startLocal = start,
                            durationSeconds = duration,
                            routine = titleParts.drop(1).joinToString(" · ").ifEmpty { null },
                            sourceLine = lineNumber,
                            name = titleParts.firstOrNull(),
                        )
                        workoutLine = lineNumber
                    }
                }

                SET_INDEX.matches(first) && fields.size >= 2 -> {
                    val current = workout
                    if (current == null || !exerciseOpen) {
                        warnings += ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, lineNumber, rawLine)
                    } else {
                        readSet(fields.drop(1), columns ?: lastColumns, lineNumber, rawLine, warnings)
                            ?.let(current::addToLast)
                    }
                }

                // Spreadsheets pad rows to the width of the used range, so `"1. Squat";;` is an exercise too.
                filled.size == 1 && first.isNotEmpty() && EXERCISE_TITLE.matches(first) -> {
                    val current = workout
                    if (current == null) {
                        warnings += ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, lineNumber, rawLine)
                        exerciseOpen = false
                    } else {
                        startExercise(current, filled[0])
                        exerciseOpen = true
                        columns = null
                    }
                }

                else -> {
                    warnings += ImportWarning(ImportWarningReason.UNKNOWN_LINE, lineNumber, rawLine)
                    // The line may have been the head of another exercise. Its sets must not land on
                    // the previous one, so they are reported as outside an exercise instead.
                    exerciseOpen = false
                    columns = null
                }
            }
        }
        closeWorkout()

        return ParsedForeignImport(
            format = ForeignImportFormat.ALPHA_PROGRESSION_CSV,
            workouts = workouts.map { it.build() }.sortedBy { it.startLocal },
            warnings = warnings,
        )
    }

    /**
     * A workout line, readable or not: a title and something date-like in the second field. A
     * workout whose date cannot be read must still end the previous one, so its sets do not land
     * there.
     */
    private fun looksLikeWorkoutLine(fields: List<String>): Boolean =
        fields[0].isNotEmpty() && !SET_INDEX.matches(fields[0]) &&
            ImportValues.decimal(fields[1]) == null && fields[1].any { it.isDigit() } &&
            (fields[1].contains(':') || fields[1].contains('-') || fields[1].contains('.') || fields[1].contains('/'))

    private fun startExercise(workout: WorkoutBuilder, title: String) {
        val withoutNumber = EXERCISE_TITLE.matchEntire(title)!!.groupValues[2]
        val parts = withoutNumber.split(TITLE_SEPARATOR).filter { it.isNotEmpty() }.toMutableList()
        var targetReps: Int? = null
        val goal = parts.lastOrNull()?.let { GOAL.matchEntire(it) }
        if (goal != null && parts.size > 1) {
            parts.removeAt(parts.lastIndex)
            val isSingleRepGoal = goal.groupValues[2].isEmpty() && goal.groupValues[3].lowercase() in REPS_GOAL_UNITS
            if (isSingleRepGoal) targetReps = goal.groupValues[1].toInt()
        }
        val name = parts.firstOrNull() ?: withoutNumber
        val equipment = parts.drop(1).joinToString(" · ").ifEmpty { null }
        workout.startExercise(name, equipment, targetReps)
    }

    private fun readSet(
        values: List<String>,
        columns: List<Column>,
        lineNumber: Int,
        rawLine: String,
        warnings: MutableList<ImportWarning>,
    ): ImportedSet? {
        var weightKg: Double? = null
        var assistedKg: Double? = null
        var reps: Int? = null
        var seconds: Double? = null
        var meters: Double? = null
        var rpe: Double? = null

        columns.forEachIndexed { index, column ->
            val raw = values.getOrNull(index)?.trim().orEmpty()
            if (raw.isEmpty() || raw == "-" || raw == "–") return@forEachIndexed
            when (column) {
                Column.WEIGHT_KG, Column.WEIGHT_LB -> {
                    val amount = ImportValues.decimal(raw) ?: run {
                        warnings += ImportWarning(ImportWarningReason.INVALID_WEIGHT, lineNumber, raw)
                        return null
                    }
                    val kg = if (column == Column.WEIGHT_LB) ImportValues.lbToKg(amount) else ImportValues.roundKg(amount)
                    if (kg < 0) assistedKg = -kg else weightKg = kg + 0.0
                }
                Column.REPS -> {
                    reps = ImportValues.wholeNumber(raw) ?: run {
                        warnings += ImportWarning(ImportWarningReason.INVALID_REPS, lineNumber, raw)
                        return null
                    }
                }
                Column.SECONDS, Column.MINUTES -> {
                    val amount = ImportValues.decimal(raw)?.takeIf { it >= 0 } ?: run {
                        warnings += ImportWarning(ImportWarningReason.INVALID_REPS, lineNumber, raw)
                        return null
                    }
                    seconds = if (column == Column.MINUTES) amount * 60 else amount
                }
                Column.KILOMETERS, Column.MILES, Column.METERS -> {
                    val amount = ImportValues.decimal(raw)?.takeIf { it >= 0 } ?: return@forEachIndexed
                    meters = when (column) {
                        Column.KILOMETERS -> amount * 1000
                        Column.MILES -> amount * 1609.344
                        else -> amount
                    }
                }
                Column.RPE -> rpe = ImportValues.decimal(raw)?.takeIf { it in 0.0..10.0 }
                Column.UNKNOWN -> Unit
            }
        }

        val durationSeconds = seconds?.let { kotlin.math.round(it).toInt() }
        if ((reps ?: 0) == 0 && (durationSeconds ?: 0) == 0 && (meters ?: 0.0) == 0.0) {
            warnings += ImportWarning(ImportWarningReason.NOT_COMPLETED, lineNumber, rawLine)
            return null
        }
        val heaviest = maxOf(weightKg ?: 0.0, assistedKg ?: 0.0)
        if (heaviest > ImportValues.MAX_WEIGHT_KG || (reps ?: 0) > ImportValues.MAX_REPS ||
            (durationSeconds ?: 0) > ImportValues.MAX_SET_SECONDS
        ) {
            warnings += ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, lineNumber, rawLine)
            return null
        }
        return ImportedSet(
            weightKg = weightKg,
            reps = reps?.takeIf { it > 0 },
            durationSeconds = durationSeconds?.takeIf { it > 0 },
            distanceMeters = meters?.let { kotlin.math.round(it * 10) / 10 }?.takeIf { it > 0 },
            rpe = rpe,
            assistedKg = assistedKg,
            sourceLine = lineNumber,
        )
    }
}
