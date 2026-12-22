package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.progression.ProgressionSchemes

/** Where a meta plan stands in its program. The defaults are those of a meta plan without one. */
data class ProgramPosition(
    val cycle: Int = 1,
    val week: Int = 1,
    val weekStartedAt: Long? = null,
    val cycleStartedAt: Long? = null,
)

val BackupMetaTrainingPlan.programPosition: ProgramPosition
    get() = ProgramPosition(programCycle, programWeek, programWeekStartedAt, programCycleStartedAt)

fun BackupMetaTrainingPlan.withProgramPosition(position: ProgramPosition): BackupMetaTrainingPlan = copy(
    programCycle = position.cycle,
    programWeek = position.week,
    programWeekStartedAt = position.weekStartedAt,
    programCycleStartedAt = position.cycleStartedAt,
)

/**
 * What makes a plan of a meta plan done for the week: a finished workout that was started from the
 * meta plan and was no deload ([at] is its start), or a skip ([at] is its time).
 */
data class ProgramEvent(val planId: Long, val at: Long, val isSkip: Boolean)

/** How a plan is started, see [ProgramWeeks.startOf]. */
sealed interface ProgramStart {
    /** No weeks to take care of. */
    data object Plain : ProgramStart

    /** In the current week of the program, with its id as the meta plan of the workout. */
    data class InProgram(val metaPlanId: Long) : ProgramStart

    /** The plan belongs to several programs: ask which one is trained. */
    data class ChooseProgram(val metaPlanIds: List<Long>) : ProgramStart

    /** A plan with weeks outside of any program: ask for the week. */
    data class ChooseWeek(val preselected: Int, val weekCount: Int) : ProgramStart
}

/**
 * Weeks and cycles of a program. A meta plan is a program once one of its plans has weeks or the
 * scheme `TM_CYCLE`. A week has no fixed length, it ends when every plan was trained or skipped.
 *
 * Rules: `docs/features/trainingsmaximum.md`.
 */
object ProgramWeeks {
    /** [exercises] are the exercises of all plans in the meta plan. */
    fun isProgram(exercises: List<ProgramExercise>): Boolean = exercises.any { exercise ->
        exercise.progression.scheme == ProgressionSchemes.TM_CYCLE || exercise.setTargets.any { it.week != null }
    }

    /** The highest week of all exercises, at least 1. */
    fun weekCount(exercises: List<ProgramExercise>): Int =
        exercises.maxOfOrNull { TrainingMaxTargets.weekCount(it.setTargets) } ?: 1

    /** The week to train now. The stored one may be too high after the plans lost a week. */
    fun currentWeek(position: ProgramPosition, weekCount: Int): Int = position.week.coerceIn(1, weekCount)

    /**
     * The position after everything that happened so far; equal to [position] if nothing changed. To be
     * called in the same transaction after a workout, a skip, a saved or deleted plan or meta plan,
     * and before every start.
     *
     * - No program: back to the defaults.
     * - A new program: week and cycle begin now.
     * - Every plan in [planIds] has an event in this week: the next week begins, after the last one
     *   week 1 of the next cycle.
     *
     * Events may lie in the future, because a skip is always stored after the last event.
     */
    fun advance(
        position: ProgramPosition,
        planIds: List<Long>,
        exercises: List<ProgramExercise>,
        events: List<ProgramEvent>,
        now: Long,
    ): ProgramPosition {
        if (!isProgram(exercises)) return ProgramPosition()
        val weekCount = weekCount(exercises)
        val current = position.copy(week = currentWeek(position, weekCount))
        val weekStartedAt = current.weekStartedAt
            ?: return current.copy(weekStartedAt = now, cycleStartedAt = current.cycleStartedAt ?: now)

        val done = donePlanIds(current, events)
        if (planIds.isEmpty() || !done.containsAll(planIds)) {
            return if (current.cycleStartedAt == null) current.copy(cycleStartedAt = weekStartedAt) else current
        }
        val start = startAfter(events, now)
        return if (current.week < weekCount) {
            current.copy(week = current.week + 1, weekStartedAt = start, cycleStartedAt = current.cycleStartedAt ?: weekStartedAt)
        } else {
            ProgramPosition(cycle = current.cycle + 1, week = 1, weekStartedAt = start, cycleStartedAt = start)
        }
    }

    /** The plans that were trained or skipped in the current week. */
    fun donePlanIds(position: ProgramPosition, events: List<ProgramEvent>): Set<Long> {
        val weekStartedAt = position.weekStartedAt ?: return emptySet()
        return events.filter { it.isInWeekFrom(weekStartedAt) }.mapTo(mutableSetOf()) { it.planId }
    }

    /** Those of [donePlanIds] whose last event in the current week is a skip. */
    fun skippedPlanIds(position: ProgramPosition, events: List<ProgramEvent>): Set<Long> {
        val weekStartedAt = position.weekStartedAt ?: return emptySet()
        return events.filter { it.isInWeekFrom(weekStartedAt) }
            .groupBy { it.planId }
            .filterValues { ofPlan -> ofPlan.maxWith(compareBy({ it.at }, { !it.isSkip })).isSkip }
            .keys
    }

