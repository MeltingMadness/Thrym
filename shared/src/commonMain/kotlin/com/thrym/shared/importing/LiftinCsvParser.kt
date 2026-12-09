package com.thrym.shared.importing

/**
 * Reads Liftin's CSV export.
 *
 * Seen in a real export: header `Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception`,
 * `;` as separator, no quotes, one row per set, UTF-8 without BOM. Dates as `2025-08-12 09:50`
 * without time zone, durations as `38m`, `1h 2m` or `1h`, weights as `57.5 kg` (also negative for
 * assisted exercises, `-14 kg`), warm-ups marked with `x` and numbered on their own, exercise names
 * in the app language even though the header is English.
 *
 * Not seen, read tolerantly: weights in `lb`/`lbs` or with a decimal comma, times in the
 * Reps/Time column (`45s`, `1:30`, `1m 30s`), numbers in Perception (read as RPE when between
 * 0 and 10, otherwise kept as note), other column orders (columns are found by header name) and
 * `,` or tab as separator.
 *
 * Rows belong to one workout when Date, Duration and Routine agree. Within a workout, rows with the
 * same exercise name form one exercise in the order they first appear; the Set column is not used,
 * because warm-ups restart its numbering. Sets with 0 reps are skipped as not done.
 */
object LiftinCsvParser {

    private const val DATE = "date"
    private const val DURATION = "duration"
    private const val ROUTINE = "routine"
    private const val EXERCISE = "exercise"
    private const val WARMUP = "warmup"
    private const val WEIGHT = "weight"
    private const val REPS_OR_TIME = "reps/time"
    private const val GOAL = "goal"
    private const val PERCEPTION = "perception"

    private val REQUIRED_COLUMNS = listOf(DATE, EXERCISE, WEIGHT, REPS_OR_TIME)
    private val WEIGHT_WITH_UNIT = Regex("""^([+-]?\d+(?:[.,]\d+)?)\s*(kg|kgs|lb|lbs)?$""", RegexOption.IGNORE_CASE)
    private val NOT_WARMUP = setOf("", "0", "-", "no", "nein", "false", "falsch")

    /** True when [headerLine] is a Liftin header: it names the columns this parser needs. */
    fun matchesHeader(headerLine: String): Boolean {
        val columns = headerColumns(headerLine)
        return REQUIRED_COLUMNS.all { it in columns }
    }

    private fun headerColumns(headerLine: String): Map<String, Int> =
        splitCsvLine(headerLine, guessCsvDelimiter(headerLine))
            .mapIndexed { index, name -> name.trim().removePrefix("﻿").lowercase() to index }
            .reversed()
            .toMap()

