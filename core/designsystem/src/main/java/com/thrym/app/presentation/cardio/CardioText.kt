package com.thrym.app.presentation.cardio

import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.toSharedUnit
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.core.designsystem.R
import com.thrym.shared.cardio.CardioDistance
import com.thrym.shared.cardio.CardioDistanceUnit
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioFigures
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.cardio.CardioRate
import com.thrym.shared.cardio.CardioRateUnit
import com.thrym.shared.cardio.CardioTime
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.PlanExercise

/*
 * Cardio values as a line of text and, for TalkBack, spelled out: nobody should hear "30:00" or
 * "/500 m". The values come from `:shared`, only words and number formats are added here.
 */

/** "30 min" or "1:30 h", spoken "1 Stunde 30 Minuten": for plans and sums. */
fun UiStrings.cardioTime(seconds: Int): PlannedSetsLine {
    val short = CardioTime.short(seconds)
    return PlannedSetsLine(
        text = get(if (short.inHours) R.string.cardio_value_hours else R.string.cardio_value_minutes, short.value),
        description = spokenCardioTime(seconds)
    )
}

/** "1 Stunde 30 Minuten", without the parts that are 0. */
fun UiStrings.spokenCardioTime(seconds: Int): String {
    val parts = CardioTime.parts(seconds)
    return listOf(
        R.plurals.cardio_spoken_hours to parts.hours,
        R.plurals.cardio_spoken_minutes to parts.minutes,
        R.plurals.cardio_spoken_seconds to parts.seconds
    ).filter { (_, value) -> value > 0 }
        .ifEmpty { listOf(R.plurals.cardio_spoken_seconds to 0) }
        .joinToString(if (writesWithoutSpaces) "" else " ") { (plural, value) -> getQuantity(plural, value, value) }
}

/** "5 km", "3,1 mi" or "1.500 m". */
fun UiStrings.cardioDistance(meters: Double, unit: CardioDistanceUnit): PlannedSetsLine {
    val number = WeightFormatting.formatNumber(CardioDistance.value(meters, unit), CardioDistance.maxFractionDigits(unit), locale)
    val (text, spoken) = when (unit) {
        CardioDistanceUnit.KILOMETERS -> R.string.cardio_value_km to R.string.cardio_spoken_distance_km
        CardioDistanceUnit.MILES -> R.string.cardio_value_mi to R.string.cardio_spoken_distance_mi
        CardioDistanceUnit.METERS -> R.string.cardio_value_m to R.string.cardio_spoken_distance_m
    }
    return PlannedSetsLine(get(text, number), get(spoken, number))
}

/** "km", "mi" or "m", for the label of a field. */
fun UiStrings.cardioDistanceUnit(unit: CardioDistanceUnit): String = get(
    when (unit) {
        CardioDistanceUnit.KILOMETERS -> R.string.cardio_unit_km
        CardioDistanceUnit.MILES -> R.string.cardio_unit_mi
        CardioDistanceUnit.METERS -> R.string.cardio_unit_m
    }
)

/** "6:00 min/km", "2:05 /500 m" or "28,4 km/h". */
fun UiStrings.cardioRate(rate: CardioRate): PlannedSetsLine {
    val (text, spoken) = when (rate.unit) {
        CardioRateUnit.MINUTES_PER_KILOMETER -> R.string.cardio_pace_km to R.string.cardio_spoken_pace_km
        CardioRateUnit.MINUTES_PER_MILE -> R.string.cardio_pace_mi to R.string.cardio_spoken_pace_mi
        CardioRateUnit.MINUTES_PER_500_METERS -> R.string.cardio_pace_500m to R.string.cardio_spoken_pace_500m
        CardioRateUnit.MINUTES_PER_100_METERS -> R.string.cardio_pace_100m to R.string.cardio_spoken_pace_100m
        CardioRateUnit.KILOMETERS_PER_HOUR -> R.string.cardio_speed_kmh to R.string.cardio_spoken_speed_kmh
        CardioRateUnit.MILES_PER_HOUR -> R.string.cardio_speed_mph to R.string.cardio_spoken_speed_mph
    }
    if (!rate.unit.isSpeed) {
        return PlannedSetsLine(get(text, CardioTime.format(rate.secondsPerUnit)), get(spoken, spokenCardioTime(rate.secondsPerUnit)))
    }
    val speed = String.format(locale, "%.1f", rate.speed)
    return PlannedSetsLine(get(text, speed), get(spoken, speed))
}

/** What a plan asks for: "30 min", "5 km", "30 min · 5 km" or "8 × 1:00 / 1:00". */
fun UiStrings.cardioTarget(block: CardioBlock, profile: CardioProfile, unitSystem: UnitSystem): PlannedSetsLine = joinCardio(
    listOfNotNull(
        cardioIntervals(block) ?: block.durationSeconds?.let { cardioTime(it) },
        block.distanceMeters?.let { cardioDistance(it, profile.distanceUnit(unitSystem.toSharedUnit())) }
    )
)

