package com.thrym.app.domain.model

data class MetaTrainingPlan(
    val id: Long = 0,
    val name: String,
    val items: List<MetaTrainingPlanItem> = emptyList(),
    /** Epoch millis; set by the repository, ignored when saving. */
    val createdAt: Long = 0
)

data class MetaTrainingPlanItem(
    val id: Long = 0,
    val trainingPlanId: Long,
    val orderIndex: Int
)
