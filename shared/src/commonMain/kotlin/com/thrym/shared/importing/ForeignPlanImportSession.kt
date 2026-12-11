package com.thrym.shared.importing

import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.importing.ImportExerciseCatalog.Companion.toBackupExercise
import kotlinx.datetime.LocalDate

/**
 * Texts the plan import writes into plan names, in the app language: [dayLabel] is the word for
 * a training day ("Tag", "Day"). A day called "A" in plan "Push Pull" becomes the plan
 * "Push Pull · Tag 1: A".
 */
data class ForeignPlanImportTexts(val dayLabel: String)

/**
 * What the plan import leaves out or changes, grouped for the review. Codes, not texts: the
 * platforms word them. Counts are exercises, days, plans or lines, as the name says.
 */
enum class ForeignPlanImportNoteReason {
    /** Planned exercises with 0 sets: left out. */
    ZERO_SET_EXERCISES,

    /** Exercises with drop sets: Thrym plans have no drop-set targets, so only the work sets come over. */
    DROP_SETS_NOT_IMPORTED,

    /** Exercises with a time goal ("45 Sek"): Thrym plans have no time targets, so they get 10 reps. */
    TIME_GOALS_NOT_IMPORTED,

    /** Exercises without a goal: they get 10 reps. */
    MISSING_GOAL,

    /** Days without an importable exercise: left out. */
    EMPTY_DAYS,

    /** Plans without an importable day: left out, not offered for selection. Counted for the whole file. */
    EMPTY_PLANS,

    /** Lines or fields the reader does not understand. */
    UNREADABLE_LINES,
}

data class ForeignPlanImportNote(val reason: ForeignPlanImportNoteReason, val count: Int)

/**
 * One importable plan of the file, for the selection list. [index] identifies it in a selection;
 * plans keep the file order (Alpha Progression lists the newest first). [dayCount] and
 * [exerciseCount] count what the import would create: days and exercises with at least one set.
 */
data class ForeignPlanSummary(
    val index: Int,
    val name: String,
    val durationWeeks: Int?,
    val startDate: LocalDate?,
    val dayCount: Int,
    val exerciseCount: Int,
)

/** A [ForeignPlanSummary] in the review, with whether it is selected. */
data class ForeignPlanImportPlanRow(
    val index: Int,
    val name: String,
    val durationWeeks: Int?,
    val startDate: LocalDate?,
    val dayCount: Int,
    val exerciseCount: Int,
    val isSelected: Boolean,
)

/**
 * What importing the selected plans would create: [trainingPlanCount] Thrym plans (one per day),
 * [metaPlanCount] meta-plans (one per plan with more than one day), [planExerciseCount] exercises
 * in those plans and [newExerciseCount] new custom exercises. [notes] list what is left out or
 * changed, for the selected plans plus what concerns the whole file.
 */
data class ForeignPlanImportPreview(
    val format: ForeignImportFormat,
    val selectedPlanCount: Int,
    val trainingPlanCount: Int,
    val metaPlanCount: Int,
    val planExerciseCount: Int,
    val newExerciseCount: Int,
    val notes: List<ForeignPlanImportNote>,
)

/** The merged payload and what it adds. [trainingPlanNames] are the names of the new plans, in creation order. */
data class ForeignPlanImportMergeResult(
    val payload: BackupPayloadV1,
    val trainingPlanCount: Int,
    val metaPlanCount: Int,
    val planExerciseCount: Int,
    val createdExerciseCount: Int,
    val trainingPlanNames: List<String>,
    val metaPlanNames: List<String>,
)

/**
 * One import of training plans from another app (Alpha Progression's plan export), on top of the
 * current data [current]. The same logic serves Android and iOS:
 *
 * 1. [plans] lists the importable plans; [defaultSelection] is the newest (latest start date).
 * 2. [mappings] proposes a Thrym exercise per foreign exercise of the selected plans
 *    ([ExerciseMatcher]), as the workout import does.
 * 3. [preview] counts what the selected plans would create, [merge] returns [current] plus the
 *    new plans as one complete payload, which the platforms save in one transaction with a
 *    recovery point, like the workout import. Existing rows keep their ids and contents.
 *
 * Mapping to Thrym: a plan with several days becomes one training plan per day ("<plan> · Tag 1:
 * A") and a meta-plan named like the plan with the day plans in file order. A plan with one day
 * becomes one training plan named like the plan, without a meta-plan. A name an existing plan or
 * meta-plan has (or an earlier plan of the same import) gets " (2)", " (3)" … The plan's duration
 * and start date are not stored. Each exercise gets its sets as target sets, the goal's lower end
 * as target reps (10 for a time goal or no goal), 0 kg, the default rest and manual progression.
 * Drop sets are not taken over: Thrym's plan targets have no drop-set kind (see
 * [com.thrym.shared.plans.PlannedSets.valid]). Exercises with 0 sets, days without exercises and
 * plans without days are left out. "Superset n" becomes a superset group of the day, as the plan
 * editor stores them: consecutive exercises of the same label form a group (numbered 1, 2, … per
 * plan), a label on a single exercise is dropped. Importing a file twice creates its plans twice,
 * with numbered names.
 */
