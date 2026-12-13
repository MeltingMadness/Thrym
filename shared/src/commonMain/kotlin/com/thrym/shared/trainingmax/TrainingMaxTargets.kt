package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets

/** One exercise card of a plan, reduced to what the program rules need. */
data class ProgramExercise(
    val planId: Long,
    val exerciseId: Long,
    val progression: BackupProgressionConfig,
    val setTargets: List<PlannedSet>,
)

/** Turns the targets of a plan into those of a started workout, and a started workout into a deload. */
object TrainingMaxTargets {
    private val DELOAD_PERCENT = listOf(40.0, 50.0, 60.0)
    private const val DELOAD_MIN_REPS = 5

    /** Number of weeks in [sets]; 1 if every set belongs to every week. */
    fun weekCount(sets: List<PlannedSet>): Int = sets.maxOfOrNull { it.week ?: 1 } ?: 1

    /** The week an exercise with fewer weeks than its program is in: it starts over. */
    fun ownWeek(programWeek: Int, weekCount: Int): Int = (programWeek - 1).coerceAtLeast(0) % weekCount + 1

    /**
     * The exercises whose training max a start in [programWeek] needs, also those another exercise
     * refers to, in the order of [exercises]. Those without a stored one have to be asked for.
     */
    fun requiredExerciseIds(exercises: List<ProgramExercise>, programWeek: Int): List<Long> =
        exercises.flatMap { exercise ->
            setsOfWeek(exercise.setTargets, programWeek)
                .filter { it.percent != null }
                .map { it.percentOfExerciseId ?: exercise.exerciseId }
        }.distinct()

    /** [requiredExerciseIds] without those that have a training max. */
    fun missingExerciseIds(
        exercises: List<ProgramExercise>,
        programWeek: Int,
        trainingMaxKgByExerciseId: Map<Long, Double>,
    ): List<Long> = requiredExerciseIds(exercises, programWeek)
        .filterNot { PlannedSets.isValidTrainingMaxKg(trainingMaxKgByExerciseId[it]) }

    /**
     * The targets a workout of [programWeek] is started with: only the sets of that week, every
     * percentage with its weight and training max. They stay as they are, whatever happens to the
     * training max or the unit afterwards.
     *
     * [programWeekCount] is [ProgramWeeks.weekCount] of the program, or of the plan alone when it is
     * started without one. With several weeks the sets of an exercise with percentages or
     * weeks carry the week of the program, also if the exercise itself starts over earlier or has no
     * weeks. The suggestion at the end of the cycle counts weeks with it. All other targets are
     * returned unchanged.
     *
     * @throws IllegalArgumentException without a training max, see [missingExerciseIds]
     */
    fun forWorkout(
        exerciseId: Long,
        setTargets: List<PlannedSet>,
        programWeek: Int,
        programWeekCount: Int,
        trainingMaxKgByExerciseId: Map<Long, Double>,
        unit: UnitSystem,
    ): List<PlannedSet> {
        if (setTargets.none { it.percent != null || it.week != null }) return setTargets
        return setsOfWeek(setTargets, programWeek).map { set ->
            val inWeek = set.copy(week = if (programWeekCount > 1) programWeek else set.week)
            val percent = set.percent ?: return@map inWeek
            val sourceId = set.percentOfExerciseId ?: exerciseId
            val trainingMaxKg = requireNotNull(
                trainingMaxKgByExerciseId[sourceId]?.takeIf(PlannedSets::isValidTrainingMaxKg)
            ) { "Exercise $sourceId has no training max" }
            inWeek.copy(
                weightKg = TrainingMaxWeights.setWeightKg(trainingMaxKg, percent, unit),
                trainingMaxKg = trainingMaxKg,
            )
        }
    }

    /**
     * What a started workout shows for an exercise with percentages while a deload is active: the
     * first three of these sets at no more than 40, 50 and 60 %, at least 5 reps, none of them AMRAP.
     * Warm-ups stay. Work sets with a fixed weight are left out, they have no percentage to lower.
     *
     * Only for display, the stored targets stay. Targets without percentages are returned unchanged,
     * for them [com.thrym.shared.deload.DeloadTargetAdjustment] applies.
     */
    fun forDeload(setTargets: List<PlannedSet>, unit: UnitSystem): List<PlannedSet> {
        if (!TrainingPrograms.usesPercent(setTargets)) return setTargets
        var workSets = 0
        return setTargets.mapNotNull { set ->
            if (!set.isWorkSet) return@mapNotNull set
            val percent = set.percent ?: return@mapNotNull null
            val limit = DELOAD_PERCENT.getOrNull(workSets++) ?: return@mapNotNull null
            val lighter = set.copy(reps = maxOf(set.reps, DELOAD_MIN_REPS), amrap = false)
            val trainingMaxKg = set.trainingMaxKg
            if (percent <= limit || trainingMaxKg == null) lighter else lighter.copy(
                percent = limit,
                // The unit may have changed since the start; lighter never means heavier.
                weightKg = minOf(set.weightKg, TrainingMaxWeights.setWeightKg(trainingMaxKg, limit, unit)),
            )
        }
    }

    private fun setsOfWeek(sets: List<PlannedSet>, programWeek: Int): List<PlannedSet> =
        PlannedSets.forWeek(sets, ownWeek(programWeek, weekCount(sets)))
}
