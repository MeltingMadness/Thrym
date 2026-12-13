package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.LoadPosition
import com.thrym.shared.workout.LoadSample
import com.thrym.shared.workout.SetLoad

/*
 * Rules of the simple workout view ("Einfach"), free of Compose so that they can be tested. What
 * a set starts with is the same as in the detailed view, see SetDrafts.kt; a set is saved only by
 * ActiveSetCockpitCard.
 */

/** One row of the set table. [number] is the plan slot, or the position in a free exercise. */
internal sealed interface SimpleSetRow {
    val number: Int
    val setType: SetType

    data class Logged(override val number: Int, val set: WorkoutSet) : SimpleSetRow {
        override val setType: SetType get() = set.setType
    }

    /** The one row that can be logged. [chosen]: it comes from the menu and can be cancelled. */
    data class Active(
        override val number: Int,
        override val setType: SetType,
        val draft: SetDraft,
        val chosen: Boolean
    ) : SimpleSetRow

    data class Upcoming(
        override val number: Int,
        override val setType: SetType,
        val draft: SetDraft,
        /** Null while no weight is known, also for a 0 that the check would not log as it is. */
        val weightKg: Double?
    ) : SimpleSetRow
}

/**
 * The table of one exercise: the plan slots in plan order, then the logged sets no slot asks for.
 * A free exercise lists its logged sets and one active row, a normal set unless [chosenType] says
 * otherwise.
 *
 * [chosenType] is the type picked from the menu. If an open slot takes such a set, that slot is
 * active, because the stored set would fill it anyway; else a row for it follows at the end.
 */
internal fun simpleSetRows(
    row: ExerciseWithSets,
    chosenType: SetType?,
    unitSystem: UnitSystem
): List<SimpleSetRow> {
    val logged = row.loggedSets
    val slots = row.planTarget?.loggingSlots().orEmpty()
    if (slots.isEmpty()) {
        return logged.mapIndexed { index, set -> SimpleSetRow.Logged(index + 1, set) } +
            SimpleSetRow.Active(
                number = logged.size + 1,
                setType = chosenType ?: SetType.NORMAL,
                draft = row.freeSetDraft(unitSystem),
                chosen = chosenType != null && chosenType != SetType.NORMAL
            )
    }

    val kinds = logged.map { it.setType.name }
    val matched = PlannedSets.matchedIndices(slots, kinds)
    val nextSlot = matched.indexOfFirst { it == null }
    val activeSlot = if (chosenType == null) {
        nextSlot
    } else {
        PlannedSets.matchedIndices(slots, kinds + chosenType.name).indexOfFirst { it == kinds.size }
    }
    val drafts = row.openSlotDrafts(slots, matched, activeSlot, unitSystem)
    val zeroIsOpen = row.untouchedZeroNeedsWeight()
    val planned = slots.mapIndexed { index, slot ->
        val number = index + 1
        val set = matched[index]?.let(logged::get)
        if (set != null) return@mapIndexed SimpleSetRow.Logged(number, set)
        val draft = drafts.getValue(index)
        if (index == activeSlot) {
            SimpleSetRow.Active(number, slot.slotSetType(), draft, chosen = activeSlot != nextSlot)
        } else {
            SimpleSetRow.Upcoming(
                number = number,
                setType = slot.slotSetType(),
                draft = draft,
                weightKg = (draft.loadPrefill?.parts?.totalKg ?: draft.prefillKg)?.takeUnless { it == 0.0 && zeroIsOpen }
            )
        }
    }
    val usedSets = matched.filterNotNull().toSet()
    val extra = logged.filterIndexed { index, _ -> index !in usedSets }
        .mapIndexed { index, set -> SimpleSetRow.Logged(slots.size + index + 1, set) }
    val chosen = if (chosenType != null && activeSlot < 0) {
        listOf(
            SimpleSetRow.Active(
                number = slots.size + extra.size + 1,
                setType = chosenType,
                draft = row.extraSetDraft(unitSystem),
                chosen = true
            )
        )
    } else {
        emptyList()
    }
    return planned + extra + chosen
}

