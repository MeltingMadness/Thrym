package com.thrym.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.PlanWithExercises
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.domain.error.PlanApplyException
import com.thrym.app.domain.error.PlanInUseException
import com.thrym.shared.plans.PlanCategories
import kotlinx.coroutines.flow.Flow

@Dao
interface TrainingPlanDao {

    @Query("SELECT * FROM workout_plan_targets WHERE sessionId = :sessionId ORDER BY orderIndex")
    suspend fun targetsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.WorkoutPlanTargetEntity>

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY setNumber, id")
    suspend fun setsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.WorkoutSetEntity>

    @Query("SELECT * FROM workout_sessions WHERE id = :sessionId")
    suspend fun sessionForApply(sessionId: Long): com.thrym.app.data.local.entity.WorkoutSessionEntity?

    @Query("SELECT * FROM progression_suggestions WHERE sourceSessionId = :sessionId AND status = 'ACCEPTED'")
    suspend fun acceptedSuggestionsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.ProgressionSuggestionEntity>

    @Update
    suspend fun updateExercise(exercise: PlanExerciseEntity)

    @Transaction
    suspend fun applyPerformedSetTargets(sessionId: Long) {
        val session = sessionForApply(sessionId)
            ?: throw PlanApplyException(PlanApplyException.Reason.SESSION_NOT_FOUND, "Session $sessionId not found")
        if (session.endTime == null) {
            throw PlanApplyException(PlanApplyException.Reason.SESSION_NOT_FINISHED, "Session $sessionId is not finished")
        }
        val sets = setsForApply(sessionId).filter { it.reps > 0 }
        val targets = targetsForApply(sessionId)
        if (targets.isEmpty()) {
            throw PlanApplyException(PlanApplyException.Reason.NO_PLAN, "Session $sessionId has no plan targets")
        }
        val accepted = acceptedSuggestionsForApply(sessionId)
        val updates = targets.mapNotNull { target ->
            // A replaced slot was not trained as planned; skipped before the comparison with the
            // plan, so it never fails as missing or changed.
            if (target.replacementExerciseId != null) return@mapNotNull null
            val recorded = sets.filter { it.planTargetSnapshotId == target.id }
            val targetSets = com.thrym.shared.plans.PlannedSets.decode(target.setTargetsJson)
            // Before the comparison: the week and the weights of the workout always differ from the plan.
            if (recorded.isEmpty() || !com.thrym.shared.plans.PlannedSets.takesPerformedValues(targetSets)) {
                return@mapNotNull null
            }
            val original = targetSets.ifEmpty {
                List(target.target.sets) { com.thrym.shared.plans.PlannedSet(reps = target.target.reps, weightKg = target.target.weightKg) }
            }
            val merged = com.thrym.shared.plans.PlannedSets.mergePerformed(original, recorded.map {
                com.thrym.shared.plans.PlannedSet(it.setType, it.reps, it.weightKg)
            })
            // Nothing to take over, so it does not matter whether the plan changed.
            if (merged == original) return@mapNotNull null
            val plan = getPlanExerciseAt(target.planId, target.exerciseId, target.orderIndex)
                ?: throw PlanApplyException(
                    PlanApplyException.Reason.PLAN_EXERCISE_MISSING,
                    "Plan exercise for target ${target.id} no longer exists"
                )
            val planTarget = com.thrym.app.data.local.entity.ProgressionTargetColumns(plan.targetSets, plan.targetReps, plan.targetWeightKg)
            val sameSettings = plan.setTargetsJson == target.setTargetsJson &&
                plan.progression == target.progression &&
                com.thrym.shared.plans.SupersetGroups.sameKind(plan.supersetGroupId, target.supersetGroupId)
            // The accepted coach step of this workout already answers the performed sets.
            if (sameSettings && accepted.any { it.sourceTargetSnapshotId == target.id && it.finalTarget == planTarget }) {
                return@mapNotNull null
            }
            if (!sameSettings || planTarget != target.target) {
                throw PlanApplyException(
                    PlanApplyException.Reason.PLAN_CHANGED,
                    "Plan exercise for target ${target.id} changed since the workout"
                )
            }
            // A logged set has no upper limit for its reps, a plan has one. A backup with a plan
            // above it could not be imported.
            if (!com.thrym.shared.plans.PlannedSets.valid(merged)) {
                throw PlanApplyException(
                    PlanApplyException.Reason.VALUES_OUT_OF_RANGE,
                    "Performed sets of target ${target.id} are no valid plan targets"
                )
            }
            val work = merged.filter { it.kind != "WARMUP" }
            plan.copy(setTargetsJson = com.thrym.shared.plans.PlannedSets.encode(merged), targetSets = work.size,
                targetReps = work.first().reps, targetWeightKg = work.first().weightKg,
                progression = com.thrym.app.data.local.entity.ProgressionConfigColumns())
        }
        updates.forEach { updateExercise(it) }
    }

    /**
     * Emits for changes of the plans and of their exercises: an accepted progression or a swapped
     * exercise writes only `plan_exercises`.
     */
    @Transaction
    @Query("SELECT * FROM training_plans ORDER BY createdAt DESC")
    fun observePlansWithExercises(): Flow<List<PlanWithExercises>>

