package com.thrym.shared.plans

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * JSON codec for the alternative exercises of a plan exercise.
 *
 * Android stores the list in `plan_exercises.alternativeExerciseIdsJson` and
 * `workout_plan_targets.alternativeExerciseIdsJson`; iOS keeps it directly in the payload.
 * The codec lives in `:shared` because `core/database` has no dependency on
 * kotlinx-serialization-json. It keeps the order and does not remove duplicates; the
 * validator, the repository and the editor take care of that.
 */
object AlternativeExerciseIds {
    private val json = Json {}
    private val serializer = ListSerializer(Long.serializer())

    fun encode(ids: List<Long>): String = json.encodeToString(serializer, ids)

    /** Blank text means no alternatives; malformed JSON throws, like [PlannedSets.decode]. */
    fun decode(value: String): List<Long> =
        if (value.isBlank()) emptyList() else json.decodeFromString(serializer, value)
}
