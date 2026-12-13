package com.thrym.shared.cardio

import com.thrym.shared.workout.CardioBlock

/** What a number without a colon means in a time field. The field shows the unit. */
enum class CardioPlainNumber(val seconds: Int) {
    /** The time of a steady block: "30" is 30:00. */
    MINUTES(60),

    /** Work and rest of an interval: "30" is 0:30. */
    SECONDS(1),
}

/** A duration split up, for spoken text ("1 hour 30 minutes"). */
data class CardioTimeParts(val hours: Int, val minutes: Int, val seconds: Int)

/** A duration for short texts: "30" min, "12:30" min, or "1:30" h with [inHours]. */
data class CardioShortTime(val value: String, val inHours: Boolean)

/** Reading and writing durations. The digits are the same in every language. */
object CardioTime {
    private const val MINUTE = 60
    private const val HOUR = 3_600
    private val separators = setOf(':', '：', ',', '.', '，', '．')

    /**
     * Seconds of a typed duration, or null if it cannot be read.
     *
     * "1:30" is always minutes and seconds, "1:05:00" hours, minutes and seconds. A number alone
     * takes the unit of [plainNumber]. Comma and point count as a colon, because a number pad has
     * no colon; after a separator two digits are needed, so a half typed "1:3" and a decimal
     * "1,5" are rejected instead of being misread. 0 is readable (a rest may be 0), over a day is not.
     */
    fun parse(text: String, plainNumber: CardioPlainNumber): Int? {
        val parts = text.trim().split(*separators.toCharArray())
        if (parts.size > 3) return null
        val numbers = parts.mapIndexed { index, part ->
            if (index > 0 && part.length != 2) return null
            when {
                part.isEmpty() && parts.size == 2 -> 0 // ":30"
                part.isEmpty() || part.length > 5 -> return null
                else -> part.fold(0) { value, char -> value * 10 + (char.digitToIntOrNull() ?: return null) }
            }
        }
        if (numbers.drop(1).any { it >= MINUTE }) return null
        val seconds = when (numbers.size) {
            1 -> numbers[0].toLong() * plainNumber.seconds
            2 -> numbers[0].toLong() * MINUTE + numbers[1]
            else -> numbers[0].toLong() * HOUR + numbers[1] * MINUTE + numbers[2]
        }
        return seconds.takeIf { it <= CardioBlock.MAX_SECONDS }?.toInt()
    }

    /** "0:45", "30:00" or "1:05:00"; [parse] reads it back in every field. */
    fun format(seconds: Int): String {
        val parts = parts(seconds)
        val rest = parts.seconds.twoDigits()
        return if (parts.hours > 0) "${parts.hours}:${parts.minutes.twoDigits()}:$rest" else "${parts.minutes}:$rest"
    }

    /** For "30 min" and "1:30 h": without seconds where there are none. */
    fun short(seconds: Int): CardioShortTime {
        val parts = parts(seconds)
        return when {
            parts.hours == 0 && parts.seconds == 0 -> CardioShortTime("${parts.minutes}", inHours = false)
            parts.hours == 0 -> CardioShortTime(format(seconds), inHours = false)
            parts.seconds == 0 -> CardioShortTime("${parts.hours}:${parts.minutes.twoDigits()}", inHours = true)
            else -> CardioShortTime(format(seconds), inHours = true)
        }
    }

    fun parts(seconds: Int): CardioTimeParts {
        val value = seconds.coerceAtLeast(0)
        return CardioTimeParts(value / HOUR, value % HOUR / MINUTE, value % MINUTE)
    }

    private fun Int.twoDigits(): String = toString().padStart(2, '0')
}
