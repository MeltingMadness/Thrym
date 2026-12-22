package com.thrym.app.presentation.plans

import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.workout.SetLoad
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** One row of [SetTargetsDraft], with its numbers as text so that no keystroke is lost. */
@Serializable
data class SetDraft(
    val kind: String = "NORMAL",
    val weight: String = "0",
    val reps: String = "10",
    /** [weight] is the support, see [SetLoad]; it stays as prefilled while typing. */
    val assistance: Boolean = false,
    /** Where [weight] comes from; it counts exactly as stored until the text changes. */
    val prefilled: PrefilledWeight? = null,
    /** [percent] of a training max counts instead of [weight]. */
    val usesPercent: Boolean = false,
    val percent: String = "",
    /** The exercise whose training max counts; null is the own one. */
    val referenceId: Long? = null,
    val amrap: Boolean = false,
    /** Program week from 1; null is every week. */
    val week: Int? = null
) {
    val isWorkSet: Boolean get() = kind != "WARMUP"
}

/** The [text] a stored weight was prefilled with. It is rounded, [weightKg] is not. */
@Serializable
data class PrefilledWeight(val text: String, val weightKg: Double)

sealed interface SetTargetsResult {
    data class Valid(val sets: List<PlannedSet>) : SetTargetsResult

    /** [week] is the one the message names and the form should show. */
    data class Invalid(val problem: SetTargetsProblem, val week: Int? = null) : SetTargetsResult
}

enum class SetTargetsProblem { VALUES, PERCENT, WEEK_GAP, WEEK_EMPTY }

/**
 * The form of the individual set targets of one exercise. [weekCount] is 0 while every week has the
 * same sets; the form then has no weeks at all.
 */
