package com.thrym.app.presentation.workout

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPrefill
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.workout.CardioBlock

/*
 * Rules of the cardio card, free of Compose so that they can be tested. What a block holds is
 * decided in `:shared`, see `CardioInput`.
 */

internal val ExerciseWithSets.cardioProfile: CardioProfile get() = CardioProfile.forExercise(exercise.name)

/** The blocks of the last workout in their order. */
internal val ExerciseWithSets.previousCardioBlocks: List<CardioBlock>
    get() = previousSession?.sets.orEmpty()
        .sortedWith(compareBy<WorkoutSet>({ it.setNumber }, { it.completedAt }, { it.id }))
        .mapNotNull { it.cardio }

/** What the next block starts with: the plan, else last time. The distance stays empty. */
internal fun ExerciseWithSets.cardioPrefill(): CardioPrefill {
    val today = loggedSets
    return CardioInput.prefill(
        planned = CardioPlan.blockAt(planTarget?.setTargets.orEmpty(), today.size),
        last = CardioInput.lastFor(today.size, previousCardioBlocks, today.mapNotNull { it.cardio }),
        profile = cardioProfile
    )
}

/**
 * What was entered for the next block and is not logged yet. [draft] is null while nothing was
 * typed: then the fields follow the prefill, also when it changes.
 */
internal data class CardioEntry(
    val draft: CardioDraft? = null,
    val rpe: Double? = null,
    /** Set while the block is being stored, with the number of blocks logged before it. */
    val submissionId: Long? = null,
    val blocksBefore: Int = 0
) {
    /** The block is in the list, so this entry has nothing to say about the one after it. */
    fun isLogged(blockCount: Int): Boolean = submissionId != null && blockCount > blocksBefore
}

/**
 * The entries of one workout by exercise. They outlive the card, which goes when another exercise
 * opens, and process death. The unit is part of the key: a typed 5 is not 5 miles.
 */
internal class CardioEntries(saved: Map<String, CardioEntry> = emptyMap()) {
    private val entries = mutableStateMapOf<String, CardioEntry>().apply { putAll(saved) }

    fun of(row: ExerciseWithSets, unitSystem: UnitSystem): CardioEntry =
        entries[key(row, unitSystem)]?.takeUnless { it.isLogged(row.loggedSets.size) } ?: CardioEntry()

    fun update(row: ExerciseWithSets, unitSystem: UnitSystem, change: (CardioEntry) -> CardioEntry) {
        entries[key(row, unitSystem)] = change(of(row, unitSystem))
    }

    /** Drops the entries whose block is stored; true if there was one. */
    fun dropLogged(submissions: Set<Long>): Boolean {
        val logged = entries.filterValues { it.submissionId in submissions }.keys
        logged.forEach(entries::remove)
        return logged.isNotEmpty()
    }

    /** Drops what was entered at the plan slot [slotKey], see [SetEntries.dropSlot]. */
    fun dropSlot(slotKey: String) {
        entries.keys.filter { it.startsWith("$slotKey-") }.forEach(entries::remove)
    }

    // With the exercise in it, a block typed for A does not show up when B takes the slot.
    private fun key(row: ExerciseWithSets, unitSystem: UnitSystem) = "${row.key.stableListKey()}-${row.exercise.id}-$unitSystem"

    companion object {
        /** A block being stored keeps its number when the phone is turned, see [SetEntry.fromSaved]. */
        val Saver: Saver<CardioEntries, Any> = listSaver(
            save = { holder ->
                holder.entries.flatMap { (key, entry) ->
                    val draft = entry.draft
                    listOf(key, entry.rpe, draft?.isInterval, draft?.time, draft?.distance, draft?.rounds, draft?.work, draft?.rest, entry.submissionId, entry.blocksBefore)
                }
            },
            restore = { saved ->
                CardioEntries(
                    saved.chunked(10).associate { values ->
                        val submissionId = (values[8] as Long?)?.takeIf(::isCurrentSubmission)
                        values[0] as String to CardioEntry(
                            draft = (values[2] as Boolean?)?.let { isInterval ->
                                CardioDraft(
                                    isInterval = isInterval,
                                    time = values[3] as String,
                                    distance = values[4] as String,
                                    rounds = values[5] as String,
                                    work = values[6] as String,
                                    rest = values[7] as String
                                )
                            },
                            rpe = values[1] as Double?,
                            submissionId = submissionId,
                            blocksBefore = if (submissionId == null) 0 else values[9] as Int
                        )
                    }
                )
            }
        )
    }
}
