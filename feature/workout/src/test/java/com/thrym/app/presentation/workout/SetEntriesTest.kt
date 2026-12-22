package com.thrym.app.presentation.workout

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.shared.readinessdata.SetIntention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetEntriesTest {
    private val entries = SetEntries()

    private fun restored() = SetEntries.Saver.restore(with(SetEntries.Saver) { SaverScope { true }.save(entries) }!!)!!

    @Test
    fun `an entry keeps its row, unit and effort scale`() {
        entries.of("row", UnitSystem.METRIC).apply {
            weight = "85"
            setIntensity(IntensitySystem.RPE, "8")
        }
        assertEquals("85", entries.of("row", UnitSystem.METRIC).weight)
        assertNull(entries.of("row", UnitSystem.METRIC).reps)
        assertNull(entries.of("other row", UnitSystem.METRIC).weight)
        assertNull(entries.of("row", UnitSystem.IMPERIAL).weight)
        assertEquals("8", entries.of("row", UnitSystem.METRIC).intensity(IntensitySystem.RPE))
        assertNull(entries.of("row", UnitSystem.METRIC).intensity(IntensitySystem.RIR))
    }

    @Test
    fun `entries go only once their set is stored`() {
        entries.of("first", UnitSystem.METRIC).apply { weight = "85"; submissionId = 7 }
        entries.of("second", UnitSystem.METRIC).weight = "90"
        entries.open("first")
        entries.dropLogged(setOf(6))
        assertEquals("85", entries.of("first", UnitSystem.METRIC).weight)
        assertTrue(entries.isOpen("first"))
        entries.dropLogged(setOf(6, 7))
        assertNull(entries.of("first", UnitSystem.METRIC).weight)
        assertFalse(entries.isOpen("first"))
        assertEquals("90", entries.of("second", UnitSystem.METRIC).weight)
    }

    @Test
    fun `closing a form drops what was entered there`() {
        entries.open("set-1")
        entries.of("set-1", UnitSystem.METRIC).reps = "5"
        entries.close("set-1")
        assertFalse(entries.isOpen("set-1"))
        assertNull(entries.of("set-1", UnitSystem.METRIC).reps)
    }

    @Test
    fun `a set that could not be stored can be sent again and still goes once it is stored`() {
        val failed = entries.of("first", UnitSystem.METRIC).apply { weight = "85"; submissionId = 7 }
        val untouched = entries.of("second", UnitSystem.METRIC).apply { weight = "90" }
        entries.submissionFailed()
        assertTrue(failed.submissionFailed)
        assertFalse(untouched.submissionFailed)
        // The retry of the message stores it under the same number.
        entries.dropLogged(setOf(7))
        assertNull(failed.weight)
        assertFalse(failed.submissionFailed)
    }

    @Test
    fun `a swap drops everything entered at its slot and nothing else`() {
        entries.of("planned-1-5-slot-1-NORMAL", UnitSystem.METRIC).weight = "91"
        entries.open("planned-1-5-extra")
        entries.of("planned-10-5-slot-1-NORMAL", UnitSystem.METRIC).weight = "92"
        entries.open("planned-10-5-extra")
        entries.dropSlot("planned-1")
        assertNull(entries.of("planned-1-5-slot-1-NORMAL", UnitSystem.METRIC).weight)
        assertFalse(entries.isOpen("planned-1-5-extra"))
        assertEquals("92", entries.of("planned-10-5-slot-1-NORMAL", UnitSystem.METRIC).weight)
        assertTrue(entries.isOpen("planned-10-5-extra"))
    }

    @Test
    fun `entries and open forms survive saving, untouched fields stay untouched`() {
        entries.of("all", UnitSystem.IMPERIAL).apply {
            weight = "85"
            reps = "8"
            loadParts = LoadPartsInput("20", "", "10")
            setType = SetType.WARMUP
            intention = SetIntention.PLANNED_FAILURE
            setIntensity(IntensitySystem.RIR, "2")
            submissionId = 3
        }
        // A field emptied by hand is not the same as one never touched.
        entries.of("emptied", UnitSystem.METRIC).weight = ""
        entries.of("untouched", UnitSystem.METRIC)
        entries.open("set-4")

        val restored = restored()
        restored.of("all", UnitSystem.IMPERIAL).run {
            assertEquals("85", weight)
            assertEquals("8", reps)
            assertEquals(LoadPartsInput("20", "", "10"), loadParts)
            assertEquals(SetType.WARMUP, setType)
            assertEquals(SetIntention.PLANNED_FAILURE, intention)
            assertEquals("2", intensity(IntensitySystem.RIR))
            assertNull("a number from before a process death", submissionId)
        }
        assertEquals("", restored.of("emptied", UnitSystem.METRIC).weight)
        assertNull(restored.of("emptied", UnitSystem.METRIC).reps)
        assertNull(restored.of("untouched", UnitSystem.METRIC).weight)
        assertTrue(restored.isOpen("set-4"))
        assertFalse(restored.isOpen("all"))
    }

    @Test
    fun `a set being stored while the phone is turned still closes its form`() {
        val id = nextSubmissionId()
        // Logged as prefilled: nothing was typed.
        entries.of("extra", UnitSystem.METRIC).submissionId = id
        entries.open("extra")
        val restored = restored()
        assertTrue(restored.isOpen("extra"))
        restored.dropLogged(setOf(id))
        assertFalse(restored.isOpen("extra"))
    }

    @Test
    fun `a correction stored while its row is off screen or the phone is turned closes`() {
        val entry = entries.of("set-1", UnitSystem.METRIC)
        entries.open("set-1")
        // Open, not sent yet: an earlier correction of the set does not close it.
        assertFalse(isCorrectionStored(entry.correctionsBefore, stored = 1))
        entry.submissionId = nextSubmissionId()
        entry.correctionsBefore = 1
        val restored = restored().of("set-1", UnitSystem.METRIC)
        assertFalse(isCorrectionStored(restored.correctionsBefore, stored = 1))
        assertTrue(isCorrectionStored(restored.correctionsBefore, stored = 2))
        entries.close("set-1")
        assertNull(entry.correctionsBefore)
    }

    @Test
    fun `an empty store survives saving`() {
        assertFalse(restored().isOpen("row"))
    }

    @Test
    fun `another exercise in the same slot has its own entries`() {
        fun row(exerciseId: Long) = ExerciseWithSets(
            key = WorkoutExerciseKey.Planned(1),
            exercise = Exercise(id = exerciseId, name = "Übung $exerciseId", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE),
            sets = emptyList()
        )
        assertEquals(row(5).entryKey, row(5).entryKey)
        assertNotEquals(row(5).entryKey, row(6).entryKey)
    }
}
