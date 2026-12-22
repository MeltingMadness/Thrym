package com.thrym.app.data.parity

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The stored ids of one side in a fixed order. Room counts its ids on after a deletion, the iOS
 * store takes the next one after the highest, so the ids differ while the data is the same. Every
 * row therefore gets its position: position 3 of [sets] is the third oldest set on both sides.
 */
class ParityIds(payload: BackupPayloadV1) {
    val exercises = Positions(payload.exercises.map { it.id }.sorted())
    val sessions = Positions(payload.workoutSessions.map { it.id }.sorted())
    val sets = Positions(payload.workoutSets.map { it.id }.sorted())
    val plans = Positions(payload.trainingPlans.map { it.id }.sorted())
    val metaPlans = Positions(payload.metaTrainingPlans.map { it.id }.sorted())
    val suggestions = Positions(payload.progressionSuggestions.map { it.id }.sorted())
    val planExercises = Positions(
        payload.planExercises.sortedWith(compareBy({ it.planId }, { it.orderIndex })).map { it.id }
    )
    val metaPlanItems = Positions(
        payload.metaPlanItems.sortedWith(compareBy({ it.metaPlanId }, { it.orderIndex })).map { it.id }
    )
    val targets = Positions(
        payload.workoutPlanTargets.sortedWith(compareBy({ it.sessionId }, { it.orderIndex })).map { it.id }
    )

    class Positions(private val ids: List<Long>) {
        private val positions = ids.withIndex().associate { (index, id) -> id to index + 1L }

        /** The stored id at [position]. A position beyond the last row gives an id nobody has. */
        fun id(position: Long): Long = ids.getOrElse((position - 1).toInt()) { MISSING_ID + position }

        /** 0 for an id that is gone; a decided suggestion keeps the ids of deleted sets. */
        fun of(id: Long): Long = positions[id] ?: 0L
    }

    private companion object {
        const val MISSING_ID = 1_000_000_000L
    }
}

/** The payload with positions instead of ids, in the order of the positions and without metadata. */
fun BackupPayloadV1.withPositions(ids: ParityIds = ParityIds(this)): BackupPayloadV1 = copy(
    formatVersion = 1,
    schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
    appVersion = "",
    exportedAtEpochMillis = 0L,
    exercises = exercises.map { it.copy(id = ids.exercises.of(it.id)) }.sortedBy { it.id },
    workoutSessions = workoutSessions.map {
        it.copy(
            id = ids.sessions.of(it.id),
            planId = it.planId?.let(ids.plans::of),
            metaPlanId = it.metaPlanId?.let(ids.metaPlans::of)
        )
    }.sortedBy { it.id },
    workoutSets = workoutSets.map {
        it.copy(
            id = ids.sets.of(it.id),
            sessionId = ids.sessions.of(it.sessionId),
            exerciseId = ids.exercises.of(it.exerciseId),
            planTargetSnapshotId = it.planTargetSnapshotId?.let(ids.targets::of)
        )
    }.sortedBy { it.id },
    trainingPlans = trainingPlans.map { it.copy(id = ids.plans.of(it.id)) }.sortedBy { it.id },
    planExercises = planExercises.map {
        it.copy(
            id = ids.planExercises.of(it.id),
            planId = ids.plans.of(it.planId),
            exerciseId = ids.exercises.of(it.exerciseId),
            setTargets = it.setTargets.map { set ->
                set.copy(percentOfExerciseId = set.percentOfExerciseId?.let(ids.exercises::of))
            },
            alternativeExerciseIds = it.alternativeExerciseIds.map(ids.exercises::of)
        )
    }.sortedBy { it.id },
    personalRecords = personalRecords.map { it.copy(id = 0L, exerciseId = ids.exercises.of(it.exerciseId)) }
        .sortedWith(compareBy({ it.exerciseId }, { it.type }, { it.value })),
    metaTrainingPlans = metaTrainingPlans.map { it.copy(id = ids.metaPlans.of(it.id)) }.sortedBy { it.id },
    metaPlanItems = metaPlanItems.map {
        it.copy(
            id = ids.metaPlanItems.of(it.id),
            metaPlanId = ids.metaPlans.of(it.metaPlanId),
            trainingPlanId = ids.plans.of(it.trainingPlanId)
        )
    }.sortedBy { it.id },
    metaPlanSkips = metaPlanSkips.sortedBy { it.id }.mapIndexed { index, skip ->
        skip.copy(
            id = index + 1L,
            metaPlanId = ids.metaPlans.of(skip.metaPlanId),
            trainingPlanId = ids.plans.of(skip.trainingPlanId)
        )
    },
    workoutPlanTargets = workoutPlanTargets.map {
        it.copy(
            id = ids.targets.of(it.id),
            sessionId = ids.sessions.of(it.sessionId),
            planId = ids.plans.of(it.planId),
            exerciseId = ids.exercises.of(it.exerciseId),
            setTargets = it.setTargets.map { set ->
                set.copy(percentOfExerciseId = set.percentOfExerciseId?.let(ids.exercises::of))
            },
            replacementExerciseId = it.replacementExerciseId?.let(ids.exercises::of),
            alternativeExerciseIds = it.alternativeExerciseIds.map(ids.exercises::of)
        )
    }.sortedBy { it.id },
    progressionSuggestions = progressionSuggestions.map {
        it.copy(
            id = ids.suggestions.of(it.id),
            sourceSessionId = ids.sessions.of(it.sourceSessionId),
            sourceTargetSnapshotId = ids.targets.of(it.sourceTargetSnapshotId),
            planId = ids.plans.of(it.planId),
            exerciseId = ids.exercises.of(it.exerciseId),
            countedSetIds = it.countedSetIds.map(ids.sets::of)
        )
    }.sortedBy { it.id },
    readinessData = readinessData.copy(
        checkIns = readinessData.checkIns.sortedBy { it.localDate },
        setIntentions = readinessData.setIntentions.map { it.copy(setId = ids.sets.of(it.setId)) }.sortedBy { it.setId }
    ),
    trainingMaxes = trainingMaxes.sortedBy { it.id }.mapIndexed { index, max ->
        max.copy(id = index + 1L, exerciseId = ids.exercises.of(max.exerciseId))
    }
)

