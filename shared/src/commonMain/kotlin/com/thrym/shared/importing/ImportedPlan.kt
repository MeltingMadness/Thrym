package com.thrym.shared.importing

import kotlinx.datetime.LocalDate

/**
 * One training plan read from another app's plan export, before it is matched to Thrym
 * exercises or saved. It keeps what the source says: [name] without the duration, the duration in
 * weeks and the start date (Thrym stores neither), and the days in file order. [sourceLine] is the
 * 1-based line of the plan line.
 */
data class ImportedPlan(
    val name: String,
    val durationWeeks: Int?,
    val startDate: LocalDate?,
    val days: List<ImportedPlanDay>,
    val sourceLine: Int,
)

/**
 * One day of an [ImportedPlan]: "Tag 2 · Beine" is [number] 2 with [name] "Beine". [name] is
 * empty when the source gives none. [number] is the source's own number; it may repeat or skip.
 */
data class ImportedPlanDay(
    val number: Int,
    val name: String,
    val exercises: List<ImportedPlanExercise>,
    val sourceLine: Int,
)

/** The goal of a planned exercise: repetitions (a range keeps both ends) or a time. */
sealed interface ImportedPlanGoal {
    data class Reps(val min: Int, val max: Int = min) : ImportedPlanGoal
    data class Seconds(val min: Int, val max: Int = min) : ImportedPlanGoal
}

/**
 * One planned exercise of an [ImportedPlanDay], named as the source names it. [equipment] is the
 * source's equipment ("Langhantel"), [supersetNumber] the source's superset label within the day
 * ("Superset 1" is 1), [sets] the number of work sets (0 occurs), [dropSets] the drop sets the
 * source adds, [goal] the repetition or time goal (null when the line has none). [position] is
 * the source's own number ("3." is 3).
 */
data class ImportedPlanExercise(
    val position: Int,
    val name: String,
    val equipment: String?,
    val supersetNumber: Int?,
    val sets: Int,
    val dropSets: Int,
    val goal: ImportedPlanGoal?,
    val sourceLine: Int,
)

/** What a plan parser read: the plans in file order, plus everything it skipped. */
data class ParsedPlanImport(
    val format: ForeignImportFormat,
    val plans: List<ImportedPlan>,
    val warnings: List<ImportWarning>,
)
