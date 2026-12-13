package com.thrym.shared.cardio

import com.thrym.shared.model.UnitSystem
import com.thrym.shared.workout.CardioBlock

/**
 * The texts of the cardio entry. Both modes keep their texts, so switching back and forth loses
 * nothing; only those of the chosen mode are read. The distance belongs to both.
 */
data class CardioDraft(
    val isInterval: Boolean = false,
    val time: String = "",
    val distance: String = "",
    val rounds: String = "",
    val work: String = "",
    val rest: String = "",
)

enum class CardioField { TIME, DISTANCE, ROUNDS, WORK, REST }

enum class CardioProblem {
    /** The field is needed and empty. Steady: neither time nor distance, the field is the time. */
    MISSING,

    /** The field cannot be read or is out of range. */
    INVALID,
}

/** Either [block], ready to be saved, or the [problem] of the first [field] to look at. */
data class CardioReading(
    val block: CardioBlock? = null,
    val problem: CardioProblem? = null,
    val field: CardioField? = null,
)

/**
 * What an open block starts with. The distance stays empty, [distanceHintMeters] is only the
 * grey hint in its field: nobody should log last week's distance by tapping a check mark.
 */
data class CardioPrefill(
    val draft: CardioDraft,
    val distanceHintMeters: Double?,
    /** The hint is the target of the plan, not the distance of last time. */
    val isDistanceHintPlanned: Boolean = false,
)

/** Rules of the cardio entry, in the detailed and the simple view, in the plan editor and the history. */
object CardioInput {

    /**
     * Reads [draft]. [stored] is the block that is being edited: values whose text did not change
     * keep their exact stored value, so editing the time never rounds the distance.
     */
    fun read(
        draft: CardioDraft,
        profile: CardioProfile,
        unitSystem: UnitSystem,
        stored: CardioBlock? = null,
    ): CardioReading {
        val unit = profile.distanceUnit(unitSystem)
        val distance = if (draft.distance.isBlank()) {
            null
        } else {
            val typed = CardioDistance.parseMeters(draft.distance, unit) ?: return invalid(CardioField.DISTANCE)
            stored?.distanceMeters?.takeIf { CardioDistance.value(it, unit) == CardioDistance.value(typed, unit) } ?: typed
        }
        return if (draft.isInterval) readIntervals(draft, distance, stored) else readSteady(draft, distance)
    }

    private fun readSteady(draft: CardioDraft, distance: Double?): CardioReading {
        val time = if (draft.time.isBlank()) {
            null
        } else {
            CardioTime.parse(draft.time, CardioPlainNumber.MINUTES)?.takeIf { it > 0 } ?: return invalid(CardioField.TIME)
        }
        if (time == null && distance == null) return CardioReading(problem = CardioProblem.MISSING, field = CardioField.TIME)
        return CardioReading(CardioBlock(durationSeconds = time, distanceMeters = distance))
    }

    private fun readIntervals(draft: CardioDraft, distance: Double?, stored: CardioBlock?): CardioReading {
        listOf(CardioField.ROUNDS to draft.rounds, CardioField.WORK to draft.work, CardioField.REST to draft.rest)
            .firstOrNull { it.second.isBlank() }
            ?.let { return CardioReading(problem = CardioProblem.MISSING, field = it.first) }
        val rounds = draft.rounds.trim().toIntOrNull()?.takeIf { it in 1..CardioBlock.MAX_ROUNDS }
            ?: return invalid(CardioField.ROUNDS)
        val work = CardioTime.parse(draft.work, CardioPlainNumber.SECONDS)?.takeIf { it > 0 }
            ?: return invalid(CardioField.WORK)
        val rest = CardioTime.parse(draft.rest, CardioPlainNumber.SECONDS) ?: return invalid(CardioField.REST)
        val block = CardioBlock(distanceMeters = distance, rounds = rounds, workSeconds = work, restSeconds = rest)
        // A total time from elsewhere stays as long as the intervals it belongs to do.
        val keepsTime = stored != null && stored.rounds == rounds && stored.workSeconds == work && stored.restSeconds == rest
        return CardioReading(if (keepsTime) block.copy(durationSeconds = stored.durationSeconds) else block)
    }

    private fun invalid(field: CardioField) = CardioReading(problem = CardioProblem.INVALID, field = field)

    /**
     * Start of an open block: mode, time and intervals of the plan target [planned], else of [last]
     * (see [lastFor]). A plan target without a time takes the time of last time. Without both the
     * fields are empty.
     */
    fun prefill(planned: CardioBlock?, last: CardioBlock?, profile: CardioProfile): CardioPrefill {
        val isInterval = (planned ?: last)?.hasIntervals ?: profile.startsWithIntervals
        val intervals = listOfNotNull(planned, last).firstOrNull { it.hasIntervals }
        val steadyTime = listOfNotNull(planned, last).filterNot { it.hasIntervals }.firstNotNullOfOrNull { it.durationSeconds }
        return CardioPrefill(
            draft = CardioDraft(
                isInterval = isInterval,
                time = steadyTime?.let(CardioTime::format).orEmpty(),
                rounds = intervals?.rounds?.toString().orEmpty(),
                work = intervals?.workSeconds?.let(CardioTime::format).orEmpty(),
                rest = intervals?.restSeconds?.let(CardioTime::format).orEmpty(),
            ),
            distanceHintMeters = planned?.distanceMeters ?: last?.distanceMeters,
            isDistanceHintPlanned = planned?.distanceMeters != null,
        )
    }

    /**
     * "Last time" for the block at [index] (from 0): the same block of the last workout, else the
     * block before it today, else the last block of the last workout.
     */
    fun lastFor(index: Int, lastWorkout: List<CardioBlock>, today: List<CardioBlock>): CardioBlock? =
        lastWorkout.getOrNull(index) ?: today.lastOrNull() ?: lastWorkout.lastOrNull()

    /** The texts of a recorded block or a plan target, for editing it. Here the distance is filled in. */
    fun draftOf(
        block: CardioBlock,
        profile: CardioProfile,
        unitSystem: UnitSystem,
        decimalSeparator: String,
    ): CardioDraft = CardioDraft(
        isInterval = block.hasIntervals,
        time = block.durationSeconds?.takeIf { !block.hasIntervals }?.let(CardioTime::format).orEmpty(),
        distance = block.distanceMeters
            ?.let { CardioDistance.inputText(it, profile.distanceUnit(unitSystem), decimalSeparator) }.orEmpty(),
        rounds = block.rounds?.toString().orEmpty(),
        work = block.workSeconds?.let(CardioTime::format).orEmpty(),
        rest = block.restSeconds?.let(CardioTime::format).orEmpty(),
    )
}
