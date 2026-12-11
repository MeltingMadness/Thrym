package com.thrym.shared.importing

import kotlinx.datetime.LocalDateTime

/**
 * One workout read from another app's export, before it is matched to Thrym exercises or saved.
 *
 * Every parser turns its format into this model, so mapping, preview and saving only deal with
 * one shape. The model keeps what the source says and stays loose where Thrym's own model is
 * strict: weight and reps may be missing, a set may be timed, an assisted set keeps its support.
 *
 * [startLocal] is the wall-clock time the source shows, without a time zone. Liftin and Alpha
 * Progression write it that way. Boostcamp only stores when a workout finished (in UTC), so its
 * parser converts that to local time, leaves [durationSeconds] empty and sets
 * [startIsApproximate].
 *
 * [name] is the workout's own title, [routine] the plan or routine it came from; either may be
 * missing. [sourceLine] is the 1-based line in the file where the workout starts (null for JSON).
 */
data class ImportedWorkout(
    val startLocal: LocalDateTime,
    val durationSeconds: Long?,
    val name: String?,
    val routine: String?,
    val exercises: List<ImportedExercise>,
    val note: String? = null,
    val startIsApproximate: Boolean = false,
    val sourceLine: Int? = null,
) {
    val setCount: Int get() = exercises.sumOf { it.sets.size }
}

/**
 * One exercise of an [ImportedWorkout], named as the source app names it (trimmed, otherwise
 * untouched). [equipment] is set when the source names it separately (Alpha Progression's
 * "Barbell", Boostcamp's equipment list). [targetReps] is the source's rep goal when it is a
 * single number.
 */
data class ImportedExercise(
    val name: String,
    val sets: List<ImportedSet>,
    val equipment: String? = null,
    val targetReps: Int? = null,
    val note: String? = null,
)

/**
 * One performed set, in the order the source lists it.
 *
 * - [weightKg]: the load in kg, converted from lb where needed. Null when the source has none
 *   (bodyweight without extra load, timed sets, assisted sets). 0.0 when the source says 0.
 *   For bodyweight exercises Alpha Progression writes extra load as "+10"; that is 10.0 here.
 * - [assistedKg]: the support of an assisted set, as a positive number. Liftin writes it as a
 *   negative weight ("-14 kg"), Alpha Progression as "-14". [weightKg] is null then.
 * - [reps], [durationSeconds], [distanceMeters]: at least one of them is set, and none is 0.
 *   [distanceMeters] comes from cardio sets that the source records with a distance.
 * - [rpe]: only when the source gives a number between 0 and 10.
 * - [note]: source text that has no field here, e.g. a Liftin "Perception" that is not a number.
 */
data class ImportedSet(
    val weightKg: Double?,
    val reps: Int?,
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
    val isWarmup: Boolean = false,
    val rpe: Double? = null,
    val assistedKg: Double? = null,
    val note: String? = null,
    val sourceLine: Int? = null,
)

/**
 * Why a line or entry of the source was skipped or only partly read. Codes, not texts: the
 * platforms translate them, like the other reason codes of `:shared`.
 */
enum class ImportWarningReason {
    /** The set was not done: no reps and no time ("0", "-;-", Boostcamp's `skipped`). */
    NOT_COMPLETED,

    /** The row has fewer columns than the header requires. */
    WRONG_COLUMN_COUNT,

    /** The date or time cannot be read; the row or the whole workout is skipped. */
    INVALID_DATE,

    /** The workout duration cannot be read; the workout is kept without a duration. */
    INVALID_DURATION,

    /** The weight cannot be read (unknown unit, thousands separator, text). */
    INVALID_WEIGHT,

    /** Reps or time cannot be read (decimal reps, text). */
    INVALID_REPS,

    /** A weight over 1000 kg, more than 1000 reps or a set longer than a day. */
    IMPLAUSIBLE_VALUE,

    /** The row has no exercise name. */
    MISSING_EXERCISE,

    /** A set row that belongs to no readable workout or exercise. */
    ROW_OUTSIDE_WORKOUT,

    /** A line the parser does not understand. */
    UNKNOWN_LINE,

    /** A field the parser does not understand; the rest of its line is kept. */
    UNKNOWN_VALUE,

    /** A workout without a single readable set; it is left out. */
    EMPTY_WORKOUT,
}

/**
 * A skipped or partly read entry. [line] is the 1-based line in the file, null where the source
 * has no lines (JSON). [detail] is the raw text or field that caused it, for the preview.
 */
data class ImportWarning(
    val reason: ImportWarningReason,
    val line: Int? = null,
    val detail: String? = null,
)

/** What a parser read: the workouts in ascending order of [ImportedWorkout.startLocal]. */
data class ParsedForeignImport(
    val format: ForeignImportFormat,
    val workouts: List<ImportedWorkout>,
    val warnings: List<ImportWarning>,
) {
    val setCount: Int get() = workouts.sumOf { it.setCount }
}
