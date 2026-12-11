package com.thrym.app.domain.model

import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadParts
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
    val loadBottomKg: Double? = null
) {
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
