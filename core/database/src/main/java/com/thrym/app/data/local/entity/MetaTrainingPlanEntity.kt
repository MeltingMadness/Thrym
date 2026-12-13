package com.thrym.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.thrym.app.domain.model.MetaTrainingPlan

@Entity(tableName = "meta_training_plans")
data class MetaTrainingPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** Position in a program with weeks (Room 18). Only the program itself moves it, no editor. */
    @ColumnInfo(defaultValue = "1") val programCycle: Int = 1,
    @ColumnInfo(defaultValue = "1") val programWeek: Int = 1,
    val programWeekStartedAt: Long? = null,
    val programCycleStartedAt: Long? = null,
    /** Free text of 1 to 40 characters (Room 18), null without a category. */
    val category: String? = null
) {
    fun toDomain(items: List<MetaPlanItemEntity> = emptyList()): MetaTrainingPlan = MetaTrainingPlan(
        id = id,
        name = name,
        items = items.map { it.toDomain() },
        createdAt = createdAt,
        category = category,
        programCycle = programCycle,
        programWeek = programWeek,
        programWeekStartedAt = programWeekStartedAt,
        programCycleStartedAt = programCycleStartedAt
    )

    companion object {
        /** A new row. The program position starts at its defaults, whatever [plan] carries. */
        fun fromDomain(plan: MetaTrainingPlan): MetaTrainingPlanEntity = MetaTrainingPlanEntity(
            id = plan.id,
            name = plan.name,
            createdAt = EpochConverter.toLong(java.time.LocalDateTime.now()),
            category = com.thrym.shared.backup.PlanCategory.normalized(plan.category)
        )
    }
}
