package com.thrym.app.domain.model

data class TrainingPlan(
    val id: Long = 0,
    val name: String,
    val exercises: List<PlanExercise> = emptyList()
)

data class PlanExercise(
    val id: Long = 0,
    val exerciseId: Long,
    val exerciseName: String = "",
    val orderIndex: Int,
    val supersetGroupId: Int? = null,
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    val targetWeightKg: Double = 0.0,
    val progressionConfig: ProgressionConfig = ProgressionConfig.Manual(),
    val setTargets: List<com.thrym.shared.plans.PlannedSet> = emptyList(),
    /**
     * Rest time in seconds after each work set of this exercise. `null` uses the global
     * setting; see [com.thrym.shared.plans.PlanRestTime].
     */
    val restSeconds: Int? = null
)
