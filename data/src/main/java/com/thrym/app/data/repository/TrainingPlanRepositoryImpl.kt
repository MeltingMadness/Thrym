package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.entity.EpochConverter
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.plans.PlanCategories
import com.thrym.shared.plans.PlannedSets
import com.thrym.shared.progression.ProgressionSchemes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime

class TrainingPlanRepositoryImpl(
    private val trainingPlanDao: TrainingPlanDao,
    /** Saving or deleting a plan can finish the week of a program. Null only in tests without programs. */
    private val trainingMaxRepository: TrainingMaxRepositoryImpl? = null
) : TrainingPlanRepository {

    override fun getAllPlans(): Flow<List<TrainingPlan>> {
        return trainingPlanDao.getAllPlans().map { plans ->
            plans.map { planEntity ->
                val exercises = normalizePlanExercises(
                    trainingPlanDao.getExercisesForPlan(planEntity.id).map { it.toDomain() }
                ).map { normalized ->
                    PlanExerciseEntity.fromDomain(planId = planEntity.id, exercise = normalized)
                }
                planEntity.toDomain(exercises)
            }
        }
    }

    override suspend fun getPlanById(id: Long): TrainingPlan? {
        val entity = trainingPlanDao.getPlanById(id) ?: return null
        val exercises = normalizePlanExercises(
            trainingPlanDao.getExercisesForPlan(id).map { it.toDomain() }
        ).map { normalized ->
            PlanExerciseEntity.fromDomain(planId = id, exercise = normalized)
        }
        return entity.toDomain(exercises)
    }

    override suspend fun savePlan(plan: TrainingPlan): Long {
        val cardioIds = trainingPlanDao.getCardioExerciseIds().toSet()
        val alternativeIds = plan.exercises.flatMap { it.alternativeExerciseIds }.distinct()
        // Archived exercises count as existing: a plan keeps them, the workout leaves them out.
        val existingIds = if (alternativeIds.isEmpty()) emptySet() else trainingPlanDao.getExistingExerciseIds(alternativeIds).toSet()
        val requested = plan.exercises.map { exercise ->
            val isCardio = exercise.exerciseId in cardioIds
            // Same rule as SharedStateStore.saveTrainingPlan.
            exercise.alternativeExerciseIds.forEach { alternativeId ->
                require(alternativeId in existingIds) { "Plan exercise references missing alternative $alternativeId" }
                require((alternativeId in cardioIds) == isCardio) {
                    "Alternative $alternativeId has another kind than exercise ${exercise.exerciseId}"
                }
            }
            val setTargets = CardioPlan.fittingSetTargets(isCardio, exercise.setTargets)
            // After an exercise swap the reference can point at the exercise itself.
            exercise.copy(
                setTargets = PlannedSets.withoutOwnReference(setTargets, exercise.exerciseId),
                alternativeExerciseIds = exercise.alternativeExerciseIds.distinct() - exercise.exerciseId
            ).let { if (isCardio) it.asCardio() else it }
        }
        require(requested.all {
            PlannedSets.valid(it.setTargets) &&
                ProgressionSchemes.allowsPlanTargets(it.progressionConfig.scheme.name, it.targetSets, it.setTargets)
        }) { "Invalid per-set targets" }
        require(plan.exercises.all { com.thrym.shared.plans.PlanRestTime.isValidOrDefault(it.restSeconds) }) { "Invalid rest time" }
        val nowEpochMillis = EpochConverter.toLong(LocalDateTime.now())

        val category = PlanCategories.resolve(
            plan.category,
            if (plan.category.isNullOrBlank()) emptyList()
            else trainingPlanDao.getAllPlansList().filterNot { it.id == plan.id }.map { it.category }
        )
        val entity = if (plan.id == 0L) {
            TrainingPlanEntity(
                id = 0L,
                name = plan.name,
                createdAt = nowEpochMillis,
                category = category
            )
        } else {
            val existing = trainingPlanDao.getPlanById(plan.id)
                ?: throw IllegalStateException("Plan ${plan.id} does not exist")
            existing.copy(name = plan.name, category = category)
        }

        val normalizedExercises = normalizePlanExercises(requested)
        val exerciseEntities = normalizedExercises.map { exercise ->
            PlanExerciseEntity.fromDomain(
                planId = 0L,
                exercise = exercise.copy(id = 0L)
            )
        }

        return trainingMaxRepository.advancingWeeksIfPresent {
            trainingPlanDao.replacePlanAndExercises(entity, exerciseEntities)
        }
    }

    override suspend fun applyPerformedSetTargets(sessionId: Long) = trainingPlanDao.applyPerformedSetTargets(sessionId)

    override suspend fun coachAdjustedTargetIds(sessionId: Long): Set<Long> =
        trainingPlanDao.acceptedSuggestionsForApply(sessionId).mapTo(mutableSetOf()) { it.sourceTargetSnapshotId }

    override suspend fun deletePlan(planId: Long) {
        trainingMaxRepository.advancingWeeksIfPresent { trainingPlanDao.deletePlanAndDetachSessions(planId) }
    }

    override suspend fun setCategory(planId: Long, category: String?) =
        trainingPlanDao.setPlanCategory(planId, category)

    override suspend fun renameCategory(from: String, to: String) =
        trainingPlanDao.renamePlanCategory(from, to)

    /** A cardio exercise in a plan: no weight, no reps and nothing that could progress. */
    private fun PlanExercise.asCardio(): PlanExercise = copy(
        targetSets = CardioPlan.storedBlockCount(targetSets, setTargets),
        targetReps = CardioPlan.PLACEHOLDER_REPS,
        targetWeightKg = 0.0,
        progressionConfig = ProgressionConfig.Manual()
    )

    private fun normalizePlanExercises(exercises: List<PlanExercise>): List<PlanExercise> {
        if (exercises.isEmpty()) return emptyList()

        val reindexed = exercises
            .mapIndexed { index, exercise -> exercise.copy(orderIndex = index) }
            .toMutableList()

        // Collapse singleton runs and split non-contiguous reused group IDs into separate runs.
        var cursor = 0
        while (cursor < reindexed.size) {
            val runGroupId = reindexed[cursor].supersetGroupId
            if (runGroupId == null) {
                cursor++
                continue
            }
            var endExclusive = cursor + 1
            while (
                endExclusive < reindexed.size &&
                reindexed[endExclusive].supersetGroupId == runGroupId
            ) {
                endExclusive++
            }
            if (endExclusive - cursor < 2) {
                for (index in cursor until endExclusive) {
                    reindexed[index] = reindexed[index].copy(supersetGroupId = null)
                }
            }
            cursor = endExclusive
        }

        // Reassign visible runs to compact IDs (S1..Sn).
        var nextGroupId = 1
        cursor = 0
        while (cursor < reindexed.size) {
            val runGroupId = reindexed[cursor].supersetGroupId
            if (runGroupId == null) {
                cursor++
                continue
            }
            var endExclusive = cursor + 1
            while (
                endExclusive < reindexed.size &&
                reindexed[endExclusive].supersetGroupId == runGroupId
            ) {
                endExclusive++
            }
            val normalizedGroupId = nextGroupId++
            for (index in cursor until endExclusive) {
                reindexed[index] = reindexed[index].copy(supersetGroupId = normalizedGroupId)
            }
            cursor = endExclusive
        }

        return reindexed
    }
}
