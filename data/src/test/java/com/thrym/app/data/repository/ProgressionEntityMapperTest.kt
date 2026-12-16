package com.thrym.app.data.repository

import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressionEntityMapperTest {

    private val snapshot = WorkoutPlanTargetEntity(
        id = 30L,
        sessionId = 10L,
        planId = 5L,
        exerciseId = 1L,
        orderIndex = 0,
        supersetGroupId = null,
        target = ProgressionTargetColumns(3, 8, 80.0),
        progression = ProgressionConfigColumns()
    )

    @Test
    fun `swap fields of a snapshot reach the domain target`() {
        val target = ProgressionEntityMapper().toDomain(
            snapshot.copy(
                replacementExerciseId = 2L,
                replacementCountsForHistory = false,
                alternativeExerciseIdsJson = "[2,4]"
            )
        )
        assertEquals(2L, target.replacementExerciseId)
        assertEquals(false, target.replacementCountsForHistory)
        assertEquals(listOf(2L, 4L), target.alternativeExerciseIds)
    }

    @Test
    fun `snapshot without swap fields maps to neutral values`() {
        val target = ProgressionEntityMapper().toDomain(snapshot)
        assertNull(target.replacementExerciseId)
        assertNull(target.replacementCountsForHistory)
        assertEquals(emptyList<Long>(), target.alternativeExerciseIds)
    }
}
