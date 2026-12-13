package com.thrym.shared.backup

import com.thrym.shared.workout.SessionRecords
import com.thrym.shared.workout.SetLoad

/**
 * Recomputes the personal records (MAX_WEIGHT, MAX_REPS, MAX_E1RM, MAX_VOLUME) of some exercises
 * from the sets of a payload. The iOS store uses it after every set change, the import from other
 * apps after merging foreign workouts. The rules match Android's `recalculatePersonalRecords`.
 */
object PersonalRecordRebuilder {
    private const val MAX_WEIGHT_RECORD_TYPE = "MAX_WEIGHT"
    private const val MAX_REPS_RECORD_TYPE = "MAX_REPS"
    private const val MAX_E1RM_RECORD_TYPE = "MAX_E1RM"
    private const val MAX_VOLUME_RECORD_TYPE = "MAX_VOLUME"
    private val PERSONAL_RECORD_TYPES = setOf(
        MAX_WEIGHT_RECORD_TYPE,
        MAX_REPS_RECORD_TYPE,
        MAX_E1RM_RECORD_TYPE,
        MAX_VOLUME_RECORD_TYPE,
    )

    /**
     * Rebuilds the Android-compatible PR set for affected exercises from the remaining graph.
     * Warmup sets are ignored. Weight, reps and E1RM consider live and completed work sets;
     * E1RM follows [SessionRecords.estimatedOneRepMaxKg], so a single rep counts as its weight.
     * With support in play the weight record is the least support, 0 kg or less ([SetLoad]).
     * Volume considers only completed sessions. Existing record IDs are retained where possible
     * so a delete/update does not create needless identity churn in observers.
     */
    fun rebuild(
        state: BackupPayloadV1,
        affectedExerciseIds: Set<Long>,
    ): BackupPayloadV1 {
        if (affectedExerciseIds.isEmpty()) return state

        val retainedRecords = state.personalRecords
            .filterNot { it.exerciseId in affectedExerciseIds && it.type in PERSONAL_RECORD_TYPES }
            .toMutableList()
        val rebuiltRecords = state.personalRecords
            .filter { it.exerciseId in affectedExerciseIds && it.type in PERSONAL_RECORD_TYPES }
        val oldRecords = rebuiltRecords.associateBy { it.exerciseId to it.type }
        val usedRecordIds = retainedRecords.map { it.id }.toMutableSet()
        // Fresh ids are allocated above every previous record id, so a record that is new in this
        // rebuild never takes the old id of a record that is rebuilt after it. The ids come from
        // all rebuilt rows: an imported backup may hold two rows for one record, and associateBy
        // keeps only one of them.
        val previousRecordIds = rebuiltRecords.map { it.id }.toSet()
        val sessionsById = state.workoutSessions.associateBy { it.id }
        val setsByExercise = state.workoutSets
            .asSequence()
            .filter { it.exerciseId in affectedExerciseIds }
            .filter { it.countsForPersonalRecords() }
            .groupBy { it.exerciseId }
        val rebuilt = mutableListOf<BackupPersonalRecord>()

        affectedExerciseIds.sorted().forEach { exerciseId ->
            val sets = setsByExercise[exerciseId].orEmpty()
            val bestWeight = sets.maxWithOrNull(
                compareBy<BackupWorkoutSet> { it.weightKg }
                    .thenBy { it.completedAt }
                    .thenBy { it.id },
            )
            appendRecord(
                records = rebuilt,
                oldRecords = oldRecords,
                usedIds = usedRecordIds,
                previousIds = previousRecordIds,
                exerciseId = exerciseId,
                type = MAX_WEIGHT_RECORD_TYPE,
                value = bestWeight?.weightKg,
                achievedAt = bestWeight?.completedAt,
                signed = sets.any { it.weightKg < 0.0 },
            )

            val bestReps = sets.maxWithOrNull(
                compareBy<BackupWorkoutSet> { it.reps }
                    .thenBy { it.completedAt }
                    .thenBy { it.id },
            )
            appendRecord(
                records = rebuilt,
                oldRecords = oldRecords,
                usedIds = usedRecordIds,
                previousIds = previousRecordIds,
                exerciseId = exerciseId,
                type = MAX_REPS_RECORD_TYPE,
                value = bestReps?.reps?.toDouble(),
                achievedAt = bestReps?.completedAt,
            )

            val bestE1rm = bestE1rmOf(sets)
            appendRecord(
                records = rebuilt,
                oldRecords = oldRecords,
                usedIds = usedRecordIds,
                previousIds = previousRecordIds,
                exerciseId = exerciseId,
                type = MAX_E1RM_RECORD_TYPE,
                value = bestE1rm?.first,
                achievedAt = bestE1rm?.second?.completedAt,
            )

            val completedSessionIds = sessionsById.values
                .filter { it.endTime != null }
                .map { it.id }
                .toSet()
            val volumeBySession = sets
                .filter { it.sessionId in completedSessionIds }
                .groupBy { it.sessionId }
                .mapNotNull { (sessionId, sessionSets) ->
                    val volume = sessionSets.fold(0.0) { total, set ->
                        val setVolume = SetLoad.volumeKg(set.weightKg, set.reps)
                        val next = total + setVolume
                        if (setVolume.isFinite() && next.isFinite()) next else total
                    }
                    volume.takeIf(Double::isFinite)?.let { sessionId to it }
                }
            val bestVolume = volumeBySession.maxWithOrNull(
                compareBy<Pair<Long, Double>> { it.second }.thenBy { it.first },
            )
            val volumeAchievedAt = bestVolume?.first?.let { sessionId ->
                sets.filter { it.sessionId == sessionId }.maxOfOrNull { it.completedAt }
            }
            appendRecord(
                records = rebuilt,
                oldRecords = oldRecords,
                usedIds = usedRecordIds,
                previousIds = previousRecordIds,
                exerciseId = exerciseId,
                type = MAX_VOLUME_RECORD_TYPE,
                value = bestVolume?.second,
                achievedAt = volumeAchievedAt,
            )
        }

        return state.copy(
            personalRecords = (retainedRecords + rebuilt).sortedBy { it.id },
        )
    }

    private fun appendRecord(
        records: MutableList<BackupPersonalRecord>,
        oldRecords: Map<Pair<Long, String>, BackupPersonalRecord>,
        usedIds: MutableSet<Long>,
        previousIds: Set<Long>,
        exerciseId: Long,
        type: String,
        value: Double?,
        achievedAt: Long?,
        signed: Boolean = false,
    ) {
        val recordValue = value?.takeIf { SessionRecords.countsAsBest(type, it, signed) } ?: return
        val timestamp = achievedAt ?: return
        val old = oldRecords[exerciseId to type]
        // Keep the previous id for a stable identity in observers. The check against usedIds is a
        // safety net: a taken id would produce a duplicate, and the validator would reject the
        // whole payload, so nothing could be saved any more.
        val id = old?.id?.takeIf { it !in usedIds } ?: nextUnusedId(usedIds + previousIds)
        usedIds += id
        records += BackupPersonalRecord(
            id = id,
            exerciseId = exerciseId,
            type = type,
            value = recordValue,
            achievedAt = timestamp,
        )
    }

    private fun nextUnusedId(excludedIds: Set<Long>): Long {
        val maximum = excludedIds.maxOrNull() ?: 0L
        if (maximum < Long.MAX_VALUE) return maximum + 1L
        // Only an imported id at the top of the range gets here. Take the lowest free id instead
        // of blocking every later save.
        return generateSequence(1L) { it + 1L }.first { it !in excludedIds }
    }
}
