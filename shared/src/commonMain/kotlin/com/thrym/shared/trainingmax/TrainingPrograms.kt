package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.backup.countsForExerciseHistory
import com.thrym.shared.backup.currentTrainingMax
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.ProgressionSchemes
import com.thrym.shared.workout.SessionRecords
import com.thrym.shared.workout.SetLoad
import com.thrym.shared.workout.isStrengthSet
import kotlinx.serialization.Serializable

/**
 * A start or a change of a program that the user first has to do something about. The message is
 * shown on iOS, which translates it by its text (`ilSharedMessage`); Android maps [reason].
 */
class ProgramException(
    val reason: Reason,
    /** [Reason.MISSING_TRAINING_MAX] and [Reason.NO_EXTERNAL_LOAD]: the exercises behind it. */
    val exerciseIds: List<Long> = emptyList(),
) : IllegalArgumentException(reason.message) {
    enum class Reason(val message: String) {
        MISSING_TRAINING_MAX("Für dieses Training fehlt ein Trainingsmaximum."),
        NO_EXTERNAL_LOAD("Prozente vom Trainingsmaximum gehen nicht bei Übungen mit Körpergewicht oder Unterstützung."),
        CHOOSE_PROGRAM("Dieser Plan gehört zu mehreren Programmen. Starte ihn aus dem Meta-Plan."),
        CHOOSE_WEEK("Wähle zuerst die Woche für dieses Training."),
        INVALID_WEEK("Diese Woche gibt es in diesem Programm nicht."),
        INVALID_TRAINING_MAX("Das ist kein gültiges Trainingsmaximum."),
    }
}

/** A program as it stands now. [donePlanIds] are its plans that are done for this week. */
@Serializable
data class ProgramStatus(
    val metaPlanId: Long,
    val cycle: Int,
    val week: Int,
    val weekCount: Int,
    val donePlanIds: List<Long>,
    /** Those of [donePlanIds] that were last skipped and not trained. */
    val skippedPlanIds: List<Long> = emptyList(),
)

/**
 * What a start of [planId] needs, to be asked for before the start. First come the choices: one of
 * [programIds] (ask again with it as the meta plan) or, with [chooseWeek], a week up to [weekCount],
 * for which [week] is the preselection. Then every training max in [missingExerciseIds].
 */
@Serializable
data class WorkoutStartPreparation(
    val planId: Long,
    /** The meta plan the workout will belong to. */
    val metaPlanId: Long?,
    /** Not empty: the plan belongs to several programs. Nothing else is known before the choice. */
    val programIds: List<Long> = emptyList(),
    val chooseWeek: Boolean = false,
    /** Null for a plan without weeks outside of a program. */
    val week: Int? = null,
    val weekCount: Int = 1,
    val cycle: Int? = null,
    /** Exercises whose training max the workout is calculated with, also those only referred to. */
    val requiredExerciseIds: List<Long> = emptyList(),
    val missingExerciseIds: List<Long> = emptyList(),
    /** Exercises with percentages that have no external load; they prevent the start. */
    val unsupportedExerciseIds: List<Long> = emptyList(),
) {
    val canStart: Boolean
        get() = programIds.isEmpty() && !chooseWeek && missingExerciseIds.isEmpty() && unsupportedExerciseIds.isEmpty()
}

/** A start that is allowed. [exercises] have the targets to store with the workout. */
class ResolvedWorkoutStart(val metaPlanId: Long?, val exercises: List<BackupPlanExercise>)

/** A suggestion that waits for a decision. The same exercise can have one in several programs. [metaPlanId] is the program of a `TM_CYCLE` suggestion. */
@Serializable
data class OpenTrainingMaxSuggestion(val metaPlanId: Long?, val suggestion: TrainingMaxSuggestion)

/**
 * Connects the rules of this package with the stored data, for the iOS store and for Android.
 *
 * The input is a [BackupPayloadV1]: iOS has the whole state in one. Android only reads the rows a
 * function names and leaves the other lists empty. Nothing is written here.
 *
 * "Plan data" below means `planExercises`, `metaTrainingPlans` and `metaPlanItems`.
 */
object TrainingPrograms {
    /**
     * Whether any plan has weeks or percentages, or a meta plan still has a program position.
     * Needs the plan data.
     */
    fun hasPrograms(data: BackupPayloadV1): Boolean =
        data.planExercises.any { it.progression.scheme == ProgressionSchemes.TM_CYCLE || usesWeeksOrPercent(it.setTargets) } ||
            data.metaTrainingPlans.any { it.programPosition != ProgramPosition() }

