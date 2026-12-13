package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.UiStrings
import com.thrym.app.presentation.trainingmax.PlannedLoad
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.app.presentation.trainingmax.formatPercent
import com.thrym.app.presentation.trainingmax.plannedLoad
import com.thrym.app.presentation.trainingmax.plannedSetLine
import com.thrym.feature.plans.R as PlansR
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.plans.templates.PlanTemplateWeek

/** [count] equal sets in a row; [kind] names a set that is no work set. */
private data class SetGroup(val count: Int, val set: PlannedSetsLine, val kind: String? = null)

/** "Woche 1: 5 × 65 %, 5 × 75 %, 5+ × 85 %"; without a number the sets are the same every week. */
internal fun UiStrings.templateWeekLine(week: PlanTemplateWeek): PlannedSetsLine = weekLine(
    week.number,
    week.groups.map { (count, set) ->
        SetGroup(count, plannedSetLine(set.reps, set.amrap, PlannedLoad(formatPercent(set.percent, locale), isPercent = true)))
    }
)

/** One line per week, or a single one for sets without weeks. */
internal fun UiStrings.plannedSetsLines(sets: List<PlannedSet>, unitSystem: UnitSystem): List<PlannedSetsLine> {
    val weekCount = sets.maxOfOrNull { it.week ?: 0 } ?: 0
    val weeks: List<Int?> = if (weekCount == 0) listOf(null) else (1..weekCount).toList()
    return weeks.map { week ->
        val ofWeek = if (week == null) sets else PlannedSets.forWeek(sets, week)
        weekLine(week, ofWeek.grouped().map { (count, set) ->
            SetGroup(
                count = count,
                set = plannedSetLine(set.reps, set.amrap, plannedLoad(set, unitSystem)),
                kind = when (set.kind) {
                    "WARMUP" -> get(PlansR.string.plan_set_warmup)
                    "BACKOFF" -> get(PlansR.string.plan_set_backoff)
                    else -> null
                }
            )
        })
    }
}

private fun List<PlannedSet>.grouped(): List<Pair<Int, PlannedSet>> = fold(emptyList()) { groups, set ->
    val last = groups.lastOrNull()
    if (last != null && last.second.copy(week = set.week) == set) {
        groups.dropLast(1) + (last.first + 1 to last.second)
    } else {
        groups + (1 to set)
    }
}

private fun UiStrings.weekLine(week: Int?, groups: List<SetGroup>): PlannedSetsLine {
    val separator = if (locale.language == "zh" || locale.language == "ja") "、" else ", "
    val inWeek = { sets: String -> if (week == null) sets else get(PlansR.string.training_max_preview_week, week, sets) }
    return PlannedSetsLine(
        // Lines break between the sets, not between "7 ×" and "70 %".
        text = inWeek(groups.joinToString(separator) { counted(it, it.set.text).replace(' ', '\u00A0') }),
        description = inWeek(groups.joinToString(separator) { counted(it, it.set.description) })
    )
}

private fun UiStrings.counted(group: SetGroup, set: String): String = listOfNotNull(
    group.kind,
    if (group.count == 1) set else getQuantity(PlansR.plurals.training_max_preview_group, group.count, group.count, set)
).joinToString(" ")
