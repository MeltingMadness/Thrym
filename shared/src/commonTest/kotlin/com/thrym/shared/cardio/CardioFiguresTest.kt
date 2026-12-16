package com.thrym.shared.cardio

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.model.WeekStart
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CardioFiguresTest {
    /** 2024-01-01 was a Monday. */
    private val monday = 19_723L
    private val intervals = CardioBlock(rounds = 8, workSeconds = 60, restSeconds = 30)

    private fun run(seconds: Int?, meters: Double?) = CardioBlock(durationSeconds = seconds, distanceMeters = meters)

    private fun record(id: Long, session: Long, day: Long, block: CardioBlock, counts: Boolean = true) =
        CardioSetRecord(
            id, session, 1L, completedAt = day * 86_400_000L + id, epochDay = day, block = block,
            countsForExerciseHistory = counts,
        )

    private fun rate(block: CardioBlock, profile: CardioProfile, unit: UnitSystem = UnitSystem.METRIC) =
        CardioFigures.rate(block, profile, unit)

    @Test
    fun intervalTimeEndsWithTheLastWork() {
        assertEquals(8 * 60 + 7 * 30, CardioFigures.seconds(intervals))
        assertEquals(60, CardioFigures.seconds(intervals.copy(rounds = 1)))
        assertEquals(900, CardioFigures.seconds(intervals.copy(durationSeconds = 900)))
        assertNull(CardioFigures.seconds(run(null, 5_000.0)))
    }

    @Test
    fun paceAndSpeedFollowTheProfile() {
        val fiveK = run(1_800, 5_000.0)
        assertEquals(CardioRate(CardioRateUnit.MINUTES_PER_KILOMETER, 360, 10.0), rate(fiveK, CardioProfile.PACE))
        assertEquals(579, rate(fiveK, CardioProfile.PACE, UnitSystem.IMPERIAL)?.secondsPerUnit)
        assertEquals(6.2, rate(fiveK, CardioProfile.BIKE, UnitSystem.IMPERIAL)?.speed)
        assertEquals(120, rate(run(480, 2_000.0), CardioProfile.ROW)?.secondsPerUnit)
        assertEquals(125, rate(run(1_250, 1_000.0), CardioProfile.SWIM)?.secondsPerUnit)
    }

    @Test
    fun onlySteadyBlocksWithTimeAndDistanceHaveAPace() {
        assertNull(rate(run(1_800, null), CardioProfile.PACE))
        assertNull(rate(run(null, 5_000.0), CardioProfile.PACE))
        assertNull(rate(intervals.copy(durationSeconds = 690, distanceMeters = 2_000.0), CardioProfile.PACE))
        assertNull(rate(run(86_400, 1.0), CardioProfile.PACE))
    }

    @Test
    fun totalsAddUpAndKnowWhenThereIsNoDistance() {
        assertEquals(CardioTotal(2, 1_800 + 690, 5_000.0), CardioFigures.total(listOf(run(1_800, 5_000.0), intervals)))
        assertEquals(CardioTotal(1, 600, null), CardioFigures.total(listOf(run(600, null))))
    }

    @Test
    fun exerciseStatisticsFindTheBestBlocks() {
        val stats = CardioFigures.exercise(
            listOf(
                record(1, 1, monday, run(3_600, 8_000.0)),
                record(2, 2, monday + 2, run(1_500, 5_000.0)),
                // Faster, but too short to count as a pace.
                record(3, 2, monday + 2, run(100, 500.0)),
                // As long as the first one: the first stays.
                record(4, 3, monday + 4, run(3_600, null)),
                record(5, 3, monday + 4, intervals.copy(durationSeconds = 600, distanceMeters = 4_000.0)),
            ),
            CardioProfile.PACE,
        )

        assertEquals(listOf(3L, 2L, 1L), stats.sessions.map { it.sessionId })
        assertEquals(CardioTotal(2, 1_600, 5_500.0), stats.sessions[1].total)
        assertEquals(1L, stats.longestTime?.sessionId)
        assertEquals(1L, stats.longestDistance?.sessionId)
        assertEquals(2L, stats.bestPace?.sessionId)
        assertEquals(CardioExerciseStats(emptyList(), null, null, null), CardioFigures.exercise(emptyList(), CardioProfile.PACE))
    }

    @Test
    fun exerciseStatisticsSkipBlocksThatDoNotCount() {
        val r1 = record(1, 1, monday, run(1_800, 5_000.0))
        val r2 = record(2, 2, monday + 1, run(3_600, 10_000.0), counts = false)

        val stats = CardioFigures.exercise(listOf(r1, r2), CardioProfile.PACE)

        assertEquals(listOf(1L), stats.sessions.map { it.sessionId })
        assertEquals(1L, stats.longestTime?.sessionId)
        assertEquals(1L, stats.longestDistance?.sessionId)
        // The weekly minutes describe the workouts, so they keep the block.
        assertEquals(5_400, CardioFigures.weeks(listOf(r1, r2), monday + 2, WeekStart.MONDAY, weekCount = 1).single().seconds)
    }

    @Test
    fun recordedSetsCarryTheHistoryFlag() {
        val now = monday * 86_400_000L + 7_200_000L
        val p = BackupPayloadV1(
            formatVersion = 1,
            schemaVersion = 19,
            appVersion = "test",
            exportedAtEpochMillis = now,
            exercises = listOf(BackupExercise(1L, "Laufen", "BEINE", "", "CARDIO", isCustom = false)),
            workoutSessions = listOf(BackupWorkoutSession(1L, now - 3_600_000L, now, 3_600L, "Training", "")),
            workoutSets = listOf(
                BackupWorkoutSet(
                    1L, 1L, 1L, 1, 0, 0.0, "NORMAL", now - 600_000L,
                    cardio = run(600, null),
                    excludedFromExerciseHistory = true,
                ),
            ),
            trainingPlans = emptyList(),
            planExercises = emptyList(),
            personalRecords = emptyList(),
        )

        assertFalse(CardioFigures.recordedSets(p, now, "UTC").single().countsForExerciseHistory)
    }

    @Test
    fun rowingAndSwimmingCountFromShorterDistances() {
        fun best(meters: Double, profile: CardioProfile) =
            CardioFigures.exercise(listOf(record(1, 1, monday, run(120, meters))), profile).bestPace

        assertNull(best(499.0, CardioProfile.ROW))
        assertEquals(1L, best(500.0, CardioProfile.ROW)?.sessionId)
        assertEquals(1L, best(100.0, CardioProfile.SWIM)?.sessionId)
        assertNull(best(999.0, CardioProfile.BIKE))
    }

    @Test
    fun weeksFollowTheWeekStartAndKeepEmptyOnes() {
        val sets = listOf(
            record(1, 1, monday - 1, run(600, null)),
            record(2, 2, monday, run(1_810, null)),
            record(3, 3, monday + 8, intervals),
        )

        assertEquals(
            listOf(CardioWeek(monday - 7, 600), CardioWeek(monday, 1_810), CardioWeek(monday + 7, 690)),
            CardioFigures.weeks(sets, monday + 9, WeekStart.MONDAY, weekCount = 3),
        )
        assertEquals(listOf(0, 2_410, 690), CardioFigures.weeks(sets, monday + 9, WeekStart.SUNDAY, weekCount = 3).map { it.seconds })
        assertEquals(30, CardioWeek(monday, 1_810).minutes)
        assertEquals(8, CardioFigures.weeks(sets, monday + 9, WeekStart.MONDAY).size)
        assertEquals(emptyList(), CardioFigures.weeks(emptyList(), monday, WeekStart.MONDAY))
    }

    @Test
    fun planTargetsAreOnePlannedSetPerBlock() {
        val block = CardioBlock(durationSeconds = 600)
        val sets = CardioPlan.setTargets(CardioPlanTarget(3, block))
        assertEquals(List(3) { PlannedSet(reps = 1, cardio = block) }, sets)
        assertEquals(CardioPlanTarget(3, block), CardioPlan.read(1, sets))
        assertEquals(3, CardioPlan.storedBlockCount(1, sets))
        assertEquals(block, CardioPlan.blockAt(sets, 2))
        assertNull(CardioPlan.blockAt(sets, 3))

        assertEquals(emptyList(), CardioPlan.setTargets(CardioPlanTarget(2)))
        assertEquals(CardioPlanTarget(2), CardioPlan.read(2, emptyList()))
        assertFailsWith<IllegalArgumentException> { CardioPlan.setTargets(CardioPlanTarget(0, block)) }
        assertFailsWith<IllegalArgumentException> { CardioPlan.setTargets(CardioPlanTarget(1, CardioBlock())) }
        assertEquals(CardioPlan.DEFAULT_INTERVALS, CardioPlan.defaultBlock(CardioProfile.SPRINT_INTERVALS))
        assertEquals(CardioPlan.DEFAULT_STEADY, CardioPlan.defaultBlock(CardioProfile.ROW))
    }

    @Test
    fun targetsOfTheOtherKindAreDropped() {
        val cardio = CardioPlan.setTargets(CardioPlanTarget(2, CardioPlan.DEFAULT_STEADY))
        val strength = listOf(PlannedSet(reps = 8, weightKg = 60.0))
        assertEquals(cardio, CardioPlan.fittingSetTargets(isCardio = true, setTargets = cardio))
        assertEquals(emptyList(), CardioPlan.fittingSetTargets(isCardio = false, setTargets = cardio))
        assertEquals(strength, CardioPlan.fittingSetTargets(isCardio = false, setTargets = strength))
        assertEquals(emptyList(), CardioPlan.fittingSetTargets(isCardio = true, setTargets = strength))
    }
}
