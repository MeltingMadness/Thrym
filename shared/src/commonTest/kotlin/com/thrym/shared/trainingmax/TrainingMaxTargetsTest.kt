package com.thrym.shared.trainingmax

import com.thrym.shared.model.UnitSystem.IMPERIAL
import com.thrym.shared.model.UnitSystem.METRIC
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.CardioBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TrainingMaxTargetsTest {
    @Test
    fun aStartedWorkoutHoldsOneWeekWithFrozenValues() {
        assertEquals(
            listOf(
                PlannedSet(reps = 3, weightKg = 62.5, percent = 70.0, week = 2, trainingMaxKg = 90.0),
                PlannedSet(reps = 3, weightKg = 72.5, percent = 80.0, week = 2, trainingMaxKg = 90.0),
                PlannedSet(reps = 3, weightKg = 80.0, percent = 90.0, amrap = true, week = 2, trainingMaxKg = 90.0),
            ),
            TrainingMaxTargets.forWorkout(SQUAT, wave, 2, 3, mapOf(SQUAT to 90.0), METRIC),
        )
    }

    @Test
    fun anExerciseWithFewerWeeksStartsOverButKeepsTheProgramWeek() {
        val twoWeeks = wave.filter { it.week != 3 }
        val third = TrainingMaxTargets.forWorkout(SQUAT, twoWeeks, 3, 3, mapOf(SQUAT to 90.0), METRIC)

        assertEquals(listOf(65.0, 75.0, 85.0), third.map { it.percent })
        assertEquals(setOf<Int?>(3), third.map { it.week }.toSet())
        assertEquals(listOf(1, 2, 1, 2, 1), (1..5).map { TrainingMaxTargets.ownWeek(it, 2) })
        // Percentages without weeks, as in 5x10, get the week as well.
        val everyWeek = TrainingMaxTargets.forWorkout(SQUAT, boringButBig, 2, 3, mapOf(SQUAT to 90.0), METRIC)
        assertEquals(setOf<Int?>(2), everyWeek.map { it.week }.toSet())
        // Without program weeks there is none to note.
        val noWeeks = TrainingMaxTargets.forWorkout(SQUAT, nsunsSquat, 1, 1, mapOf(SQUAT to 90.0), METRIC)
        assertEquals(setOf<Int?>(null), noWeeks.map { it.week }.toSet())
    }

    @Test
    fun targetsWithoutPercentagesAndWeeksStayTheSame() {
        val plain = listOf(PlannedSet(reps = 8, weightKg = 41.3), PlannedSet(reps = 8, weightKg = 40.0, amrap = true))
        assertSame(plain, TrainingMaxTargets.forWorkout(SQUAT, plain, 2, 3, emptyMap(), METRIC))
        assertSame(plain, TrainingMaxTargets.forDeload(plain, METRIC))

        val cardio = listOf(
            PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 1_200), week = 1),
            PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 1_800), week = 2),
        )
        assertEquals(listOf(cardio[1]), TrainingMaxTargets.forWorkout(SQUAT, cardio, 2, 2, emptyMap(), METRIC))
    }

    @Test
    fun theStartNeedsEveryTrainingMaxAlsoOfReferencedExercises() {
        val day = listOf(
            exercise(FRONT_SQUAT, nsunsSecond(5 to 35, 5 to 45, 55, of = SQUAT)),
            exercise(DEADLIFT, nsunsDeadlift, amrapRule),
            exercise(BENCH, listOf(PlannedSet(reps = 8, weightKg = 50.0))),
            exercise(PRESS, listOf(PlannedSet(week = 1, weightKg = 20.0), PlannedSet(week = 2, percent = 60.0))),
        )

        assertEquals(listOf(SQUAT, DEADLIFT), TrainingMaxTargets.requiredExerciseIds(day, 1))
        assertEquals(listOf(SQUAT, DEADLIFT, PRESS), TrainingMaxTargets.requiredExerciseIds(day, 2))
        assertEquals(listOf(SQUAT), TrainingMaxTargets.missingExerciseIds(day, 1, mapOf(DEADLIFT to 100.0)))
        assertEquals(emptyList(), TrainingMaxTargets.missingExerciseIds(day, 1, mapOf(DEADLIFT to 100.0, SQUAT to 90.0)))
        // The max of the exercise itself does not help a set that refers to another one.
        assertFailsWith<IllegalArgumentException> {
            TrainingMaxTargets.forWorkout(FRONT_SQUAT, day[0].setTargets, 1, 1, mapOf(FRONT_SQUAT to 80.0), METRIC)
        }
    }

    // --- Deload ---

    private fun deload(targets: List<PlannedSet>, trainingMaxKg: Double, week: Int = 1) = TrainingMaxTargets.forDeload(
        TrainingMaxTargets.forWorkout(SQUAT, targets, week, 3, mapOf(SQUAT to trainingMaxKg), METRIC), METRIC,
    ).also {
        assertTrue(PlannedSets.validInWorkout(it))
        assertTrue(it.none(PlannedSet::amrap))
    }

    @Test
    fun deloadOfTheReferencePrograms() {
        (1..3).forEach { week ->
            val sets = deload(wave + firstSetLast, 90.0, week)
            assertEquals(listOf(40.0, 50.0, 60.0), sets.map { it.percent }, "week $week")
            assertEquals(listOf(5, 5, 5), sets.map { it.reps }, "week $week")
            assertEquals(listOf(35.0, 45.0, 55.0), sets.map { it.weightKg }, "week $week")
        }
        val supplement = deload(boringButBig, 90.0)
        assertEquals(listOf(40.0, 50.0, 50.0), supplement.map { it.percent })
        assertEquals(listOf(10, 10, 10), supplement.map { it.reps })

        val front = deload(nsunsSecond(5 to 35, 5 to 45, 55, of = null), 127.5)
        assertEquals(listOf(35.0, 45.0, 55.0), front.map { it.percent })
        assertEquals(listOf(5, 5, 5), front.map { it.reps })
        assertEquals(listOf(45.0, 57.5, 70.0), front.map { it.weightKg })
    }

    @Test
    fun deloadKeepsWarmupsAndDropsFixedWeights() {
        val mixed = listOf(
            PlannedSet(kind = "WARMUP", reps = 5, weightKg = 20.0),
            PlannedSet(reps = 3, weightKg = 100.0),
            PlannedSet(reps = 3, weightKg = 80.0, percent = 80.0, trainingMaxKg = 100.0),
        )
        assertEquals(
            listOf(mixed[0], PlannedSet(reps = 5, weightKg = 40.0, percent = 40.0, trainingMaxKg = 100.0)),
            TrainingMaxTargets.forDeload(mixed, METRIC),
        )
    }

    @Test
    fun deloadAfterAUnitChangeIsNeverHeavier() {
        val tiny = listOf(PlannedSet(reps = 5, weightKg = 2.5, percent = 45.0, trainingMaxKg = 6.0))
        assertEquals(2.5 to 40.0, TrainingMaxTargets.forDeload(tiny, METRIC).single().let { it.weightKg to it.percent })
        assertTrue(TrainingMaxTargets.forDeload(tiny, IMPERIAL).single().weightKg <= 2.5)
    }
}
