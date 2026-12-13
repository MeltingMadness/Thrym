package com.thrym.shared.plans.templates

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.MetaPlanNames
import com.thrym.shared.plans.NewTrainingPlan
import com.thrym.shared.plans.PlanGraphBuilder
import com.thrym.shared.plans.PlanNameAllocator
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.CURRENT_PROGRESSION_RULE_REVISION
import com.thrym.shared.progression.KG_TO_LB
import com.thrym.shared.progression.ProgressionSchemes
import com.thrym.shared.store.DefaultExerciseCatalog

/**
 * The texts an installed template stores, in the app language at that moment: the [title] and
 * for a template with several workouts the name of every [PlanTemplateWorkout.dayCode] in
 * [days]. They are plan names like any other afterwards and do not follow the language.
 */
data class PlanTemplateNames(
    val title: String,
    val days: Map<String, String>,
)

/**
 * [payload] is the complete new graph; the lists name the rows that differ from the old one, for
 * a platform that writes single rows. Exactly one plan and no [metaPlan] for a template with one
 * workout, otherwise one plan per workout in training order.
 */
data class PlanTemplateInstallResult(
    val payload: BackupPayloadV1,
    val trainingPlans: List<BackupTrainingPlan>,
    val planExercises: List<BackupPlanExercise>,
    val metaPlan: BackupMetaTrainingPlan?,
    val metaPlanItems: List<BackupMetaPlanItem>,
    /** Built-in exercises the data no longer had. */
    val addedExercises: List<BackupExercise>,
    /** Archived built-in exercises that are active again. */
    val reactivatedExercises: List<BackupExercise>,
) {
    /** The stored title, with a number if the plain one was taken. */
    val title: String get() = metaPlan?.name ?: trainingPlans.single().name
}

/**
 * Creates independent plans from a [PlanTemplate]. Pure: current graph in, new graph out, so iOS
 * runs it inside a store transaction and Android inside a Room transaction.
 */
object PlanTemplateInstaller {
    private const val BACKOFF_PERCENT = 10.0

    /** The training max schemes have their own rules, still in the first revision. */
    private const val TRAINING_MAX_RULE_REVISION = 1

    /**
     * [payload] plus the plans of the template [templateId], created at [nowMillis]. Weights
     * stay 0.0 ("not set yet"); [unit] decides between kg and lb steps. Of [payload] only the
     * exercises, plans and meta-plans matter. A missing training max is no matter of the template:
     * the first start asks for it.
     *
     * @throws IllegalArgumentException for an unknown template, a blank title or a missing day name
     */
    fun install(
        payload: BackupPayloadV1,
        templateId: String,
        names: PlanTemplateNames,
        unit: UnitSystem,
        nowMillis: Long,
    ): PlanTemplateInstallResult {
        val template = requireNotNull(PlanTemplateCatalog.find(templateId)) { "Unknown plan template $templateId" }
        val baseTitle = names.title.trim()
        require(baseTitle.isNotEmpty()) { "Plan template $templateId has no title" }
        if (template.isMetaPlan) {
            template.workouts.forEach { workout ->
                require(!names.days[workout.dayCode].isNullOrBlank()) {
                    "Plan template $templateId has no name for the day ${workout.dayCode}"
                }
            }
        }

        val exercises = ExerciseResolver(payload.exercises)
        val builder = PlanGraphBuilder(payload, nowMillis)
        val title = builder.names.uniqueName(baseTitle) { planNames(template, it, names) }
        val planExercises = template.workouts.map { workout ->
            workout.exercises.map { it.toPlanExercise(exercises, unit) }
        }
        if (template.isMetaPlan) {
            builder.addMetaPlan(title, planNames(template, title, names).zip(planExercises, ::NewTrainingPlan))
        } else {
            builder.addPlan(NewTrainingPlan(title, planExercises.single()))
        }

        return PlanTemplateInstallResult(
            payload = builder.build().copy(exercises = exercises.all),
            trainingPlans = builder.trainingPlans,
            planExercises = builder.planExercises,
            metaPlan = builder.metaTrainingPlans.singleOrNull(),
            metaPlanItems = builder.metaPlanItems,
            addedExercises = exercises.added,
            reactivatedExercises = exercises.reactivated,
        )
    }

    /**
     * Whether [install] would number the title because a plan or meta-plan of that name exists;
     * the platforms then ask before adding another copy. [existingNames] are the names of all
     * plans and meta-plans.
     */
    fun isTitleTaken(template: PlanTemplate, names: PlanTemplateNames, existingNames: List<String>): Boolean {
        val title = names.title.trim()
        return PlanNameAllocator(existingNames).uniqueName(title) { planNames(template, it, names) } != title
    }

