package com.thrym.shared.plans.templates

/** Training experience a template is made for, in ascending order. */
enum class PlanTemplateLevel { BEGINNER, INTERMEDIATE, ADVANCED }

enum class PlanTemplateGoal { STRENGTH, HYPERTROPHY }

enum class PlanTemplateEquipment { GYM, HOME }

/** Weight step of an exercise: 2.5 kg / 5 lb, or 5 kg / 10 lb for the big leg and hip lifts. */
enum class PlanTemplateIncrement { SMALL, LARGE }

/** How an exercise progresses; the names are the stored progression schemes. */
enum class PlanTemplateScheme { MANUAL, LINEAR, DOUBLE, TOTAL_REPS }

/**
 * A ready-made program. Pure data with codes only: titles, descriptions and the names of the
 * days ([PlanTemplateWorkout.dayCode]) are texts of the platforms, found by [id] and day code.
 */
data class PlanTemplate(
    val id: String,
    val minLevel: PlanTemplateLevel,
    val maxLevel: PlanTemplateLevel,
    val minDaysPerWeek: Int,
    val maxDaysPerWeek: Int,
    val goals: List<PlanTemplateGoal>,
    val equipment: PlanTemplateEquipment,
    /** In training order. Fewer workouts than days per week means that they rotate. */
    val workouts: List<PlanTemplateWorkout>,
) {
    /** One workout becomes a plain plan, several become a meta-plan with one plan each. */
    val isMetaPlan: Boolean get() = workouts.size > 1

    /** For the filter of the template list: a range counts for every number of days in it. */
    fun suitsDaysPerWeek(days: Int): Boolean = days in minDaysPerWeek..maxDaysPerWeek
}

data class PlanTemplateWorkout(
    /** Unique within its template. */
    val dayCode: String,
    val exercises: List<PlanTemplateExercise>,
)

data class PlanTemplateExercise(
    /** German canonical name of a built-in exercise, see `BuiltInExerciseNameTable`. */
    val exerciseName: String,
    val sets: Int,
    val minReps: Int,
    /** Equal to [minReps] for a fixed number of reps. */
    val maxReps: Int,
    val restSeconds: Int,
    val increment: PlanTemplateIncrement,
    /** Reps of all sets together from which the weight goes up, or null without such a goal. */
    val totalRepsTarget: Int? = null,
    /** Neighbours with the same number are one superset; counted from 1 within a workout. */
    val supersetGroup: Int? = null,
    /** Missed workouts in a row after which the coach suggests less weight, 1..6. */
    val stallThreshold: Int = 3,
    /** No suggestions at all, for sets whose weight follows from another workout. */
    val isManual: Boolean = false,
) {
    val scheme: PlanTemplateScheme
        get() = when {
            isManual -> PlanTemplateScheme.MANUAL
            totalRepsTarget != null -> PlanTemplateScheme.TOTAL_REPS
            minReps == maxReps -> PlanTemplateScheme.LINEAR
            else -> PlanTemplateScheme.DOUBLE
        }
}
