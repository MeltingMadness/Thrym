package com.thrym.app.presentation.workout

import androidx.compose.runtime.saveable.SaverScope
import com.thrym.app.presentation.common.ExerciseForm
import org.junit.Assert.assertEquals
import org.junit.Test

class ExerciseCreateStateTest {

    @Test
    fun `a restored form can be saved again although a save was running`() {
        val state = ExerciseCreateState(form = ExerciseForm(name = "Pallof Press"), isSaving = true)

        assertEquals(state.copy(isSaving = false), restored(state))
    }

    @Test
    fun `the message of a failed save comes back`() {
        val state = ExerciseCreateState(form = ExerciseForm(name = "Pallof Press"), errorMessage = "Name vergeben")

        assertEquals(state, restored(state))
    }

    private fun restored(state: ExerciseCreateState): ExerciseCreateState? =
        ExerciseCreateState.Saver.restore(with(ExerciseCreateState.Saver) { SaverScope { true }.save(state) }!!)
}