/**
 * What the open slots start with, by slot index. With load distribution the previous workout
 * decides set by set, so the active slot and then the open ones before a slot count as logged
 * with their prefill. Same as iOS `upcomingPrefills`.
 */
private fun ExerciseWithSets.openSlotDrafts(
    slots: List<PlannedSet>,
    matched: List<Int?>,
    activeSlot: Int,
    unitSystem: UnitSystem
): Map<Int, SetDraft> {
    val assumed = mutableListOf<LoadSample>()
    return slots.indices.filter { matched[it] == null }
        .sortedBy { it != activeSlot }
        .associateWith { index ->
            val draft = planSlotDraft(slots[index], unitSystem, assumed.toList())
            draft.loadPrefill?.parts?.let { assumed += LoadSample(slots[index].slotSetType().name, it.totalKg, it) }
            draft
        }
}

/** "Another set" in the menu: pointless while the active row already is a normal set. */
internal fun List<SimpleSetRow>.offersAnotherSet(): Boolean =
    none { it is SimpleSetRow.Active && it.setType == SetType.NORMAL }

/** Number of the set to log next as the table shows it, for the pause screen. */
internal fun ExerciseWithSets.simpleNextSetNumber(): Int {
    val logged = loggedSets
    val openSlot = PlannedSets.matchedIndices(planTarget?.loggingSlots().orEmpty(), logged.map { it.setType.name })
        .indexOfFirst { it == null }
    return (if (openSlot >= 0) openSlot else logged.size) + 1
}

/** Progress of a closed block, an exercise or a whole superset. [planned] is 0 without a plan. */
internal data class SimpleBlockProgress(val logged: Int, val planned: Int, val done: Boolean)

internal fun List<ExerciseWithSets>.simpleBlockProgress(): SimpleBlockProgress {
    val planned = sumOf { it.planTarget?.loggingSlots()?.size ?: 0 }
    return SimpleBlockProgress(
        logged = if (planned > 0) planned - sumOf { it.openSlotCount() } else sumOf { it.loggedSets.size },
        planned = planned,
        done = isNotEmpty() && all { it.isPlanDone() }
    )
}

internal fun ExerciseWithSets.isPlanDone(): Boolean =
    planTarget?.loggingSlots().orEmpty().isNotEmpty() && openSlotCount() == 0

/** The effort bar shows only where the plan steers by effort, and only for counted work sets. */
internal fun ExerciseWithSets.simpleViewAsksIntensity(setType: SetType): Boolean =
    planTarget?.config is ProgressionConfig.RpeRir && setType.isCountedWorkSet

/** A correction shows the effort only if the set has one or the plan steers by it. */
internal fun ExerciseWithSets.simpleViewEditsIntensity(set: WorkoutSet, intensitySystem: IntensitySystem): Boolean =
    intensitySystem != IntensitySystem.OFF && (set.rpe != null || planTarget?.config is ProgressionConfig.RpeRir)

/**
 * Whether an untouched 0 in the weight field means "no weight known": an exercise with equipment
 * is never done with 0 kg by accident, a bodyweight exercise is.
 */
internal fun ExerciseWithSets.untouchedZeroNeedsWeight(): Boolean =
    !SetLoad.isRelativeToBody(exercise.category.name) &&
        planTarget?.isBodyweightTarget(previousSession?.sets?.let(::previousWorkoutWorkSetWeightKg)) != true

internal enum class SimpleLogStep { LOG, ENTER_WEIGHT, ENTER_REPS }

/**
 * What a tap on the check does. [weight] and [reps] are what the fields hold, null if empty or no
 * number; [untouchedZeroNeedsWeight] see there.
 */
