package com.thrym.shared.cardio

import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.UnitSystem

/** Unit a distance is typed and shown in. Stored are always meters. */
enum class CardioDistanceUnit(val metersPerUnit: Double) {
    METERS(1.0),
    KILOMETERS(1_000.0),
    MILES(1_609.344),
}

/** Unit of the value that follows from time and distance, see [CardioFigures.rate]. */
enum class CardioRateUnit(val isSpeed: Boolean) {
    MINUTES_PER_KILOMETER(false),
    MINUTES_PER_MILE(false),
    MINUTES_PER_500_METERS(false),
    MINUTES_PER_100_METERS(false),
    KILOMETERS_PER_HOUR(true),
    MILES_PER_HOUR(true),
}

/** How a cardio exercise is measured. */
enum class CardioProfile(
    /** Best average pace only counts from this distance on. */
    val minimumPaceDistanceMeters: Double,
    /** Distances in meters in both unit systems, as the machines and pools show them. */
    val usesMeters: Boolean = false,
    /** The entry starts with intervals as long as neither plan nor history says otherwise. */
    val startsWithIntervals: Boolean = false,
) {
    /** Walking, running and everything without a profile of its own. */
    PACE(1_000.0),
    SPRINT_INTERVALS(1_000.0, startsWithIntervals = true),
    BIKE(1_000.0),
    ROW(500.0, usesMeters = true),
    SWIM(100.0, usesMeters = true);

    fun distanceUnit(unitSystem: UnitSystem): CardioDistanceUnit = when {
        usesMeters -> CardioDistanceUnit.METERS
        unitSystem == UnitSystem.IMPERIAL -> CardioDistanceUnit.MILES
        else -> CardioDistanceUnit.KILOMETERS
    }

    fun rateUnit(unitSystem: UnitSystem): CardioRateUnit {
        val imperial = unitSystem == UnitSystem.IMPERIAL
        return when (this) {
            ROW -> CardioRateUnit.MINUTES_PER_500_METERS
            SWIM -> CardioRateUnit.MINUTES_PER_100_METERS
            BIKE -> if (imperial) CardioRateUnit.MILES_PER_HOUR else CardioRateUnit.KILOMETERS_PER_HOUR
            PACE, SPRINT_INTERVALS ->
                if (imperial) CardioRateUnit.MINUTES_PER_MILE else CardioRateUnit.MINUTES_PER_KILOMETER
        }
    }

    companion object {
        private val byCanonicalName = mapOf(
            "Sprintintervalle" to SPRINT_INTERVALS,
            "Fahrrad" to BIKE,
            "Ergometer" to BIKE,
            "Air Bike" to BIKE,
            "Rudergerät" to ROW,
            "Ski-Ergometer" to ROW,
            "Schwimmen" to SWIM,
        )

        /**
         * The profile of a cardio exercise by its stored name. Nothing about it is stored: an own
         * exercise (or a built-in the user renamed on iOS) is measured like a run.
         */
        fun forExercise(storedName: String): CardioProfile =
            BuiltInExerciseNameTable.find(storedName)?.let { byCanonicalName[it.canonicalName] } ?: PACE
    }
}
