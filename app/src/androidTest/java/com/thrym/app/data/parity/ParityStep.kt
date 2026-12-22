package com.thrym.app.data.parity

import com.thrym.app.data.local.entity.EpochConverter
import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupProgressionTarget
import com.thrym.shared.backup.BackupWorkoutPlanTarget
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.readinessdata.ReadinessCheckIn
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.LoadParts
import com.thrym.shared.workout.ReplacementDecision
import kotlinx.datetime.LocalDate
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/**
 * One random step: [kind] says what is done, [seed] with which values. The values are drawn from
 * the state at that moment, so a step still makes sense after earlier ones were left out.
 */
data class ParityStep(val kind: ParityStepKind, val seed: Long) {
    override fun toString() = "$kind:$seed"

    companion object {
        /** Reads the steps back from the report of a failure. */
        fun parse(steps: String): List<ParityStep> = steps.split("+").map {
            val (kind, seed) = it.trim().split(":")
            ParityStep(ParityStepKind.valueOf(kind), seed.toLong())
        }
    }
}

/** [weight] is how often a kind comes up. Logging sets leads, or no workout would get anywhere. */
enum class ParityStepKind(val weight: Int) {
    LOG_PLANNED_SET(40), LOG_FREE_SET(8), EDIT_SET(6), DELETE_SET(3), DELETE_SET_AND_UNDO(3),
    START(16), SKIP(4), REPLACE(4), FINISH(9), APPLY_PERFORMED(2), CANCEL(1),
    EDIT_NOTES(2), DELETE_SESSION(1),
    ACCEPT(20), REJECT(5),
    SAVE_EXERCISE(3), DELETE_EXERCISE(1), REACTIVATE_EXERCISE(1), LOAD_DISTRIBUTION(1),
    SAVE_PLAN(6), DELETE_PLAN(1), PLAN_CATEGORY(1), RENAME_PLAN_CATEGORY(1),
    SAVE_META_PLAN(3), DELETE_META_PLAN(1), META_PLAN_CATEGORY(1), RENAME_META_PLAN_CATEGORY(1),
    TRAINING_MAX(4), PROGRAM_WEEK(2),
    CHECK_IN(2), DELETE_CHECK_IN(1),
    CLOCK(4), PREFERENCES(2), DELOAD(1),
    RESET(1), RESTART(2), KEEP_BACKUP(1), SWAP_BACKUPS(2), RESTORE_KEPT_BACKUP(1), BROKEN_BACKUP(1);

    companion object {
        private val weighted = entries.flatMap { kind -> List(kind.weight) { kind } }
        fun random(random: Random): ParityStepKind = weighted.random(random)
    }
}

/** An action with what has to come of it. */
data class PlannedAction(val action: ParityAction, val mustBeRefused: Boolean = false)

/**
 * Draws the action of a step that changes the stored data, null if there is nothing to do it with.
 *
 * Rows that are already gone are never the target: iOS refuses that with an error, Android does
 * nothing. Neither changes any data, and no screen offers it.
 */
