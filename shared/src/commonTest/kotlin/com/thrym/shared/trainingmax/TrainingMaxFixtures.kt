package com.thrym.shared.trainingmax

import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.progression.KG_TO_LB

internal const val SQUAT = 1L
internal const val BENCH = 2L
internal const val DEADLIFT = 3L
internal const val PRESS = 4L
internal const val FRONT_SQUAT = 5L
internal const val PROGRAM = 10L

internal fun lb(value: Double): Double = value / KG_TO_LB

internal fun tmRule(
    scheme: String,
    step: Double = 2.5,
    unit: UnitSystem = UnitSystem.METRIC,
    stallThreshold: Int = 2,
    backoffPercent: Double = 10.0,
) = BackupProgressionConfig(
    scheme = scheme,
    incrementValue = step,
    incrementUnit = unit.name,
    incrementKg = if (unit == UnitSystem.IMPERIAL) lb(step) else step,
    stallThreshold = stallThreshold,
    backoffPercent = backoffPercent,
)

internal val manual = BackupProgressionConfig()
internal val cycleRule = tmRule("TM_CYCLE", step = 5.0)
internal val amrapRule = tmRule("TM_AMRAP", stallThreshold = 3)

/** 5/3/1: three top sets a week, the last one AMRAP. */
internal val wave: List<PlannedSet> = listOf(
    listOf(5 to 65.0, 5 to 75.0, 5 to 85.0),
    listOf(3 to 70.0, 3 to 80.0, 3 to 90.0),
    listOf(5 to 75.0, 3 to 85.0, 1 to 95.0),
).flatMapIndexed { index, sets ->
    sets.mapIndexed { set, (reps, percent) -> PlannedSet(reps = reps, percent = percent, amrap = set == 2, week = index + 1) }
}

/** The 5×5 of the beginner version with the percentage of the first set of the week. */
internal val firstSetLast: List<PlannedSet> = listOf(65.0, 70.0, 75.0).flatMapIndexed { index, percent ->
    List(5) { PlannedSet(reps = 5, percent = percent, week = index + 1) }
}

internal val boringButBig: List<PlannedSet> = List(5) { PlannedSet(reps = 10, percent = 50.0) }

internal fun nsuns(vararg sets: Pair<Int, Int>, amrap: Set<Int> = setOf(2, 8), of: Long? = null): List<PlannedSet> =
    sets.mapIndexed { index, (reps, percent) ->
        PlannedSet(reps = reps, percent = percent.toDouble(), percentOfExerciseId = of, amrap = index in amrap)
    }

internal val nsunsSquat = nsuns(5 to 75, 3 to 85, 1 to 95, 3 to 90, 3 to 85, 3 to 80, 5 to 75, 5 to 70, 5 to 65)
internal val nsunsBench = nsuns(5 to 75, 3 to 85, 1 to 95, 3 to 90, 5 to 85, 3 to 80, 5 to 75, 3 to 70, 5 to 65)
internal val nsunsDeadlift = nsuns(5 to 75, 3 to 85, 1 to 95, 3 to 90, 3 to 85, 3 to 80, 3 to 75, 3 to 70, 3 to 65)
internal val nsunsBenchVolume =
    nsuns(8 to 65, 6 to 75, 4 to 85, 4 to 85, 4 to 85, 5 to 80, 6 to 75, 7 to 70, 8 to 65, amrap = setOf(8))

/** The eight sets of a second exercise: two lighter ones, then 3/5/7/4/6/8 at [top]. */
internal fun nsunsSecond(first: Pair<Int, Int>, second: Pair<Int, Int>, top: Int, of: Long?): List<PlannedSet> =
    nsuns(first, second, 3 to top, 5 to top, 7 to top, 4 to top, 6 to top, 8 to top, amrap = emptySet(), of = of)

internal val nsunsPress = nsunsSecond(6 to 50, 5 to 60, 70, of = null)

internal fun exercise(
    exerciseId: Long,
    setTargets: List<PlannedSet>,
    progression: BackupProgressionConfig = manual,
    planId: Long = 1L,
) = ProgramExercise(planId, exerciseId, progression, setTargets)

internal fun max(exerciseId: Long, valueKg: Double, recordedAt: Long, id: Long = recordedAt + 1) =
    BackupTrainingMax(id, exerciseId, valueKg, recordedAt)

/** A card of a workout with its frozen targets; [reps] replaces the planned reps per set, null leaves the set out. */
internal fun card(
    sessionId: Long,
    startTime: Long,
    exerciseId: Long,
    setTargets: List<PlannedSet>,
    trainingMaxKg: Double,
    progression: BackupProgressionConfig,
    week: Int = 1,
    weekCount: Int = 1,
    metaPlanId: Long? = PROGRAM,
    isDeload: Boolean = false,
    unit: UnitSystem = UnitSystem.METRIC,
    reps: Map<Int, Int?> = emptyMap(),
): TrainingMaxCard {
    val targets = TrainingMaxTargets.forWorkout(
        exerciseId, setTargets, week, weekCount, mapOf(exerciseId to trainingMaxKg), unit,
    )
    return TrainingMaxCard(
        sessionId = sessionId,
        startTime = startTime,
        metaPlanId = metaPlanId,
        isDeload = isDeload,
        orderIndex = 0,
        exerciseId = exerciseId,
        progression = progression,
        setTargets = targets,
        sets = targets.mapIndexedNotNull { index, target ->
            val done = if (index in reps) reps[index] ?: return@mapIndexedNotNull null else target.reps
            recorded(sessionId * 100 + index, done, target.weightKg, setNumber = index + 1)
        },
    )
}

internal fun recorded(id: Long, reps: Int, weightKg: Double, setNumber: Int = id.toInt(), setType: String = "NORMAL") =
    TrainingMaxCardSet(id, setNumber, reps, weightKg, setType, completedAt = id)
