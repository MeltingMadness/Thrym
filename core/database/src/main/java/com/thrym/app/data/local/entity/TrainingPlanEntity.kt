package com.thrym.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.thrym.app.domain.model.TrainingPlan

@Entity(tableName = "training_plans")
data class TrainingPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long, // epoch millis
    /** Free text of 1 to 40 characters (Room 18), null without a category. */
    val category: String? = null
) {
    fun toDomain(exercises: List<PlanExerciseEntity> = emptyList()): TrainingPlan = TrainingPlan(
        id = id,
        name = name,
        exercises = exercises.map { it.toDomain() },
        category = category
    )

    companion object {
        fun fromDomain(plan: TrainingPlan): TrainingPlanEntity = TrainingPlanEntity(
            id = plan.id,
            name = plan.name,
            createdAt = EpochConverter.toLong(java.time.LocalDateTime.now()),
            category = com.thrym.shared.backup.PlanCategory.normalized(plan.category)
        )
    }
}
