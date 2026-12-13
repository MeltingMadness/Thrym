package com.thrym.app.presentation.cardio

import java.time.LocalDateTime
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.fakes.TestUiStrings
import com.thrym.app.presentation.common.ExerciseFilter
import com.thrym.app.presentation.trainingmax.PlannedSetsLine
import com.thrym.shared.cardio.CardioDraft
import com.thrym.shared.cardio.CardioField
import com.thrym.shared.cardio.CardioInput
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.cardio.CardioProfile
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wording is the point here, so the languages are pinned. */
class CardioTextTest {
    private val german = TestUiStrings.german
    private val jogging = CardioProfile.forExercise("Joggen")
    private val rowing = CardioProfile.forExercise("Rudergerät")
    private val intervals = CardioBlock(rounds = 8, workSeconds = 60, restSeconds = 60)

    /** Values and units are held together with hard spaces; here they only have to read right. */
    private fun PlannedSetsLine.plain() = text.replace('\u00A0', ' ').replace("\u2060", "")

    private fun target(count: Int, block: CardioBlock?) =
        german.cardioPlanTarget(count, CardioPlan.setTargets(CardioPlanTarget(count, block)), jogging, UnitSystem.METRIC)

    @Test
    fun `targets of a plan`() {
        assertEquals("30 min", target(1, CardioBlock(durationSeconds = 1800)).plain())
        assertEquals("5 km", target(1, CardioBlock(distanceMeters = 5000.0)).plain())
        assertEquals("30 min · 5 km", target(1, CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0)).plain())
        assertEquals("8 × 1:00 / 1:00", target(1, intervals).plain())
        assertEquals("2 × 20 min", target(2, CardioBlock(durationSeconds = 1200)).plain())
        assertEquals("2 × (8 × 1:00 / 1:00)", target(2, intervals).plain())
        assertEquals("2 × (30 min · 5 km)", target(2, CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0)).plain())
        assertEquals("2 Blöcke", target(2, null).plain())
        assertEquals("1 Block", target(1, null).plain())
        val warmUp = CardioBlock(durationSeconds = 600)
        val mixed = listOf(warmUp, intervals, intervals, warmUp).map { PlannedSet(reps = 1, cardio = it) }
        val line = german.cardioPlanTarget(4, mixed, jogging, UnitSystem.METRIC)
        assertEquals("10 min, 2 × (8 × 1:00 / 1:00), 10 min", line.plain())
        assertTrue(line.description, line.description.startsWith("10 Minuten, 2 Blöcke, 8 Runden mit "))
    }

    @Test
    fun `TalkBack hears words instead of colons`() {
        assertEquals("30 Minuten", target(1, CardioBlock(durationSeconds = 1800)).description)
        assertEquals("1 Stunde 30 Minuten", german.spokenCardioTime(5400))
        assertEquals("12 Minuten 30 Sekunden", german.spokenCardioTime(750))
        assertFalse(":" in target(2, intervals).description)
        assertFalse("/" in target(2, intervals).description)
    }

    @Test
    fun `results name the pace in the unit of the exercise and the language`() {
        val run = CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0)
        assertEquals("30:00 · 5 km · 6:00 min/km", german.cardioResult(run, jogging, UnitSystem.METRIC).plain())
        assertTrue(german.cardioResult(CardioBlock(durationSeconds = 480, distanceMeters = 2000.0), rowing, UnitSystem.METRIC).plain().contains("500 m"))
        val miles = TestUiStrings.cardioResult(run, jogging, UnitSystem.IMPERIAL).plain()
        assertTrue(miles, miles.startsWith("30:00 · 3.11 mi"))
        val spoken = german.cardioResult(run, jogging, UnitSystem.METRIC).description
        assertTrue(spoken, spoken.startsWith("30 Minuten, Strecke in Kilometern: 5, "))
        assertFalse("6:00" in spoken)
    }

    @Test
    fun `only a cardio exercise with a target gets one behind its name`() {
        val exercise = Exercise(id = 1, name = "Joggen", primaryMuscleGroup = MuscleGroup.QUADRIZEPS, category = ExerciseCategory.CARDIO)
        val planned = PlanExercise(exerciseId = 1, orderIndex = 0, targetSets = 1, targetReps = 1)
        val withTarget = planned.copy(setTargets = CardioPlan.setTargets(CardioPlanTarget(1, CardioBlock(durationSeconds = 1800))))

        assertEquals("Joggen", german.withCardioTarget("Joggen", planned, exercise, UnitSystem.METRIC).text)
        assertEquals("Joggen (30 min)", german.withCardioTarget("Joggen", withTarget, exercise, UnitSystem.METRIC).plain())
        assertEquals("Joggen, 30 Minuten", german.withCardioTarget("Joggen", withTarget, exercise, UnitSystem.METRIC).description)
    }

    @Test
    fun `an error belongs to one field`() {
        val reading = CardioInput.read(CardioDraft(isInterval = true, rounds = "8", rest = "90"), jogging, com.thrym.shared.model.UnitSystem.METRIC)
        assertEquals(CardioField.WORK, reading.field)
        assertTrue(german.cardioProblem(reading, CardioField.WORK, jogging, UnitSystem.METRIC)!!.isNotBlank())
        assertNull(german.cardioProblem(reading, CardioField.REST, jogging, UnitSystem.METRIC))
    }

    @Test
    fun `cardio exercises stand in their own filter and in no muscle group`() {
        val run = Exercise(id = 1, name = "Joggen", primaryMuscleGroup = MuscleGroup.QUADRIZEPS, category = ExerciseCategory.CARDIO)
        val squat = run.copy(id = 2, name = "Kniebeuge", category = ExerciseCategory.LANGHANTEL)
        val all = listOf(run, squat)

        assertEquals(all, all.filter(ExerciseFilter.All::matches))
        assertEquals(listOf(run), all.filter(ExerciseFilter.Cardio::matches))
        assertEquals(listOf(squat), all.filter(ExerciseFilter.Muscle(MuscleGroup.QUADRIZEPS)::matches))
    }

    private fun logged(name: String, block: CardioBlock?, reps: Int = 0) =
        Exercise(id = 1, name = name, primaryMuscleGroup = MuscleGroup.BEINE, category = if (block == null) ExerciseCategory.LANGHANTEL else ExerciseCategory.CARDIO) to
            listOf(WorkoutSet(id = 1, sessionId = 1, exerciseId = 1, setNumber = 1, reps = reps, weightKg = 50.0, completedAt = LocalDateTime.now(), cardio = block))

    @Test
    fun `sums of a workout`() {
        val run = logged("Joggen", CardioBlock(durationSeconds = 1800, distanceMeters = 5000.0))
        val row = logged("Rudergerät", CardioBlock(durationSeconds = 900, distanceMeters = 2000.0))
        val squat = logged("Kniebeuge", block = null, reps = 5)

        val both = cardioSummary(listOf(run, row), UnitSystem.METRIC)!!
        assertTrue(both.isOnlyCardio)
        assertEquals("Cardio: 45 min · 7 km", german.cardioLine(both).plain())
        assertEquals("Cardio: 45 Minuten, Strecke in Kilometern: 7", german.cardioLine(both).description)
        assertEquals(listOf("Cardio-Zeit", "Strecke"), german.cardioFigures(both).map { it.label })

        // Meters stay meters as long as nothing else is added to them.
        assertEquals("Cardio: 15 min · 2.000 m", german.cardioLine(cardioSummary(listOf(row), UnitSystem.METRIC)!!).plain())
        assertFalse(cardioSummary(listOf(run, squat), UnitSystem.METRIC)!!.isOnlyCardio)
        assertNull(cardioSummary(listOf(squat), UnitSystem.METRIC))
    }
}
