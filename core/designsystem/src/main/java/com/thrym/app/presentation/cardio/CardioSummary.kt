package com.thrym.app.presentation.cardio

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioDistanceUnit
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioTotal

/** Time and distance of a workout's cardio, for its head, its summary and the history. */
data class CardioSummary(
    val total: CardioTotal,
    val distanceUnit: CardioDistanceUnit,
    /** Nothing but cardio was logged: its figures take the place of the volume. */
    val isOnlyCardio: Boolean
)

/** The cardio among the [logged] sets of a workout by exercise, or null without any. */
fun cardioSummary(logged: List<Pair<Exercise, List<WorkoutSet>>>, unitSystem: UnitSystem): CardioSummary? {
    val sets = logged.flatMap { it.second }.filter { it.isLogged }
    val blocks = sets.mapNotNull { it.cardio }
    if (blocks.isEmpty()) return null
    return CardioSummary(
        total = CardioFigures.total(blocks),
        distanceUnit = cardioSumUnit(
            logged.filter { (_, own) -> own.any { it.cardio?.distanceMeters != null } }
                .map { (exercise, _) -> CardioProfile.forExercise(exercise.name) },
            unitSystem
        ),
        isOnlyCardio = blocks.size == sets.size
    )
}

/**
 * The unit for a sum of distances: meters only while every exercise with a distance is measured
 * in meters, such as on a rowing machine. [profiles] are those with a distance; without any known
 * it is kilometers or miles.
 */
fun cardioSumUnit(profiles: List<CardioProfile>, unitSystem: UnitSystem): CardioDistanceUnit {
    val units = profiles.map { it.distanceUnit(unitSystem.toSharedUnit()) }
    return units.firstOrNull { it != CardioDistanceUnit.METERS }
        ?: units.firstOrNull()
        ?: CardioProfile.PACE.distanceUnit(unitSystem.toSharedUnit())
}

/** A value with its name, such as "Cardio time" and "45 min". */
data class CardioFigure(val label: String, val value: PlannedSetsLine)

/** Time and distance with their names, in place of the volume. What no block has is left out. */
fun UiStrings.cardioFigures(summary: CardioSummary): List<CardioFigure> = listOfNotNull(
    summary.total.seconds.takeIf { it > 0 }?.let { CardioFigure(get(R.string.cardio_time), cardioTime(it)) },
    summary.total.meters?.let { CardioFigure(get(R.string.cardio_distance), cardioDistance(it, summary.distanceUnit)) }
)

/** "Cardio: 45 min · 7 km", for a line that names other figures too. */
fun UiStrings.cardioLine(summary: CardioSummary): PlannedSetsLine {
    val line = joinCardio(cardioFigures(summary).map { it.value })
    return PlannedSetsLine(get(R.string.cardio_line, line.text), get(R.string.cardio_line, line.description))
}
