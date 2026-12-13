package com.thrym.app.domain.model

data class MetaTrainingPlan(
    val id: Long = 0,
    val name: String,
    val items: List<MetaTrainingPlanItem> = emptyList(),
    /** Epoch millis; set by the repository, ignored when saving. */
    val createdAt: Long = 0,
    /** Free text of 1 to 40 characters, null without a category. */
    val category: String? = null,
    /**
     * Position in a program with weeks. Saving ignores these four: they always come from the
     * database, so an editor opened before the last workout cannot turn the week back.
     */
    val programCycle: Int = 1,
    val programWeek: Int = 1,
    val programWeekStartedAt: Long? = null,
    val programCycleStartedAt: Long? = null
)

data class MetaTrainingPlanItem(
    val id: Long = 0,
    val trainingPlanId: Long,
    val orderIndex: Int
)
