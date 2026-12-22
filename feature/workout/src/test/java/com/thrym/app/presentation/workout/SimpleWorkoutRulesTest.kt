package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.util.WorkoutNumericValidation
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.LoadParts
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleWorkoutRulesTest {

    // The table

    @Test
    fun `a plan exercise has one row per slot in plan order and keeps the warm-up type`() {
        val row = planned(
            slots = listOf(PlannedSet("WARMUP", 12, 40.0), PlannedSet("NORMAL", 8, 80.0), PlannedSet("BACKOFF", 10, 60.0))
        )
        val rows = rows(row)

        val warmUp = rows[0] as SimpleSetRow.Active
        assertEquals(SetType.WARMUP, warmUp.setType)
        assertEquals(40.0, warmUp.draft.prefillKg!!, 0.0)
        assertEquals("12", warmUp.draft.reps)
        assertFalse(warmUp.chosen)
        // Upcoming rows show the values of their own slot.
        assertEquals(listOf(SetType.NORMAL, SetType.BACKOFF), rows.drop(1).map { it.setType })
        assertEquals(listOf(80.0, 60.0), rows.drop(1).map { (it as SimpleSetRow.Upcoming).weightKg })
        assertEquals(listOf(1, 2, 3), rows.map { it.number })
    }

    @Test
    fun `numbers are slot numbers and sets no slot asks for follow at the end`() {
        val row = planned(
            slots = listOf(PlannedSet("WARMUP", 12, 40.0), PlannedSet("NORMAL", 8, 80.0), PlannedSet("NORMAL", 8, 80.0)),
            logged = listOf(set(1, SetType.NORMAL), set(2, SetType.DROP_SET))
        )
        val rows = rows(row)

        assertEquals(listOf(1, 2, 3, 4), rows.map { it.number })
        // The skipped warm-up is the next set, and it is logged as one.
        assertEquals(SetType.WARMUP, (rows[0] as SimpleSetRow.Active).setType)
        assertEquals(1L, (rows[1] as SimpleSetRow.Logged).set.id)
        assertTrue(rows[2] is SimpleSetRow.Upcoming)
        assertEquals(SetType.DROP_SET, (rows[3] as SimpleSetRow.Logged).setType)
    }

    @Test
    fun `without set targets the upcoming rows start like the active one`() {
        val row = planned(sets = 3, weightKg = 80.0, logged = listOf(set(1, SetType.NORMAL, weightKg = 82.5, reps = 7)))
        val rows = rows(row)

        assertEquals(82.5, (rows[1] as SimpleSetRow.Active).draft.prefillKg!!, 0.0)
        assertEquals(82.5, (rows[2] as SimpleSetRow.Upcoming).weightKg!!, 0.0)
        assertEquals("7", (rows[2] as SimpleSetRow.Upcoming).draft.reps)
    }

    @Test
    fun `a finished plan has no active row until a further set is chosen`() {
        val row = planned(sets = 1, logged = listOf(set(1, SetType.NORMAL)))
        assertTrue(rows(row).none { it is SimpleSetRow.Active })

        val active = rows(row, SetType.DROP_SET).last() as SimpleSetRow.Active
        assertEquals(2, active.number)
        assertEquals(SetType.DROP_SET, active.setType)
        assertTrue(active.chosen)
    }

    @Test
    fun `there is one active row, also with a type chosen from the menu`() {
        val slots = listOf(PlannedSet("WARMUP", 12, 40.0), PlannedSet("NORMAL", 8, 80.0))
        val row = planned(slots = slots)
        // The work set fills its slot, so that slot is the active row.
        val work = rows(row, SetType.NORMAL)
        assertEquals(listOf(2), work.filterIsInstance<SimpleSetRow.Active>().map { it.number })
        // No slot takes a drop set: it gets a row of its own and the plan waits.
        val drop = rows(row, SetType.DROP_SET)
        assertEquals(listOf(3), drop.filterIsInstance<SimpleSetRow.Active>().map { it.number })
        assertTrue(drop[0] is SimpleSetRow.Upcoming)
    }

    @Test
    fun `a free exercise logs normal sets unless a type is chosen`() {
        val row = free(logged = listOf(set(1, SetType.WARMUP, weightKg = 40.0)))
        val active = rows(row).last() as SimpleSetRow.Active
        assertEquals(2, active.number)
        assertEquals(SetType.NORMAL, active.setType)
        assertFalse(active.chosen)
        assertEquals(SetType.WARMUP, rows(row, SetType.WARMUP).last().setType)
    }

    @Test
    fun `with load distribution the coming rows follow the previous workout set by set`() {
        val previous = listOf(30.0, 45.0, 60.0).mapIndexed { index, kg ->
            set(index + 1L, SetType.NORMAL).withLoadPartsAndTotal(LoadParts(0.0, kg - 10.0, 10.0))
        }
        fun totals(row: ExerciseWithSets) = rows(row).map {
            when (it) {
                is SimpleSetRow.Active -> it.draft.loadPrefill!!.parts.totalKg
                is SimpleSetRow.Upcoming -> it.weightKg
                is SimpleSetRow.Logged -> it.set.weightKg
            }
        }
        assertEquals(listOf(30.0, 45.0, 60.0), totals(planned(sets = 3).distributed(previous)))
        // What a row shows does not change when it becomes active, also with set targets.
        val slots = List(3) { PlannedSet("NORMAL", 8, 80.0) }
        assertEquals(listOf(30.0, 45.0, 60.0), totals(planned(slots = slots).distributed(previous)))
        assertEquals(
            listOf(32.0, 45.0, 60.0),
            totals(planned(sets = 3, logged = listOf(set(9, SetType.NORMAL, weightKg = 32.0))).distributed(previous))
        )
        // A warm-up picked early starts with its own weight, not with a work set of the last workout.
        val warmUpLast = listOf(PlannedSet("NORMAL", 8, 80.0), PlannedSet("WARMUP", 12, 40.0))
        val active = rows(planned(slots = warmUpLast).distributed(previous), SetType.WARMUP)
            .filterIsInstance<SimpleSetRow.Active>().single()
        assertEquals(40.0, active.draft.loadPrefill!!.parts.totalKg, 0.0)
    }

    @Test
    fun `a coming row shows no weight while 0 means unknown`() {
        assertNull((rows(planned(sets = 2, weightKg = 0.0))[1] as SimpleSetRow.Upcoming).weightKg)
        val pullUps = planned(sets = 2, weightKg = 0.0).let {
            it.copy(exercise = it.exercise.copy(category = ExerciseCategory.EIGENGEWICHT))
        }
        assertEquals(0.0, (rows(pullUps)[1] as SimpleSetRow.Upcoming).weightKg!!, 0.0)
    }

    @Test
    fun `another set is offered only where it changes the active row`() {
        assertFalse(rows(planned(sets = 3)).offersAnotherSet())
        assertFalse(rows(free()).offersAnotherSet())
        assertTrue(rows(free(), SetType.WARMUP).offersAnotherSet())
        assertTrue(rows(planned(sets = 1, logged = listOf(set(1, SetType.NORMAL)))).offersAnotherSet())
        assertTrue(rows(planned(slots = listOf(PlannedSet("WARMUP", 12, 40.0), PlannedSet("NORMAL", 8, 80.0)))).offersAnotherSet())
    }

    @Test
    fun `the pause names the set as the table does`() {
        // The warm-up has no slot: the next set is number 2, not 3.
        val row = planned(sets = 3, logged = listOf(set(1, SetType.WARMUP), set(2, SetType.NORMAL)))
        assertEquals(2, row.nextSetNumber(simpleView = true))
        assertEquals(2, rows(row).first { it is SimpleSetRow.Active }.number)
        assertEquals(2, free(logged = listOf(set(1, SetType.NORMAL))).nextSetNumber(simpleView = true))
        assertEquals(1, free().nextSetNumber(simpleView = true))
    }

    @Test
    fun `after a deleted set the next one has the number it gets when it is stored`() {
        // Set 1 of three was deleted.
        val free = free(logged = listOf(set(2, SetType.NORMAL), set(3, SetType.NORMAL)))
        assertEquals(4, free.nextStoredSetNumber())
        assertEquals(4, free.nextSetNumber(simpleView = false))
        // The simple view counts the lines of its table instead.
        assertEquals(3, free.nextSetNumber(simpleView = true))
        assertEquals(1, free().nextStoredSetNumber())
        // Plan slots keep their place in both views.
        val planned = planned(sets = 3, logged = listOf(set(2, SetType.NORMAL)))
        assertEquals(2, planned.nextSetNumber(simpleView = false))
        assertEquals(2, planned.nextSetNumber(simpleView = true))
    }

    @Test
    fun `a closed superset sums its exercises`() {
        val one = listOf(set(1, SetType.NORMAL))
        val superset = listOf(planned(id = 1, sets = 3, logged = one), planned(id = 2, sets = 3, logged = one))
        assertEquals(SimpleBlockProgress(logged = 2, planned = 6, done = false), superset.simpleBlockProgress())
        assertTrue(listOf(planned(sets = 1, logged = one)).simpleBlockProgress().done)
        assertEquals(SimpleBlockProgress(logged = 0, planned = 0, done = false), listOf(free()).simpleBlockProgress())
    }

    // The check

    @Test
    fun `load fields the user cleared are a missing weight but a typed 0 is none`() {
        val blank = LoadPartsInput()
        assertTrue(clearedLoadNeedsWeight(blank, touched = true, needsWeight = true))
        assertFalse(clearedLoadNeedsWeight(LoadPartsInput(mid = "0"), touched = true, needsWeight = true))
        // A stored 0 kg shows empty fields, and a bodyweight exercise needs no load.
        assertFalse(clearedLoadNeedsWeight(blank, touched = false, needsWeight = true))
        assertFalse(clearedLoadNeedsWeight(blank, touched = true, needsWeight = false))
    }

    @Test
    fun `a missing weight or missing reps move the focus instead of logging`() {
        assertEquals(SimpleLogStep.ENTER_WEIGHT, simpleLogStep(null, 8, weightTouched = false, untouchedZeroNeedsWeight = true))
        assertEquals(SimpleLogStep.ENTER_WEIGHT, simpleLogStep(null, null, weightTouched = true, untouchedZeroNeedsWeight = false))
        assertEquals(SimpleLogStep.ENTER_REPS, simpleLogStep(80.0, null, weightTouched = false, untouchedZeroNeedsWeight = true))
        assertEquals(SimpleLogStep.ENTER_REPS, simpleLogStep(80.0, 0, weightTouched = false, untouchedZeroNeedsWeight = true))
        assertEquals(SimpleLogStep.LOG, simpleLogStep(80.0, 8, weightTouched = false, untouchedZeroNeedsWeight = true))
    }

    @Test
    fun `an untouched 0 kg is not logged with equipment but a typed one is`() {
        val barbell = planned(sets = 3, weightKg = 0.0)
        assertTrue(barbell.untouchedZeroNeedsWeight())
        assertEquals(SimpleLogStep.ENTER_WEIGHT, simpleLogStep(0.0, 8, weightTouched = false, untouchedZeroNeedsWeight = true))
        assertEquals(SimpleLogStep.LOG, simpleLogStep(0.0, 8, weightTouched = true, untouchedZeroNeedsWeight = true))
    }

    @Test
    fun `bodyweight and assisted exercises log an untouched 0 kg`() {
        listOf(ExerciseCategory.EIGENGEWICHT, ExerciseCategory.ASSISTIERT).forEach { category ->
            assertFalse(free(category = category).untouchedZeroNeedsWeight())
        }
        assertEquals(SimpleLogStep.LOG, simpleLogStep(0.0, 8, weightTouched = false, untouchedZeroNeedsWeight = false))
    }

    @Test
    fun `a double tap logs one set`() {
        val guard = LogTapGuard()
        assertTrue(guard.tryLog("a-1", now = 1_000))
        assertFalse(guard.tryLog("a-1", now = 1_150))
        // The next row shows up late; its own 500 ms start there, also in another exercise.
        guard.rowShown("b-1", now = 1_450)
        assertFalse(guard.tryLog("b-1", now = 1_600))
        assertFalse(guard.tryLog("b-1", now = 1_949))
        assertTrue(guard.tryLog("b-1", now = 1_950))
    }

    @Test
    fun `a row that did not follow a logged set takes taps at once`() {
        val guard = LogTapGuard()
        guard.rowShown("a-1", now = 1_000)
        assertTrue(guard.tryLog("a-1", now = 1_001))
        // Saving failed: the same row can be logged again after the pause.
        assertTrue(guard.tryLog("a-1", now = 1_501))
    }

    // The effort

    @Test
    fun `the effort is asked only for work sets of a plan that steers by it`() {
        val rpePlan = planned(sets = 2, config = ProgressionConfig.RpeRir(targetRpe = 8.0, tolerance = 0.5, step = WeightStep(2.5, UnitSystem.METRIC, 2.5)))
        assertTrue(rpePlan.simpleViewAsksIntensity(SetType.NORMAL))
        assertFalse(rpePlan.simpleViewAsksIntensity(SetType.WARMUP))
        assertFalse(rpePlan.simpleViewAsksIntensity(SetType.DROP_SET))
        assertFalse(planned(sets = 2).simpleViewAsksIntensity(SetType.NORMAL))
    }

    @Test
    fun `a correction keeps a stored RPE`() {
        val rated = set(1, SetType.NORMAL).copy(rpe = 8.5)
        val row = planned(sets = 2, logged = listOf(rated))
        assertTrue(row.simpleViewEditsIntensity(rated, IntensitySystem.RPE))
        assertFalse(row.simpleViewEditsIntensity(rated.copy(rpe = null), IntensitySystem.RPE))
        // The correction starts with the stored value and sends it back unless it is changed.
        listOf(IntensitySystem.RPE, IntensitySystem.RIR).forEach { system ->
            listOf(6.0, 7.5, 8.5, 10.0).forEach { rpe ->
                val sent = formatIntensityInput(rpe, system)
                assertEquals(rpe, WorkoutNumericValidation.storedRpe(parseDecimal(sent)!!, system)!!, 0.0)
            }
        }
    }

    // The open block and the cells

    @Test
    fun `one block is open - the marked one, else the plan's focus, else the exercise added last`() {
        val plan = listOf(group(planned(id = 1, sets = 1)), group(planned(id = 2, sets = 1)))
        assertEquals(0, plan.simpleOpenGroupIndex(planFocusIndex = 0, focusKey = null))
        assertEquals(1, plan.simpleOpenGroupIndex(planFocusIndex = 0, focusKey = "planned-2"))
        assertEquals(-1, plan.simpleOpenGroupIndex(planFocusIndex = -1, focusKey = null))

        val free = listOf(group(free(id = 7)), group(free(id = 8)))
        assertEquals(1, free.simpleOpenGroupIndex(planFocusIndex = -1, focusKey = null))
        assertEquals(0, free.simpleOpenGroupIndex(planFocusIndex = -1, focusKey = "adhoc-7"))
        // Exercise 7 was added last and then moved up.
        assertEquals(0, free.simpleOpenGroupIndex(planFocusIndex = -1, focusKey = null, lastAddedKey = "adhoc-7"))
        assertEquals(-1, plan.simpleOpenGroupIndex(planFocusIndex = -1, focusKey = null, lastAddedKey = "adhoc-7"))
        assertEquals(-1, emptyList<ExerciseRenderGroup>().simpleOpenGroupIndex(-1, null))
    }

    @Test
    fun `only a weight of the other kind carries a sign`() {
        assertEquals("80", simpleWeightText(80.0, assistanceColumn = false, unitSystem = UnitSystem.METRIC))
        assertEquals("−20", simpleWeightText(-20.0, assistanceColumn = false, unitSystem = UnitSystem.METRIC))
        assertEquals("20", simpleWeightText(-20.0, assistanceColumn = true, unitSystem = UnitSystem.METRIC))
        assertEquals("+5", simpleWeightText(5.0, assistanceColumn = true, unitSystem = UnitSystem.METRIC))
        assertEquals("–", simpleWeightText(null, assistanceColumn = false, unitSystem = UnitSystem.METRIC))
    }

    private fun rows(row: ExerciseWithSets, chosen: SetType? = null) = simpleSetRows(row, chosen, UnitSystem.METRIC)

    private fun ExerciseWithSets.distributed(previous: List<WorkoutSet>) = copy(
        exercise = exercise.copy(loadDistribution = true),
        previousSession = PreviousExerciseSessionUi(
            sessionId = 9L,
            sessionStart = LocalDateTime.of(2026, 12, 6, 10, 0),
            sets = previous,
            lastWorkSetWeightKg = previous.last().weightKg
        )
    )

    private fun group(row: ExerciseWithSets) =
        ExerciseRenderGroup("single-${row.key.stableListKey()}", supersetGroupId = null, exercises = listOf(row))

    private fun planned(
        id: Long = 1,
        sets: Int = 0,
        weightKg: Double = 60.0,
        slots: List<PlannedSet> = emptyList(),
        logged: List<WorkoutSet> = emptyList(),
        config: ProgressionConfig = ProgressionConfig.Manual()
    ) = ExerciseWithSets(
        key = WorkoutExerciseKey.Planned(id),
        exercise = exercise(100 + id, ExerciseCategory.LANGHANTEL),
        sets = logged,
        planTarget = WorkoutPlanTarget(
            id = id,
            sessionId = 1L,
            planId = 1L,
            exerciseId = 100 + id,
            orderIndex = id.toInt(),
            supersetGroupId = null,
            target = ProgressionTarget(sets = if (slots.isEmpty()) sets else slots.size, reps = 8, weightKg = weightKg),
            config = config
        ).copy(setTargets = slots)
    )

    private fun free(
        id: Long = 7,
        category: ExerciseCategory = ExerciseCategory.LANGHANTEL,
        logged: List<WorkoutSet> = emptyList()
    ) = ExerciseWithSets(key = WorkoutExerciseKey.AdHoc(id), exercise = exercise(id, category), sets = logged)

    private fun set(id: Long, type: SetType, weightKg: Double = 80.0, reps: Int = 8) = WorkoutSet(
        id = id,
        sessionId = 1L,
        exerciseId = 101L,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = type,
        completedAt = LocalDateTime.of(2026, 12, 13, 10, id.toInt())
    )

    private fun exercise(id: Long, category: ExerciseCategory) = Exercise(
        id = id,
        name = "Uebung $id",
        primaryMuscleGroup = MuscleGroup.BRUST,
        category = category
    )
}
