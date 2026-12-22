package com.thrym.app.presentation.common

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.domain.model.MuscleGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class ExerciseFilterTest {

    @Test
    fun `every saved filter comes back`() {
        val filters = listOf(ExerciseFilter.All, ExerciseFilter.Cardio) + MuscleGroup.entries.map(ExerciseFilter::Muscle)

        filters.forEach { filter ->
            val saved = with(ExerciseFilter.Saver) { SaverScope { true }.save(filter) }!!
            assertEquals(filter, ExerciseFilter.Saver.restore(saved))
        }
    }
}