    /** Whether the weight or the choice of sets comes from a program and not from the plan itself. */
    fun usesWeeksOrPercent(setTargets: List<PlannedSet>): Boolean =
        setTargets.any { it.percent != null || it.week != null }

    /** Whether the work sets go by percentage: no coach, no "target reached", no trend, own deload. */
    fun usesPercent(setTargets: List<PlannedSet>): Boolean = setTargets.any { it.isWorkSet && it.percent != null }

    /**
     * The exercises of [sessionIds] that were done by percentage. Their estimated one-rep max falls
     * over a wave although everything goes to plan, so they are no sign of fatigue.
     * Needs `workoutPlanTargets`.
     */
    fun percentExerciseIds(data: BackupPayloadV1, sessionIds: Set<Long>): Set<Long> = data.workoutPlanTargets
        .filter { it.sessionId in sessionIds && usesPercent(it.setTargets) }
        .mapTo(mutableSetOf()) { it.exerciseId }

    /**
     * The meta plans whose position changes with everything that happened so far, see
     * [ProgramWeeks.advance]. Needs the plan data, `workoutSessions` and `metaPlanSkips`.
     */
    fun advancedMetaPlans(data: BackupPayloadV1, now: Long): List<BackupMetaTrainingPlan> =
        data.metaTrainingPlans.mapNotNull { metaPlan ->
            val planIds = data.planIdsOf(metaPlan.id)
            val position = ProgramWeeks.advance(
                position = metaPlan.programPosition,
                planIds = planIds,
                exercises = data.programExercises(planIds),
                events = data.eventsOf(metaPlan.id),
                now = now,
            )
            if (position == metaPlan.programPosition) null else metaPlan.withProgramPosition(position)
        }

    /** [data] with [advancedMetaPlans]. */
    fun withAdvancedWeeks(data: BackupPayloadV1, now: Long): BackupPayloadV1 {
        val changed = advancedMetaPlans(data, now).associateBy { it.id }
        if (changed.isEmpty()) return data
        return data.copy(metaTrainingPlans = data.metaTrainingPlans.map { changed[it.id] ?: it })
    }

    /** All programs in the order of the meta plans. Needs the same as [advancedMetaPlans]. */
    fun statuses(data: BackupPayloadV1): List<ProgramStatus> = data.metaTrainingPlans.mapNotNull { metaPlan ->
        val planIds = data.planIdsOf(metaPlan.id)
        val exercises = data.programExercises(planIds)
        if (!ProgramWeeks.isProgram(exercises)) return@mapNotNull null
        val weekCount = ProgramWeeks.weekCount(exercises)
        val events = data.eventsOf(metaPlan.id)
        val done = ProgramWeeks.donePlanIds(metaPlan.programPosition, events)
        val skipped = ProgramWeeks.skippedPlanIds(metaPlan.programPosition, events)
        ProgramStatus(
            metaPlanId = metaPlan.id,
            cycle = metaPlan.programCycle,
            week = ProgramWeeks.currentWeek(metaPlan.programPosition, weekCount),
            weekCount = weekCount,
            donePlanIds = planIds.filter { it in done },
            skippedPlanIds = planIds.filter { it in skipped },
        )
    }

    /**
     * The program [metaPlanId] in the week the user chose. Needs the same as [advancedMetaPlans].
     *
     * @throws ProgramException if there is no such week
     */
    fun inWeek(data: BackupPayloadV1, metaPlanId: Long, week: Int, now: Long): BackupMetaTrainingPlan {
        val metaPlan = data.metaTrainingPlans.firstOrNull { it.id == metaPlanId }
        val exercises = data.programExercises(data.planIdsOf(metaPlanId))
        val weekCount = ProgramWeeks.weekCount(exercises)
        if (metaPlan == null || !ProgramWeeks.isProgram(exercises) || week !in 1..weekCount) {
            throw ProgramException(ProgramException.Reason.INVALID_WEEK)
        }
        return metaPlan.withProgramPosition(
            ProgramWeeks.changeWeek(metaPlan.programPosition, week, weekCount, data.eventsOf(metaPlanId), now),
        )
    }

