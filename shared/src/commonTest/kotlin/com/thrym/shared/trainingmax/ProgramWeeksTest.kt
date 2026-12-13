package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.plans.PlannedSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgramWeeksTest {
    private val exercises = listOf(
        exercise(SQUAT, wave, cycleRule, planId = 1),
        exercise(DEADLIFT, wave, cycleRule, planId = 2),
        exercise(BENCH, wave, cycleRule, planId = 3),
    )
    private val started = ProgramPosition(weekStartedAt = 100, cycleStartedAt = 100)

    private fun workout(planId: Long, startTime: Long) = ProgramEvent(planId, startTime, isSkip = false)
    private fun skip(planId: Long, at: Long) = ProgramEvent(planId, at, isSkip = true)

    private fun advance(
        position: ProgramPosition,
        vararg events: ProgramEvent,
        now: Long,
        planIds: List<Long> = listOf(1, 2, 3),
        exercises: List<ProgramExercise> = this.exercises,
    ) = ProgramWeeks.advance(position, planIds, exercises, events.toList(), now)

    @Test
    fun weeksOrTheCycleSchemeMakeAProgram() {
        assertTrue(ProgramWeeks.isProgram(listOf(exercise(SQUAT, wave, manual))))
        assertTrue(ProgramWeeks.isProgram(listOf(exercise(SQUAT, listOf(PlannedSet(percent = 80.0)), cycleRule))))
        assertFalse(ProgramWeeks.isProgram(listOf(exercise(SQUAT, nsunsSquat, amrapRule), exercise(BENCH, emptyList()))))
        assertEquals(3, ProgramWeeks.weekCount(exercises + exercise(PRESS, wave.filter { it.week != 3 })))
        assertEquals(1, ProgramWeeks.weekCount(emptyList()))
    }

    @Test
    fun aProgramBeginsNowAndEndsWithTheDefaults() {
        assertEquals(ProgramPosition(1, 1, 500, 500), advance(ProgramPosition(), workout(1, 400), now = 500))
        // The workout that starts in the same transaction counts for the week that just began.
        assertEquals(2, advance(ProgramPosition(1, 1, 500, 500), workout(1, 500), workout(2, 600), workout(3, 700), now = 800).week)
        assertEquals(
            ProgramPosition(),
            advance(ProgramPosition(4, 2, 500, 300), now = 900, exercises = listOf(exercise(SQUAT, nsunsSquat, amrapRule))),
        )
    }

    @Test
    fun aWeekEndsWhenEveryPlanWasTrained() {
        val two = arrayOf(workout(1, 110), workout(2, 120), workout(1, 130))
        assertEquals(started, advance(started, *two, now = 140))
        assertEquals(started, advance(started, *two, workout(3, 99), now = 140)) // before the week
        assertEquals(ProgramPosition(1, 2, 160, 100), advance(started, *two, workout(3, 150), now = 160))
    }

    @Test
    fun theLastWeekBeginsTheNextCycle() {
        assertEquals(
            ProgramPosition(cycle = 5, week = 1, weekStartedAt = 160, cycleStartedAt = 160),
            advance(ProgramPosition(4, 3, 100, 20), workout(1, 110), workout(2, 120), workout(3, 130), now = 160),
        )
    }

    @Test
    fun aRepeatedPlanCountsOnce() {
        // The bench day is in the meta plan twice.
        assertEquals(2, advance(started, workout(1, 110), workout(2, 120), now = 130, planIds = listOf(1, 2, 1)).week)
    }

    @Test
    fun aSkipAsTheLastEventDoesNotCountForTheNewWeek() {
        val events = arrayOf(workout(1, 110), workout(2, 120), skip(3, 130))
        val second = advance(started, *events, now = 130)
        assertEquals(ProgramPosition(1, 2, 130, 100), second)
        // Only plan 3 is missing now. With the skip counted twice the week would be over.
        val later = arrayOf(*events, workout(1, 140), workout(2, 150))
        assertEquals(second, advance(second, *later, now = 160))
        assertEquals(3, advance(second, *later, workout(3, 170), now = 180).week)
    }

    @Test
    fun aSkipStoredInTheFutureStaysInItsWeek() {
        // A skip is always stored after the last event, which may lie after "now".
        val events = arrayOf(workout(1, 110), workout(2, 200), skip(3, 201))
        val second = advance(started, *events, now = 150)
        assertEquals(ProgramPosition(1, 2, 201, 100), second)
        assertEquals(second, advance(second, *events, now = 150))
    }

    @Test
    fun aWorkoutStartedInTheFutureStaysInItsWeek() {
        val events = arrayOf(workout(1, 110), workout(2, 120), workout(3, 200))
        val second = advance(started, *events, now = 150)
        assertEquals(201L, second.weekStartedAt)
        assertEquals(second, advance(second, *events, now = 150))
    }

    @Test
    fun deletingTheMissingPlanEndsTheWeek() {
        val events = arrayOf(workout(1, 110), workout(2, 120))
        assertEquals(started, advance(started, *events, now = 130))
        assertEquals(
            ProgramPosition(1, 2, 130, 100),
            advance(started, *events, now = 130, planIds = listOf(1, 2), exercises = exercises.take(2)),
        )
        // Deleting a plan that was already done leaves the week open.
        assertEquals(started, advance(started, workout(1, 110), now = 130, planIds = listOf(2, 3), exercises = exercises.drop(1)))
    }

    @Test
    fun deletingTheLastPlanWithWeeksEndsTheProgram() {
        assertEquals(
            ProgramPosition(),
            advance(ProgramPosition(2, 3, 100, 50), now = 130, planIds = listOf(4), exercises = listOf(exercise(BENCH, emptyList(), planId = 4))),
        )
        assertEquals(ProgramPosition(), advance(started, now = 130, planIds = emptyList(), exercises = emptyList()))
    }

    @Test
    fun aWeekThatIsTooHighIsLimited() {
        val shorter = exercises.map { it.copy(setTargets = it.setTargets.filter { set -> set.week != 3 }) }
        assertEquals(2, advance(ProgramPosition(1, 3, 100, 50), now = 130, exercises = shorter).week)
        assertEquals(
            ProgramPosition(2, 1, 140, 140),
            advance(ProgramPosition(1, 9, 100, 50), workout(1, 110), workout(2, 120), workout(3, 130), now = 140, exercises = shorter),
        )
    }

    @Test
    fun twoProgramsWithTheSamePlanCountOnTheirOwn() {
        // Workouts belong to the program they were started from, so each gets its own events.
        val first = advance(started, workout(1, 110), workout(2, 120), now = 130, planIds = listOf(1, 2))
        val second = advance(started, workout(3, 115), now = 130, planIds = listOf(1, 3))
        assertEquals(2, first.week)
        assertEquals(1, second.week)
    }

    @Test
    fun changingTheWeekStaysInTheCycle() {
        val events = listOf(workout(1, 110), skip(2, 210))
        val changed = ProgramWeeks.changeWeek(ProgramPosition(2, 3, 100, 50), 1, 3, events, now = 200)
        assertEquals(ProgramPosition(2, 1, 210, 50), changed)
        assertEquals(changed, ProgramWeeks.advance(changed, listOf(1, 2), exercises.take(2), events, now = 220))
        assertEquals(3, ProgramWeeks.changeWeek(started, 7, 3, emptyList(), now = 200).week)
    }

    @Test
    fun pastWeeksEndWithTheirLastPlan() {
        fun times(vararg events: ProgramEvent, planIds: List<Long> = listOf(1, 2), numbers: Map<Long, Int> = emptyMap()) =
            ProgramWeeks.pastWeeks(planIds, events.toList()) { numbers[it.at] }.map { week -> week.map { it.at } }

        // A workout can start at the very time of the skip that ended the week.
        assertEquals(
            listOf(listOf(110L, 120L), listOf(120L, 130L, 140L), listOf(150L)),
            times(workout(1, 110), workout(1, 120), skip(2, 120), workout(1, 130), workout(2, 140), skip(1, 150)),
        )
        // Plan 3 was added later, so the plans alone no longer tell where a week ended.
        assertEquals(
            listOf(listOf(110L, 120L), listOf(130L, 140L), listOf(150L, 160L)),
            times(
                workout(1, 110), workout(2, 120), workout(1, 130), workout(2, 140), skip(1, 150), skip(2, 160),
                planIds = listOf(1, 2, 3), numbers = mapOf(110L to 1, 120L to 1, 130L to 2, 140L to 2),
            ),
        )
    }

    @Test
    fun howAPlanStarts() {
        assertEquals(ProgramStart.InProgram(10), ProgramWeeks.startOf(listOf(10, 10), 3, lastWeek = 2))
        assertEquals(ProgramStart.ChooseProgram(listOf(10, 11)), ProgramWeeks.startOf(listOf(10, 11), 3, null))
        assertEquals(ProgramStart.ChooseWeek(1, 3), ProgramWeeks.startOf(emptyList(), 3, null))
        assertEquals(ProgramStart.ChooseWeek(3, 3), ProgramWeeks.startOf(emptyList(), 3, 2))
        assertEquals(ProgramStart.ChooseWeek(1, 3), ProgramWeeks.startOf(emptyList(), 3, 3))
        assertEquals(ProgramStart.Plain, ProgramWeeks.startOf(emptyList(), 1, null))
    }

    @Test
    fun theMetaPlanCarriesThePosition() {
        val position = ProgramPosition(3, 2, 100, 50)
        val metaPlan = BackupMetaTrainingPlan(id = 10, name = "5-3-1", createdAt = 1, category = "Kraft")
        assertEquals(ProgramPosition(), metaPlan.programPosition)
        assertEquals(position, metaPlan.withProgramPosition(position).programPosition)
        assertEquals(metaPlan, metaPlan.withProgramPosition(position).withProgramPosition(ProgramPosition()))
    }
}
