package com.thrym.shared.plans.templates

/** Training experience a template is made for, in ascending order. */
enum class PlanTemplateLevel { BEGINNER, INTERMEDIATE, ADVANCED }

enum class PlanTemplateGoal { STRENGTH, HYPERTROPHY }

enum class PlanTemplateEquipment { GYM, HOME }

/** Weight step of an exercise: 2.5 kg / 5 lb, or 5 kg / 10 lb for the big leg and hip lifts. */
enum class PlanTemplateIncrement { SMALL, LARGE }

/** How an exercise progresses; the names are the stored progression schemes. */
enum class PlanTemplateScheme { MANUAL, LINEAR, DOUBLE, TOTAL_REPS, TM_CYCLE, TM_AMRAP }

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

    /** Weights in percent of a training max: the first start asks for those that are not set yet. */
    val usesTrainingMax: Boolean get() = workouts.any { workout -> workout.exercises.any { it.setTargets.isNotEmpty() } }

    /** For the filter of the template list: a range counts for every number of days in it. */
    fun suitsDaysPerWeek(days: Int): Boolean = days in minDaysPerWeek..maxDaysPerWeek
}

data class PlanTemplateWorkout(
    /** Unique within its template. */
    val dayCode: String,
    val exercises: List<PlanTemplateExercise>,
)

/** A work set in percent of a training max. */
data class PlanTemplateSet(
    /** The minimum if [amrap]. */
    val reps: Int,
    val percent: Double,
    /** As many reps as possible. */
    val amrap: Boolean = false,
    /** Program week from 1, or null for every week. */
    val week: Int? = null,
)

/** [count] equal sets in a row. */
data class PlanTemplateSetGroup(val count: Int, val set: PlanTemplateSet)

/** The sets of one week, summed up for the preview. [number] is null if every week is the same. */
data class PlanTemplateWeek(val number: Int?, val groups: List<PlanTemplateSetGroup>)

data class PlanTemplateExercise(
    /** German canonical name of a built-in exercise, see `BuiltInExerciseNameTable`. */
    val exerciseName: String,
    /** With [setTargets] the sets of the first week, and [minReps] those of its first set. */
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
    /** Single sets in percent of a training max instead of equal ones; show them by [weeks]. */
    val setTargets: List<PlanTemplateSet> = emptyList(),
    /** Canonical name of the exercise whose training max [setTargets] refer to; null is the own one. */
    val trainingMaxOf: String? = null,
    /** When the own training max goes up: [PlanTemplateScheme.TM_CYCLE], [PlanTemplateScheme.TM_AMRAP] or null. */
    val trainingMaxScheme: PlanTemplateScheme? = null,
) {
    val scheme: PlanTemplateScheme
        get() = when {
            isManual -> PlanTemplateScheme.MANUAL
            trainingMaxScheme != null -> trainingMaxScheme
            totalRepsTarget != null -> PlanTemplateScheme.TOTAL_REPS
            minReps == maxReps -> PlanTemplateScheme.LINEAR
            else -> PlanTemplateScheme.DOUBLE
        }

    /** [setTargets] by week, equal neighbours together; empty for an exercise without them. */
    val weeks: List<PlanTemplateWeek>
        get() {
            if (setTargets.isEmpty()) return emptyList()
            val numbers = setTargets.mapNotNull { it.week }.distinct().sorted()
            return numbers.ifEmpty { listOf(null) }.map { number ->
                PlanTemplateWeek(number, setTargets.filter { it.week == null || it.week == number }.grouped())
            }
        }

    private fun List<PlanTemplateSet>.grouped(): List<PlanTemplateSetGroup> =
        fold(emptyList()) { groups, set ->
            val last = groups.lastOrNull()
            if (last?.set == set) groups.dropLast(1) + last.copy(count = last.count + 1)
            else groups + PlanTemplateSetGroup(1, set)
        }
}
