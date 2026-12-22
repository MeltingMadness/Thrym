package com.thrym.shared.importing

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.backup.PersonalRecordRebuilder
import com.thrym.shared.backup.WARMUP_SET_TYPE
import com.thrym.shared.backup.nextWorkoutSetId
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.workout.SetLoad
import com.thrym.shared.importing.ImportExerciseCatalog.Companion.toBackupExercise
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * Why sets, rows or workouts of a foreign export are not imported, grouped for the preview.
 * Codes, not texts: the platforms word them.
 */
enum class ForeignImportSkipReason {
    /** Sets that were not done: 0 reps, `-;-`, Boostcamp's `skipped`. */
    NOT_COMPLETED,

    /** Timed or distance sets: Thrym stores reps per set, not a duration or distance. */
    TIMED_SET,

    /** Rows whose date cannot be read. */
    INVALID_DATE,

    /** Rows whose weight cannot be read. */
    INVALID_WEIGHT,

    /** Rows whose reps cannot be read. */
    INVALID_REPS,

    /** Over 1000 kg, over 1000 reps or longer than a day. */
    IMPLAUSIBLE_VALUE,

    /** Rows without an exercise name. */
    MISSING_EXERCISE,

    /** Rows the reader does not understand (wrong column count, outside a workout, unknown). */
    UNREADABLE_LINE,

    /** Workouts without a single importable set. */
    EMPTY_WORKOUT,
}

data class ForeignImportSkipCount(val reason: ForeignImportSkipReason, val count: Int)

/**
 * One exercise of the export with its proposed Thrym exercise. [key] identifies it in the
 * targets map of [ForeignImportSession.preview] and [ForeignImportSession.merge]. An exercise is
 * its name plus the equipment the source names separately ("Kreuzheben · Kurzhantel" and
 * "Kreuzheben · Langhantel" are two), and its assisted sets are one of their own. [setCount]
 * counts the importable sets in the whole file, [workoutCount] the workouts it occurs in.
 * [isAssisted] is set for sets with support (negative weight) and for names that say so
 * ("… (assistiert)"); those sets go to an exercise of their own, and the support is
 * stored as a negative weight (`SetLoad`).
 */
data class ForeignExerciseMapping(
    val key: String,
    val sourceName: String,
    val equipment: String?,
    val setCount: Int,
    val workoutCount: Int,
    val isAssisted: Boolean,
    val match: ExerciseMatch,
) {
    /** The name as the review shows it: with the source's equipment, if it names one. */
    val displayName: String get() = if (equipment == null) sourceName else "$sourceName · $equipment"
}

/**
 * What an import with a given exercise assignment would add. Times are epoch milliseconds of
 * the first and last imported workout (of all workouts if every one is already there).
 */
data class ForeignImportPreview(
    val format: ForeignImportFormat,
    val firstWorkoutStartMillis: Long?,
    val lastWorkoutStartMillis: Long?,
    val workoutCount: Int,
    val setCount: Int,
    val duplicateWorkoutCount: Int,
    val duplicateSetCount: Int,
    val newExerciseCount: Int,
    val skipped: List<ForeignImportSkipCount>,
) {
    val skippedTotal: Int get() = skipped.sumOf { it.count }
}

/**
 * Texts the platform writes into imported workouts, already in the app language: [sourceNote]
 * heads the note ("Imported from Liftin").
 */
data class ForeignImportTexts(
    val sourceNote: String,
)

/** The merged payload and what it adds. */
data class ForeignImportMergeResult(
    val payload: BackupPayloadV1,
    val workoutCount: Int,
    val setCount: Int,
    val createdExerciseCount: Int,
    val duplicateWorkoutCount: Int,
)

/** Why a name cannot be used for a new exercise of the import. */
enum class NewExerciseNameProblem {
    EMPTY,

    /**
     * An exercise has the name (archived ones too), or a built-in exercise has it in any
     * language.
     */
    TAKEN,
}

