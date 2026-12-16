package com.thrym.app.domain.model

import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.SetContent
import java.time.LocalDateTime

data class WorkoutSet(
    val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val setType: SetType = SetType.NORMAL,
    val completedAt: LocalDateTime = LocalDateTime.now(),
    val rpe: Double? = null,
    val planTargetSnapshotId: Long? = null,
    /**
     * Optional load distribution in kg (see [LoadDistribution]): all three null, or all three
     * set and adding up to [weightKg], which stays the total for every statistic.
     */
    val loadTopKg: Double? = null,
    val loadMidKg: Double? = null,
    val loadBottomKg: Double? = null,
    /** What a cardio set measured; such a set is NORMAL with 0 reps and 0 kg, see [SetContent]. */
    val cardio: CardioBlock? = null,
    /**
     * Zählt nicht zur Übungshistorie; nur bei `planTargetSnapshotId == null`, gesetzt vom
     * Repository, nie vom Aufrufer.
     */
    val excludedFromExerciseHistory: Boolean = false
) {
    /** Something was done: repetitions or cardio. */
    val isLogged: Boolean get() = SetContent.isLogged(reps, cardio)

    /** Only strength sets count for muscle volume, failure rate, records and the estimated 1RM. */
    val isStrengthSet: Boolean get() = SetContent.isStrengthSet(cardio)

    /** The stored distribution, or null without one. */
    val loadParts: LoadParts?
        get() = LoadDistribution.partsOrNull(loadTopKg, loadMidKg, loadBottomKg)

    /** This set with [parts] as its distribution (null clears it); [weightKg] stays as it is. */
    fun withLoadParts(parts: LoadParts?): WorkoutSet = copy(
        loadTopKg = parts?.topKg,
        loadMidKg = parts?.midKg,
        loadBottomKg = parts?.bottomKg
    )

    /** This set with [parts] as its distribution and their sum as [weightKg]. */
    fun withLoadPartsAndTotal(parts: LoadParts): WorkoutSet =
        withLoadParts(parts).copy(weightKg = parts.totalKg)

    /** Convenience view for legacy call sites: only [SetType.WARMUP] is a warmup. */
    val isWarmup: Boolean
        get() = setType == SetType.WARMUP
}
