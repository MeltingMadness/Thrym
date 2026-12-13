package com.thrym.shared.cardio

import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.CardioBlock

/**
 * The plan target of a cardio exercise: [blockCount] times [block], or [blockCount] blocks
 * without a target if [block] is null.
 */
data class CardioPlanTarget(val blockCount: Int = 1, val block: CardioBlock? = null)

/** [count] equal blocks in a row. */
data class CardioPlanGroup(val count: Int, val block: CardioBlock)

/**
 * Where the plan target of a cardio exercise is stored: one `PlannedSet` per block in the set
 * targets, the number of blocks in `targetSets`. Without a target the set targets are empty. The
 * uniform target says nothing for cardio: 1 rep, 0 kg, and the progression is always MANUAL.
 */
object CardioPlan {
    const val MAX_BLOCKS = 100
    const val PLACEHOLDER_REPS = 1

    /** Suggestion for a target that is being switched on. */
    val DEFAULT_STEADY = CardioBlock(durationSeconds = 20 * 60)
    val DEFAULT_INTERVALS = CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 90)

    fun defaultBlock(profile: CardioProfile): CardioBlock =
        if (profile.startsWithIntervals) DEFAULT_INTERVALS else DEFAULT_STEADY

    fun setTargets(target: CardioPlanTarget): List<PlannedSet> {
        require(target.blockCount in 1..MAX_BLOCKS) { "Invalid number of blocks" }
        val block = target.block ?: return emptyList()
        require(block.isValid) { "Invalid cardio target" }
        return List(target.blockCount) { PlannedSet(reps = PLACEHOLDER_REPS, cardio = block) }
    }

    /** The target in the editor. Blocks that differ (only a backup can have them) show the first one. */
    fun read(targetSets: Int, setTargets: List<PlannedSet>): CardioPlanTarget {
        val blocks = setTargets.mapNotNull { it.cardio }
        return CardioPlanTarget(
            blockCount = (if (blocks.isEmpty()) targetSets else blocks.size).coerceIn(1, MAX_BLOCKS),
            block = blocks.firstOrNull(),
        )
    }

    /**
     * The targets in their order, equal neighbours as one. Written as "30 min, 10 min", "2 × 20 min"
     * and "3 × (8 × 1:00 / 1:00)". Empty without a target.
     */
    fun groups(setTargets: List<PlannedSet>): List<CardioPlanGroup> =
        setTargets.mapNotNull { it.cardio }.fold(emptyList()) { groups, block ->
            val last = groups.lastOrNull()
            if (last?.block == block) groups.dropLast(1) + last.copy(count = last.count + 1) else groups + CardioPlanGroup(1, block)
        }

    /** The target of the block at [index] (from 0) in a started workout, null without one. */
    fun blockAt(setTargets: List<PlannedSet>, index: Int): CardioBlock? = setTargets.getOrNull(index)?.cardio

    /**
     * The set targets an exercise may be saved with. An exercise that was swapped in the editor
     * may still hold those of the other kind: they are dropped, never reinterpreted.
     */
    fun fittingSetTargets(isCardio: Boolean, setTargets: List<PlannedSet>): List<PlannedSet> =
        if (setTargets.all { (it.cardio != null) == isCardio }) setTargets else emptyList()

    /** Number of sets to store next to [setTargets], as the plan rules want it. */
    fun storedBlockCount(targetSets: Int, setTargets: List<PlannedSet>): Int =
        if (setTargets.isEmpty()) targetSets.coerceIn(1, MAX_BLOCKS) else PlannedSets.planSetCount(setTargets)
}