    /**
     * [events] split into the weeks they happened in, as [advance] went through them: a week ends
     * with the event that completes [planIds]. Past weeks are not stored and the plans may have
     * changed since. So a week also ends where [weekNumber], the week a workout was started in,
     * changes, and before a skip of a plan that already had its turn.
     */
    fun pastWeeks(
        planIds: List<Long>,
        events: List<ProgramEvent>,
        weekNumber: (ProgramEvent) -> Int?,
    ): List<List<ProgramEvent>> {
        val weeks = mutableListOf(mutableListOf<ProgramEvent>())
        // A workout may start at the very time of the skip that ended the week before.
        events.sortedWith(compareBy({ it.at }, { !it.isSkip })).forEach { event ->
            val number = weekNumber(event)
            val isComplete = weeks.last().map { it.planId }.containsAll(planIds)
            val isOtherWeek = number != null && weeks.last().any { (weekNumber(it) ?: number) != number }
            val isSkippedLater = event.isSkip && weeks.last().any { it.planId == event.planId }
            if (isComplete || isOtherWeek || isSkippedLater) weeks += mutableListOf<ProgramEvent>()
            weeks.last() += event
        }
        return weeks
    }

    /**
     * Whether a week of the program is missing among [weeks], the [pastWeeks] of a cycle that has
     * ended: "change week" can jump over one, and its workout can be deleted. Only gaps from [since]
     * on count. A program may begin in any week, going back to an earlier one leaves none out, and a
     * week jumped over may be made up for until the last week of its cycle.
     * [weekNumber] as in [pastWeeks]; a week without a number may be any of those in between.
     */
    fun leavesOutAWeek(
        weeks: List<List<ProgramEvent>>,
        planIds: List<Long>,
        weekCount: Int,
        since: Long,
        weekNumber: (ProgramEvent) -> Int?,
    ): Boolean {
        var last = 0
        var next: Int? = null
        val trained = mutableSetOf<Int>()
        val missing = mutableSetOf<Int>()
        weeks.forEach { week ->
            val number = week.firstNotNullOfOrNull(weekNumber)
            val expected = next
            if (number == null) {
                // Only skipped, so this may have been the last week of its cycle.
                trained.clear()
                next = expected?.plus(1)
                return@forEach
            }
            trained += number
            missing -= number
            if (expected != null && week.any { it.at >= since }) missing += (expected until number) - trained
            if (number == weekCount) {
                if (missing.isNotEmpty()) return true
                trained.clear()
            }
            val endedCycle = number == weekCount && week.map { it.planId }.containsAll(planIds)
            last = number
            next = if (endedCycle) 1 else number + 1
        }
        val expected = next ?: return false
        return missing.isNotEmpty() || (last < weekCount && expected <= weekCount)
    }

    /**
     * The week the user chose, beginning now. The cycle stays, so this never leads to a suggestion
     * for the training max.
     */
    fun changeWeek(
        position: ProgramPosition,
        week: Int,
        weekCount: Int,
        events: List<ProgramEvent>,
        now: Long,
    ): ProgramPosition {
        val start = startAfter(events, now)
        return position.copy(
            week = week.coerceIn(1, weekCount),
            weekStartedAt = start,
            cycleStartedAt = position.cycleStartedAt ?: start,
        )
    }

    /**
     * How to start a plan that was not started from a meta plan. [programIds] are the programs the
     * plan belongs to, [planWeekCount] the [weekCount] of the plan alone and [lastWeek] the week of
     * its last workout, if it had one.
     */
    fun startOf(programIds: List<Long>, planWeekCount: Int, lastWeek: Int?): ProgramStart {
        val programs = programIds.distinct()
        return when {
            programs.size == 1 -> ProgramStart.InProgram(programs.single())
            programs.size > 1 -> ProgramStart.ChooseProgram(programs)
            planWeekCount > 1 -> ProgramStart.ChooseWeek(
                preselected = if (lastWeek == null) 1 else TrainingMaxTargets.ownWeek(lastWeek + 1, planWeekCount),
                weekCount = planWeekCount,
            )
            else -> ProgramStart.Plain
        }
    }

    /**
     * A skip has the very time of the week it completed, so only a later one counts. A workout
     * counts from that time on: it may be started in the same transaction that begins the week, and
     * [startAfter] keeps the workouts of the old week out.
     */
    private fun ProgramEvent.isInWeekFrom(weekStartedAt: Long): Boolean =
        if (isSkip) at > weekStartedAt else at >= weekStartedAt

    /** Now, but after every event so far. None of them may count for the new week. */
    private fun startAfter(events: List<ProgramEvent>, now: Long): Long =
        maxOf(now, events.maxOfOrNull { if (it.isSkip) it.at else it.at + 1 } ?: now)
}
