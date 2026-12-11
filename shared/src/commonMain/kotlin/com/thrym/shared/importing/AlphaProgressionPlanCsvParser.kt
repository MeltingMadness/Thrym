package com.thrym.shared.importing

import kotlinx.datetime.LocalDate

/**
 * Reads the "Plans" CSV from Alpha Progression's "Export training data": the training plans, not
 * the workouts ([AlphaProgressionCsvParser] reads those).
 *
 * Like the workout export it is a report. Blocks are separated by blank lines, the newest plan
 * comes first:
 *
 * ```
 * "Push Pull Legs · 12 Wochen";2026-09-10                          plan: name · duration; start date
 * "Tag 1 · Push"                                                    day: Tag n · name of the day
 * "1. Bankdrücken · Langhantel";"4 Sätze";"8 Wdh"                   exercise: n. name · equipment; sets; goal
 * "2. Butterfly · Maschine";"3 Sätze";"1 Dropset";"12 Wdh"          optional drop sets
 * "3. Seitheben · Maschine · Superset 1";"3 Sätze";"15 Wdh"         superset within the day
 * "4. Plank · Körpergewicht";"3 Sätze";"45 Sek"                     a time instead of reps
 * ```
 *
 * The English export writes `"Day 1 · Push"`, `"4 sets"`, `"1 set"`, `"8 reps"`, `"1 drop set"`
 * and `"12 weeks"`. Goals may be ranges (`"8-12 Wdh"`), sets may be 0. The file starts with a BOM
 * and uses CRLF; neither is required, and fields may come without quotes. A field this parser
 * does not know is reported ([ImportWarningReason.UNKNOWN_VALUE]) and the rest of the line kept; a
 * line it does not understand is reported and skipped. The result keeps the file order.
 *
 * Headers are read leniently, so that nothing lands silently in the wrong plan or day: the first
 * line of a block that is neither a day nor an exercise starts a new plan, with or without a date;
 * a day may also be written `Tag1 · Push`, `Tag 1: Push` or `Day 1 - Push`; after a blank line or
 * an unreadable one-field line, exercises belong to no day until the next day line.
 */
object AlphaProgressionPlanCsvParser {

    private const val DELIMITER = ';'
    private const val MAX_SETS = 100

