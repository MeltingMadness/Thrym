package com.thrym.app.data.local.entity

import com.thrym.app.domain.model.PlanExercise
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanExerciseEntityTest {

    @Test
    fun `alternatives round trip between domain and entity in order`() {
        val exercise = PlanExercise(exerciseId = 1L, orderIndex = 0, alternativeExerciseIds = listOf(3L, 2L))
        val entity = PlanExerciseEntity.fromDomain(5L, exercise)
        assertEquals("[3,2]", entity.alternativeExerciseIdsJson)
        assertEquals(listOf(3L, 2L), entity.toDomain().alternativeExerciseIds)
    }

    @Test
    fun `entity without alternatives maps to an empty list`() {
        val entity = PlanExerciseEntity(planId = 5L, exerciseId = 1L, orderIndex = 0)
        assertEquals("[]", entity.alternativeExerciseIdsJson)
        assertEquals(emptyList<Long>(), entity.toDomain().alternativeExerciseIds)
    }
}
