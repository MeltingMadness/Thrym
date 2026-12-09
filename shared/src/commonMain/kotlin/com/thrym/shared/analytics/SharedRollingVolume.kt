package com.thrym.shared.analytics

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupWorkoutSession
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.round
import kotlin.time.Instant

/**
 * Rolling training volume over the last 30, 60, 90 or 365 days or since the first training.
 *
 * One pure function for Android and iOS: Android feeds it the export payload from
 * `ReadinessProjectionSource`, iOS calls it through `IosTrainingFeature.rollingVolumeJson`.
 *
 * Volume is the same as in the eight-week trend ([SharedTrainingAnalytics.workSetTonnage]):
 * weight × reps of the work sets, without warmups. Bodyweight exercises store only the extra
 * load, so a pure bodyweight set adds 0 kg; the number of work sets is the second figure for
 * that reason. Deload sessions count and are flagged instead of being dropped.
 *
 * Windows are local calendar days in [timeZoneId], ending today (inclusive): 30 days are
 * today and the 29 days before. The previous period has the same length and ends the day
 * before the current one starts. A set belongs to the local day of its `completedAt`, so a
 * DST change or a session across midnight never moves a set into the wrong window.
 */
object SharedRollingVolume {

    /** Changes up to this size (in percent, both directions) read as stable. */
    const val STABLE_THRESHOLD_PERCENT = 3.0

    private const val DAYS_PER_WEEK = 7.0

    fun compute(
        payload: BackupPayloadV1,
        nowEpochMillis: Long,
        timeZoneId: String,
        filter: RollingVolumeFilter = RollingVolumeFilter.ALL,
    ): TrainingRollingVolume {
        val timeZone = TimeZone.of(timeZoneId)
        val today = localDate(nowEpochMillis, timeZone)
        val completedSessions = payload.workoutSessions.filter {
            it.endTime != null && it.startTime <= nowEpochMillis
        }
        val sessionsById = completedSessions
            .filter(filter::matches)
            .associateBy { it.id }

        val workSets = payload.workoutSets.asSequence()
            .filter { it.sessionId in sessionsById && it.completedAt <= nowEpochMillis }
            .mapNotNull { set ->
                val tonnage = SharedTrainingAnalytics.workSetTonnage(set) ?: return@mapNotNull null
                WorkSet(
                    sessionId = set.sessionId,
                    date = localDate(set.completedAt, timeZone),
                    tonnageKg = tonnage,
                    isDeload = sessionsById[set.sessionId]?.isDeload == true,
                )
            }
            .toList()
        val firstDate = workSets.minOfOrNull { it.date }

        return TrainingRollingVolume(
            generatedAtEpochMillis = nowEpochMillis,
            timeZoneId = timeZoneId,
            today = today.toString(),
            filter = filter,
            firstTrainingDate = firstDate?.toString(),
            windows = RollingVolumeRange.entries.map { range ->
                window(range, workSets, today, firstDate)
            },
            planOptions = planOptions(payload, completedSessions),
        )
    }

    private data class WorkSet(
        val sessionId: Long,
        val date: LocalDate,
        val tonnageKg: Double,
        val isDeload: Boolean,
    )

    private data class Totals(
        val volumeKg: Double,
        val workSets: Int,
        val sessions: Int,
        val containsDeload: Boolean,
    )

