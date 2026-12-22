package com.thrym.shared.backup

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Why the app saved an internal copy of the training data. The names are stored on the device. */
enum class SafetyCopyKind {
    /** Before an import, a restore or a reset replaces or deletes the data. */
    BEFORE_CHANGE,

    /** Before an app update rewrites the stored data in a newer schema. */
    BEFORE_UPGRADE,

    /** After a finished workout or an import; only the newest copy of a day is kept. */
    DAILY,
}

/** What [SafetyCopyPolicy] needs to know about a stored copy. [id] is the platform's own key. */
data class SafetyCopyInfo<T>(
    val id: T,
    val kind: SafetyCopyKind,
    val timestampMillis: Long,
    val workoutCount: Int,
)

/**
 * Which internal copies stay on the device. The same rule on Android and iOS.
 *
 * Copies without a workout are counted on their own: resetting or importing an empty backup
 * several times in a row must never push out the last copy that still holds workouts.
 *
 * Of the copies before a change, the first one of a day stays too: whoever tries several copies
 * one after another saves a new one each time, and must still get back to where they started.
 */
object SafetyCopyPolicy {
    const val KEEP_BEFORE_CHANGE = 3
    const val KEEP_BEFORE_UPGRADE = 1
    const val KEEP_DAYS = 5
    const val KEEP_EMPTY = 1

    /** The ids to delete, in no particular order. */
    fun <T> expired(copies: List<SafetyCopyInfo<T>>, timeZone: TimeZone): List<T> {
        val newestFirst = copies.sortedByDescending { it.timestampMillis }
        val (withWorkouts, empty) = newestFirst.partition { it.workoutCount > 0 }
        val byKind = withWorkouts.groupBy { it.kind }
        val kept = buildList {
            val beforeChange = byKind[SafetyCopyKind.BEFORE_CHANGE].orEmpty()
            addAll(beforeChange.take(KEEP_BEFORE_CHANGE))
            addAll(beforeChange.asReversed().distinctBy { it.date(timeZone) }.takeLast(KEEP_DAYS))
            addAll(byKind[SafetyCopyKind.BEFORE_UPGRADE].orEmpty().take(KEEP_BEFORE_UPGRADE))
            addAll(
                byKind[SafetyCopyKind.DAILY].orEmpty()
                    .distinctBy { it.date(timeZone) }
                    .take(KEEP_DAYS)
            )
            addAll(empty.take(KEEP_EMPTY))
        }.mapTo(mutableSetOf()) { it.id }
        return copies.map { it.id }.filterNot { it in kept }
    }

    private fun SafetyCopyInfo<*>.date(timeZone: TimeZone) =
        Instant.fromEpochMilliseconds(timestampMillis).toLocalDateTime(timeZone).date
}
