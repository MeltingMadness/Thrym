package com.thrym.app.data.local.entity

import androidx.room.Embedded
import androidx.room.Relation

/**
 * A plan with its exercises, read together so that Room observes both tables. A relation has no
 * order; use [orderedExercises].
 */
data class PlanWithExercises(
    @Embedded val plan: TrainingPlanEntity,
    @Relation(parentColumn = "id", entityColumn = "planId")
    val exercises: List<PlanExerciseEntity>
) {
    fun orderedExercises(): List<PlanExerciseEntity> =
        exercises.sortedWith(compareBy({ it.orderIndex }, { it.id }))
}