    private fun window(
        range: RollingVolumeRange,
        workSets: List<WorkSet>,
        today: LocalDate,
        firstDate: LocalDate?,
    ): TrainingRollingVolumeWindow {
        val days = range.days
        if (days == null) {
            // "Gesamt": from the first training to today, without a previous period.
            val totals = totals(workSets, firstDate ?: today, today)
            val coveredDays = firstDate?.let { it.daysUntil(today) + 1 } ?: 0
            return TrainingRollingVolumeWindow(
                range = range,
                startDate = firstDate?.toString(),
                endDate = today.toString(),
                coveredDays = coveredDays,
                weeks = weeksFor(coveredDays),
                volumeKg = totals.volumeKg,
                perWeekKg = totals.volumeKg / weeksFor(coveredDays),
                workSets = totals.workSets,
                sessions = totals.sessions,
                containsDeload = totals.containsDeload,
                previousStartDate = null,
                previousEndDate = null,
                previousVolumeKg = null,
                previousPerWeekKg = null,
                previousWorkSets = null,
                previousContainsDeload = false,
                comparison = RollingVolumeComparison.NO_PREVIOUS_PERIOD,
                changePercent = null,
                trend = null,
            )
        }

        val start = today.minus(days - 1, DateTimeUnit.DAY)
        val previousEnd = start.minus(1, DateTimeUnit.DAY)
        val previousStart = start.minus(days, DateTimeUnit.DAY)
        val current = totals(workSets, start, today)
        val previous = totals(workSets, previousStart, previousEnd)

        // Before the first training the window holds nothing, so the average per week only
        // counts the days since then. Otherwise 365 days would read as a quarter of 90 days
        // for someone who started three months ago.
        val coveredDays = when {
            firstDate == null -> days
            firstDate > start -> firstDate.daysUntil(today) + 1
            else -> days
        }
        val comparison = when {
            firstDate == null || firstDate > previousStart -> RollingVolumeComparison.INCOMPLETE_HISTORY
            previous.volumeKg <= 0.0 -> RollingVolumeComparison.EMPTY_PREVIOUS_PERIOD
            else -> RollingVolumeComparison.AVAILABLE
        }
        // Rounded to one decimal, as both apps show it, so "+3.0 %" never gets an up arrow.
        val changePercent = if (comparison == RollingVolumeComparison.AVAILABLE) {
            round((current.volumeKg - previous.volumeKg) / previous.volumeKg * 1_000.0) / 10.0
        } else {
            null
        }
        return TrainingRollingVolumeWindow(
            range = range,
            startDate = start.toString(),
            endDate = today.toString(),
            coveredDays = coveredDays,
            weeks = weeksFor(coveredDays),
            volumeKg = current.volumeKg,
            perWeekKg = current.volumeKg / weeksFor(coveredDays),
            workSets = current.workSets,
            sessions = current.sessions,
            containsDeload = current.containsDeload,
            previousStartDate = previousStart.toString(),
            previousEndDate = previousEnd.toString(),
            previousVolumeKg = previous.volumeKg,
            previousPerWeekKg = previous.volumeKg / (days / DAYS_PER_WEEK),
            previousWorkSets = previous.workSets,
            previousContainsDeload = previous.containsDeload,
            comparison = comparison,
            changePercent = changePercent,
            trend = changePercent?.let(::trendFor),
        )
    }

    /** Direction of a change: within ±[STABLE_THRESHOLD_PERCENT] it is stable. */
    fun trendFor(changePercent: Double): RollingVolumeTrend = when {
        abs(changePercent) <= STABLE_THRESHOLD_PERCENT -> RollingVolumeTrend.STABLE
        changePercent > 0.0 -> RollingVolumeTrend.UP
        else -> RollingVolumeTrend.DOWN
    }

    /** At least one week, so a first training today does not read as seven times its volume. */
    private fun weeksFor(coveredDays: Int): Double = maxOf(coveredDays.toDouble(), DAYS_PER_WEEK) / DAYS_PER_WEEK

    private fun totals(workSets: List<WorkSet>, start: LocalDate, endInclusive: LocalDate): Totals {
        var volume = 0.0
        var count = 0
        var deload = false
        val sessions = mutableSetOf<Long>()
        for (set in workSets) {
            if (set.date < start || set.date > endInclusive) continue
            val next = volume + set.tonnageKg
            if (next.isFinite()) volume = next
            count += 1
            sessions += set.sessionId
            if (set.isDeload) deload = true
        }
        return Totals(volumeKg = volume, workSets = count, sessions = sessions.size, containsDeload = deload)
    }

    /**
     * Plans and meta plans that have at least one completed training, by name.
     *
     * A plan filter matches `session.planId`, which a session also carries when it ran inside
     * a meta plan rotation. A meta plan filter matches `session.metaPlanId` and so takes the
     * whole rotation together.
     */
    private fun planOptions(
        payload: BackupPayloadV1,
        sessions: List<BackupWorkoutSession>,
    ): List<RollingVolumePlanOption> {
        val planIds = sessions.mapNotNull { it.planId }.toSet()
        val metaPlanIds = sessions.mapNotNull { it.metaPlanId }.toSet()
        val metaPlans = payload.metaTrainingPlans
            .filter { it.id in metaPlanIds }
            .map { RollingVolumePlanOption(RollingVolumePlanKind.META_PLAN, it.id, it.name) }
        val plans = payload.trainingPlans
            .filter { it.id in planIds }
            .map { RollingVolumePlanOption(RollingVolumePlanKind.PLAN, it.id, it.name) }
        val byName = compareBy<RollingVolumePlanOption> { it.name.lowercase() }.thenBy { it.id }
        return metaPlans.sortedWith(byName) + plans.sortedWith(byName)
    }

    private fun localDate(epochMillis: Long, timeZone: TimeZone): LocalDate =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(timeZone).date
}

/** Length of a rolling window; [ALL_TIME] runs from the first training to today. */
@Serializable
enum class RollingVolumeRange(val days: Int?) {
    DAYS_30(30),
    DAYS_60(60),
    DAYS_90(90),
    DAYS_365(365),
    ALL_TIME(null),
}

