package com.thrym.app.domain.model

/** Persisted code; UI labels come from `labelRes()` in core/designsystem. */
enum class ExerciseCategory {
    LANGHANTEL,
    KURZHANTEL,
    MASCHINE,
    KABEL,
    EIGENGEWICHT,

    /** Bodyweight with support (band, machine); the support is stored as a negative weight. */
    ASSISTIERT,

    /** Endurance; its sets carry [WorkoutSet.cardio] instead of weight and reps. */
    CARDIO;

    val isCardio: Boolean get() = this == CARDIO

    companion object {
        fun safeValueOf(name: String, fallback: ExerciseCategory = LANGHANTEL): ExerciseCategory =
            try {
                valueOf(name)
            } catch (_: IllegalArgumentException) {
                fallback
            }
    }
}
