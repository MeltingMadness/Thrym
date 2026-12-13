package com.thrym.shared.cardio

import com.thrym.shared.workout.CardioBlock
import kotlin.math.abs
import kotlin.math.round

/** Reading and converting distances. The platforms format the number with the device's locale. */
object CardioDistance {
    /** Most digits after the decimal separator: whole meters, otherwise two ("5.25 km"). */
    fun maxFractionDigits(unit: CardioDistanceUnit): Int = if (unit == CardioDistanceUnit.METERS) 0 else 2

    /** [meters] in [unit], rounded as it is shown. */
    fun value(meters: Double, unit: CardioDistanceUnit): Double {
        val scale = if (unit == CardioDistanceUnit.METERS) 1.0 else 100.0
        return round(meters / unit.metersPerUnit * scale) / scale
    }

    /**
     * Meters of a typed distance, or null if it cannot be read, is 0 or too long. Comma and point
     * both separate decimals. A field in whole meters has no decimals, there "1.500" is 1500.
     */
    fun parseMeters(text: String, unit: CardioDistanceUnit): Double? {
        val parts = text.trim().split(',', '.', '，', '．')
        if (parts.size > 2) return null
        val digits = parts.map { part ->
            part.map { char -> char.digitToIntOrNull() ?: return null }.joinToString("")
        }
        if (digits.all { it.isEmpty() } || digits.any { it.length > 9 }) return null
        val number = if (unit == CardioDistanceUnit.METERS) {
            if (digits.size == 2 && (digits[1].length != 3 || digits[0].length !in 1..3)) return null
            digits.joinToString("").toDoubleOrNull()
        } else {
            digits.joinToString(".") { it.ifEmpty { "0" } }.toDoubleOrNull()
        }
        val meters = (number ?: return null) * unit.metersPerUnit
        return meters.takeIf { it > 0.0 && it <= CardioBlock.MAX_DISTANCE_METERS }
    }

    /** [meters] as text for the field: no grouping, no trailing zeros, [decimalSeparator] of the locale. */
    fun inputText(meters: Double, unit: CardioDistanceUnit, decimalSeparator: String): String {
        val hundredths = round(abs(value(meters, unit)) * 100.0).toLong()
        val fraction = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
        return "${hundredths / 100}" + if (fraction.isEmpty()) "" else decimalSeparator + fraction
    }
}