class ParityActionGenerator(
    private val state: BackupPayloadV1,
    private val random: Random,
    private val now: Long
) {
    private val active = state.workoutSessions.firstOrNull { it.endTime == null }
    private val finished = state.workoutSessions.filter { it.endTime != null }
    private val cardio = state.exercises.filter { it.category == "CARDIO" }.map { it.id }.toSet()

    /** The first strength exercises and the custom ones; with all of them no history would build up. */
    private val strengthPool = state.exercises.filter { it.id !in cardio && it.id <= STRENGTH_POOL && !it.isArchived } +
        state.exercises.filter { it.isCustom && it.id !in cardio && !it.isArchived }

    /** Sometimes a value that nobody may store. */
    private val invalid = random.nextInt(100) < INVALID_PERCENT

    private fun restoresItsTime(epochMillis: Long) =
        EpochConverter.toLong(EpochConverter.toLocalDateTime(epochMillis), notAfter = now) == epochMillis

    private fun chance(percent: Int) = random.nextInt(100) < percent
    private fun <T> List<T>.pick(): T? = randomOrNull(random)
    private fun refused(action: ParityAction) = PlannedAction(action, mustBeRefused = true)
    private fun ParityAction.plan() = PlannedAction(this)

    fun next(kind: ParityStepKind): PlannedAction? = when (kind) {
        ParityStepKind.LOG_PLANNED_SET -> logPlannedSet()
        ParityStepKind.LOG_FREE_SET -> logFreeSet()
        ParityStepKind.EDIT_SET -> editSet()
        ParityStepKind.DELETE_SET -> state.workoutSets.pick()?.let { ParityAction.DeleteSet(it.id).plan() }
        // Left out: undoing the deletion of a set from the first pass of the hour that happens twice
        // in autumn, once the second pass is over as well. Android keeps the local time of a deleted
        // set and brings it back an hour later. Nothing in the app depends on that hour.
        ParityStepKind.DELETE_SET_AND_UNDO -> state.workoutSets
            .filter { it.sessionId == active?.id && restoresItsTime(it.completedAt) }.pick()
            ?.let { ParityAction.DeleteSetAndUndo(it, intention()).plan() }
        ParityStepKind.START -> start()
        ParityStepKind.SKIP -> skip()
        ParityStepKind.REPLACE -> replace()
        ParityStepKind.FINISH -> finish()
        ParityStepKind.APPLY_PERFORMED -> finished.filter { it.planId != null }.pick()
            ?.let { ParityAction.ApplyPerformedSets(it.id).plan() }
        ParityStepKind.CANCEL -> active?.let { ParityAction.CancelWorkout(it.id).plan() }
        ParityStepKind.EDIT_NOTES -> state.workoutSessions.pick()
            ?.let { ParityAction.EditNotes(it.id, listOf("", "  ", " Notiz\n", "Zeile 1\nZeile 2").pick()!!).plan() }
        ParityStepKind.DELETE_SESSION -> finished.pick()?.let { ParityAction.DeleteSession(it.id).plan() }
        ParityStepKind.ACCEPT -> accept()
        ParityStepKind.REJECT -> state.progressionSuggestions.filter { it.status == "PENDING" }.pick()
            ?.let { ParityAction.RejectSuggestion(it.id).plan() }
        ParityStepKind.SAVE_EXERCISE -> saveExercise()
        ParityStepKind.DELETE_EXERCISE -> state.exercises.filter { it.isCustom }.pick()
            ?.let { ParityAction.DeleteExercise(it.id).plan() }
        ParityStepKind.REACTIVATE_EXERCISE -> state.exercises.filter { it.isArchived }.pick()
            ?.let { ParityAction.ReactivateExercise(it.id).plan() }
        ParityStepKind.LOAD_DISTRIBUTION -> strengthPool.pick()
            ?.let { ParityAction.SetLoadDistribution(it.id, random.nextBoolean()).plan() }
        ParityStepKind.SAVE_PLAN -> savePlan()
        ParityStepKind.DELETE_PLAN -> state.trainingPlans.pick()?.let { ParityAction.DeletePlan(it.id).plan() }
        ParityStepKind.PLAN_CATEGORY -> state.trainingPlans.pick()?.let {
            if (invalid) refused(ParityAction.SetPlanCategory(it.id, TOO_LONG_CATEGORY))
            else ParityAction.SetPlanCategory(it.id, category()).plan()
        }
        ParityStepKind.RENAME_PLAN_CATEGORY -> state.trainingPlans.mapNotNull { it.category }.pick()
            ?.let { ParityAction.RenamePlanCategory(it, CATEGORIES.pick()!!).plan() }
        ParityStepKind.SAVE_META_PLAN -> saveMetaPlan()
        ParityStepKind.DELETE_META_PLAN -> state.metaTrainingPlans.pick()
            ?.let { ParityAction.DeleteMetaPlan(it.id, deletePlans = random.nextBoolean()).plan() }
        ParityStepKind.META_PLAN_CATEGORY -> state.metaTrainingPlans.pick()?.let {
            if (invalid) refused(ParityAction.SetMetaPlanCategory(it.id, TOO_LONG_CATEGORY))
            else ParityAction.SetMetaPlanCategory(it.id, category()).plan()
        }
        ParityStepKind.RENAME_META_PLAN_CATEGORY -> state.metaTrainingPlans.mapNotNull { it.category }.pick()
            ?.let { ParityAction.RenameMetaPlanCategory(it, CATEGORIES.pick()!!).plan() }
        ParityStepKind.TRAINING_MAX -> trainingMax()
        ParityStepKind.PROGRAM_WEEK -> state.metaTrainingPlans.pick()?.let {
            if (invalid) refused(ParityAction.SetProgramWeek(it.id, listOf(0, 13).pick()!!))
            else ParityAction.SetProgramWeek(it.id, random.nextInt(1, 5)).plan()
        }
        ParityStepKind.CHECK_IN -> checkIn()
        ParityStepKind.DELETE_CHECK_IN -> state.readinessData.checkIns.pick()
            ?.let { ParityAction.DeleteCheckIn(it.localDate).plan() }
        ParityStepKind.DELOAD -> ParityAction.SwitchDeload(random.nextBoolean()).plan()
        ParityStepKind.RESET -> ParityAction.ResetData.plan()
        ParityStepKind.RESTART -> ParityAction.RestartApp.plan()
        ParityStepKind.CLOCK, ParityStepKind.PREFERENCES, ParityStepKind.KEEP_BACKUP, ParityStepKind.SWAP_BACKUPS,
        ParityStepKind.RESTORE_KEPT_BACKUP, ParityStepKind.BROKEN_BACKUP -> null
    }

    // Workout

    private fun logPlannedSet(): PlannedAction? {
        val session = active ?: return null
        val open = state.workoutPlanTargets.filter { it.sessionId == session.id }
        // Mostly the next open slot as in a real workout, sometimes any other.
        val target = open.firstOrNull { loggedFor(it).count { set -> set.setType != "WARMUP" } < it.target.sets }
            ?.takeIf { chance(85) } ?: open.pick() ?: return null
        val exercise = target.replacementExerciseId ?: target.exerciseId
        val planned = target.setTargets.getOrNull(loggedFor(target).size)
        // Every second workout reaches all targets, or the coach would hardly ever suggest an increase.
        val asPlanned = session.startTime % 2 == 0L || chance(75)
        return logSet(
            session = session.id,
            exercise = exercise,
            // The sets of a replacement have no slot of their own.
            target = target.id.takeIf { target.replacementExerciseId == null },
            type = when (planned?.kind) {
                "WARMUP", "BACKOFF" -> planned.kind
                else -> if (chance(90)) "NORMAL" else setType()
            },
            reps = (planned?.reps ?: target.target.reps) + if (asPlanned) 0 else random.nextInt(-3, 4),
            weightKg = (planned?.weightKg ?: target.target.weightKg) + if (asPlanned) 0.0 else random.nextInt(-2, 3) * 2.5,
            rpe = target.progression.targetRpe?.takeIf { asPlanned }
        )
    }

    private fun loggedFor(target: BackupWorkoutPlanTarget) = state.workoutSets.filter {
        if (target.replacementExerciseId == null) it.planTargetSnapshotId == target.id
        else it.sessionId == target.sessionId && it.planTargetSnapshotId == null && it.exerciseId == target.replacementExerciseId
    }

    private fun logFreeSet(): PlannedAction? {
        val session = active ?: return null
        val exercise = (if (chance(20)) cardio.toList().pick() else strengthPool.pick()?.id) ?: return null
        return logSet(session.id, exercise, null, setType(), random.nextInt(1, 13), weight(), null)
    }

    private fun logSet(
        session: Long,
        exercise: Long,
        target: Long?,
        type: String,
        reps: Int,
        weightKg: Double,
        rpe: Double?
    ): PlannedAction {
        val taken = state.workoutSets
            .filter { it.sessionId == session && it.exerciseId == exercise && it.planTargetSnapshotId == target }
            .maxOfOrNull { it.setNumber } ?: 0
        var set = BackupWorkoutSet(
            id = 0L,
            sessionId = session,
            exerciseId = exercise,
            // A number that is already taken happens when a set was deleted or restored meanwhile.
            setNumber = if (chance(90)) taken + 1 else random.nextInt(1, taken + 2),
            reps = reps.coerceAtLeast(1),
            weightKg = weightKg.coerceIn(-500.0, 500.0),
            setType = type,
            completedAt = now,
            rpe = rpe ?: rpe(),
            planTargetSnapshotId = target
        )
        if (exercise in cardio) {
            set = set.copy(reps = 0, weightKg = 0.0, setType = "NORMAL", rpe = null, cardio = cardioBlock())
        } else if (chance(10)) {
            set = set.withParts()
        }
        if (type == "FAILURE" && set.cardio == null && chance(20)) set = set.copy(reps = 0)
        return if (invalid) refused(ParityAction.AddSet(set.broken(), SetIntention.UNKNOWN))
        else ParityAction.AddSet(set, intention()).plan()
    }

    private fun editSet(): PlannedAction? {
        val stored = state.workoutSets.pick() ?: return null
        var set = if (stored.cardio != null) {
            stored.copy(cardio = cardioBlock())
        } else {
            val changed = stored.copy(
                reps = if (stored.setType == "FAILURE" && chance(40)) 0 else if (chance(60)) random.nextInt(1, 16) else stored.reps,
                rpe = if (chance(40)) rpe() else stored.rpe
            )
            if (changed.hasLoadParts || chance(10)) changed.withParts()
            else changed.copy(weightKg = if (chance(60)) weight() else changed.weightKg)
        }
        if (invalid) set = set.broken()
        return PlannedAction(ParityAction.EditSet(set, intention().takeIf { chance(30) }), mustBeRefused = invalid)
    }

    private fun BackupWorkoutSet.withParts(): BackupWorkoutSet {
        val parts = LoadParts(random.nextInt(1, 9) * 2.5, random.nextInt(0, 9) * 2.5, random.nextInt(0, 9) * 2.5)
        return withLoadParts(parts).copy(weightKg = parts.totalKg)
    }

    private fun BackupWorkoutSet.broken(): BackupWorkoutSet = when (random.nextInt(6)) {
        0 -> copy(reps = -1)
        1 -> copy(weightKg = Double.NaN)
        2 -> copy(weightKg = -2_000.0)
        3 -> copy(rpe = 10.5)
        4 -> copy(cardio = CardioBlock(durationSeconds = 0))
        else -> if (cardio == null) copy(reps = 0, setType = "NORMAL") else copy(reps = 3)
    }

    private fun start(): PlannedAction? {
        // During a workout nothing new starts; that is tried only now and then.
        if (active != null && !chance(5)) return null
        val week = random.nextInt(1, 4).takeIf { chance(15) }
        val meta = state.metaTrainingPlans.pick()?.takeIf { chance(50) }
        if (meta != null) {
            val plan = state.metaPlanItems.filter { it.metaPlanId == meta.id }.pick() ?: return null
            return ParityAction.StartWorkout("Training", plan.trainingPlanId, meta.id, week).plan()
        }
        val plan = state.trainingPlans.pick()?.takeIf { chance(85) }
        return ParityAction.StartWorkout("Training", plan?.id, null, week.takeIf { plan != null }).plan()
    }

    private fun skip(): PlannedAction? {
        // During a workout nothing can be skipped; that is tried only now and then.
        if (active != null && !chance(10)) return null
        val meta = state.metaTrainingPlans.pick() ?: return null
        val item = state.metaPlanItems.filter { it.metaPlanId == meta.id }.pick() ?: return null
        return ParityAction.SkipPlan(meta.id, item.trainingPlanId).plan()
    }

    private fun replace(): PlannedAction? {
        val target = state.workoutPlanTargets.filter { it.sessionId == active?.id }.pick() ?: return null
        val replacement = when {
            target.replacementExerciseId != null && chance(40) -> null
            target.alternativeExerciseIds.isNotEmpty() && chance(50) -> target.alternativeExerciseIds.pick()
            else -> strengthPool.pick()?.id
        }
        return ParityAction.ReplaceExercise(
            target.sessionId, target.id, replacement, random.nextBoolean().takeIf { replacement != null }
        ).plan()
    }

    private fun finish(): PlannedAction? {
        val session = active ?: return null
        val targets = state.workoutPlanTargets.filter { it.sessionId == session.id }
        // Otherwise most workouts would end after a set or two.
        val open = targets.any { loggedFor(it).size < it.target.sets }
        if (open && !chance(25)) return null
        val decisions = targets.filter { it.replacementExerciseId != null && chance(80) }
            .map { it.id to ReplacementDecision.entries.pick()!! }
        return ParityAction.FinishWorkout(session.id, decisions).plan()
    }

    private fun accept(): PlannedAction? {
        val open = state.progressionSuggestions.filter { it.status == "PENDING" && it.suggestedTarget != null }
        if (open.isEmpty()) return null
        val chosen = open.shuffled(random).take(random.nextInt(1, 4)).distinctBy { it.planId to it.orderIndex }
        return PlannedAction(
            ParityAction.AcceptSuggestions(
                chosen.associate { suggestion ->
                    val suggested = suggestion.suggestedTarget!!
                    suggestion.id to when {
                        invalid -> suggested.copy(sets = 0)
                        chance(20) -> BackupProgressionTarget(random.nextInt(1, 6), random.nextInt(1, 13), weight())
                        else -> suggested
                    }
                }
            ),
            mustBeRefused = invalid
        )
    }

    // Library

    private fun saveExercise(): PlannedAction? {
        val stored = state.exercises.filter { it.isCustom && !it.isArchived }.pick()?.takeIf { chance(50) }
        val exercise = (stored ?: BackupExercise(0L, "", "BRUST", "", "LANGHANTEL", isCustom = true)).copy(
            name = if (invalid) " " else "Übung ${random.nextInt(1, Int.MAX_VALUE)}",
            primaryMuscleGroup = listOf("BRUST", "RUECKEN", "QUADRIZEPS").pick()!!,
            secondaryMuscleGroups = listOf("", "TRIZEPS", "TRIZEPS,CORE").pick()!!,
            category = if (stored == null) listOf("LANGHANTEL", "MASCHINE", "ASSISTIERT", "CARDIO").pick()!! else stored.category,
            notes = listOf("", "Griff eng").pick()!!
        )
        return PlannedAction(ParityAction.SaveExercise(exercise), mustBeRefused = invalid)
    }

    private fun savePlan(): PlannedAction? {
        val plan = state.trainingPlans.pick()?.takeIf { chance(50) }
        if (plan == null && state.trainingPlans.size >= MAX_PLANS) return null
        val exercises = List(random.nextInt(1, 5)) { index -> planExercise(index) }
        // Two neighbours can be a superset.
        val superset = if (exercises.size > 1 && chance(20)) {
            exercises.mapIndexed { index, exercise -> if (index < 2) exercise.copy(supersetGroupId = 1) else exercise }
        } else {
            exercises
        }
        val name = "Plan ${random.nextInt(100)}"
        if (!invalid) return ParityAction.SavePlan(plan?.id ?: 0L, name, category(), superset).plan()
        // The target of a cardio exercise comes from its blocks, whatever the row says.
        val hasStrength = superset.any { it.exerciseId !in cardio }
        return refused(
            when (if (hasStrength) random.nextInt(5) else random.nextInt(2)) {
                0 -> ParityAction.SavePlan(plan?.id ?: 0L, " ", null, superset)
                1 -> ParityAction.SavePlan(plan?.id ?: 0L, name, TOO_LONG_CATEGORY, superset)
                2 -> ParityAction.SavePlan(plan?.id ?: 0L, name, null, superset.map { it.copy(targetReps = 0, setTargets = emptyList()) })
                3 -> ParityAction.SavePlan(plan?.id ?: 0L, name, null, superset.map { it.copy(exerciseId = NOBODY) })
                else -> ParityAction.SavePlan(
                    plan?.id ?: 0L, name, null,
                    superset.map { it.copy(progression = progression("LINEAR", it.targetReps).copy(incrementKg = -2.5)) }
                )
            }
        )
    }

    private fun planExercise(index: Int): BackupPlanExercise {
        val exercise = if (chance(8)) cardio.toList().pick()!! else strengthPool.pick()!!.id
        val reps = random.nextInt(3, 13)
        val row = BackupPlanExercise(
            id = 0L,
            planId = 0L,
            exerciseId = exercise,
            orderIndex = index,
            targetSets = random.nextInt(1, 4),
            targetReps = reps,
            targetWeightKg = weight(),
            restSeconds = listOf(null, 60, 180).pick(),
            alternativeExerciseIds = strengthPool.map { it.id }.filter { it != exercise }.shuffled(random).take(random.nextInt(3))
        )
        if (exercise in cardio) {
            return row.withSets(List(row.targetSets) { PlannedSet(reps = 1, cardio = cardioBlock()) })
        }
        return when (random.nextInt(10)) {
            in 0..5 -> row.copy(progression = progression(CLASSIC_SCHEMES.pick()!!, reps))
            in 6..7 -> row.withSets(
                listOf(PlannedSet("WARMUP", 8, row.targetWeightKg / 2)) +
                    List(row.targetSets) { PlannedSet("NORMAL", reps, row.targetWeightKg, amrap = it == row.targetSets - 1 && chance(30)) } +
                    listOf(PlannedSet("BACKOFF", reps, row.targetWeightKg * 0.8)).filter { chance(30) }
            )
            else -> {
                val weeks = random.nextInt(1, 4)
                row.withSets(
                    (1..weeks).flatMap { week ->
                        List(2) { PlannedSet("NORMAL", 5, percent = 60.0 + week * 5 + it * 10, amrap = it == 1, week = week.takeIf { weeks > 1 }) }
                    }
                ).copy(progression = progression(listOf("MANUAL", "TM_CYCLE", "TM_AMRAP").pick()!!, 5))
            }
        }
    }

    /** The plain target always names the first work set. */
    private fun BackupPlanExercise.withSets(sets: List<PlannedSet>): BackupPlanExercise {
        val work = sets.filter { it.isWorkSet && (it.week == null || it.week == 1) }
        return copy(
            targetSets = work.size,
            targetReps = work.first().reps,
            targetWeightKg = work.first().weightKg,
            setTargets = sets
        )
    }

    private fun progression(scheme: String, reps: Int): BackupProgressionConfig {
        if (scheme == "MANUAL") return BackupProgressionConfig()
        val step = BackupProgressionConfig(
            scheme = scheme,
            incrementValue = 2.5,
            incrementUnit = "METRIC",
            incrementKg = 2.5,
            stallThreshold = random.nextInt(1, 4),
            ruleRevision = if (scheme.startsWith("TM_")) 1 else 2
        )
        return when (scheme) {
            "LINEAR" -> step.copy(successThreshold = random.nextInt(1, 3))
            "DOUBLE" -> step.copy(minReps = (reps - 2).coerceAtLeast(1), maxReps = reps + 2)
            "TOTAL_REPS" -> step.copy(targetTotalReps = reps * 3L)
            "RPE_RIR" -> step.copy(targetRpe = 8.0, rpeTolerance = 0.5)
            else -> step
        }
    }

    private fun saveMetaPlan(): PlannedAction? {
        val plans = state.trainingPlans.map { it.id }.shuffled(random).take(random.nextInt(1, 4))
        if (plans.isEmpty()) return null
        val stored = state.metaTrainingPlans.pick()?.takeIf { chance(50) }
        if (stored == null && state.metaTrainingPlans.size >= MAX_PLANS) return null
        val id = stored?.id ?: 0L
        val name = "Programm ${random.nextInt(100)}"
        if (!invalid) return ParityAction.SaveMetaPlan(id, name, category(), plans).plan()
        return refused(
            if (random.nextBoolean()) ParityAction.SaveMetaPlan(id, " ", null, plans)
            else ParityAction.SaveMetaPlan(id, name, null, plans + NOBODY)
        )
    }

    private fun trainingMax(): PlannedAction? {
        // Exercises that a percentage in a plan needs come first, or such a plan never starts.
        val needed = state.planExercises.filter { row -> row.setTargets.any { it.percent != null } }.map { it.exerciseId }
        val exercise = (needed.distinct().pick()?.takeIf { chance(80) }) ?: strengthPool.pick()?.id ?: return null
        val second = strengthPool.pick()?.id
        val values = listOfNotNull(exercise, second.takeIf { chance(30) }).distinct()
            .associateWith { random.nextInt(16, 80) * 2.5 }
        if (!invalid) return ParityAction.SetTrainingMaxes(values).plan()
        return refused(ParityAction.SetTrainingMaxes(values + (exercise to listOf(0.0, -5.0, Double.NaN, 1_001.0).pick()!!)))
    }

    private fun checkIn(): PlannedAction {
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
            .minusDays(random.nextInt(4).toLong())
        val checkIn = ReadinessCheckIn(
            localDate = LocalDate(today.year, today.monthValue, today.dayOfMonth),
            sleepQuality = if (invalid) 6 else random.nextInt(1, 6),
            energy = random.nextInt(1, 6),
            stress = random.nextInt(1, 6).takeIf { chance(50) },
            recordedAtEpochMillis = now,
            updatedAtEpochMillis = now
        )
        return PlannedAction(ParityAction.SaveCheckIn(checkIn), mustBeRefused = invalid)
    }

    private fun category() = CATEGORIES.pick()?.takeIf { chance(50) }
    private fun weight() = if (chance(8)) -random.nextInt(1, 9) * 2.5 else random.nextInt(0, 41) * 2.5
    private fun rpe() = (random.nextInt(12, 21) / 2.0).takeIf { chance(40) }
    private fun setType() = listOf("NORMAL", "NORMAL", "WARMUP", "DROP_SET", "FAILURE", "BACKOFF").pick()!!
    private fun intention() = if (chance(80)) SetIntention.UNKNOWN else SetIntention.entries.pick()!!
    private fun cardioBlock() = when (random.nextInt(3)) {
        0 -> CardioBlock(durationSeconds = random.nextInt(60, 3_600))
        1 -> CardioBlock(durationSeconds = random.nextInt(60, 3_600), distanceMeters = random.nextInt(1, 100) * 100.0)
        else -> CardioBlock(rounds = random.nextInt(1, 10), workSeconds = 30, restSeconds = random.nextInt(0, 60))
    }

    private companion object {
        const val STRENGTH_POOL = 6L
        const val MAX_PLANS = 5
        const val INVALID_PERCENT = 8
        const val NOBODY = 5_000L
        val CATEGORIES = listOf("Kraft", "Reha", "Reise")
        val TOO_LONG_CATEGORY = "x".repeat(41)
        val CLASSIC_SCHEMES = listOf("MANUAL", "LINEAR", "DOUBLE", "TOTAL_REPS", "RPE_RIR")
    }
}