/**
 * Set numbers that appear twice for one exercise of one workout. They count per plan slot and for
 * all sets without a slot together. A finished workout without a plan is left out: if its plan was
 * deleted, its sets lost their slots, and two slots of the same exercise both have a set 1 there.
 * It cannot be told apart from one that never had a plan; that one is checked while it is running.
 */
fun BackupPayloadV1.repeatedSetNumbers(): List<String> {
    val checked = workoutSessions.filter { it.endTime == null || it.planId != null }.mapTo(mutableSetOf()) { it.id }
    return workoutSets.filter { it.sessionId in checked }
        .groupBy { listOf(it.sessionId, it.exerciseId, it.planTargetSnapshotId, it.setNumber) }
        .filterValues { it.size > 1 }
        .keys.map { "session/exercise/target/number $it" }
}

private val differenceJson = Json { encodeDefaults = true }

/** The first place where the two states differ, or null if they are the same. */
fun firstDifference(android: BackupPayloadV1, ios: BackupPayloadV1): String? {
    if (android == ios) return null
    return firstDifference(
        "",
        differenceJson.encodeToJsonElement(BackupPayloadV1.serializer(), android),
        differenceJson.encodeToJsonElement(BackupPayloadV1.serializer(), ios)
    ) ?: "only the order inside a map or set differs"
}

private fun firstDifference(path: String, android: JsonElement, ios: JsonElement): String? = when {
    android == ios -> null
    android is JsonObject && ios is JsonObject -> (android.keys + ios.keys).firstNotNullOfOrNull { key ->
        val left = android[key]
        val right = ios[key]
        if (left == null || right == null) {
            if (left == right) null else "$path.$key: Android $left, iOS $right"
        } else {
            firstDifference("$path.$key", left, right)
        }
    }
    android is JsonArray && ios is JsonArray && android.size == ios.size ->
        android.indices.firstNotNullOfOrNull { firstDifference("$path[$it]", android[it], ios[it]) }
    android is JsonArray && ios is JsonArray ->
        "$path: Android has ${android.size} rows, iOS ${ios.size}; only on Android ${(android - ios.toSet()).take(2)}, " +
            "only on iOS ${(ios - android.toSet()).take(2)}"
    else -> "$path: Android $android, iOS $ios"
}
