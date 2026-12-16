package com.thrym.shared.cardio

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.countsForExerciseHistory
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.model.WeekStart
import com.thrym.shared.recognition.WeeklyGoalRules
import com.thrym.shared.workout.CardioBlock
import kotlin.math.round
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Average pace or speed. A pace is [secondsPerUnit] for the distance in [unit], a speed
 * ([CardioRateUnit.isSpeed]) is [speed] with one digit after the decimal separator.
 */
data class CardioRate(val unit: CardioRateUnit, val secondsPerUnit: Int, val speed: Double)

/** Sum over cardio blocks. [meters] is null if no block has a distance. */
data class CardioTotal(val blockCount: Int, val seconds: Int, val meters: Double?)

/**
 * One recorded cardio block of a finished workout, [epochDay] in the user's time zone.
 * [countsForExerciseHistory] false: the block shows in the workout and the weekly minutes, not on
 * the exercise page.
 */
data class CardioSetRecord(
    val setId: Long,
    val sessionId: Long,
    val exerciseId: Long,
    val completedAt: Long,
    val epochDay: Long,
    val block: CardioBlock,
    val countsForExerciseHistory: Boolean = true,
)

/** The blocks of one workout, oldest first. */
data class CardioSession(
    val sessionId: Long,
    val completedAt: Long,
    val epochDay: Long,
    val blocks: List<CardioBlock>,
    val total: CardioTotal,
)

/** A best value of one block and when it was reached. */
data class CardioBest(val sessionId: Long, val completedAt: Long, val block: CardioBlock)

/** [sessions] newest first. The bests are null without a block that has the value. */
data class CardioExerciseStats(
    val sessions: List<CardioSession>,
    val longestTime: CardioBest?,
    val longestDistance: CardioBest?,
    val bestPace: CardioBest?,
)

data class CardioWeek(val weekStartEpochDay: Long, val seconds: Int) {
    val minutes: Int get() = (seconds + 30) / 60
}

/** Everything the app derives from cardio blocks. Never part of volume, records or muscle groups. */
object CardioFigures {
    const val DEFAULT_WEEKS = 8
    private const val SECONDS_PER_HOUR = 3_600.0

    /**
     * The time of a block: the stored one, else that of its intervals, which end with the last
     * work phase. Null if only a distance was recorded.
     */
    fun seconds(block: CardioBlock): Int? = block.durationSeconds ?: run {
        val rounds = block.rounds ?: return null
        val work = block.workSeconds ?: return null
        val rest = block.restSeconds ?: return null
        rounds * work + (rounds - 1) * rest
    }

    /** Pace or speed of a steady block with time and distance; intervals have none. */
    fun rate(block: CardioBlock, profile: CardioProfile, unitSystem: UnitSystem): CardioRate? {
        if (block.hasIntervals) return null
        val seconds = block.durationSeconds ?: return null
        val meters = block.distanceMeters ?: return null
        val unit = profile.rateUnit(unitSystem)
        val metersPerUnit = when (unit) {
            CardioRateUnit.MINUTES_PER_KILOMETER, CardioRateUnit.KILOMETERS_PER_HOUR -> 1_000.0
            CardioRateUnit.MINUTES_PER_MILE, CardioRateUnit.MILES_PER_HOUR -> CardioDistanceUnit.MILES.metersPerUnit
            CardioRateUnit.MINUTES_PER_500_METERS -> 500.0
            CardioRateUnit.MINUTES_PER_100_METERS -> 100.0
        }
        val units = meters / metersPerUnit
        val pace = seconds / units
        // 1 m in a day: no pace anybody wants to read.
        if (pace > CardioBlock.MAX_SECONDS) return null
        return CardioRate(
            unit = unit,
            secondsPerUnit = round(pace).toInt(),
            speed = round(units / seconds * SECONDS_PER_HOUR * 10.0) / 10.0,
        )
    }

