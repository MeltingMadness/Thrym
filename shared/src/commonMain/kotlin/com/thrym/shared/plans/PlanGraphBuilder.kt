package com.thrym.shared.plans

import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupTrainingPlan

/**
 * Names for new plans and meta-plans that no plan or meta-plan has yet, ignoring case and
 * surrounding whitespace. A taken name gets " (2)", " (3)", …
 */
internal class PlanNameAllocator(existingNames: Collection<String>) {
    private val usedKeys = existingNames.map(::key).toMutableSet()

    /**
     * The first free variant of [base], which is then taken. With [derivedNames] a variant is
     * only free if every name derived from it is free as well; those are then taken too.
     */
    fun uniqueName(base: String, derivedNames: (String) -> List<String> = { emptyList() }): String {
        val name = generateSequence(1) { it + 1 }
            .map { number -> if (number == 1) base else "$base ($number)" }
            .first { candidate -> (derivedNames(candidate) + candidate).none { key(it) in usedKeys } }
        (derivedNames(name) + name).mapTo(usedKeys, ::key)
        return name
    }

    private fun key(name: String): String = name.trim().lowercase()
}

/** A plan to create. Of [exercises] the ids, plan id and order index are still to be assigned. */
internal class NewTrainingPlan(val name: String, val exercises: List<BackupPlanExercise>)

/**
 * Collects new plans and meta-plans on top of [current]: ids above all existing ones, free names
 * ([names]) and creation times from [nowMillis] on. Shared by the plan import and the plan
 * templates. Pure: [build] returns the new graph, nothing is written.
 */
internal class PlanGraphBuilder(private val current: BackupPayloadV1, nowMillis: Long) {
    val names = PlanNameAllocator(current.trainingPlans.map { it.name } + current.metaTrainingPlans.map { it.name })

    /** The new rows only. */
    val trainingPlans = mutableListOf<BackupTrainingPlan>()
    val planExercises = mutableListOf<BackupPlanExercise>()
    val metaTrainingPlans = mutableListOf<BackupMetaTrainingPlan>()
    val metaPlanItems = mutableListOf<BackupMetaPlanItem>()

    private var nextPlanId = current.trainingPlans.nextId { it.id }
    private var nextPlanExerciseId = current.planExercises.nextId { it.id }
    private var nextMetaPlanId = current.metaTrainingPlans.nextId { it.id }
    private var nextMetaItemId = current.metaPlanItems.nextId { it.id }
    private var createdAt = nowMillis

    /** Adds a standalone plan and returns its id. */
    fun addPlan(plan: NewTrainingPlan): Long = insertPlan(plan, createdAt++)

    /**
     * Adds a meta-plan with one new plan per day and returns its id. The first day gets the
     * latest creation time of the days: Android lists plans newest first, so they read in order.
     */
    fun addMetaPlan(name: String, days: List<NewTrainingPlan>): Long {
        val firstCreatedAt = createdAt
        createdAt += days.size
        val dayPlanIds = days.mapIndexed { index, day -> insertPlan(day, firstCreatedAt + (days.size - 1 - index)) }
        val metaPlanId = nextMetaPlanId++
        metaTrainingPlans += BackupMetaTrainingPlan(metaPlanId, name, createdAt++)
        dayPlanIds.forEachIndexed { index, planId ->
            metaPlanItems += BackupMetaPlanItem(nextMetaItemId++, metaPlanId, planId, index)
        }
        return metaPlanId
    }

    fun build(): BackupPayloadV1 = current.copy(
        trainingPlans = current.trainingPlans + trainingPlans,
        planExercises = current.planExercises + planExercises,
        metaTrainingPlans = current.metaTrainingPlans + metaTrainingPlans,
        metaPlanItems = current.metaPlanItems + metaPlanItems,
    )

    private fun insertPlan(plan: NewTrainingPlan, planCreatedAt: Long): Long {
        val planId = nextPlanId++
        trainingPlans += BackupTrainingPlan(planId, plan.name, planCreatedAt)
        plan.exercises.forEachIndexed { index, exercise ->
            planExercises += exercise.copy(id = nextPlanExerciseId++, planId = planId, orderIndex = index)
        }
        return planId
    }

    private fun <T> List<T>.nextId(id: (T) -> Long): Long = (maxOfOrNull(id) ?: 0L) + 1L
}
