package com.thrym.app.domain.model

data class Exercise(
    val id: Long = 0,
    val name: String,
    val primaryMuscleGroup: MuscleGroup,
    val secondaryMuscleGroups: List<MuscleGroup> = emptyList(),
    val category: ExerciseCategory,
    val isCustom: Boolean = false,
    val notes: String = "",
    val isArchived: Boolean = false,
    /**
     * The set input asks for three weights (top, mid, bottom) instead of one, for
     * plate-loaded machines with several lever arms. A setting, not part of the exercise's
     * identity: it can be switched for built-in exercises too.
     */
    val loadDistribution: Boolean = false
)
