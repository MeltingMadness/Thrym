package com.thrym.app.data.repository

import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.ProgressionConfigColumns
import com.thrym.app.data.local.entity.ProgressionTargetColumns
import com.thrym.app.data.local.entity.WorkoutPlanTargetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlanBackupMappersTest {

    @Test
    fun `alternatives of a plan exercise survive both mapping directions in order`() {
        val withAlternatives = PlanExerciseEntity(
            id = 15L,
            planId = 5L,
            exerciseId = 1L,
            orderIndex = 0,
            alternativeExerciseIdsJson = "[3,2]"
        )
        assertEquals(listOf(3L, 2L), withAlternatives.toBackup().alternativeExerciseIds)
        assertEquals("[3,2]", withAlternatives.toBackup().toEntity().alternativeExerciseIdsJson)

        val without = withAlternatives.copy(alternativeExerciseIdsJson = "[]")
        assertEquals(emptyList<Long>(), without.toBackup().alternativeExerciseIds)
        assertEquals("[]", without.toBackup().toEntity().alternativeExerciseIdsJson)
    }

    @Test
    fun `snapshot export carries replacement and frozen alternatives`() {
        // TrainingMaxRepositoryImpl reads the snapshots through this mapper as well.
        val snapshot = WorkoutPlanTargetEntity(
            id = 30L,
            sessionId = 10L,
            planId = 5L,
            exerciseId = 1L,
            orderIndex = 0,
            supersetGroupId = null,
            target = ProgressionTargetColumns(3, 8, 80.0),
            progression = ProgressionConfigColumns()
        )
        val swapped = snapshot.copy(
            replacementExerciseId = 2L,
            replacementCountsForHistory = false,
            alternativeExerciseIdsJson = "[2,4]"
        ).toBackup()
        assertEquals(2L, swapped.replacementExerciseId)
        assertEquals(false, swapped.replacementCountsForHistory)
        assertEquals(listOf(2L, 4L), swapped.alternativeExerciseIds)

        val plain = snapshot.toBackup()
        assertNull(plain.replacementExerciseId)
        assertNull(plain.replacementCountsForHistory)
        assertEquals(emptyList<Long>(), plain.alternativeExerciseIds)
    }
}