    /**
     * What a start of [planId] needs. [metaPlanId] is the meta plan it is started from, [week] the
     * choice of the user for a plan with weeks outside of a program; in a program its own week counts.
     *
     * Needs the same as [advancedMetaPlans], `exercises`, `trainingMaxes` and, for the preselected
     * week, the `workoutPlanTargets` of the plan with weeks.
     */
    fun prepareStart(
        data: BackupPayloadV1,
        planId: Long,
        metaPlanId: Long?,
        week: Int?,
        now: Long,
    ): WorkoutStartPreparation {
        val current = withAdvancedWeeks(data, now)
        val exercises = current.programExercises(listOf(planId))
        val programs = statuses(current).associateBy { it.metaPlanId }
        val planWeekCount = ProgramWeeks.weekCount(exercises)
        val start = when {
            metaPlanId in programs -> ProgramStart.InProgram(requireNotNull(metaPlanId))
            else -> ProgramWeeks.startOf(
                // An ordinary meta plan was named: its workouts stay there.
                programIds = if (metaPlanId != null) emptyList() else {
                    programs.keys.filter { planId in current.planIdsOf(it) }
                },
                planWeekCount = planWeekCount,
                lastWeek = current.lastWeekOf(planId),
            )
        }
        return when (start) {
            is ProgramStart.ChooseProgram -> WorkoutStartPreparation(planId, metaPlanId = null, programIds = start.metaPlanIds)
            is ProgramStart.InProgram -> {
                val program = programs.getValue(start.metaPlanId)
                current.preparation(planId, start.metaPlanId, exercises, program.week, program.weekCount, program.cycle)
            }
            is ProgramStart.ChooseWeek -> {
                if (week != null && week !in 1..planWeekCount) throw ProgramException(ProgramException.Reason.INVALID_WEEK)
                current.preparation(planId, metaPlanId, exercises, week ?: start.preselected, planWeekCount)
                    .copy(chooseWeek = week == null)
            }
            ProgramStart.Plain -> current.preparation(planId, metaPlanId, exercises, week = null, weekCount = 1)
        }
    }

    /**
     * The targets a workout of [planId] is stored with, see [TrainingMaxTargets.forWorkout], and the
     * meta plan it belongs to. Exercises without weeks and percentages are returned unchanged.
     * Parameters and needed data as in [prepareStart].
     *
     * @throws ProgramException if a choice, an external load or a training max is missing
     */
    fun resolveStart(
        data: BackupPayloadV1,
        planId: Long,
        metaPlanId: Long?,
        week: Int?,
        unit: UnitSystem,
        now: Long,
    ): ResolvedWorkoutStart {
        val start = prepareStart(data, planId, metaPlanId, week, now)
        when {
            start.programIds.isNotEmpty() -> throw ProgramException(ProgramException.Reason.CHOOSE_PROGRAM)
            start.chooseWeek -> throw ProgramException(ProgramException.Reason.CHOOSE_WEEK)
            start.unsupportedExerciseIds.isNotEmpty() ->
                throw ProgramException(ProgramException.Reason.NO_EXTERNAL_LOAD, start.unsupportedExerciseIds)
            start.missingExerciseIds.isNotEmpty() ->
                throw ProgramException(ProgramException.Reason.MISSING_TRAINING_MAX, start.missingExerciseIds)
        }
        val trainingMaxes = data.currentTrainingMaxes(start.requiredExerciseIds)
        val exercises = data.planExercises.filter { it.planId == planId }.sortedBy { it.orderIndex }.map { exercise ->
            if (!usesWeeksOrPercent(exercise.setTargets)) return@map exercise
            val targets = TrainingMaxTargets.forWorkout(
                exerciseId = exercise.exerciseId,
                setTargets = exercise.setTargets,
                programWeek = start.week ?: 1,
                programWeekCount = start.weekCount,
                trainingMaxKgByExerciseId = trainingMaxes,
                unit = unit,
            )
            val first = targets.first { it.isWorkSet }
            exercise.copy(
                setTargets = targets,
                targetSets = PlannedSets.workoutSetCount(targets),
                targetReps = first.reps,
                targetWeightKg = first.weightKg,
            )
        }
        return ResolvedWorkoutStart(start.metaPlanId, exercises)
    }