class ForeignPlanImportSession(
    val current: BackupPayloadV1,
    val parsed: ParsedPlanImport,
    private val assistedNameSuffix: String = "assisted",
) {
    val format: ForeignImportFormat get() = parsed.format

    private val matcher = ExerciseMatcher(current.exercises, parsed.format)
    private val catalog = ImportExerciseCatalog(current.exercises, assistedNameSuffix)
    private val prepared: List<PreparedPlan>
    private val fileNotes: Map<ForeignPlanImportNoteReason, Int>

    /** The importable plans, in file order. */
    val plans: List<ForeignPlanSummary>

    /** The newest plan: the latest start date, the first in the file when dates tie or are missing. */
    val defaultSelection: Set<Int>

    init {
        // Warnings belong to the plan whose lines they are in; the rest concern the whole file.
        val lineStarts = parsed.plans.map { it.sourceLine }
        fun planOf(line: Int?): Int? {
            if (line == null) return null
            val index = lineStarts.indexOfLast { it <= line }
            return index.takeIf { it >= 0 }
        }
        val warningsByPlan = parsed.warnings.groupBy { planOf(it.line) }

        val notes = mutableMapOf<ForeignPlanImportNoteReason, Int>()
        val importable = mutableListOf<PreparedPlan>()
        parsed.plans.forEachIndexed { sourceIndex, plan ->
            val planNotes = mutableMapOf<ForeignPlanImportNoteReason, Int>()
            fun note(reason: ForeignPlanImportNoteReason, count: Int = 1) {
                if (count > 0) planNotes[reason] = (planNotes[reason] ?: 0) + count
            }
            note(ForeignPlanImportNoteReason.UNREADABLE_LINES, warningsByPlan[sourceIndex].orEmpty().size)
            val days = plan.days.mapNotNull { day ->
                val exercises = day.exercises.mapNotNull { exercise ->
                    if (exercise.sets <= 0) {
                        note(ForeignPlanImportNoteReason.ZERO_SET_EXERCISES)
                        return@mapNotNull null
                    }
                    if (exercise.dropSets > 0) note(ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED)
                    val reps = when (val goal = exercise.goal) {
                        is ImportedPlanGoal.Reps -> goal.min.takeIf { it > 0 }
                        is ImportedPlanGoal.Seconds -> {
                            note(ForeignPlanImportNoteReason.TIME_GOALS_NOT_IMPORTED)
                            null
                        }
                        null -> {
                            note(ForeignPlanImportNoteReason.MISSING_GOAL)
                            null
                        }
                    } ?: DEFAULT_REPS
                    val name = exercise.name.trim()
                    val equipment = exercise.equipment?.trim()?.takeIf { it.isNotEmpty() }
                    PreparedExercise(
                        key = ForeignImportSession.keyOf(name, equipment, false),
                        sourceName = name,
                        equipment = equipment,
                        sets = exercise.sets,
                        reps = reps,
                        supersetNumber = exercise.supersetNumber,
                    )
                }
                if (exercises.isEmpty()) {
                    note(ForeignPlanImportNoteReason.EMPTY_DAYS)
                    null
                } else {
                    PreparedDay(day.number, day.name.trim(), exercises)
                }
            }
            if (days.isEmpty()) {
                // Not selectable: what it skipped counts for the file.
                notes[ForeignPlanImportNoteReason.EMPTY_PLANS] = (notes[ForeignPlanImportNoteReason.EMPTY_PLANS] ?: 0) + 1
                planNotes[ForeignPlanImportNoteReason.UNREADABLE_LINES]?.let { count ->
                    notes[ForeignPlanImportNoteReason.UNREADABLE_LINES] = (notes[ForeignPlanImportNoteReason.UNREADABLE_LINES] ?: 0) + count
                }
            } else {
                importable += PreparedPlan(importable.size, plan, days, planNotes)
            }
        }
        warningsByPlan[null]?.size?.takeIf { it > 0 }?.let { count ->
            notes[ForeignPlanImportNoteReason.UNREADABLE_LINES] = (notes[ForeignPlanImportNoteReason.UNREADABLE_LINES] ?: 0) + count
        }
        prepared = importable
        fileNotes = notes

        plans = prepared.map { plan ->
            ForeignPlanSummary(
                index = plan.index,
                name = plan.name,
                durationWeeks = plan.source.durationWeeks,
                startDate = plan.source.startDate,
                dayCount = plan.days.size,
                exerciseCount = plan.days.sumOf { it.exercises.size },
            )
        }
        defaultSelection = prepared.minWithOrNull(newestFirst)?.let { setOf(it.index) } ?: emptySet()
    }

    /** Only indexes of [plans]. */
    private fun valid(selection: Set<Int>): List<PreparedPlan> = prepared.filter { it.index in selection }

    /**
     * One entry per foreign exercise of the [selection] (name plus equipment), most sets first.
     * [ForeignExerciseMapping.setCount] counts the planned sets, [ForeignExerciseMapping.workoutCount]
     * the days it occurs in. Proposed new exercises have names no exercise has, and two never
     * propose the same.
     */
    fun mappings(selection: Set<Int>): List<ForeignExerciseMapping> {
        val byKey = linkedMapOf<String, MutableList<Pair<PreparedDay, PreparedExercise>>>()
        valid(selection).forEach { plan ->
            plan.days.forEach { day ->
                day.exercises.forEach { exercise -> byKey.getOrPut(exercise.key) { mutableListOf() } += day to exercise }
            }
        }
        val reservedNames = mutableSetOf<String>()
        return byKey.map { (key, occurrences) ->
            val first = occurrences.first().second
            ForeignExerciseMapping(
                key = key,
                sourceName = first.sourceName,
                equipment = first.equipment,
                setCount = occurrences.sumOf { it.second.sets },
                workoutCount = occurrences.map { it.first }.distinct().size,
                isAssisted = false,
                match = matcher.match(first.sourceName, first.equipment),
            )
        }.sortedWith(compareByDescending<ForeignExerciseMapping> { it.setCount }.thenBy { it.displayName.lowercase() })
            .map { mapping ->
                val target = mapping.match.target as? ExerciseImportTarget.NewExercise ?: return@map mapping
                val name = catalog.freeName(mapping.sourceName, mapping.equipment, false, reservedNames)
                reservedNames += BuiltInExerciseNameTable.matchKey(name)
                mapping.copy(match = mapping.match.copy(target = target.copy(name = name)))
            }
    }

    /**
     * A new custom exercise for the mapping [key] of [selection], prefilled with the source name
     * and guessed muscle group and category, for "create as custom exercise".
     */
    fun newExerciseProposal(selection: Set<Int>, key: String): ExerciseImportTarget.NewExercise? {
        val all = mappings(selection)
        val mapping = all.firstOrNull { it.key == key } ?: return null
        (mapping.match.target as? ExerciseImportTarget.NewExercise)?.let { return it }
        val otherProposals = all.filter { it.key != key }
            .mapNotNull { (it.match.target as? ExerciseImportTarget.NewExercise)?.name }
            .map(BuiltInExerciseNameTable::matchKey)
            .toSet()
        return matcher.proposeNewExercise(mapping.sourceName, mapping.equipment)
            .copy(name = catalog.freeName(mapping.sourceName, mapping.equipment, false, otherProposals))
    }

    /** Null if [name] can be used for a new exercise of this import. */
    fun newExerciseNameProblem(name: String): NewExerciseNameProblem? = catalog.nameProblem(name)

    /** The same import on top of [newCurrent]. Plan indexes and mapping keys stay the same. */
    fun rebasedOn(newCurrent: BackupPayloadV1): ForeignPlanImportSession =
        ForeignPlanImportSession(newCurrent, parsed, assistedNameSuffix)

    /**
     * What importing [selection] with [targets] would create. A key missing in [targets] falls
     * back to its proposal.
     */
    fun preview(selection: Set<Int>, targets: Map<String, ExerciseImportTarget>): ForeignPlanImportPreview {
        val plans = valid(selection)
        val resolved = resolveAll(plans, targets)
        val newExercises = resolved.values.filterIsInstance<ExerciseImportTarget.NewExercise>()
            .filter { catalog.existingExerciseFor(it.name) == null }
            .map(ImportExerciseCatalog::newExerciseKey)
            .toSet()
        val notes = fileNotes.toMutableMap()
        plans.forEach { plan -> plan.notes.forEach { (reason, count) -> notes[reason] = (notes[reason] ?: 0) + count } }
        return ForeignPlanImportPreview(
            format = format,
            selectedPlanCount = plans.size,
            trainingPlanCount = plans.sumOf { it.days.size },
            metaPlanCount = plans.count { it.days.size > 1 },
            planExerciseCount = plans.sumOf { plan -> plan.days.sumOf { it.exercises.size } },
            newExerciseCount = newExercises.size,
            notes = ForeignPlanImportNoteReason.entries.mapNotNull { reason ->
                notes[reason]?.takeIf { it > 0 }?.let { ForeignPlanImportNote(reason, it) }
            },
        )
    }

    /**
     * [current] plus the plans of [selection]: the new custom exercises, one training plan per
     * day and a meta-plan per plan with more than one day, with new ids above all existing ones.
     * Plans are created oldest first, so the newest plan of the file is the newest in Thrym.
     * Within a plan the first day gets the latest creation time: Android lists plans newest first,
     * so the days then read Tag 1, Tag 2, … from the top. [nowMillis] is the creation time.
     */
    fun merge(
        selection: Set<Int>,
        targets: Map<String, ExerciseImportTarget>,
        texts: ForeignPlanImportTexts,
        nowMillis: Long,
    ): ForeignPlanImportMergeResult {
        val plans = valid(selection).sortedWith(newestFirst).reversed()
        val resolved = resolveAll(plans, targets)

        val exercises = current.exercises.toMutableList()
        var nextExerciseId = (exercises.maxOfOrNull { it.id } ?: 0L) + 1L
        val exerciseIdByKey = mutableMapOf<String, Long>()
        val newExerciseIds = mutableMapOf<String, Long>()
        for ((key, target) in resolved) {
            exerciseIdByKey[key] = when (target) {
                is ExerciseImportTarget.Existing -> target.exerciseId
                is ExerciseImportTarget.NewExercise -> newExerciseIds.getOrPut(ImportExerciseCatalog.newExerciseKey(target)) {
                    catalog.existingExerciseFor(target.name)?.id ?: nextExerciseId++.also { id ->
                        exercises += ImportExerciseCatalog.sanitize(target).toBackupExercise(id)
                    }
                }
            }
        }

        val usedNames = (current.trainingPlans.map { it.name } + current.metaTrainingPlans.map { it.name })
            .map(::nameKey)
            .toMutableSet()
        fun uniqueName(base: String): String {
            val name = generateSequence(1) { it + 1 }
                .map { number -> if (number == 1) base else "$base ($number)" }
                .first { nameKey(it) !in usedNames }
            usedNames += nameKey(name)
            return name
        }

        val trainingPlans = current.trainingPlans.toMutableList()
        val planExercises = current.planExercises.toMutableList()
        val metaPlans = current.metaTrainingPlans.toMutableList()
        val metaItems = current.metaPlanItems.toMutableList()
        var nextPlanId = (trainingPlans.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextPlanExerciseId = (planExercises.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextMetaPlanId = (metaPlans.maxOfOrNull { it.id } ?: 0L) + 1L
        var nextMetaItemId = (metaItems.maxOfOrNull { it.id } ?: 0L) + 1L
        var createdAt = nowMillis
        val planNames = mutableListOf<String>()
        val metaNames = mutableListOf<String>()
        var exerciseCount = 0

        fun createPlan(name: String, day: PreparedDay, planCreatedAt: Long): Long {
            val planId = nextPlanId++
            trainingPlans += BackupTrainingPlan(planId, name, planCreatedAt)
            planNames += name
            val groups = supersetGroups(day.exercises)
            day.exercises.forEachIndexed { index, exercise ->
                planExercises += BackupPlanExercise(
                    id = nextPlanExerciseId++,
                    planId = planId,
                    exerciseId = exerciseIdByKey.getValue(exercise.key),
                    orderIndex = index,
                    supersetGroupId = groups[index],
                    targetSets = exercise.sets,
                    targetReps = exercise.reps,
                    targetWeightKg = 0.0,
                )
                exerciseCount++
            }
            return planId
        }

        for (plan in plans) {
            val planName = plan.name.ifEmpty { format.appName }
            if (plan.days.size == 1) {
                createPlan(uniqueName(planName), plan.days.single(), createdAt++)
                continue
            }
            val metaName = uniqueName(planName)
            val firstCreatedAt = createdAt
            createdAt += plan.days.size
            val dayPlanIds = plan.days.mapIndexed { index, day ->
                createPlan(
                    uniqueName("$planName · ${dayName(day, texts)}"),
                    day,
                    firstCreatedAt + (plan.days.size - 1 - index),
                )
            }
            val metaPlanId = nextMetaPlanId++
            metaPlans += BackupMetaTrainingPlan(metaPlanId, metaName, createdAt++)
            metaNames += metaName
            dayPlanIds.forEachIndexed { index, planId ->
                metaItems += BackupMetaPlanItem(nextMetaItemId++, metaPlanId, planId, index)
            }
        }

        return ForeignPlanImportMergeResult(
            payload = current.copy(
                exercises = exercises,
                trainingPlans = trainingPlans,
                planExercises = planExercises,
                metaTrainingPlans = metaPlans,
                metaPlanItems = metaItems,
            ),
            trainingPlanCount = planNames.size,
            metaPlanCount = metaNames.size,
            planExerciseCount = exerciseCount,
            createdExerciseCount = exercises.size - current.exercises.size,
            trainingPlanNames = planNames,
            metaPlanNames = metaNames,
        )
    }

    /** The target of every exercise key of [plans]: from [targets], else the proposal. */
    private fun resolveAll(
        plans: List<PreparedPlan>,
        targets: Map<String, ExerciseImportTarget>,
    ): Map<String, ExerciseImportTarget> {
        val keys = plans.flatMap { plan -> plan.days.flatMap { day -> day.exercises.map { it.key } } }.distinct()
        val proposals by lazy { mappings(plans.map { it.index }.toSet()).associate { it.key to it.match.target } }
        val ids = current.exercises.map { it.id }.toSet()
        return keys.associateWith { key ->
            val chosen = targets[key]
            // An id that does not exist (stale UI state) falls back to the proposal.
            if (chosen == null || (chosen is ExerciseImportTarget.Existing && chosen.exerciseId !in ids)) {
                proposals.getValue(key)
            } else {
                chosen
            }
        }
    }

    private class PreparedExercise(
        val key: String,
        val sourceName: String,
        val equipment: String?,
        val sets: Int,
        val reps: Int,
        val supersetNumber: Int?,
    )

    private class PreparedDay(val number: Int, val name: String, val exercises: List<PreparedExercise>)

    private class PreparedPlan(
        val index: Int,
        val source: ImportedPlan,
        val days: List<PreparedDay>,
        val notes: Map<ForeignPlanImportNoteReason, Int>,
    ) {
        val name: String get() = source.name.trim()
    }

    companion object {
        /** The plan editor's default target reps for a new exercise. */
        const val DEFAULT_REPS = 10

        private val DAY_PREFIX = Regex("""^(?:tag|day)\s*\d+""", RegexOption.IGNORE_CASE)

        /** Latest start date first; without a date last; ties keep the file order. */
        private val newestFirst: Comparator<PreparedPlan> =
            compareByDescending<PreparedPlan, LocalDate?>(nullsFirst()) { it.source.startDate }.thenBy { it.index }

        private fun nameKey(name: String): String = name.trim().lowercase()

        /**
         * The day part of a plan name: the source's day name, with "Tag n: " in front unless it
         * already starts with a day number ("Tag 1-Oberkörper", "Day 2"). Without a name, "Tag n".
         */
        internal fun dayName(number: Int, name: String, texts: ForeignPlanImportTexts): String {
            val trimmed = name.trim()
            val label = texts.dayLabel.trim()
            return when {
                trimmed.isEmpty() -> "$label $number"
                DAY_PREFIX.containsMatchIn(trimmed) -> trimmed
                label.isNotEmpty() && Regex("""^${Regex.escape(label)}\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) -> trimmed
                else -> "$label $number: $trimmed"
            }
        }

        private fun dayName(day: PreparedDay, texts: ForeignPlanImportTexts): String = dayName(day.number, day.name, texts)

        /**
         * Superset groups as the plan editor stores them: runs of consecutive exercises with the
         * same label and at least two members get 1, 2, … in order; everything else none.
         */
        private fun supersetGroups(exercises: List<PreparedExercise>): List<Int?> {
            val groups = MutableList<Int?>(exercises.size) { null }
            var next = 1
            var start = 0
            while (start < exercises.size) {
                val label = exercises[start].supersetNumber
                var end = start + 1
                while (end < exercises.size && label != null && exercises[end].supersetNumber == label) end++
                if (label != null && end - start >= 2) {
                    val group = next++
                    for (index in start until end) groups[index] = group
                }
                start = end
            }
            return groups
        }
    }
}