    fun parse(text: String): ParsedForeignImport {
        val lines = text.lines()
        val headerIndex = lines.indexOfFirst { it.isNotBlank() }
        require(headerIndex >= 0 && matchesHeader(lines[headerIndex])) { "Not a Liftin CSV export" }
        val delimiter = guessCsvDelimiter(lines[headerIndex])
        val columns = headerColumns(lines[headerIndex])
        val requiredFieldCount = REQUIRED_COLUMNS.maxOf { columns.getValue(it) } + 1

        val warnings = mutableListOf<ImportWarning>()
        val workouts = LinkedHashMap<String, WorkoutBuilder>()

        for (index in headerIndex + 1 until lines.size) {
            val line = lines[index]
            if (line.isBlank()) continue
            val lineNumber = index + 1
            val fields = splitCsvLine(line, delimiter).map { it.trim() }
            fun field(name: String): String = columns[name]?.let { fields.getOrNull(it) }.orEmpty()

            if (fields.size < requiredFieldCount) {
                warnings += ImportWarning(ImportWarningReason.WRONG_COLUMN_COUNT, lineNumber, line)
                continue
            }
            val rawDate = field(DATE)
            val start = ImportValues.localDateTime(rawDate)
            if (start == null) {
                warnings += ImportWarning(ImportWarningReason.INVALID_DATE, lineNumber, rawDate)
                continue
            }
            val exerciseName = field(EXERCISE)
            if (exerciseName.isEmpty()) {
                warnings += ImportWarning(ImportWarningReason.MISSING_EXERCISE, lineNumber, line)
                continue
            }
            val set = readSet(field(WEIGHT), field(REPS_OR_TIME), lineNumber, warnings) ?: continue
            val perception = field(PERCEPTION)
            val rpe = ImportValues.decimal(perception)?.takeIf { it in 0.0..10.0 }
            val completeSet = set.copy(
                isWarmup = field(WARMUP).lowercase() !in NOT_WARMUP,
                rpe = rpe,
                note = perception.takeIf { it.isNotEmpty() && rpe == null },
            )

            val rawDuration = field(DURATION)
            val routine = field(ROUTINE)
            val key = listOf(rawDate, rawDuration, routine).joinToString("\u0000")
            val workout = workouts.getOrPut(key) {
                val duration = ImportValues.workoutDurationSeconds(rawDuration)
                if (duration == null && rawDuration.isNotEmpty()) {
                    warnings += ImportWarning(ImportWarningReason.INVALID_DURATION, lineNumber, rawDuration)
                }
                WorkoutBuilder(start, duration, routine.ifEmpty { null }, lineNumber)
            }
            workout.add(exerciseName, ImportValues.wholeNumber(field(GOAL)), completeSet)
        }

        return ParsedForeignImport(
            format = ForeignImportFormat.LIFTIN_CSV,
            workouts = workouts.values.map { it.build() }.sortedBy { it.startLocal },
            warnings = warnings,
        )
    }

    /** The set of one row, or null after adding the warning why it is skipped. */
    private fun readSet(
        rawWeight: String,
        rawRepsOrTime: String,
        lineNumber: Int,
        warnings: MutableList<ImportWarning>,
    ): ImportedSet? {
        var weightKg: Double? = null
        var assistedKg: Double? = null
        if (rawWeight.isNotEmpty()) {
            val match = WEIGHT_WITH_UNIT.matchEntire(rawWeight)
            val amount = match?.groupValues?.get(1)?.let(ImportValues::decimal)
            if (match == null || amount == null) {
                warnings += ImportWarning(ImportWarningReason.INVALID_WEIGHT, lineNumber, rawWeight)
                return null
            }
            val isPound = match.groupValues[2].lowercase().startsWith("lb")
            val kg = if (isPound) ImportValues.lbToKg(amount) else ImportValues.roundKg(amount)
            if (kg < 0) assistedKg = -kg else weightKg = kg + 0.0 // + 0.0 turns -0.0 into 0.0
        }

        var reps: Int? = null
        var durationSeconds: Int? = null
        if (rawRepsOrTime.isNotEmpty()) {
            val wholeReps = ImportValues.wholeNumber(rawRepsOrTime)
            if (wholeReps != null) {
                reps = wholeReps
            } else {
                val seconds = ImportValues.setDurationSeconds(rawRepsOrTime)
                if (seconds == null) {
                    warnings += ImportWarning(ImportWarningReason.INVALID_REPS, lineNumber, rawRepsOrTime)
                    return null
                }
                if (seconds > ImportValues.MAX_SET_SECONDS) {
                    warnings += ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, lineNumber, rawRepsOrTime)
                    return null
                }
                durationSeconds = seconds.toInt()
            }
        }
        if ((reps ?: 0) == 0 && (durationSeconds ?: 0) == 0) {
            warnings += ImportWarning(ImportWarningReason.NOT_COMPLETED, lineNumber, rawRepsOrTime)
            return null
        }
        val heaviest = maxOf(weightKg ?: 0.0, assistedKg ?: 0.0)
        if (heaviest > ImportValues.MAX_WEIGHT_KG || (reps ?: 0) > ImportValues.MAX_REPS) {
            warnings += ImportWarning(ImportWarningReason.IMPLAUSIBLE_VALUE, lineNumber, "$rawWeight / $rawRepsOrTime")
            return null
        }
        return ImportedSet(
            weightKg = weightKg,
            reps = reps,
            durationSeconds = durationSeconds,
            assistedKg = assistedKg,
            sourceLine = lineNumber,
        )
    }
}