    /**
     * Every suggestion nobody has decided yet, those of the programs first. Needs the plan data,
     * `trainingMaxes`, `workoutSessions`, `metaPlanSkips` and, of the schemes `TM_CYCLE` and `TM_AMRAP`, the
     * `workoutPlanTargets` with their `workoutSets`. Replaced cards are left out; their week counts as
     * trained, not as missed.
     */
    fun openSuggestions(data: BackupPayloadV1, unit: UnitSystem): List<OpenTrainingMaxSuggestion> {
        if (data.trainingMaxes.isEmpty()) return emptyList()
        val cards = data.cards()
        val afterCycle = data.metaTrainingPlans.flatMap { metaPlan ->
            val planIds = data.planIdsOf(metaPlan.id)
            TrainingMaxSuggestions.afterCycle(
                metaPlanId = metaPlan.id,
                position = metaPlan.programPosition,
                planIds = planIds,
                exercises = data.programExercises(planIds),
                events = data.eventsOf(metaPlan.id),
                trainingMaxes = data.trainingMaxes,
                cards = cards,
                unit = unit,
            ).map { OpenTrainingMaxSuggestion(metaPlan.id, it) }
        }
        val afterWorkout = cards
            .filter { it.progression.scheme == ProgressionSchemes.TM_AMRAP }
            .map { it.exerciseId }
            .distinct()
            .mapNotNull { TrainingMaxSuggestions.afterWorkout(it, data.trainingMaxes, cards, unit) }
            .map { OpenTrainingMaxSuggestion(metaPlanId = null, it) }
        return afterCycle + afterWorkout
    }

    /**
     * The new training max per exercise that "Steigerungen automatisch übernehmen" takes over. If
     * several programs have a suggestion for the same exercise, one entry closes them all. So all of
     * them have to be increases, and the smallest one counts.
     */
    fun automaticIncreases(data: BackupPayloadV1, unit: UnitSystem): Map<Long, Double> = openSuggestions(data, unit)
        .groupBy({ it.suggestion.exerciseId }, { it.suggestion })
        .filterValues { suggestions -> suggestions.all { it.isSafeIncrease } }
        .mapValues { (_, suggestions) -> suggestions.minOf { it.suggestedKg } }

    /**
     * The entry for a value the user entered or decided on, also for "unchanged". It closes every open
     * suggestion of the exercise. The id is 0. Needs the same as [openSuggestions].
     *
     * @throws ProgramException if [valueKg] is out of range
     */
    fun trainingMaxEntry(data: BackupPayloadV1, exerciseId: Long, valueKg: Double, now: Long): BackupTrainingMax {
        if (!PlannedSets.isValidTrainingMaxKg(valueKg)) throw ProgramException(ProgramException.Reason.INVALID_TRAINING_MAX)
        val notBefore = openSuggestions(data, UnitSystem.METRIC) // The unit only changes the values.
            .filter { it.suggestion.exerciseId == exerciseId }
            .maxOfOrNull { it.suggestion.decisionNotBefore }
        return BackupTrainingMax(
            id = 0L,
            exerciseId = exerciseId,
            valueKg = valueKg,
            recordedAt = TrainingMaxWeights.entryTime(now, data.trainingMaxes.currentTrainingMax(exerciseId), notBefore),
        )
    }

    /**
     * The first training max to offer for [exerciseId], see [TrainingMaxWeights.firstTrainingMaxKg].
     * Needs the `workoutSessions`, `workoutSets` and `personalRecords` of the exercise.
     */
    fun firstTrainingMaxKg(
        data: BackupPayloadV1,
        exerciseId: Long,
        sharePercent: Double,
        unit: UnitSystem,
        now: Long,
    ): Double? {
        val finished = data.workoutSessions.filter { it.endTime != null }.mapTo(mutableSetOf()) { it.id }
        return TrainingMaxWeights.firstTrainingMaxKg(
            sets = data.workoutSets
                .filter {
                    it.exerciseId == exerciseId && it.sessionId in finished && it.isStrengthSet &&
                        it.countsForExerciseHistory()
                }
                .map { TrainingMaxSourceSet(it.weightKg, it.reps, it.resolvedSetType(), it.completedAt) },
            recordE1rmKg = data.personalRecords
                .filter { it.exerciseId == exerciseId && it.type == SessionRecords.MAX_E1RM }
                .maxOfOrNull { it.value },
            sharePercent = sharePercent,
            now = now,
            unit = unit,
        )
    }