    /** Names of the plans below [title]. All carry its number, so `MetaPlanNames` shortens them. */
    private fun planNames(template: PlanTemplate, title: String, names: PlanTemplateNames): List<String> =
        if (!template.isMetaPlan) {
            emptyList()
        } else {
            template.workouts.map { MetaPlanNames.subPlanName(title, names.days[it.dayCode].orEmpty().trim()) }
        }

    private fun PlanTemplateExercise.toPlanExercise(exercises: ExerciseResolver, unit: UnitSystem): BackupPlanExercise {
        val exerciseId = exercises.idFor(exerciseName)
        val trainingMaxId = trainingMaxOf?.let(exercises::idFor)
        val targets = setTargets.map {
            PlannedSet(
                reps = it.reps, percent = it.percent, percentOfExerciseId = trainingMaxId, amrap = it.amrap, week = it.week,
            )
        }
        return BackupPlanExercise(
            id = 0L,
            planId = 0L,
            exerciseId = exerciseId,
            orderIndex = 0,
            supersetGroupId = supersetGroup,
            targetSets = sets,
            targetReps = minReps,
            targetWeightKg = 0.0,
            progression = progression(unit),
            restSeconds = restSeconds,
            setTargets = PlannedSets.withoutOwnReference(targets, exerciseId),
        )
    }

    private fun PlanTemplateExercise.progression(unit: UnitSystem): BackupProgressionConfig {
        // The defaults are the manual scheme; it must not carry any other field.
        if (scheme == PlanTemplateScheme.MANUAL) return BackupProgressionConfig()
        val step = when (unit) {
            UnitSystem.METRIC -> if (increment == PlanTemplateIncrement.LARGE) 5.0 else 2.5
            UnitSystem.IMPERIAL -> if (increment == PlanTemplateIncrement.LARGE) 10.0 else 5.0
        }
        val isDouble = scheme == PlanTemplateScheme.DOUBLE
        return BackupProgressionConfig(
            scheme = scheme.name,
            incrementValue = step,
            incrementUnit = unit.name,
            incrementKg = if (unit == UnitSystem.IMPERIAL) step / KG_TO_LB else step,
            minReps = minReps.takeIf { isDouble },
            maxReps = maxReps.takeIf { isDouble },
            targetTotalReps = totalRepsTarget?.toLong(),
            stallThreshold = stallThreshold,
            backoffPercent = BACKOFF_PERCENT,
            ruleRevision = if (ProgressionSchemes.isTrainingMax(scheme.name)) {
                TRAINING_MAX_RULE_REVISION
            } else {
                CURRENT_PROGRESSION_RULE_REVISION
            },
        )
    }

    /**
     * Finds the stored exercise behind a canonical name. Ids differ between installations, and
     * iOS lets users rename or delete built-ins, so in this order:
     * 1. an active exercise with the canonical, English or an alias name, built-ins first;
     * 2. an archived built-in with such a name, which becomes active again;
     * 3. the row of the default catalog, added with a new id.
     *
     * Known limit: a built-in with a name of the user's own is not recognized and is added again.
     */
    private class ExerciseResolver(private val existing: List<BackupExercise>) {
        val added = mutableListOf<BackupExercise>()
        val reactivated = mutableListOf<BackupExercise>()
        private val byKey = existing.groupBy { BuiltInExerciseNameTable.matchKey(it.name) }
        private val idByCanonicalName = mutableMapOf<String, Long>()
        private var nextId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L

        val all: List<BackupExercise>
            get() {
                val changed = reactivated.associateBy { it.id }
                return existing.map { changed[it.id] ?: it } + added
            }

        fun idFor(canonicalName: String): Long = idByCanonicalName.getOrPut(canonicalName) { resolve(canonicalName) }

        private fun resolve(canonicalName: String): Long {
            val entry = requireNotNull(BuiltInExerciseNameTable.forCanonicalName(canonicalName)) {
                "$canonicalName is not a built-in exercise"
            }
            // allNames starts with the canonical name, so it wins among equals.
            val candidates = entry.allNames.flatMap { byKey[BuiltInExerciseNameTable.matchKey(it)].orEmpty() }
            val active = candidates.filter { !it.isArchived }
            (active.firstOrNull { !it.isCustom } ?: active.firstOrNull())?.let { return it.id }
            candidates.firstOrNull { !it.isCustom }?.let { archived ->
                reactivated += archived.copy(isArchived = false)
                return archived.id
            }
            val row = DefaultExerciseCatalog.exercises().first { it.name == canonicalName }.copy(id = nextId++)
            added += row
            return row.id
        }
    }
}
