package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime
import kotlin.math.round

/** Parsing of the numbers, dates and durations the export formats share. */
internal object ImportValues {

    const val KG_PER_LB = 0.45359237
    const val MAX_WEIGHT_KG = 1000.0
    const val MAX_REPS = 1000
    const val MAX_SET_SECONDS = 24 * 60 * 60
    const val MAX_WORKOUT_SECONDS = 24L * 60 * 60

    private val DECIMAL = Regex("""^[+-]?\d+(?:[.,]\d+)?$""")

    /**
     * A decimal number with `.` or `,` as decimal separator and an optional sign. Thousands
     * separators and exponents are refused, because "1.234" could be either.
     */
    fun decimal(text: String): Double? {
        val trimmed = text.trim()
        if (!DECIMAL.matches(trimmed)) return null
        return trimmed.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** A whole, non-negative number; "8.0" counts as 8. */
    fun wholeNumber(text: String): Int? {
        val value = decimal(text) ?: return null
        if (value < 0 || value != kotlin.math.floor(value) || value > Int.MAX_VALUE) return null
        return value.toInt()
    }

    /** kg rounded to grams, so lb conversions do not carry float noise. */
    fun roundKg(value: Double): Double = round(value * 1000.0) / 1000.0

    fun lbToKg(value: Double): Double = roundKg(value * KG_PER_LB)

    // region Dates

    private val ISO_DATE_TIME =
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T]+|,\s*)(\d{1,2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?\s*(.*)$""")
    private val GERMAN_DATE_TIME =
        Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(.*)$""")
    private val US_DATE_TIME =
        Regex("""^(\d{1,2})/(\d{1,2})/(\d{4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(.*)$""")

    /**
     * A local date and time as the exports write it:
     * - `2025-08-12 09:50` (Liftin), also with seconds or `T`
     * - `2026-03-14 5:45 pm`, `2025-03-10 07:05 Uhr` (Alpha Progression in English and German)
     * - `14.03.2026 17:45`, optionally with ` Uhr`
     * - `3/14/2026 5:45 PM` (US order: month first)
     *
     * Returns null for impossible values (30 February, 16:41 pm) and for anything else, including
     * a time zone suffix.
     */
    fun localDateTime(text: String): LocalDateTime? {
        val trimmed = text.trim()
        ISO_DATE_TIME.matchEntire(trimmed)?.let { match ->
            val (year, month, day) = match.destructured
            return build(year, month, day, match.groupValues[4], match.groupValues[5], match.groupValues[6], match.groupValues[7])
        }
        GERMAN_DATE_TIME.matchEntire(trimmed)?.let { match ->
            val (day, month, year) = match.destructured
            return build(year, month, day, match.groupValues[4], match.groupValues[5], match.groupValues[6], match.groupValues[7])
        }
        US_DATE_TIME.matchEntire(trimmed)?.let { match ->
            val (month, day, year) = match.destructured
            return build(year, month, day, match.groupValues[4], match.groupValues[5], match.groupValues[6], match.groupValues[7])
        }
        return null
    }

    private fun build(
        year: String,
        month: String,
        day: String,
        hour: String,
        minute: String,
        second: String,
        suffix: String,
    ): LocalDateTime? {
        val rawHour = hour.toInt()
        val hour24 = when (suffix.trim().lowercase()) {
            "", "uhr", "h" -> rawHour
            "am", "a.m.", "a. m." -> if (rawHour in 1..12) rawHour % 12 else return null
            "pm", "p.m.", "p. m." -> if (rawHour in 1..12) rawHour % 12 + 12 else return null
            else -> return null
        }
        return try {
            LocalDateTime(
                year = year.toInt(),
                month = month.toInt(),
                day = day.toInt(),
                hour = hour24,
                minute = minute.toInt(),
                second = second.ifEmpty { "0" }.toInt(),
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    // endregion

    // region Durations

    private enum class TimeUnit(val seconds: Long) { HOUR(3600), MINUTE(60), SECOND(1) }

    private val UNIT_WORDS: Map<String, TimeUnit> = buildMap {
        listOf("h", "hr", "hrs", "hour", "hours", "std", "stunde", "stunden").forEach { put(it, TimeUnit.HOUR) }
        listOf("m", "min", "mins", "minute", "minutes", "minuten").forEach { put(it, TimeUnit.MINUTE) }
        listOf("s", "sec", "secs", "second", "seconds", "sek", "sekunde", "sekunden").forEach { put(it, TimeUnit.SECOND) }
    }

    private val CLOCK = Regex("""^(\d+):(\d{2})(?::(\d{2}))?\s*([\p{L}.]*)$""")
    private val AMOUNT_WITH_UNIT = Regex("""(\d+(?:[.,]\d+)?)\s*([\p{L}]+)\.?""")
    private val FILLER = Regex("""^[\s,]*(?:(?:and|und)[\s,]*)?$""")

    private fun unitOf(word: String): TimeUnit? = UNIT_WORDS[word.trim().trimEnd('.').lowercase()]

    /**
     * A workout duration in seconds: `38m`, `1h 2m`, `1h` (Liftin), `42 min`, `1:12 hr`,
     * `1:05 Std.`, `42 Min.`, `1 Std. 10 Min.` (Alpha Progression). A clock form without unit or
     * with an hour unit is H:MM, with a minute unit M:SS. Null when unreadable, 0 or over a day.
     */
    fun workoutDurationSeconds(text: String): Long? =
        duration(text, clockDefault = TimeUnit.HOUR)?.takeIf { it in 1..MAX_WORKOUT_SECONDS }

    /**
     * A set's time in seconds: `45s`, `1m 30s`, `90 sec`, `2 min`, `1:30` (M:SS), `1:00:00`.
     * A bare number is not a time here; the callers read it as reps or seconds themselves.
     */
    fun setDurationSeconds(text: String): Long? =
        duration(text, clockDefault = TimeUnit.MINUTE)

    private fun duration(text: String, clockDefault: TimeUnit): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        CLOCK.matchEntire(trimmed)?.let { match ->
            val first = match.groupValues[1].toLong()
            val second = match.groupValues[2].toLong()
            val third = match.groupValues[3]
            val unitWord = match.groupValues[4]
            if (second >= 60) return null
            if (third.isNotEmpty()) {
                val seconds = third.toLong()
                if (seconds >= 60 || (unitWord.isNotEmpty() && unitOf(unitWord) != TimeUnit.HOUR)) return null
                return first * 3600 + second * 60 + seconds
            }
            val unit = if (unitWord.isEmpty()) clockDefault else unitOf(unitWord) ?: return null
            return when (unit) {
                TimeUnit.HOUR -> first * 3600 + second * 60
                TimeUnit.MINUTE -> first * 60 + second
                TimeUnit.SECOND -> null
            }
        }
        var total = 0.0
        var found = false
        val rest = AMOUNT_WITH_UNIT.replace(trimmed) { match ->
            val unit = unitOf(match.groupValues[2])
            val amount = match.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (unit == null || amount == null) {
                match.value
            } else {
                total += amount * unit.seconds
                found = true
                " "
            }
        }
        if (!found || !FILLER.matches(rest)) return null
        return round(total).toLong()
    }

    // endregion
}