/**
 * One import from another app, from preview to merge, on top of the current data [current].
 * The same logic serves Android and iOS:
 *
 * 1. [mappings] proposes a Thrym exercise per foreign exercise name ([ExerciseMatcher]).
 * 2. [preview] counts what an assignment would add: workouts, sets, duplicates, skipped rows.
 * 3. [merge] returns [current] plus the new workouts as one complete payload. Existing rows keep
 *    their ids and contents; nothing is replaced. The platforms save it on their backup path with
 *    a recovery point.
 *
 * Imported workouts are free workouts (no plan), finished, with the source's duration. Warm-ups
 * become WARMUP sets, RPE values between 1 and 10 are kept. Timed and distance sets are skipped
 * ([ForeignImportSkipReason.TIMED_SET]). Assisted sets keep their support as a negative
 * weight (`SetLoad`).
 *
 * A workout counts as already there when a stored workout starts in the same minute, has the
 * same number of sets and the same exercises. "The same exercises" holds when the assigned
 * exercises match (exercises the import would create count as wildcards), or when the stored
 * workout has as many exercises with the same set counts each. The second rule finds a workout of
 * an earlier import again even if the user assigned or renamed exercises differently then.
 *
 * Every proposed new exercise has a name no exercise has yet, so its sets never end up in an
 * existing one. A taken name gets the source's equipment or, for assisted exercises,
 * [assistedNameSuffix] ("assistiert", in the app language) in brackets. [localizedBuiltInNames]
 * are the built-in exercises' names in every app language with their stored names: a foreign
 * exercise of such a name is the built-in one, and no new exercise may take it.
 *
 * The sets have reps and weight, so they never go to a cardio exercise, not even one of the same
 * name: the import proposes an exercise of its own for them.
 */
