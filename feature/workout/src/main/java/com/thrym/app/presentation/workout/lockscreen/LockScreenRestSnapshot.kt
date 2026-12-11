package com.thrym.app.presentation.workout.lockscreen

import com.thrym.shared.workout.LockScreenRestTimerCandidate
import com.thrym.shared.workout.LockScreenRestTimerState

/**
 * Everything the lock-screen rest needs without the workout screen: the timers of the active
 * workout with their exercise names, the switch and the rest shown right now. The notification
 * buttons and the end-of-rest alarm also work from it while no workout screen exists (the app
 * process was restarted in the background).
 */
data class LockScreenRestSnapshot(
    val sessionId: Long,
    val planId: Long,
    val metaPlanId: Long,
    val enabled: Boolean,
    val candidates: List<LockScreenRestTimerCandidate>,
    val shown: LockScreenRestTimerState? = null
)

/**
 * Line format for the snapshot in SharedPreferences. Unit separators keep it readable for
 * debugging and free of a JSON dependency; names cannot contain them (they are stripped).
 */
internal object LockScreenRestSnapshotCodec {
    private const val FIELD = '\u001F'
    private const val RECORD = '\u001E'
    private const val VERSION = "1"

    fun encode(snapshot: LockScreenRestSnapshot): String {
        val header = listOf(
            VERSION,
            snapshot.sessionId.toString(),
            snapshot.planId.toString(),
            snapshot.metaPlanId.toString(),
            if (snapshot.enabled) "1" else "0"
        ).joinToString(FIELD.toString())
        val shown = snapshot.shown?.let { state ->
            listOf(
                clean(state.key),
                clean(state.exerciseName),
                state.nextSetNumber.toString(),
                state.startEpochMillis.toString(),
                state.endEpochMillis?.toString().orEmpty()
            ).joinToString(FIELD.toString())
        }.orEmpty()
        val candidates = snapshot.candidates.map { candidate ->
            listOf(
                clean(candidate.key),
                clean(candidate.exerciseName),
                candidate.nextSetNumber.toString(),
                candidate.startEpochMillis.toString(),
                candidate.durationSeconds.toString()
            ).joinToString(FIELD.toString())
        }
        return (listOf(header, shown) + candidates).joinToString(RECORD.toString())
    }

    fun decode(encoded: String?): LockScreenRestSnapshot? {
        if (encoded.isNullOrEmpty()) return null
        val records = encoded.split(RECORD)
        if (records.size < 2) return null
        val header = records[0].split(FIELD)
        if (header.size != 5 || header[0] != VERSION) return null
        val sessionId = header[1].toLongOrNull() ?: return null
        val planId = header[2].toLongOrNull() ?: return null
        val metaPlanId = header[3].toLongOrNull() ?: return null
        val shown = records[1].takeIf { it.isNotEmpty() }?.let { record ->
            val fields = record.split(FIELD)
            if (fields.size != 5) return null
            LockScreenRestTimerState(
                key = fields[0],
                exerciseName = fields[1],
                nextSetNumber = fields[2].toIntOrNull() ?: return null,
                startEpochMillis = fields[3].toLongOrNull() ?: return null,
                endEpochMillis = fields[4].takeIf { it.isNotEmpty() }?.let { it.toLongOrNull() ?: return null }
            )
        }
        val candidates = records.drop(2).map { record ->
            val fields = record.split(FIELD)
            if (fields.size != 5) return null
            LockScreenRestTimerCandidate(
                key = fields[0],
                exerciseName = fields[1],
                nextSetNumber = fields[2].toIntOrNull() ?: return null,
                startEpochMillis = fields[3].toLongOrNull() ?: return null,
                durationSeconds = fields[4].toIntOrNull() ?: return null
            )
        }
        return LockScreenRestSnapshot(
            sessionId = sessionId,
            planId = planId,
            metaPlanId = metaPlanId,
            enabled = header[4] == "1",
            candidates = candidates,
            shown = shown
        )
    }

    private fun clean(text: String): String = text.filterNot { it == FIELD || it == RECORD }
}