    private val EXERCISE_TITLE = Regex("""^(\d+)\.\s*(.+)$""")
    private val TITLE_SEPARATOR = Regex("""\s*·\s*""")
    /** `Tag 1 · Push`; also `Tag1 · Push`, `Tag 1: Push`, `Day 1 - Push`, `Day 2 Pull` and `Tag 3`. */
    private val DAY = Regex("""^(?:tag|day)\s*(\d+)(?!\d)\s*(?:[·:\-–]\s*)?(.*)$""", RegexOption.IGNORE_CASE)
    private val WEEKS = Regex("""^(\d+)\s*(?:wochen|woche|weeks|week|wks|wk)$""", RegexOption.IGNORE_CASE)
    private val SETS = Regex("""^(\d+)\s*(?:sätze|saetze|satz|sets|set)$""", RegexOption.IGNORE_CASE)
    private val DROP_SETS = Regex(
        """^(\d+)\s*(?:drop\s*-?\s*sets?|dropsätze|dropsaetze|dropsatz)$""",
        RegexOption.IGNORE_CASE,
    )
    private val SUPERSET = Regex("""^(?:superset|supersatz)\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val REPS_GOAL = Regex(
        """^(\d+)(?:\s*[-–]\s*(\d+))?\s*(?:wdh\.?|wiederholungen|wiederholung|reps?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_GOAL = Regex(
        """^(\d+)(?:\s*[-–]\s*(\d+))?\s*(sek\.?|sekunden|sekunde|secs?\.?|seconds?|s|min\.?|minuten|minute|minutes?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_DATE = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$""")
    private val GERMAN_DATE = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4})$""")

    /**
     * True for a plan line: a name ending in a duration in weeks, and a date without time in the
     * second field. Workout exports never have one: their second field carries a time.
     */
    internal fun isPlanLine(line: String): Boolean {
        val fields = splitCsvLine(line.trim(), DELIMITER).map { it.trim() }
        return fields.size >= 2 && weeksOf(fields[0]) != null && date(fields[1]) != null
    }

    /** True for a planned exercise: `n. name` and a set count in one of the later fields. */
    internal fun isPlanExerciseLine(line: String): Boolean {
        val fields = splitCsvLine(line.trim(), DELIMITER).map { it.trim() }
        return fields.size >= 2 && EXERCISE_TITLE.matches(fields[0]) && fields.drop(1).any { SETS.matches(it) }
    }

    fun parse(text: String): ParsedPlanImport {
        val warnings = mutableListOf<ImportWarning>()
        val plans = mutableListOf<PlanBuilder>()
        var plan: PlanBuilder? = null
        var day: DayBuilder? = null
        // The first line of the file and every line after a blank one start a block. In the export
        // a blank line only ever comes before a plan.
        var blockStart = true

        text.lines().forEachIndexed { index, rawLine ->
            val line = rawLine.trim().removePrefix(BOM)
            if (line.isEmpty() || line.all { it == DELIMITER }) {
                blockStart = true
                day = null
                return@forEachIndexed
            }
            val lineNumber = index + 1
            val fields = splitCsvLine(line, DELIMITER).map { it.trim() }
            val filled = fields.filter { it.isNotEmpty() }
            val first = fields[0]
            val atBlockStart = blockStart
            blockStart = false

            when {
                first.isNotEmpty() && DAY.matches(first) && !looksLikePlanLine(fields) -> {
                    val current = plan
                    val number = DAY.matchEntire(first)!!.groupValues[1].toIntOrNull()
                    if (current == null) {
                        warnings += ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, lineNumber, rawLine)
                        day = null
                    } else if (number == null) {
                        warnings += ImportWarning(ImportWarningReason.UNKNOWN_LINE, lineNumber, rawLine)
                        day = null
                    } else {
                        val name = DAY.matchEntire(first)!!.groupValues[2].trim()
                        fields.drop(1).filter { it.isNotEmpty() }.forEach { extra ->
                            warnings += ImportWarning(ImportWarningReason.UNKNOWN_VALUE, lineNumber, extra)
                        }
                        day = DayBuilder(number, name, lineNumber).also { current.days += it }
                    }
                }

                // A plan line wins over an exercise line: a plan may be called "1. Block · 4 Wochen".
                EXERCISE_TITLE.matches(first) && !(weeksOf(first) != null && fields.drop(1).none { SETS.matches(it) }) -> {
                    val current = day
                    if (current == null) {
                        warnings += ImportWarning(ImportWarningReason.ROW_OUTSIDE_WORKOUT, lineNumber, rawLine)
                    } else {
                        readExercise(fields.drop(1), first, lineNumber, rawLine, warnings)?.let { current.exercises += it }
                    }
                }

                first.isNotEmpty() && (atBlockStart || looksLikePlanLine(fields)) -> {
                    val titleParts = first.split(TITLE_SEPARATOR).filter { it.isNotEmpty() }.toMutableList()
                    val weeks = titleParts.lastOrNull()?.let { WEEKS.matchEntire(it) }?.groupValues?.get(1)?.toIntOrNull()
                    if (weeks != null && titleParts.size > 1) titleParts.removeAt(titleParts.lastIndex)
                    // A missing or empty date is no error: the plan simply has none.
                    val dateField = fields.getOrNull(1).orEmpty()
                    val startDate = if (dateField.isEmpty()) null else date(dateField)
                    if (dateField.isNotEmpty() && startDate == null) {
                        warnings += ImportWarning(ImportWarningReason.INVALID_DATE, lineNumber, dateField)
                    }
                    fields.drop(2).filter { it.isNotEmpty() }.forEach { extra ->
                        warnings += ImportWarning(ImportWarningReason.UNKNOWN_VALUE, lineNumber, extra)
                    }
                    plan = PlanBuilder(titleParts.joinToString(" · "), weeks, startDate, lineNumber).also { plans += it }
                    day = null
                }

                else -> {
                    warnings += ImportWarning(ImportWarningReason.UNKNOWN_LINE, lineNumber, rawLine)
                    // A lone field is most likely a header in a form this parser does not know.
                    // The exercises after it must not land in the day before.
                    if (filled.size == 1) day = null
                }
            }
        }

        return ParsedPlanImport(
            format = ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV,
            plans = plans.map { it.build() },
            warnings = warnings,
        )
    }

    /**
     * A plan line, readable or not, anywhere in a block: a duration in weeks in the title, or
     * something date-like in the second field. A plan whose date cannot be read still starts a new
     * plan, so its days do not land in the previous one; so does the first line of a block.
     */
    private fun looksLikePlanLine(fields: List<String>): Boolean {
        if (weeksOf(fields[0]) != null) return true
        val second = fields.getOrNull(1) ?: return false
        return date(second) != null || (second.any { it.isDigit() } && (second.contains('-') || second.contains('.') || second.contains('/')))
    }

    private fun readExercise(
        values: List<String>,
        title: String,
        lineNumber: Int,
        rawLine: String,
        warnings: MutableList<ImportWarning>,
    ): ImportedPlanExercise? {
        val titleMatch = EXERCISE_TITLE.matchEntire(title)!!
        val position = titleMatch.groupValues[1].toIntOrNull() ?: 0
        val parts = titleMatch.groupValues[2].split(TITLE_SEPARATOR).filter { it.isNotEmpty() }.toMutableList()
        val superset = parts.lastOrNull()?.let { SUPERSET.matchEntire(it) }
        val supersetNumber = if (superset != null && parts.size > 1) {
            parts.removeAt(parts.lastIndex)
            superset.groupValues[1].toIntOrNull()
        } else {
            null
        }
        val name = parts.firstOrNull()?.trim().orEmpty()
        if (name.isEmpty()) {
            warnings += ImportWarning(ImportWarningReason.MISSING_EXERCISE, lineNumber, rawLine)
            return null
        }
        val equipment = parts.drop(1).joinToString(" · ").ifEmpty { null }

        var sets: Int? = null
        var dropSets = 0
        var goal: ImportedPlanGoal? = null
        for (value in values) {
            if (value.isEmpty()) continue
            val setsMatch = SETS.matchEntire(value)
            val dropMatch = DROP_SETS.matchEntire(value)
            val repsMatch = REPS_GOAL.matchEntire(value)
            val timeMatch = TIME_GOAL.matchEntire(value)
            when {
                setsMatch != null && sets == null -> sets = setsMatch.groupValues[1].toIntOrNull()
                dropMatch != null -> dropSets += dropMatch.groupValues[1].toIntOrNull() ?: 0
                repsMatch != null && goal == null -> goal = repsGoal(repsMatch)
                timeMatch != null && goal == null -> goal = timeGoal(timeMatch)
                else -> warnings += ImportWarning(ImportWarningReason.UNKNOWN_VALUE, lineNumber, value)
            }
        }
        if (sets == null) {
            warnings += ImportWarning(ImportWarningReason.UNKNOWN_LINE, lineNumber, rawLine)
            return null
        }
        val implausibleGoal = when (goal) {
            is ImportedPlanGoal.Reps -> goal.max > ImportValues.MAX_REPS
            is ImportedPlanGoal.Seconds -> goal.max > ImportValues.MAX_SET_SECONDS
            null -> false
        }
        if (sets > MAX_SETS || dropSets > MAX_SETS || implausibleGoal) {
            warnings += ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, lineNumber, rawLine)
            return null
        }
        return ImportedPlanExercise(
            position = position,
            name = name,
            equipment = equipment,
            supersetNumber = supersetNumber,
            sets = sets,
            dropSets = dropSets,
            goal = goal,
            sourceLine = lineNumber,
        )
    }

    private fun repsGoal(match: MatchResult): ImportedPlanGoal.Reps? {
        val low = match.groupValues[1].toIntOrNull() ?: return null
        val high = match.groupValues[2].toIntOrNull() ?: low
        return ImportedPlanGoal.Reps(minOf(low, high), maxOf(low, high))
    }

    private fun timeGoal(match: MatchResult): ImportedPlanGoal.Seconds? {
        val low = match.groupValues[1].toIntOrNull() ?: return null
        val high = match.groupValues[2].toIntOrNull() ?: low
        val factor = if (match.groupValues[3].lowercase().startsWith("min")) 60 else 1
        return ImportedPlanGoal.Seconds(minOf(low, high) * factor, maxOf(low, high) * factor)
    }

    private fun weeksOf(title: String): Int? =
        title.split(TITLE_SEPARATOR).filter { it.isNotEmpty() }
            .takeIf { it.size > 1 }
            ?.last()
            ?.let { WEEKS.matchEntire(it) }
            ?.groupValues?.get(1)?.toIntOrNull()

    /** A date without time: `2026-09-10`, `2026/09/10` or `10.09.2026`. */
    private fun date(text: String): LocalDate? {
        val trimmed = text.trim()
        val (year, month, day) = ISO_DATE.matchEntire(trimmed)?.destructured?.let { (y, m, d) -> Triple(y, m, d) }
            ?: GERMAN_DATE.matchEntire(trimmed)?.destructured?.let { (d, m, y) -> Triple(y, m, d) }
            ?: return null
        return try {
            LocalDate(year.toInt(), month.toInt(), day.toInt())
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private const val BOM = "﻿"

    private class PlanBuilder(val name: String, val weeks: Int?, val startDate: LocalDate?, val line: Int) {
        val days = mutableListOf<DayBuilder>()
        fun build() = ImportedPlan(name, weeks, startDate, days.map { it.build() }, line)
    }

    private class DayBuilder(val number: Int, val name: String, val line: Int) {
        val exercises = mutableListOf<ImportedPlanExercise>()
        fun build() = ImportedPlanDay(number, name, exercises.toList(), line)
    }
}
