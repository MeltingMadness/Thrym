package com.thrym.app.presentation.workout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.shared.readinessdata.SetIntention

/**
 * What the athlete entered for one set and has not saved yet, in either workout view. Null means
 * untouched: that field follows the prefill, also when it changes.
 */
internal class SetEntry {
    var weight: String? = null
    var reps: String? = null
    var loadParts: LoadPartsInput? = null
    var setType: SetType? = null
    var intention: SetIntention? = null

    /** Set while the set is being stored. */
    var submissionId: Long? = null

    /** Set while a correction is being stored: how many corrections of the set were stored before it. */
    var correctionsBefore: Int? = null

    /** The set could not be stored, so it may be sent again. [submissionId] stays for the retry of the message. */
    var submissionFailed by mutableStateOf(false)
    private var intensity: Pair<IntensitySystem, String>? = null

    /** The chosen effort, only in the scale it was chosen in. */
    fun intensity(system: IntensitySystem): String? = intensity?.takeIf { it.first == system }?.second

    fun setIntensity(system: IntensitySystem, value: String) {
        intensity = system to value
    }

    fun clear() {
        weight = null
        reps = null
        loadParts = null
        setType = null
        intention = null
        submissionId = null
        correctionsBefore = null
        submissionFailed = false
        intensity = null
    }

    private fun isUntouched() = weight == null && reps == null && loadParts == null && setType == null &&
        intention == null && intensity == null && submissionId == null

    /** Null for an untouched entry. With only its [submissionId] it is a set logged as prefilled. */
    fun toSaved(): List<String?>? = if (isUntouched()) null else listOf(
        weight, reps, loadParts?.top, loadParts?.mid, loadParts?.bottom, setType?.name, intention?.name,
        intensity?.first?.name, intensity?.second, submissionId?.toString(), correctionsBefore?.toString()
    )

    companion object {
        const val SAVED_SIZE = 11

        fun fromSaved(values: List<String?>) = SetEntry().apply {
            weight = values[0]
            reps = values[1]
            loadParts = values[2]?.let { LoadPartsInput(it, values[3].orEmpty(), values[4].orEmpty()) }
            setType = values[5]?.let(SetType::valueOf)
            intention = values[6]?.let(SetIntention::valueOf)
            values[7]?.let { setIntensity(IntensitySystem.valueOf(it), values[8].orEmpty()) }
            // Turning the phone keeps the number, else the stored set would leave its form open.
            submissionId = values[9]?.toLong()?.takeIf(::isCurrentSubmission)
            correctionsBefore = values[10]?.toInt()?.takeIf { submissionId != null }
        }
    }
}

/**
 * The entries of one workout by row, and which corrections and further sets are open. The input
 * cards leave the screen when they scroll away, are closed or another exercise opens, and all of
 * them go when the phone is turned; without this the prefill would come back unnoticed. Also
 * survives process death.
 */
internal class SetEntries {
    /** The unit is part of the key: a typed 80 is not 80 lb. */
    private data class Key(val row: String, val unitSystem: UnitSystem)

    private val entries = mutableMapOf<Key, SetEntry>()
    private val openRows = mutableStateListOf<String>()

    fun of(row: String, unitSystem: UnitSystem): SetEntry = entries.getOrPut(Key(row, unitSystem)) { SetEntry() }

    fun isOpen(row: String): Boolean = row in openRows

    fun open(row: String) {
        if (row !in openRows) openRows += row
    }

    /** Closes the form of [row] and drops what was entered there. */
    fun close(row: String) {
        openRows -= row
        entries.filterKeys { it.row == row }.values.forEach(SetEntry::clear)
    }

    /** Drops the entries whose set is stored. */
    fun dropLogged(submissions: Set<Long>) {
        entries.filterValues { it.submissionId in submissions }.keys.forEach { close(it.row) }
    }

    /** A set could not be stored: its input can be sent again. What is still being stored is locked by the card. */
    fun submissionFailed() {
        entries.values.filter { it.submissionId != null }.forEach { it.submissionFailed = true }
    }

    /** Drops what was entered at the plan slot [slotKey]: after a swap it starts anew, also with the exercise from before. */
    fun dropSlot(slotKey: String) {
        val rows = "$slotKey-"
        openRows.removeAll { it.startsWith(rows) }
        entries.filterKeys { it.row.startsWith(rows) }.values.forEach(SetEntry::clear)
    }

    companion object {
        val Saver: Saver<SetEntries, Any> = listSaver<SetEntries, Any?>(
            save = { holder ->
                holder.entries.mapNotNull { (key, entry) ->
                    entry.toSaved()?.let { listOf(key.row, key.unitSystem.name) + it }
                }.let { saved -> listOf<Any?>(saved.size) + saved.flatten() + holder.openRows }
            },
            restore = { saved ->
                val rowSize = SetEntry.SAVED_SIZE + 2
                val entriesEnd = 1 + saved.first() as Int * rowSize
                SetEntries().apply {
                    saved.subList(1, entriesEnd).map { it as String? }.chunked(rowSize).forEach { values ->
                        entries[Key(values[0]!!, UnitSystem.valueOf(values[1]!!))] = SetEntry.fromSaved(values.drop(2))
                    }
                    saved.drop(entriesEnd).mapTo(openRows) { it as String }
                }
            }
        )
    }
}

/**
 * True once the correction that was sent after [before] stored ones is stored itself; [before] is
 * null while none was sent. Counted when it is sent, because its row can be off screen by the time it is stored.
 */
internal fun isCorrectionStored(before: Int?, stored: Int): Boolean = before != null && stored > before

/** Identity of the exercise in [SetEntries]. With the exercise in it, values typed for A do not show up when B takes the slot. */
internal val ExerciseWithSets.entryKey: String get() = "${key.stableListKey()}-${exercise.id}"