    @Query("SELECT * FROM training_plans ORDER BY id ASC")
    suspend fun getAllPlansList(): List<TrainingPlanEntity>

    @Query("SELECT * FROM plan_exercises ORDER BY id ASC")
    suspend fun getAllPlanExercisesList(): List<PlanExerciseEntity>

    @Query("SELECT * FROM training_plans WHERE id = :id")
    suspend fun getPlanById(id: Long): TrainingPlanEntity?

    @Query("SELECT * FROM plan_exercises WHERE planId = :planId ORDER BY orderIndex ASC")
    suspend fun getExercisesForPlan(planId: Long): List<PlanExerciseEntity>

    @Query("SELECT * FROM plan_exercises WHERE planId = :planId AND exerciseId = :exerciseId AND orderIndex = :orderIndex LIMIT 1")
    suspend fun getPlanExerciseAt(
        planId: Long,
        exerciseId: Long,
        orderIndex: Int
    ): PlanExerciseEntity?

    @Query("UPDATE plan_exercises SET targetSets = :sets, targetReps = :reps, targetWeightKg = :weightKg WHERE id = :id")
    suspend fun updatePlanExerciseTargetsById(
        id: Long,
        sets: Int,
        reps: Int,
        weightKg: Double
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlan(plan: TrainingPlanEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAllPlans(plans: List<TrainingPlanEntity>)

    @Update
    suspend fun updatePlan(plan: TrainingPlanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExercise(exercise: PlanExerciseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExercises(exercises: List<PlanExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAllExercises(exercises: List<PlanExerciseEntity>)

    @Query("DELETE FROM plan_exercises WHERE planId = :planId")
    suspend fun deleteExercisesForPlan(planId: Long)

    @Query("DELETE FROM plan_exercises")
    suspend fun deleteAllPlanExercises()

    @Query("DELETE FROM training_plans WHERE id = :planId")
    suspend fun deletePlan(planId: Long)

    /** The cardio ones of all exercises; a plan stores no weight, reps or progression for them. */
    @Query("SELECT id FROM exercises WHERE category = 'CARDIO'")
    suspend fun getCardioExerciseIds(): List<Long>

    /** Those of [ids] that exist as exercises, archived ones included. */
    @Query("SELECT id FROM exercises WHERE id IN (:ids)")
    suspend fun getExistingExerciseIds(ids: List<Long>): List<Long>

    /** Those of [ids] that are archived exercises. */
    @Query("SELECT id FROM exercises WHERE id IN (:ids) AND isArchived = 1")
    suspend fun getArchivedExerciseIds(ids: List<Long>): List<Long>

    /** Changes only the category, with the spelling other plans already use for it. */
    @Transaction
    suspend fun setPlanCategory(planId: Long, category: String?) {
        val plans = getAllPlansList()
        val plan = checkNotNull(plans.firstOrNull { it.id == planId }) { "Plan $planId does not exist" }
        val resolved = PlanCategories.resolve(category, plans.filterNot { it.id == planId }.map { it.category })
        if (resolved != plan.category) updatePlan(plan.copy(category = resolved))
    }

    /** Renames a category on every plan that has it, see [PlanCategories.renamed]. */
    @Transaction
    suspend fun renamePlanCategory(from: String, to: String) {
        val plans = getAllPlansList()
        PlanCategories.renamed(plans.map { it.category }, from, to).forEachIndexed { index, category ->
            if (category != plans[index].category) updatePlan(plans[index].copy(category = category))
        }
    }

    @Query("UPDATE workout_sessions SET planId = NULL WHERE planId = :planId")
    suspend fun detachSessionsFromPlan(planId: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM workout_sessions WHERE endTime IS NULL AND planId = :planId)")
    suspend fun isUsedByRunningWorkout(planId: Long): Boolean

    /**
     * Atomically detaches referencing workout sessions before deleting the plan.
     * Finished sessions keep their own data and simply lose the plan reference.
     *
     * The plan of the running workout stays: its plan targets would be deleted along, and every
     * exercise without a set would vanish from the workout.
     */
    @Transaction
    suspend fun deletePlanAndDetachSessions(planId: Long) {
        if (isUsedByRunningWorkout(planId)) {
            throw PlanInUseException("Training plan $planId is used by the running workout")
        }
        detachSessionsFromPlan(planId)
        deletePlan(planId)
    }

    @Query("DELETE FROM training_plans")
    suspend fun deleteAllPlans()

    @Query("SELECT COUNT(*) FROM plan_exercises WHERE planId = :planId")
    suspend fun getExerciseCountForPlan(planId: Long): Int

    @Transaction
    suspend fun replacePlanAndExercises(
        plan: TrainingPlanEntity,
        exercises: List<PlanExerciseEntity>
    ): Long {
        val planId = if (plan.id == 0L) {
            insertPlan(plan)
        } else {
            updatePlan(plan)
            plan.id
        }

        deleteExercisesForPlan(planId)
        val normalized = exercises.mapIndexed { index, exercise ->
            exercise.copy(
                id = 0L,
                planId = planId,
                orderIndex = index
            )
        }
        insertExercises(normalized)

        return planId
    }
}