internal fun simpleLogStep(
    weight: Double?,
    reps: Int?,
    weightTouched: Boolean,
    untouchedZeroNeedsWeight: Boolean
): SimpleLogStep = when {
    weight == null || !weight.isFinite() || weight < 0.0 -> SimpleLogStep.ENTER_WEIGHT
    weight == 0.0 && !weightTouched && untouchedZeroNeedsWeight -> SimpleLogStep.ENTER_WEIGHT
    reps == null || reps <= 0 -> SimpleLogStep.ENTER_REPS
    else -> SimpleLogStep.LOG
}

/**
 * Whether the three load fields count as a missing weight although their sum is 0: the user
 * cleared them all ([touched]) on an exercise that needs a weight. A typed 0 stays valid, and so
 * does a stored 0 kg, which the fields show empty.
 */
internal fun clearedLoadNeedsWeight(input: LoadPartsInput, touched: Boolean, needsWeight: Boolean): Boolean =
    needsWeight && touched && LoadPosition.entries.all { input[it].isBlank() }

/**
 * Lets a double tap log one set only. After an accepted tap, and again once the next row has
 * taken the place of the logged one, taps are ignored for [SETTLE_MILLIS]. One guard serves the
 * whole workout, since the next row may belong to another exercise. Times are uptime millis.
 */
internal class LogTapGuard {
    private var loggedRow: String? = null
    private var blockedUntil = Long.MIN_VALUE

    /** True if the check of [row] may log now; it then blocks the taps that follow. */
    fun tryLog(row: String, now: Long): Boolean {
        if (!isSettled(now)) return false
        loggedRow = row
        blockedUntil = now + SETTLE_MILLIS
        return true
    }

    /** [row] became the active row. */
    fun rowShown(row: String, now: Long) {
        if (loggedRow == null || loggedRow == row) return
        loggedRow = null
        blockedUntil = now + SETTLE_MILLIS
    }

    fun isSettled(now: Long): Boolean = now >= blockedUntil

    companion object {
        const val SETTLE_MILLIS = 500L
    }
}

/**
 * The only open block of the simple view: the exercise tapped or added last ([focusKey]), else the
 * plan's focus ([planFocusIndex]), else, without a plan, the exercise added last
 * ([lastAddedKey]), wherever it was moved. -1 once every planned set is logged.
 */
internal fun List<ExerciseRenderGroup>.simpleOpenGroupIndex(
    planFocusIndex: Int,
    focusKey: String?,
    lastAddedKey: String? = null
): Int {
    val current = currentGroupIndex(planFocusIndex, focusKey)
    return when {
        current >= 0 -> current
        none { group -> group.exercises.any { it.planTarget != null } } ->
            indexOfExercise(lastAddedKey).takeIf { it >= 0 } ?: lastIndex
        else -> -1
    }
}

/**
 * Weight of a table cell without its unit, which the column head names. The head also says whether
 * the numbers are assistance ([assistanceColumn]); only the other kind carries a sign.
 */
internal fun simpleWeightText(weightKg: Double?, assistanceColumn: Boolean, unitSystem: UnitSystem): String {
    if (weightKg == null) return "–"
    val number = formatWeightValue(weightKg, unitSystem)
    return when {
        weightKg < 0.0 && !assistanceColumn -> "−$number"
        weightKg > 0.0 && assistanceColumn -> "+$number"
        else -> number
    }
}

/**
 * What the athlete typed into an active row of the simple view and has not logged yet. Opening
 * another exercise removes the row from the screen; without this the prefill would come back
 * unnoticed. Null means untouched: that field follows the prefill, also when it changes.
 */
internal class SimpleSetDraft {
    var weight: String? = null
    var reps: String? = null
    var loadParts: LoadPartsInput? = null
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
        intensity = null
    }
}

/** The drafts of one workout by row; the unit is part of the key, a typed 80 is not 80 lb. */
internal class SimpleSetDrafts {
    private val drafts = mutableMapOf<String, SimpleSetDraft>()

    fun of(rowKey: String, unitSystem: UnitSystem): SimpleSetDraft =
        drafts.getOrPut("$rowKey-$unitSystem") { SimpleSetDraft() }
}
