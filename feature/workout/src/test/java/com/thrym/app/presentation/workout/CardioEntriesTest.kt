package com.thrym.app.presentation.workout

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.workout.CardioBlock
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioEntriesTest {
    private val rounds = CardioBlock(rounds = 8, workSeconds = 60, restSeconds = 60)
    private val lastRun = CardioBlock(durationSeconds = 1500, distanceMeters = 4000.0)

    private fun set(id: Long, block: CardioBlock) =
        WorkoutSet(id = id, sessionId = 1, exerciseId = 5, setNumber = id.toInt(), reps = 0, weightKg = 0.0, completedAt = LocalDateTime.now(), cardio = block)

    private fun row(name: String = "Joggen", planned: CardioBlock? = null, last: List<CardioBlock> = emptyList(), today: List<CardioBlock> = emptyList()) =
        ExerciseWithSets(
            key = WorkoutExerciseKey.AdHoc(5),
            exercise = Exercise(id = 5, name = name, primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.CARDIO),
            sets = today.mapIndexed { index, block -> set(index + 1L, block) },
            planTarget = planned?.let {
                WorkoutPlanTarget(
                    id = 1, sessionId = 1, planId = 1, exerciseId = 5, orderIndex = 0, supersetGroupId = null,
                    target = ProgressionTarget(sets = 2, reps = 1, weightKg = 0.0), config = ProgressionConfig.Manual(),
                    setTargets = CardioPlan.setTargets(CardioPlanTarget(2, it))
                )
            },
            previousSession = last.takeIf { it.isNotEmpty() }?.let { blocks ->
                PreviousExerciseSessionUi(9, LocalDateTime.now(), blocks.mapIndexed { index, block -> set(index + 1L, block) }, null)
            }
        )

    @Test
    fun `a block starts with the plan, else with last time, and never with a distance`() {
        assertEquals(CardioDraft(isInterval = true, rounds = "8", work = "1:00", rest = "1:00"), row(planned = rounds, last = listOf(lastRun)).cardioPrefill().draft.copy(time = ""))
        val fromLast = row(last = listOf(lastRun)).cardioPrefill()
        assertEquals(CardioDraft(isInterval = false, time = "25:00"), fromLast.draft)
        assertEquals(4000.0, fromLast.distanceHintMeters!!, 0.0)
        assertEquals(CardioDraft(isInterval = false), row().cardioPrefill().draft)
        assertTrue(row(name = "Sprintintervalle").cardioPrefill().draft.isInterval)
    }

    @Test
    fun `typed values stay until their block is in the list`() {
        val entries = CardioEntries()
        val typed = CardioDraft(isInterval = false, time = "31")
        entries.update(row(), UnitSystem.METRIC) { it.copy(draft = typed, rpe = 6.0) }
        assertEquals(CardioEntry(), entries.of(row(), UnitSystem.IMPERIAL))

        entries.update(row(), UnitSystem.METRIC) { it.copy(submissionId = 7, blocksBefore = 0) }
        // Storing takes a moment or fails: nothing is lost.
        assertEquals(typed, entries.of(row(), UnitSystem.METRIC).draft)
        // The block can be on screen before its success is reported.
        assertEquals(CardioEntry(), entries.of(row(today = listOf(lastRun)), UnitSystem.METRIC))

        assertFalse(entries.dropLogged(setOf(6)))
        assertTrue(entries.dropLogged(setOf(6, 7)))
        assertEquals(CardioEntry(), entries.of(row(), UnitSystem.METRIC))
    }

    @Test
    fun `a swap drops the entry of its slot`() {
        val entries = CardioEntries()
        entries.update(row(), UnitSystem.METRIC) { it.copy(rpe = 6.0) }
        entries.dropSlot("other")
        assertEquals(6.0, entries.of(row(), UnitSystem.METRIC).rpe!!, 0.0)
        entries.dropSlot(row().key.stableListKey())
        assertEquals(CardioEntry(), entries.of(row(), UnitSystem.METRIC))
    }

    @Test
    fun `a block being stored while the phone is turned leaves nothing behind`() {
        val entries = CardioEntries()
        val id = nextSubmissionId()
        entries.update(row(), UnitSystem.METRIC) { CardioEntry(CardioDraft(isInterval = false, time = "31"), 6.0, id, blocksBefore = 0) }
        val restored = CardioEntries.Saver.restore(with(CardioEntries.Saver) { SaverScope { true }.save(entries) }!!)!!
        assertEquals(entries.of(row(), UnitSystem.METRIC), restored.of(row(), UnitSystem.METRIC))
        assertEquals(CardioEntry(), restored.of(row(today = listOf(lastRun)), UnitSystem.METRIC))
        assertTrue(restored.dropLogged(setOf(id)))
    }

    @Test
    fun `a restored entry keeps its values but not a submission from before a process death`() {
        val entries = CardioEntries()
        val typed = CardioDraft(isInterval = true, rounds = "6", work = "45", rest = "15")
        entries.update(row(), UnitSystem.METRIC) { CardioEntry(typed, 8.5, submissionId = 3, blocksBefore = 0) }
        val saved = with(CardioEntries.Saver) { SaverScope { true }.save(entries) }!!
        assertEquals(CardioEntry(typed, 8.5), CardioEntries.Saver.restore(saved)!!.of(row(), UnitSystem.METRIC))
    }
}