/** What the card shows as its main figure. Display only, never stored in a backup. */
@Serializable
enum class RollingVolumeDisplayMode {
    PER_WEEK,
    TOTAL,
    CHANGE,
}

@Serializable
enum class RollingVolumeTrend {
    UP,
    STABLE,
    DOWN,
}

/** Whether a window can be compared with the period right before it, and if not, why. */
@Serializable
enum class RollingVolumeComparison {
    AVAILABLE,

    /** "Gesamt" has no period before it. */
    NO_PREVIOUS_PERIOD,

    /** The previous period starts before the first training (of the filter). */
    INCOMPLETE_HISTORY,

    /** The previous period has no volume, so a percentage would divide by zero. */
    EMPTY_PREVIOUS_PERIOD,
}

@Serializable
enum class RollingVolumePlanKind {
    PLAN,
    META_PLAN,
}

/** All trainings, one plan (`session.planId`) or one meta plan (`session.metaPlanId`). */
@Serializable
data class RollingVolumeFilter(
    val planId: Long? = null,
    val metaPlanId: Long? = null,
) {
    init {
        require(planId == null || metaPlanId == null) { "Filter by plan or meta plan, not both" }
    }

    internal fun matches(session: BackupWorkoutSession): Boolean = when {
        planId != null -> session.planId == planId
        metaPlanId != null -> session.metaPlanId == metaPlanId
        else -> true
    }

    companion object {
        val ALL = RollingVolumeFilter()

        fun plan(id: Long) = RollingVolumeFilter(planId = id)

        fun metaPlan(id: Long) = RollingVolumeFilter(metaPlanId = id)

        fun of(option: RollingVolumePlanOption): RollingVolumeFilter = when (option.kind) {
            RollingVolumePlanKind.PLAN -> plan(option.id)
            RollingVolumePlanKind.META_PLAN -> metaPlan(option.id)
        }
    }
}

@Serializable
data class RollingVolumePlanOption(
    val kind: RollingVolumePlanKind,
    val id: Long,
    val name: String,
)

@Serializable
data class TrainingRollingVolume(
    val generatedAtEpochMillis: Long,
    val timeZoneId: String,
    /** Local date the windows end on (inclusive). */
    val today: String,
    val filter: RollingVolumeFilter,
    /** Local date of the first work set within the filter; `null` without any. */
    val firstTrainingDate: String?,
    /** One entry per [RollingVolumeRange], in that order. */
    val windows: List<TrainingRollingVolumeWindow>,
    /** Meta plans first, then plans, each by name. */
    val planOptions: List<RollingVolumePlanOption>,
) {
    fun window(range: RollingVolumeRange): TrainingRollingVolumeWindow? = windows.firstOrNull { it.range == range }
}

/**
 * One rolling window. Previous-period values are `null` for [RollingVolumeRange.ALL_TIME];
 * [changePercent] and [trend] are only set when [comparison] is
 * [RollingVolumeComparison.AVAILABLE], so a missing comparison never shows as 0 %.
 */
@Serializable
data class TrainingRollingVolumeWindow(
    val range: RollingVolumeRange,
    /** First day of the window; `null` for "Gesamt" without any training. */
    val startDate: String?,
    val endDate: String,
    /** Days the average per week divides by: the window, at most since the first training. */
    val coveredDays: Int,
    /** `coveredDays / 7`, at least 1. */
    val weeks: Double,
    val volumeKg: Double,
    val perWeekKg: Double,
    val workSets: Int,
    val sessions: Int,
    val containsDeload: Boolean,
    val previousStartDate: String?,
    val previousEndDate: String?,
    val previousVolumeKg: Double?,
    val previousPerWeekKg: Double?,
    val previousWorkSets: Int?,
    val previousContainsDeload: Boolean,
    val comparison: RollingVolumeComparison,
    /** Change against the previous period in percent, rounded to one decimal. */
    val changePercent: Double?,
    val trend: RollingVolumeTrend?,
)

/**
 * The card's remembered choice of window and main figure: a local setting, not part of the
 * backup. [encode] gives a short string for the platform preference stores.
 */
data class RollingVolumeView(
    val range: RollingVolumeRange = RollingVolumeRange.DAYS_30,
    val mode: RollingVolumeDisplayMode = RollingVolumeDisplayMode.PER_WEEK,
) {
    fun encode(): String = "${range.name}|${mode.name}"

    companion object {
        /** Unknown or damaged values fall back to the default part by part. */
        fun decode(raw: String?): RollingVolumeView {
            val parts = raw?.split('|').orEmpty()
            val default = RollingVolumeView()
            return RollingVolumeView(
                range = RollingVolumeRange.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: default.range,
                mode = RollingVolumeDisplayMode.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: default.mode,
            )
        }
    }
}