/** What was done: "30:00 · 5 km · 6:00 min/km" or "8 × 1:00 / 1:00 · 3 km". */
fun UiStrings.cardioResult(block: CardioBlock, profile: CardioProfile, unitSystem: UnitSystem): PlannedSetsLine {
    val unit = unitSystem.toSharedUnit()
    return joinCardio(
        listOfNotNull(
            cardioIntervals(block) ?: block.durationSeconds?.let { PlannedSetsLine(CardioTime.format(it), spokenCardioTime(it)) },
            block.distanceMeters?.let { cardioDistance(it, profile.distanceUnit(unit)) },
            CardioFigures.rate(block, profile, unit)?.let { cardioRate(it) }
        )
    )
}

/**
 * The target of a cardio exercise in a plan: "30 min", "2 × 20 min", "3 × (8 × 1:00 / 1:00)",
 * different blocks one after the other ("30 min, 10 min"), and only "2 Blöcke" without a target.
 */
fun UiStrings.cardioPlanTarget(
    targetSets: Int,
    setTargets: List<PlannedSet>,
    profile: CardioProfile,
    unitSystem: UnitSystem
): PlannedSetsLine {
    val blocks = { count: Int -> getQuantity(R.plurals.cardio_blocks_count, count, count) }
    val groups = CardioPlan.groups(setTargets).ifEmpty {
        val count = blocks(CardioPlan.read(targetSets, setTargets).blockCount)
        return PlannedSetsLine(count, count)
    }
    val lines = groups.map { (count, block) ->
        val target = cardioTarget(block, profile, unitSystem)
        // "2 × 8 × 1:00 / 1:00" and "2 × 30 min · 5 km" would leave open what is done twice.
        val hasOneValue = !block.hasIntervals && (block.durationSeconds == null || block.distanceMeters == null)
        when {
            count == 1 -> target
            else -> PlannedSetsLine(
                text = get(if (hasOneValue) R.string.cardio_times_blocks else R.string.cardio_times_blocks_grouped, count, target.text),
                description = blocks(count) + listSeparator + target.description
            )
        }
    }
    return PlannedSetsLine(lines.joinToString(listSeparator) { it.text }, lines.joinToString(listSeparator) { it.description })
}

/** The name of an exercise in the summary of a plan, for cardio with its target: "Joggen (30 min)". */
fun UiStrings.withCardioTarget(
    name: String,
    planned: PlanExercise,
    exercise: Exercise?,
    unitSystem: UnitSystem
): PlannedSetsLine {
    val hasTarget = exercise?.category?.isCardio == true && planned.setTargets.any { it.cardio != null }
    if (exercise == null || !hasTarget) return PlannedSetsLine(name, name)
    val target = cardioPlanTarget(planned.targetSets, planned.setTargets, CardioProfile.forExercise(exercise.name), unitSystem)
    return PlannedSetsLine("$name (${target.text})", "$name, ${target.description}")
}

/** The texts to edit a recorded block or a plan target with, the numbers as the locale writes them. */
fun UiStrings.cardioDraft(block: CardioBlock, profile: CardioProfile, unitSystem: UnitSystem): CardioDraft = CardioInput.draftOf(
    block = block,
    profile = profile,
    unitSystem = unitSystem.toSharedUnit(),
    decimalSeparator = WeightFormatting.formatInputNumber(0.5, 1, locale).substring(1, 2)
)

/** Blocks that are not all alike. The editor makes them equal, only a backup can bring them in. */
val List<PlannedSet>.hasDifferentBlocks: Boolean get() = mapNotNull { it.cardio }.distinct().size > 1

private fun UiStrings.cardioIntervals(block: CardioBlock): PlannedSetsLine? {
    val rounds = block.rounds ?: return null
    val work = block.workSeconds ?: return null
    val rest = block.restSeconds ?: return null
    return PlannedSetsLine(
        text = get(R.string.cardio_intervals, rounds, CardioTime.format(work), CardioTime.format(rest)),
        description = if (rest == 0) {
            getQuantity(R.plurals.cardio_spoken_intervals_no_rest, rounds, rounds, spokenCardioTime(work))
        } else {
            getQuantity(R.plurals.cardio_spoken_intervals, rounds, rounds, spokenCardioTime(work), spokenCardioTime(rest))
        }
    )
}

/** Parts of one line, " · " for the eye and a comma for TalkBack. */
fun UiStrings.joinCardio(parts: List<PlannedSetsLine>): PlannedSetsLine = PlannedSetsLine(
    text = parts.joinToString(PART_SEPARATOR) { part ->
        // A part can be a joined line itself.
        part.text.split(PART_SEPARATOR).joinToString(PART_SEPARATOR, transform = ::keepTogether)
    },
    description = parts.joinToString(listSeparator) { it.description }
)

private val UiStrings.listSeparator: String
    get() = when (locale.language) {
        "zh" -> "，"
        "ja" -> "、"
        else -> ", "
    }

private val UiStrings.writesWithoutSpaces: Boolean get() = locale.language == "zh" || locale.language == "ja"

private const val PART_SEPARATOR = " · "

/** Lines break between the parts and the two times of an interval, not within "5 km" or "min/km". */
private fun keepTogether(part: String): String =
    part.replace("⁠", "").replace(' ', ' ').replace("/", "/⁠").replace("/⁠ ", "/ ")