class ForeignImportSession(
    val current: BackupPayloadV1,
    val parsed: ParsedForeignImport,
    private val timeZone: TimeZone,
    private val assistedNameSuffix: String = "assisted",
    private val localizedBuiltInNames: Map<String, String> = emptyMap(),
) {
    val format: ForeignImportFormat get() = parsed.format

    private val matcher = ExerciseMatcher(
        current.exercises.filterNot { SetLoad.isCardio(it.category) },
        parsed.format,
        localizedBuiltInNames,
    )
    private val catalog = ImportExerciseCatalog(current.exercises, assistedNameSuffix, localizedBuiltInNames.keys)
    private val workouts: List<PreparedWorkout>
    private val baseSkips: Map<ForeignImportSkipReason, Int>

    /** One entry per foreign exercise name, most sets first. */
    val mappings: List<ForeignExerciseMapping>

    /**
     * Mapping keys with at least one set above 0 kg. A new exercise without a load and without
     * an equipment hint becomes a bodyweight exercise ([ExerciseMatcher]).
     */
    private val loadedKeys: Set<String>

    init {
        val skips = mutableMapOf<ForeignImportSkipReason, Int>()
        fun skip(reason: ForeignImportSkipReason, count: Int = 1) {
            if (count > 0) skips[reason] = (skips[reason] ?: 0) + count
        }
        parsed.warnings.forEach { warning -> skipReasonOf(warning.reason)?.let { skip(it) } }

        val prepared = mutableListOf<PreparedWorkout>()
        for (workout in parsed.workouts) {
            val exercises = workout.exercises.flatMap { exercise ->
                val sets = exercise.sets.filter { it.reps != null && it.reps > 0 }
                skip(ForeignImportSkipReason.TIMED_SET, exercise.sets.size - sets.size)
                val name = exercise.name.trim()
                val equipment = exercise.equipment?.trim()?.takeIf { it.isNotEmpty() }
                // Assisted sets go to an exercise of their own, the others (bodyweight, extra
                // load) stay with the exercise. A name that says "assisted" is all assisted.
                val (assisted, plain) = if (ExerciseMatcher.namesAssistance(name)) {
                    sets to emptyList()
                } else {
                    sets.partition { it.assistedKg != null }
                }
                listOfNotNull(
                    plain.takeIf { it.isNotEmpty() }?.let { PreparedExercise(keyOf(name, equipment, false), name, equipment, false, it) },
                    assisted.takeIf { it.isNotEmpty() }?.let { PreparedExercise(keyOf(name, equipment, true), name, equipment, true, it) },
                )
            }
            if (exercises.isEmpty()) {
                skip(ForeignImportSkipReason.EMPTY_WORKOUT)
                continue
            }
            val startMillis = workout.startLocal.toInstant(timeZone).toEpochMilliseconds()
            prepared += PreparedWorkout(workout, startMillis, exercises)
        }
        workouts = prepared
        baseSkips = skips

        val byKey = linkedMapOf<String, MutableList<Pair<PreparedWorkout, PreparedExercise>>>()
        prepared.forEach { workout ->
            workout.exercises.forEach { exercise -> byKey.getOrPut(exercise.key) { mutableListOf() } += workout to exercise }
        }
        loadedKeys = byKey.filterValues { occurrences ->
            occurrences.any { (_, exercise) -> exercise.sets.any { (it.weightKg ?: 0.0) > 0.0 } }
        }.keys
        val reservedNames = mutableSetOf<String>()
        mappings = byKey.map { (key, occurrences) ->
            val first = occurrences.first().second
            ForeignExerciseMapping(
                key = key,
                sourceName = first.sourceName,
                equipment = first.equipment,
                setCount = occurrences.sumOf { it.second.sets.size },
                workoutCount = occurrences.map { it.first }.distinct().size,
                isAssisted = first.isAssisted,
                match = matcher.match(first.sourceName, first.equipment, first.isAssisted, hasLoad = key in loadedKeys),
            )
        }.sortedWith(compareByDescending<ForeignExerciseMapping> { it.setCount }.thenBy { it.displayName.lowercase() })
            .map { mapping ->
                // Two exercises of the file must not propose the same new exercise, and none may
                // propose a name that exists: its sets would go to that exercise.
                val target = mapping.match.target as? ExerciseImportTarget.NewExercise ?: return@map mapping
                val name = freeName(mapping, reservedNames)
                reservedNames += BuiltInExerciseNameTable.matchKey(name)
                mapping.copy(match = mapping.match.copy(target = target.copy(name = name)))
            }
    }

    /** The proposed target of every mapping, as the starting assignment. */
    val proposedTargets: Map<String, ExerciseImportTarget>
        get() = mappings.associate { it.key to it.match.target }

    /**
     * A new custom exercise for the mapping [key], prefilled with the source name and guessed
     * muscle group and category, for "create as custom exercise" when the proposal is an
     * existing exercise.
     */
    fun newExerciseProposal(key: String): ExerciseImportTarget.NewExercise? {
        val mapping = mappings.firstOrNull { it.key == key } ?: return null
        (mapping.match.target as? ExerciseImportTarget.NewExercise)?.let { return it }
        val otherProposals = mappings.filter { it.key != key }
            .mapNotNull { (it.match.target as? ExerciseImportTarget.NewExercise)?.name }
            .map(BuiltInExerciseNameTable::matchKey)
            .toSet()
        return matcher.proposeNewExercise(mapping.sourceName, mapping.equipment, mapping.isAssisted, hasLoad = mapping.key in loadedKeys)
            .copy(name = freeName(mapping, otherProposals))
    }

    /** Null if [name] can be used for a new exercise of this import. */
    fun newExerciseNameProblem(name: String): NewExerciseNameProblem? = catalog.nameProblem(name)

    /**
     * The same import on top of [newCurrent], e.g. after the data changed since this review was
     * built. Mapping keys stay the same.
     */
    fun rebasedOn(newCurrent: BackupPayloadV1): ForeignImportSession =
        ForeignImportSession(newCurrent, parsed, timeZone, assistedNameSuffix, localizedBuiltInNames)

    fun preview(targets: Map<String, ExerciseImportTarget> = proposedTargets): ForeignImportPreview {
        val plan = plan(targets)
        val shown = plan.toImport.ifEmpty { workouts }
        return ForeignImportPreview(
            format = format,
            firstWorkoutStartMillis = shown.minOfOrNull { it.startMillis },
            lastWorkoutStartMillis = shown.maxOfOrNull { it.startMillis },
            workoutCount = plan.toImport.size,
            setCount = plan.toImport.sumOf { it.setCount },
            duplicateWorkoutCount = plan.duplicates.size,
            duplicateSetCount = plan.duplicates.sumOf { it.setCount },
            newExerciseCount = plan.newExercisesToCreate.size,
            skipped = ForeignImportSkipReason.entries.mapNotNull { reason ->
                baseSkips[reason]?.let { ForeignImportSkipCount(reason, it) }
            },
        )
    }

    /**
     * [current] plus the workouts of this import that are not there yet, with new ids above all
     * existing ones, the new custom exercises and rebuilt personal records of every exercise
     * that gets sets. A key missing in [targets] falls back to its proposal.
     */
    fun merge(targets: Map<String, ExerciseImportTarget>, texts: ForeignImportTexts): ForeignImportMergeResult {
        val plan = plan(targets)
        val exercises = current.exercises.toMutableList()
        var nextExerciseId = (exercises.maxOfOrNull { it.id } ?: 0L) + 1L
        val newExerciseIds = mutableMapOf<String, Long>()
        for ((nameKey, draft) in plan.newExerciseTargets) {
            val existing = catalog.existingExerciseFor(draft.name)
            if (existing != null) {
                newExerciseIds[nameKey] = existing.id
                continue
            }
            val id = nextExerciseId++
            exercises += ImportExerciseCatalog.sanitize(draft, allowCardio = false).toBackupExercise(id)
            newExerciseIds[nameKey] = id
        }

        val sessions = current.workoutSessions.toMutableList()
        val sets = current.workoutSets.toMutableList()
        var nextSessionId = (sessions.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextSetId = current.nextWorkoutSetId()
        val affectedExerciseIds = mutableSetOf<Long>()
        var importedSets = 0

        for (workout in plan.toImport) {
            val sessionId = nextSessionId++
            val durationSeconds = workout.source.durationSeconds?.takeIf { it > 0 } ?: 0L
            val durationMillis = durationSeconds * 1000L
            val setNumbers = mutableMapOf<Long, Int>()
            var index = 0
            val total = workout.setCount
            for (exercise in workout.exercises) {
                val exerciseId = when (val target = resolve(targets, exercise.key)) {
                    is ExerciseImportTarget.Existing -> target.exerciseId
                    is ExerciseImportTarget.NewExercise -> newExerciseIds.getValue(newExerciseKey(target))
                }
                affectedExerciseIds += exerciseId
                for (set in exercise.sets) {
                    index++
                    val setNumber = (setNumbers[exerciseId] ?: 0) + 1
                    setNumbers[exerciseId] = setNumber
                    sets += BackupWorkoutSet(
                        id = nextSetId++,
                        sessionId = sessionId,
                        exerciseId = exerciseId,
                        setNumber = setNumber,
                        reps = set.reps ?: 0,
                        weightKg = storedWeightKg(set, exercise.isAssisted),
                        setType = if (set.isWarmup) WARMUP_SET_TYPE else NORMAL_SET_TYPE,
                        completedAt = workout.startMillis + durationMillis * index / total,
                        rpe = set.rpe?.takeIf { it in 1.0..10.0 },
                    )
                    importedSets++
                }
            }
            val note = (listOf(texts.sourceNote) + listOfNotNull(workout.source.note?.trim()?.takeIf { it.isNotEmpty() }))
                .filter { it.isNotBlank() }
                .joinToString("\n")
            sessions += BackupWorkoutSession(
                id = sessionId,
                startTime = workout.startMillis,
                endTime = workout.startMillis + durationMillis,
                durationSeconds = durationSeconds,
                name = workout.displayName(format),
                notes = note,
                planId = null,
                metaPlanId = null,
                isDeload = null,
            )
        }

        val merged = current.copy(
            exercises = exercises,
            workoutSessions = sessions,
            workoutSets = sets,
        )
        return ForeignImportMergeResult(
            payload = PersonalRecordRebuilder.rebuild(merged, affectedExerciseIds),
            workoutCount = plan.toImport.size,
            setCount = importedSets,
            createdExerciseCount = exercises.size - current.exercises.size,
            duplicateWorkoutCount = plan.duplicates.size,
        )
    }

    private fun plan(targets: Map<String, ExerciseImportTarget>): Plan {
        val existingByMinute = existingWorkoutsByMinute()
        val toImport = mutableListOf<PreparedWorkout>()
        val duplicates = mutableListOf<PreparedWorkout>()
        val newTargets = linkedMapOf<String, ExerciseImportTarget.NewExercise>()
        for (workout in workouts) {
            val resolved = workout.exercises.map { resolve(targets, it.key) }
            val existingIds = resolved.filterIsInstance<ExerciseImportTarget.Existing>().map { it.exerciseId }.toSet()
            val newKeys = resolved.filterIsInstance<ExerciseImportTarget.NewExercise>().map(::newExerciseKey).toSet()
            val isDuplicate = existingByMinute[minuteOf(workout.startMillis)].orEmpty().any { stored ->
                stored.setCount == workout.setCount && (
                    stored.setCountsPerExercise == workout.setCountsPerExercise || (
                        stored.exerciseIds.containsAll(existingIds) &&
                            stored.exerciseIds.size == existingIds.size + newKeys.size
                        )
                    )
            }
            if (isDuplicate) {
                duplicates += workout
            } else {
                toImport += workout
                resolved.filterIsInstance<ExerciseImportTarget.NewExercise>().forEach { target ->
                    newTargets.getOrPut(newExerciseKey(target)) { target }
                }
            }
        }
        return Plan(toImport, duplicates, newTargets)
    }

    private fun resolve(targets: Map<String, ExerciseImportTarget>, key: String): ExerciseImportTarget {
        val target = targets[key] ?: mappings.first { it.key == key }.match.target
        if (target is ExerciseImportTarget.Existing &&
            current.exercises.none { it.id == target.exerciseId && !SetLoad.isCardio(it.category) }
        ) {
            // An id that does not exist (stale UI state) or a cardio exercise falls back to the proposal.
            return mappings.first { it.key == key }.match.target
        }
        return target
    }

    /** A free name for a new exercise of [mapping]; see [ImportExerciseCatalog.freeName]. */
    private fun freeName(mapping: ForeignExerciseMapping, reserved: Set<String>): String =
        catalog.freeName(mapping.sourceName, mapping.equipment, mapping.isAssisted, reserved)

    private fun existingWorkoutsByMinute(): Map<Long, List<StoredWorkout>> {
        val setsBySession = current.workoutSets.groupBy { it.sessionId }
        return current.workoutSessions.map { session ->
            val sessionSets = setsBySession[session.id].orEmpty()
            minuteOf(session.startTime) to StoredWorkout(
                exerciseIds = sessionSets.map { it.exerciseId }.toSet(),
                setCount = sessionSets.size,
                setCountsPerExercise = sessionSets.groupingBy { it.exerciseId }.eachCount().values.sorted(),
            )
        }.groupBy({ it.first }, { it.second })
    }

    private class PreparedExercise(
        val key: String,
        val sourceName: String,
        val equipment: String?,
        val isAssisted: Boolean,
        val sets: List<ImportedSet>,
    )

    private class PreparedWorkout(
        val source: ImportedWorkout,
        val startMillis: Long,
        val exercises: List<PreparedExercise>,
    ) {
        val setCount: Int = exercises.sumOf { it.sets.size }

        /** Sets per foreign exercise, sorted: the shape of the workout, whatever it is mapped to. */
        val setCountsPerExercise: List<Int> =
            exercises.groupBy { it.key }.values.map { group -> group.sumOf { it.sets.size } }.sorted()

        fun displayName(format: ForeignImportFormat): String =
            listOfNotNull(source.name, source.routine).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: format.appName
    }

    private class StoredWorkout(val exerciseIds: Set<Long>, val setCount: Int, val setCountsPerExercise: List<Int>)

    private inner class Plan(
        val toImport: List<PreparedWorkout>,
        val duplicates: List<PreparedWorkout>,
        /** Every new-exercise target of the imported workouts, by name key. */
        val newExerciseTargets: Map<String, ExerciseImportTarget.NewExercise>,
    ) {
        /** The new exercises the merge creates: those whose name no exercise has yet. */
        val newExercisesToCreate: Map<String, ExerciseImportTarget.NewExercise>
            get() = newExerciseTargets.filterValues { catalog.existingExerciseFor(it.name) == null }
    }

    companion object {
        private const val MILLIS_PER_MINUTE = 60_000L

        /** Name, the source's equipment and whether the sets are assisted. */
        internal fun keyOf(name: String, equipment: String?, isAssisted: Boolean): String = buildString {
            append(BuiltInExerciseNameTable.matchKey(name))
            if (equipment != null) append(" · ").append(BuiltInExerciseNameTable.matchKey(equipment))
            if (isAssisted) append(" · assisted")
        }

        private fun newExerciseKey(target: ExerciseImportTarget.NewExercise): String =
            ImportExerciseCatalog.newExerciseKey(target)

        private fun minuteOf(millis: Long): Long = millis.floorDiv(MILLIS_PER_MINUTE)

        private fun skipReasonOf(reason: ImportWarningReason): ForeignImportSkipReason? = when (reason) {
            ImportWarningReason.NOT_COMPLETED -> ForeignImportSkipReason.NOT_COMPLETED
            ImportWarningReason.WRONG_COLUMN_COUNT,
            ImportWarningReason.ROW_OUTSIDE_WORKOUT,
            ImportWarningReason.UNKNOWN_LINE,
            ImportWarningReason.UNKNOWN_VALUE,
            -> ForeignImportSkipReason.UNREADABLE_LINE
            ImportWarningReason.INVALID_DATE -> ForeignImportSkipReason.INVALID_DATE
            ImportWarningReason.INVALID_DURATION -> null
            ImportWarningReason.INVALID_WEIGHT -> ForeignImportSkipReason.INVALID_WEIGHT
            ImportWarningReason.INVALID_REPS -> ForeignImportSkipReason.INVALID_REPS
            ImportWarningReason.IMPLAUSIBLE_VALUE -> ForeignImportSkipReason.IMPLAUSIBLE_VALUE
            ImportWarningReason.MISSING_EXERCISE -> ForeignImportSkipReason.MISSING_EXERCISE
            ImportWarningReason.EMPTY_WORKOUT -> ForeignImportSkipReason.EMPTY_WORKOUT
        }

        /**
         * The weight of [set] as Thrym stores it. In an exercise whose name says it is assisted, a
         * weight without a sign is the support as well ("Assisted Pull-Up", 40 kg).
         */
        internal fun storedWeightKg(set: ImportedSet, isAssisted: Boolean): Double {
            val support = set.assistedKg ?: set.weightKg?.takeIf { isAssisted }
            return if (support != null) {
                SetLoad.signedWeightKg(support, assistance = true)
            } else {
                (set.weightKg ?: 0.0).coerceAtLeast(0.0)
            }
        }
    }
}
