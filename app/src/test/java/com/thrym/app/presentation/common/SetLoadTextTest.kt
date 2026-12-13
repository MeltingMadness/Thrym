package com.thrym.app.presentation.common

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.fakes.TestUiStrings
import com.thrym.core.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bodyweight exercises store the added load as the set weight. */
class SetLoadTextTest {

    private fun exercise(category: ExerciseCategory) =
        Exercise(name = "Klimmzug", primaryMuscleGroup = MuscleGroup.RUECKEN, category = category)

    @Test
    fun `only bodyweight and assisted exercises count from the body weight`() {
        val relative = setOf(ExerciseCategory.EIGENGEWICHT, ExerciseCategory.ASSISTIERT)
        ExerciseCategory.entries.forEach { category ->
            assertEquals(category.name, category in relative, exercise(category).tracksAddedLoad)
        }
    }

    @Test
    fun `zero kilograms reads as bodyweight`() {
        val bodyweight = TestUiStrings.get(R.string.weight_bodyweight)
        assertEquals(bodyweight, TestUiStrings.setLoadText(0.0, UnitSystem.METRIC, addedLoad = true))
        assertEquals(bodyweight, TestUiStrings.setLoadText(0.0, UnitSystem.METRIC, addedLoad = false))
    }

    @Test
    fun `added load reads as bodyweight plus load in both languages`() {
        assertEquals("Bodyweight + 10 kg", TestUiStrings.setLoadText(10.0, UnitSystem.METRIC, addedLoad = true))
        assertEquals("Bodyweight + 22 lb", TestUiStrings.setLoadText(10.0, UnitSystem.IMPERIAL, addedLoad = true))
        assertEquals("Körpergewicht + 12,5 kg", TestUiStrings.german.setLoadText(12.5, UnitSystem.METRIC, addedLoad = true))
        assertEquals("Körpergewicht", TestUiStrings.german.setLoadText(0.0, UnitSystem.METRIC, addedLoad = true))
    }

    @Test
    fun `other exercises keep the plain weight`() {
        assertEquals("82.5 kg", TestUiStrings.setLoadText(82.5, UnitSystem.METRIC, addedLoad = false))
        assertEquals("82,5 kg", TestUiStrings.german.setLoadText(82.5, UnitSystem.METRIC, addedLoad = false))
    }

    @Test
    fun `added load field labels exist in both languages`() {
        assertEquals("Added (kg)", TestUiStrings.get(R.string.weight_added_load_field_label, "kg"))
        assertEquals("Zusatz (kg)", TestUiStrings.german.get(R.string.weight_added_load_field_label, "kg"))
        assertEquals("Zusatzgewicht", TestUiStrings.german.get(R.string.weight_added_load))
    }

    @Test
    fun `assistance reads as bodyweight minus the support`() {
        listOf(true, false).forEach { addedLoad ->
            assertEquals("Bodyweight \u2212\u00A020 kg", TestUiStrings.setLoadText(-20.0, UnitSystem.METRIC, addedLoad))
            assertEquals("Bodyweight \u2212\u00A044.1 lb", TestUiStrings.setLoadText(-20.0, UnitSystem.IMPERIAL, addedLoad))
            assertEquals("Körpergewicht \u2212\u00A012,5 kg", TestUiStrings.german.setLoadText(-12.5, UnitSystem.METRIC, addedLoad))
        }
    }

    @Test
    fun `a load without its exercise keeps zero as a number and names assistance`() {
        assertEquals("0 kg", TestUiStrings.plainLoadText(0.0, UnitSystem.METRIC))
        assertEquals("82.5 kg", TestUiStrings.plainLoadText(82.5, UnitSystem.METRIC))
        assertEquals("Bodyweight \u2212\u00A020 kg", TestUiStrings.plainLoadText(-20.0, UnitSystem.METRIC))
    }
}