    private fun BackupPayloadV1.preparation(
        planId: Long,
        metaPlanId: Long?,
        exercises: List<ProgramExercise>,
        week: Int?,
        weekCount: Int,
        cycle: Int? = null,
    ): WorkoutStartPreparation {
        val programWeek = week ?: 1
        val required = TrainingMaxTargets.requiredExerciseIds(exercises, programWeek)
        val withoutLoad = this.exercises.filter { SetLoad.isRelativeToBody(it.category) }.mapTo(mutableSetOf()) { it.id }
        return WorkoutStartPreparation(
            planId = planId,
            metaPlanId = metaPlanId,
            week = week,
            weekCount = weekCount,
            cycle = cycle,
            requiredExerciseIds = required,
            missingExerciseIds = TrainingMaxTargets.missingExerciseIds(exercises, programWeek, currentTrainingMaxes(required)),
            unsupportedExerciseIds = exercises
                .filter { exercise -> exercise.setTargets.any { it.percent != null } && exercise.exerciseId in withoutLoad }
                .map { it.exerciseId }
                .distinct(),
        )
    }

    private fun BackupPayloadV1.currentTrainingMaxes(exerciseIds: List<Long>): Map<Long, Double> =
        exerciseIds.mapNotNull { id -> trainingMaxes.currentTrainingMax(id)?.let { id to it.valueKg } }.toMap()

    /** The plans of a meta plan; one that is in it twice appears once. */
    private fun BackupPayloadV1.planIdsOf(metaPlanId: Long): List<Long> = metaPlanItems
        .filter { it.metaPlanId == metaPlanId }
        .sortedBy { it.orderIndex }
        .map { it.trainingPlanId }
        .distinct()

    private fun BackupPayloadV1.programExercises(planIds: List<Long>): List<ProgramExercise> = planExercises
        .filter { it.planId in planIds }
        .sortedWith(compareBy({ planIds.indexOf(it.planId) }, { it.orderIndex }))
        .map { ProgramExercise(it.planId, it.exerciseId, it.progression, it.setTargets) }

    private fun BackupPayloadV1.eventsOf(metaPlanId: Long): List<ProgramEvent> =
        workoutSessions.mapNotNull { session ->
            val planId = session.planId
            if (session.metaPlanId != metaPlanId || planId == null || session.endTime == null || session.isDeload == true) null
            else ProgramEvent(planId, session.startTime, isSkip = false)
        } + metaPlanSkips.filter { it.metaPlanId == metaPlanId }.map { ProgramEvent(it.trainingPlanId, it.skippedAt, isSkip = true) }

    /** The week of the last workout of a plan. As in a program, a deload does not count. */
    private fun BackupPayloadV1.lastWeekOf(planId: Long): Int? {
        val weeks = workoutPlanTargets.filter { it.planId == planId }
            .groupBy { it.sessionId }
            .mapValues { (_, targets) -> targets.firstNotNullOfOrNull { target -> target.setTargets.firstNotNullOfOrNull { it.week } } }
        return workoutSessions
            .filter { it.endTime != null && it.isDeload != true && weeks[it.id] != null }
            .maxWithOrNull(compareBy({ it.startTime }, { it.id }))
            ?.let { weeks[it.id] }
    }

    private fun BackupPayloadV1.cards(): List<TrainingMaxCard> {
        val finished = workoutSessions.filter { it.endTime != null }.associateBy { it.id }
        val targets = workoutPlanTargets.filter {
            ProgressionSchemes.isTrainingMax(it.progression.scheme) && it.sessionId in finished &&
                it.replacementExerciseId == null
        }
        if (targets.isEmpty()) return emptyList()
        val sets = workoutSets.filter { it.planTargetSnapshotId != null && it.isStrengthSet }.groupBy { it.planTargetSnapshotId }
        return targets.map { target ->
            val session = finished.getValue(target.sessionId)
            TrainingMaxCard(
                sessionId = session.id,
                startTime = session.startTime,
                metaPlanId = session.metaPlanId,
                isDeload = session.isDeload == true,
                orderIndex = target.orderIndex,
                exerciseId = target.exerciseId,
                progression = target.progression,
                setTargets = target.setTargets,
                sets = sets[target.id].orEmpty().map {
                    TrainingMaxCardSet(it.id, it.setNumber, it.reps, it.weightKg, it.resolvedSetType(), it.completedAt)
                },
            )
        }
    }
}
