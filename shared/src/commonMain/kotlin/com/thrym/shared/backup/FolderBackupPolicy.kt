package com.thrym.shared.backup

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.LocalDateTime
import kotlin.time.Instant

/**
 * Names and rotation of the automatic backups in a folder the user picked. The same rule on
 * Android and iOS.
 *
 * The folder belongs to the user and may be shared by several devices. Only files that carry the
 * [deviceTag] of this installation are ever deleted, everything else is left alone.
 */
object FolderBackupPolicy {
    const val KEEP_NEWEST = 10
    const val KEEP_MONTHS = 12

    /** From this many finished workouts on, the app says once that they only exist on this device. */
    const val HINT_AFTER_WORKOUTS = 3

    private const val PREFIX = "thrym-auto-"
    private const val SUFFIX = ".json"
    private val DEVICE_TAG = Regex("[0-9a-z]{6}")
    private val STAMP = Regex("(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})Z")

    fun isHintDue(finishedWorkouts: Int, folderChosen: Boolean, hintDismissed: Boolean): Boolean =
        finishedWorkouts >= HINT_AFTER_WORKOUTS && !folderChosen && !hintDismissed

    /**
     * Whether a finished workout is not in the folder yet, for example because the app was closed
     * or the folder was not reachable. Asked when the app starts.
     *
     * An imported workout may end in the future. No backup would ever be newer, so it does not
     * count, otherwise every start would write one more file and push out the older ones.
     */
    fun isCatchUpDue(lastSuccessMillis: Long?, newestWorkoutEndMillis: Long?, nowMillis: Long): Boolean =
        newestWorkoutEndMillis != null &&
            (lastSuccessMillis == null || newestWorkoutEndMillis in (lastSuccessMillis + 1)..nowMillis)

    fun isDeviceTag(value: String): Boolean = DEVICE_TAG.matches(value)

    /** For example `thrym-auto-k3x9ab-20261222T181500Z.json` (UTC, so it sorts by time). */
    fun fileName(deviceTag: String, timestampMillis: Long): String {
        require(isDeviceTag(deviceTag)) { "Invalid device tag" }
        val time = Instant.fromEpochMilliseconds(timestampMillis).toLocalDateTime(TimeZone.UTC)
        fun Int.pad(length: Int = 2) = toString().padStart(length, '0')
        val stamp = time.year.pad(4) + (time.month.ordinal + 1).pad() + time.day.pad() +
            "T" + time.hour.pad() + time.minute.pad() + time.second.pad() + "Z"
        return "$PREFIX$deviceTag-$stamp$SUFFIX"
    }

    /** When this installation wrote [fileName], or null for every other file. */
    fun timestampOf(fileName: String, deviceTag: String): Long? {
        val start = "$PREFIX$deviceTag-"
        if (!isDeviceTag(deviceTag) || !fileName.startsWith(start) || !fileName.endsWith(SUFFIX)) return null
        val stamp = fileName.removePrefix(start).removeSuffix(SUFFIX)
        val (year, month, day, hour, minute, second) = STAMP.matchEntire(stamp)?.destructured ?: return null
        return runCatching {
            LocalDateTime(year.toInt(), month.toInt(), day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
                .toInstant(TimeZone.UTC).toEpochMilliseconds()
        }.getOrNull()
    }

    /**
     * The files to delete after [justWritten] was written and read back: all of this installation
     * except the newest [KEEP_NEWEST] and the newest of each of the last [KEEP_MONTHS] months
     * that have one. [justWritten] always stays, also when the clock was set back.
     */
    fun expired(fileNames: List<String>, deviceTag: String, justWritten: String): List<String> {
        val own = fileNames.distinct()
            .mapNotNull { name -> timestampOf(name, deviceTag)?.let { name to it } }
            .sortedByDescending { it.second }
        val monthly = own.distinctBy { (_, at) ->
            val time = Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.UTC)
            time.year to time.month
        }.take(KEEP_MONTHS)
        val kept = (own.take(KEEP_NEWEST) + monthly).mapTo(mutableSetOf(justWritten)) { it.first }
        return own.map { it.first }.filterNot { it in kept }
    }
}