    fun total(blocks: List<CardioBlock>): CardioTotal = CardioTotal(
        blockCount = blocks.size,
        seconds = blocks.sumOf { seconds(it) ?: 0 },
        meters = blocks.mapNotNull { it.distanceMeters }.takeIf { it.isNotEmpty() }?.sum(),
    )

    /**
     * Statistics of one exercise over [sets], which hold only its blocks. A tie keeps the first one.
     * Blocks that do not count toward the exercise's history are left out.
     */
    fun exercise(sets: List<CardioSetRecord>, profile: CardioProfile): CardioExerciseStats {
        val ordered = sets.filter { it.countsForExerciseHistory }
            .sortedWith(compareBy({ it.completedAt }, { it.setId }))
        fun best(value: (CardioBlock) -> Double?): CardioBest? {
            var bestValue = 0.0
            var best: CardioSetRecord? = null
            for (set in ordered) {
                val current = value(set.block) ?: continue
                if (best == null || current > bestValue) {
                    best = set
                    bestValue = current
                }
            }
            return best?.let { CardioBest(it.sessionId, it.completedAt, it.block) }
        }
        return CardioExerciseStats(
            sessions = sessions(ordered),
            longestTime = best { seconds(it)?.toDouble() },
            longestDistance = best { it.distanceMeters },
            bestPace = best { block ->
                val meters = block.distanceMeters
                val time = block.durationSeconds
                if (block.hasIntervals || meters == null || time == null || meters < profile.minimumPaceDistanceMeters) {
                    null
                } else {
                    meters / time
                }
            },
        )
    }

    private fun sessions(ordered: List<CardioSetRecord>): List<CardioSession> = ordered
        .groupBy { it.sessionId }
        .map { (sessionId, sets) ->
            val blocks = sets.map { it.block }
            CardioSession(sessionId, sets.last().completedAt, sets.last().epochDay, blocks, total(blocks))
        }
        .sortedWith(compareByDescending<CardioSession> { it.completedAt }.thenByDescending { it.sessionId })

    /** Cardio time per week, oldest first, up to the week of [todayEpochDay]. Empty without any cardio. */
    fun weeks(
        sets: List<CardioSetRecord>,
        todayEpochDay: Long,
        weekStart: WeekStart,
        weekCount: Int = DEFAULT_WEEKS,
    ): List<CardioWeek> {
        if (sets.isEmpty()) return emptyList()
        val secondsByWeek = sets.groupBy { WeeklyGoalRules.weekStartOf(it.epochDay, weekStart) }
            .mapValues { (_, inWeek) -> inWeek.sumOf { seconds(it.block) ?: 0 } }
        val currentWeek = WeeklyGoalRules.weekStartOf(todayEpochDay, weekStart)
        return (weekCount - 1 downTo 0).map { back ->
            val week = currentWeek - back * 7L
            CardioWeek(week, secondsByWeek[week] ?: 0)
        }
    }

    /** The recorded blocks of the finished workouts in [payload], up to [nowEpochMillis]. */
    fun recordedSets(payload: BackupPayloadV1, nowEpochMillis: Long, timeZoneId: String): List<CardioSetRecord> {
        val timeZone = TimeZone.of(timeZoneId)
        val finished = payload.workoutSessions
            .filter { it.endTime != null && it.startTime <= nowEpochMillis }
            .mapTo(mutableSetOf()) { it.id }
        return payload.workoutSets.mapNotNull { set ->
            val block = set.cardio ?: return@mapNotNull null
            if (set.sessionId !in finished || set.completedAt > nowEpochMillis) return@mapNotNull null
            CardioSetRecord(
                setId = set.id,
                sessionId = set.sessionId,
                exerciseId = set.exerciseId,
                completedAt = set.completedAt,
                epochDay = Instant.fromEpochMilliseconds(set.completedAt).toLocalDateTime(timeZone).date.toEpochDays(),
                block = block,
                countsForExerciseHistory = set.countsForExerciseHistory(),
            )
        }
    }
}