@Serializable
data class SetTargetsDraft(
    val rows: List<SetDraft>,
    val weekCount: Int = 0,
    val selectedWeek: Int = 1
) {
    /** Indices in [rows] of the sets that belong to the selected week. */
    val visibleRows: List<Int> get() = rows.indices.filter { rows[it].week.let { week -> week == null || week == selectedWeek } }

    val usesPercent: Boolean get() = rows.any { it.usesPercent }

    /** The other exercises whose training max counts. */
    val referenceIds: List<Long> get() = rows.filter { it.usesPercent }.mapNotNull { it.referenceId }.distinct()

    val canAddSet: Boolean get() = rows.size < MAX_SETS

    /** A new week copies the last one, so that there has to be room for its sets. */
    val canAddWeek: Boolean
        get() = weekCount < PlannedSets.MAX_WEEKS && rows.isNotEmpty() && withWeeks().let { it.rows.size + it.rowsOfLastWeek().size <= MAX_SETS }

    fun update(index: Int, change: (SetDraft) -> SetDraft) =
        copy(rows = rows.mapIndexed { i, row -> if (i == index) change(row) else row })

    fun setKind(index: Int, kind: String) =
        update(index) { row -> row.copy(kind = kind).let { if (it.isWorkSet) it else it.copy(amrap = false) } }

    fun remove(index: Int) = copy(rows = rows.filterIndexed { i, _ -> i != index })

    /** Behind the last set of the selected week, with its values. */
    fun addWorkSet(category: String): SetTargetsDraft {
        val last = visibleRows.lastOrNull()
        val row = last?.let { rows[it].copy(kind = "NORMAL", amrap = false) }
            ?: rows.lastOrNull()?.copy(kind = "NORMAL", amrap = false)
            ?: SetDraft(assistance = SetLoad.isAssisted(category))
        return insert((last ?: rows.lastIndex) + 1, row)
    }

    /** In front of the first set of the selected week. */
    fun addWarmUp(category: String): SetTargetsDraft {
        val first = visibleRows.firstOrNull()
        val row = SetDraft(
            kind = "WARMUP",
            assistance = SetLoad.warmUpEntersAssistance(category, first?.let { rows[it].assistance } == true),
            usesPercent = first?.let { rows[it].usesPercent } == true,
            referenceId = first?.let { rows[it].referenceId }
        )
        return insert(first ?: rows.size, row)
    }

    private fun insert(position: Int, row: SetDraft) = copy(
        rows = rows.take(position) + row.copy(week = if (weekCount == 0) null else selectedWeek) + rows.drop(position)
    )

    fun usePercent(usesPercent: Boolean) = copy(rows = rows.map { it.copy(usesPercent = usesPercent) })

    fun useReference(exerciseId: Long?) = copy(rows = rows.map { it.copy(referenceId = exerciseId) })

    /** The first week to add turns the sets there are into week 1. */
    fun addWeek(): SetTargetsDraft {
        if (!canAddWeek) return this
        val current = withWeeks()
        val added = current.weekCount + 1
        return SetTargetsDraft(current.rows + current.rowsOfLastWeek().map { it.copy(week = added) }, added, added)
    }

    /** The weeks behind move up. A single week that is left counts for every week. */
    fun removeWeek(week: Int): SetTargetsDraft {
        if (week !in 1..weekCount) return this
        val left = rows.filter { it.week != week }.map { row ->
            if (row.week != null && row.week > week) row.copy(week = row.week - 1) else row
        }
        val count = weekCount - 1
        return if (count <= 1) SetTargetsDraft(left.map { it.copy(week = null) })
        else SetTargetsDraft(left, count, selectedWeek.coerceAtMost(count))
    }

    private fun withWeeks() =
        if (weekCount > 0) this else SetTargetsDraft(rows.map { it.copy(week = 1) }, weekCount = 1)

    private fun rowsOfLastWeek() = rows.filter { it.week == weekCount }

    /** The targets to store for the exercise [ownExerciseId], or the first problem. */
    fun toTargets(ownExerciseId: Long, unit: UnitSystem): SetTargetsResult {
        val sets = rows.map { row ->
            val week = row.week ?: selectedWeek
            val reps = WeightFormatting.parseInputNumber(row.reps)?.takeIf { it % 1.0 == 0.0 && it in 1.0..MAX_REPS }?.toInt()
                ?: return SetTargetsResult.Invalid(SetTargetsProblem.VALUES, week)
            val plain = PlannedSet(kind = row.kind, reps = reps, amrap = row.amrap, week = row.week)
            if (row.usesPercent) {
                val percent = WeightFormatting.parseInputNumber(row.percent)?.takeIf(PlannedSets::isValidPercent)
                    ?: return SetTargetsResult.Invalid(SetTargetsProblem.PERCENT, week)
                plain.copy(percent = percent, percentOfExerciseId = row.referenceId?.takeIf { it != ownExerciseId })
            } else {
                val untouched = row.prefilled?.takeIf { it.text == row.weight }
                if (untouched != null) return@map plain.copy(weightKg = untouched.weightKg)
                val entered = WeightFormatting.parseInputNumber(row.weight)?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: return SetTargetsResult.Invalid(SetTargetsProblem.VALUES, week)
                plain.copy(weightKg = SetLoad.signedWeightKg(WeightFormatting.convertToKg(entered, unit), row.assistance))
            }
        }
        (1..weekCount).forEach { week ->
            when {
                PlannedSets.forWeek(sets, week).none { it.isWorkSet } ->
                    return SetTargetsResult.Invalid(SetTargetsProblem.WEEK_EMPTY, week)
                // Sets of every week alone do not make it a week of its own.
                sets.none { it.week == week } -> return SetTargetsResult.Invalid(SetTargetsProblem.WEEK_GAP, week)
            }
        }
        return if (sets.isNotEmpty() && PlannedSets.valid(sets)) SetTargetsResult.Valid(sets)
        else SetTargetsResult.Invalid(SetTargetsProblem.VALUES)
    }

    companion object {
        private const val MAX_SETS = 100
        private const val MAX_REPS = 1000.0

        fun of(sets: List<PlannedSet>, category: String, unit: UnitSystem, locale: Locale) = SetTargetsDraft(
            rows = sets.map { set ->
                val weight = WeightFormatting.formatInputNumber(
                    WeightFormatting.convertToDisplay(SetLoad.enteredKg(set.weightKg), unit), locale = locale
                )
                SetDraft(
                    kind = set.kind,
                    weight = weight,
                    prefilled = PrefilledWeight(weight, set.weightKg),
                    reps = set.reps.toString(),
                    assistance = SetLoad.entersAssistance(category, set.weightKg),
                    usesPercent = set.percent != null,
                    percent = set.percent?.let { WeightFormatting.formatInputNumber(it, 1, locale) }.orEmpty(),
                    referenceId = set.percentOfExerciseId,
                    amrap = set.amrap,
                    week = set.week
                )
            },
            weekCount = sets.maxOfOrNull { it.week ?: 0 } ?: 0
        )
    }
}

/** The open form for the individual sets of one exercise. The plan draft changes only on applying it. */
@Serializable
data class SetTargetsEditorUi(
    val exerciseIndex: Int,
    val draft: SetTargetsDraft,
    /** The unit of the weights in [draft]. */
    val unitSystem: UnitSystem,
    /** What was wrong at the last attempt to apply it. */
    @Transient
    val problem: SetTargetsResult.Invalid? = null
)

/** The form for this row: the stored sets, or the simple target as equal sets. */
internal fun PlanExerciseUi.setTargetsDraft(locale: Locale): SetTargetsDraft {
    val sets = planExercise.setTargets.ifEmpty {
        List((targetSetsInput.toIntOrNull() ?: 3).coerceIn(1, 100)) {
            // The stored weight follows the field while typing, without the rounding of its prefill.
            PlannedSet(reps = targetRepsInput.toIntOrNull() ?: 10, weightKg = planExercise.targetWeightKg)
        }
    }
    return SetTargetsDraft.of(sets, exercise.category.name, targetWeightInputUnit, locale)
}
