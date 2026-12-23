package com.thrym.shared.workout

import com.thrym.shared.backup.BackupWorkoutSet
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

/**
 * What a cardio set measures, planned or recorded (schema 18+). Every field is optional, but at
 * least a duration, a distance or a complete interval block has to be there, see [isValid].
 *
 * Unset fields are omitted from the JSON. Plan targets are compared as text on Android, so an
 * unused field must never appear there.
 */
@Serializable
data class CardioBlock(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val durationSeconds: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val distanceMeters: Double? = null,
    /** Interval block: [rounds] times [workSeconds] of work and [restSeconds] of rest. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val rounds: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val workSeconds: Int? = null,
    /** 0 is allowed: work without a break. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val restSeconds: Int? = null
) {
    private val hasIntervalField: Boolean get() = rounds != null || workSeconds != null || restSeconds != null

    val hasIntervals: Boolean get() = rounds != null && workSeconds != null && restSeconds != null

    val isValid: Boolean
        get() = (durationSeconds == null || durationSeconds in 1..MAX_SECONDS) &&
            (distanceMeters == null || (distanceMeters.isFinite() && distanceMeters > 0.0 && distanceMeters <= MAX_DISTANCE_METERS)) &&
            (!hasIntervalField || (hasIntervals && rounds in 1..MAX_ROUNDS && workSeconds in 1..MAX_SECONDS && restSeconds in 0..MAX_SECONDS)) &&
            (durationSeconds != null || distanceMeters != null || hasIntervals)

    companion object {
        const val MAX_SECONDS = 86_400
        const val MAX_ROUNDS = 1_000
        const val MAX_DISTANCE_METERS = 1_000_000.0

        /** The block stored in separate columns, or null if none of them is set. */
        fun ofOrNull(
            durationSeconds: Int?,
            distanceMeters: Double?,
            rounds: Int?,
            workSeconds: Int?,
            restSeconds: Int?
        ): CardioBlock? = CardioBlock(durationSeconds, distanceMeters, rounds, workSeconds, restSeconds)
            .takeIf { it != CardioBlock() }
    }
}

/**
 * The two questions every evaluation asks about a recorded set, answered the same way on Android
 * and iOS. A recorded cardio set is a `NORMAL` set with 0 reps, 0 kg and a [CardioBlock].
 */
object SetContent {
    /** Something was done: repetitions or cardio. */
    fun isLogged(reps: Int, cardio: CardioBlock?): Boolean = reps > 0 || cardio != null

    /**
     * Only strength sets count for muscle volume, muscle load, failure rate, records and the
     * estimated 1RM. The check looks at the set, not at the category of its exercise.
     */
    fun isStrengthSet(cardio: CardioBlock?): Boolean = cardio == null

    /**
     * Repetitions a strength set may be stored with. Only a set to failure can have 0, the attempt
     * that did not go up. Any other set without reps would vanish from the history.
     */
    fun isValidReps(setType: String, reps: Int): Boolean = reps > 0 || (reps == 0 && setType == "FAILURE")

    fun isValidRpe(rpe: Double?): Boolean = rpe == null || rpe in MIN_RPE..MAX_RPE

    const val MIN_RPE = 1.0
    const val MAX_RPE = 10.0

    /** Whether a recorded set with [cardio] has the shape described above; sets without it pass. */
    fun isConsistent(setType: String, reps: Int, weightKg: Double, cardio: CardioBlock?): Boolean =
        cardio == null || (cardio.isValid && setType == "NORMAL" && reps == 0 && weightKg == 0.0)
}

val BackupWorkoutSet.isLogged: Boolean get() = SetContent.isLogged(reps, cardio)

val BackupWorkoutSet.isStrengthSet: Boolean get() = SetContent.isStrengthSet(cardio)
