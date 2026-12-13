package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.common.plainLoadText
import com.thrym.core.designsystem.R
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets

/** [text] is what a line shows, [description] what TalkBack reads instead. */
data class PlannedSetsLine(val text: String, val description: String)

/** The load of a set, "65 %" or "80 kg". The order differs: "5 × 65 %", but "80 kg × 5". */
data class PlannedLoad(val text: String, val isPercent: Boolean)

fun UiStrings.plannedLoad(set: PlannedSet, unitSystem: UnitSystem): PlannedLoad {
    val percent = set.percent
    return if (percent != null) {
        PlannedLoad(formatPercent(percent, locale), isPercent = true)
    } else {
        PlannedLoad(plainLoadText(set.weightKg, unitSystem), isPercent = false)
    }
}

/** "5+ × 85 %", spoken "mindestens 5 Wiederholungen mit 85 %, so viele wie möglich". */
fun UiStrings.plannedSetLine(reps: Int, amrap: Boolean, load: PlannedLoad): PlannedSetsLine {
    val repsText = if (amrap) minimumRepsText(reps) else reps.toString()
    return PlannedSetsLine(
        text = if (load.isPercent) {
            get(R.string.training_max_weight_reps, repsText, load.text)
        } else {
            get(R.string.training_max_weight_reps, load.text, repsText)
        },
        description = getQuantity(
            if (amrap) R.plurals.training_max_preview_amrap_cd else R.plurals.training_max_preview_set_cd, reps, reps, load.text
        )
    )
}

/**
 * The number of work sets in [week] and the heaviest of them: "8 Sätze · 5+ × 85 %". Null for sets
 * that are all alike or have no work set: there the usual "3 × 8" says more.
 */
fun UiStrings.programSetsSummary(sets: List<PlannedSet>, week: Int, unitSystem: UnitSystem): PlannedSetsLine? {
    val top = programTopSet(sets, week) ?: return null
    val count = getQuantity(R.plurals.workout_header_progress_free, top.workSetCount, top.workSetCount)
    val line = plannedSetLine(top.set.reps, top.set.amrap, plannedLoad(top.set, unitSystem))
    // Breaks between the parts, not between "5+ ×" and "85 %".
    return PlannedSetsLine("$count · ${line.text.replace(' ', ' ')}", "$count, ${line.description}")
}

internal data class ProgramTopSet(val workSetCount: Int, val set: PlannedSet)

/** Null for a card without percentages, weeks or a set with as many reps as possible. */
internal fun programTopSet(sets: List<PlannedSet>, week: Int): ProgramTopSet? {
    if (sets.none { it.percent != null || it.week != null || it.amrap }) return null
    // An exercise with fewer weeks than its program starts again earlier.
    val weekCount = sets.maxOf { it.week ?: 0 }
    val ownWeek = if (weekCount == 0) week else (week - 1).mod(weekCount) + 1
    val work = PlannedSets.forWeek(sets, ownWeek).filter { it.isWorkSet }
    val top = work.maxWithOrNull(compareBy({ it.percent ?: 0.0 }, { it.weightKg })) ?: return null
    return ProgramTopSet(work.size, top)
}
