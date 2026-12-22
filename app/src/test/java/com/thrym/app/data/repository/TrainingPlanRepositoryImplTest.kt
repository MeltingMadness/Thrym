package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.PlanWithExercises
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.domain.error.PlanInUseException
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.util.WeightFormatting
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class TrainingPlanRepositoryImplTest {

    @Test
    fun `savePlan round trips every persistable progression variant through plan exercise entities`() = runTest {
        val metricStep = WeightStep(
            originalValue = 2.5,
            originalUnit = UnitSystem.METRIC,
            kilograms = 2.5
        )
        val imperialStep = WeightStep(
            originalValue = 5.0,
            originalUnit = UnitSystem.IMPERIAL,
            kilograms = WeightFormatting.convertToKg(5.0, UnitSystem.IMPERIAL)
        )
        val configs = listOf(
            ProgressionConfig.Manual(),
            ProgressionConfig.Linear(
                step = metricStep,
                failurePolicy = FailurePolicy(stallThreshold = 3, backoffPercent = 12.5)
            ),
            ProgressionConfig.DoubleProgression(
                minReps = 8,
                maxReps = 12,
                step = imperialStep,
                failurePolicy = FailurePolicy(stallThreshold = 4, backoffPercent = 15.0)
            ),
            ProgressionConfig.TotalReps(
                targetTotalReps = 30,
                step = metricStep,
                failurePolicy = FailurePolicy(stallThreshold = 5, backoffPercent = 20.0)
            ),
            ProgressionConfig.RpeRir(
                targetRpe = 8.5,
                tolerance = 0.5,
                step = imperialStep,
                failurePolicy = FailurePolicy(stallThreshold = 6, backoffPercent = 25.0)
            ),
            ProgressionConfig.TrainingMax(
                scheme = ProgressionScheme.TM_AMRAP,
                step = imperialStep,
                failurePolicy = FailurePolicy(stallThreshold = 1, backoffPercent = 10.0)
            )
        )
        val dao = FakeTrainingPlanDao()
        val repository = TrainingPlanRepositoryImpl(dao)
        val plan = TrainingPlan(
            name = "Progressions",
            exercises = configs.mapIndexed { index, config ->
                PlanExercise(
                    exerciseId = 100L + index,
                    orderIndex = index,
                    targetSets = 3,
                    targetReps = 10,
                    targetWeightKg = 100.0,
                    progressionConfig = config
                ).let {
                    if (config !is ProgressionConfig.TrainingMax) it
                    else it.copy(targetWeightKg = 0.0, setTargets = List(3) { PlannedSet(reps = 10, percent = 70.0) })
                }
            }
        )

        val planId = repository.savePlan(plan)

        val entityRoundTrip = dao.exercisesByPlan.getValue(planId)
            .sortedBy { it.orderIndex }
            .map { it.toDomain().progressionConfig }
        val repositoryRoundTrip = requireNotNull(repository.getPlanById(planId))
            .exercises
            .map { it.progressionConfig }
        assertEquals(configs, entityRoundTrip)
        assertEquals(configs, repositoryRoundTrip)
    }

    @Test
    fun `savePlan rejects invalid progression before dao mutation and preserves stored plan`() = runTest {
        val storedPlan = TrainingPlanEntity(id = 1L, name = "Stored", createdAt = 123L)
        val storedExercise = PlanExerciseEntity(
            id = 10L,
            planId = 1L,
            exerciseId = 100L,
            orderIndex = 0
        )
        val dao = FakeTrainingPlanDao().apply {
            plans[1L] = storedPlan
            exercisesByPlan[1L] = mutableListOf(storedExercise)
        }
        val repository = TrainingPlanRepositoryImpl(dao)
        val invalidPlan = TrainingPlan(
            id = 1L,
            name = "Must not replace stored plan",
            exercises = listOf(
                PlanExercise(
                    exerciseId = 101L,
                    orderIndex = 0,
                    progressionConfig = ProgressionConfig.Invalid(
                        scheme = ProgressionScheme.LINEAR,
                        ruleRevision = 1,
                        storageReason = "MALFORMED_LINEAR",
                        rawScheme = "LINEAR"
                    )
                )
            )
        )

        assertFailsWith<IllegalArgumentException> {
            repository.savePlan(invalidPlan)
        }

        assertEquals(0, dao.replacePlanAndExercisesCallCount)
        assertEquals(storedPlan, dao.plans.getValue(1L))
        assertEquals(listOf(storedExercise), dao.exercisesByPlan.getValue(1L))
    }

    /** A backup with such a plan could not be imported again. */
    @Test
    fun `savePlan refuses a blank name and targets a backup may not hold`() = runTest {
        val dao = FakeTrainingPlanDao()
        val repository = TrainingPlanRepositoryImpl(dao)
        val step = WeightStep(originalValue = 2.5, originalUnit = UnitSystem.METRIC, kilograms = 2.5)
        val exercise = PlanExercise(exerciseId = 101L, orderIndex = 0, targetReps = 8)

        listOf(
            TrainingPlan(name = " ", exercises = listOf(exercise)),
            TrainingPlan(name = "Push", exercises = listOf(exercise.copy(targetReps = 0))),
            TrainingPlan(name = "Push", exercises = listOf(exercise.copy(targetWeightKg = Double.NaN))),
            TrainingPlan(
                name = "Push",
                exercises = listOf(
                    exercise.copy(progressionConfig = ProgressionConfig.DoubleProgression(10, 12, step, FailurePolicy(), 2))
                )
            )
        ).forEach { plan ->
            assertFailsWith<IllegalArgumentException> { repository.savePlan(plan) }
        }

        assertEquals(0, dao.replacePlanAndExercisesCallCount)
    }

    @Test
    fun `savePlan preserves createdAt when editing existing plan`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            plans[1L] = TrainingPlanEntity(id = 1L, name = "Push", createdAt = 123456789L)
            exercisesByPlan[1L] = mutableListOf(
                PlanExerciseEntity(id = 11L, planId = 1L, exerciseId = 101L, orderIndex = 0)
            )
        }
        val repository = TrainingPlanRepositoryImpl(dao)

        val updatedPlan = TrainingPlan(
            id = 1L,
            name = "Push A",
            exercises = listOf(
                PlanExercise(exerciseId = 101L, orderIndex = 0, targetSets = 4, targetReps = 8)
            )
        )

        repository.savePlan(updatedPlan)

        assertEquals(123456789L, dao.plans.getValue(1L).createdAt)
        assertEquals("Push A", dao.plans.getValue(1L).name)
    }

    @Test
    fun `savePlan is atomic and keeps old exercises when insertion fails`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            plans[1L] = TrainingPlanEntity(id = 1L, name = "Legs", createdAt = 999L)
            exercisesByPlan[1L] = mutableListOf(
                PlanExerciseEntity(id = 21L, planId = 1L, exerciseId = 201L, orderIndex = 0)
            )
            failOnInsertExercises = true
        }
        val repository = TrainingPlanRepositoryImpl(dao)

        val editedPlan = TrainingPlan(
            id = 1L,
            name = "Legs Heavy",
            exercises = listOf(
                PlanExercise(exerciseId = 202L, orderIndex = 0, targetSets = 5, targetReps = 5)
            )
        )

        assertFailsWith<IllegalStateException> {
            repository.savePlan(editedPlan)
        }

        val existingExercises = dao.exercisesByPlan.getValue(1L)
        assertEquals(1, existingExercises.size)
        assertEquals(201L, existingExercises.first().exerciseId)
        assertTrue(dao.plans.getValue(1L).name == "Legs")
    }

    @Test
    fun `savePlan normalizes supersets to compact contiguous groups`() = runTest {
        val dao = FakeTrainingPlanDao()
        val repository = TrainingPlanRepositoryImpl(dao)

        val planId = repository.savePlan(
            TrainingPlan(
                name = "Supersets",
                exercises = listOf(
                    PlanExercise(exerciseId = 1001L, orderIndex = 0, supersetGroupId = 7),
                    PlanExercise(exerciseId = 1002L, orderIndex = 1, supersetGroupId = 7),
                    PlanExercise(exerciseId = 1003L, orderIndex = 2, supersetGroupId = 7),
                    PlanExercise(exerciseId = 1004L, orderIndex = 3, supersetGroupId = 42),
                    PlanExercise(exerciseId = 1005L, orderIndex = 4, supersetGroupId = 42),
                    PlanExercise(exerciseId = 1006L, orderIndex = 5, supersetGroupId = 7)
                )
            )
        )

        val stored = repository.getPlanById(planId) ?: error("plan missing")
        assertEquals(listOf(1, 1, 1, 2, 2, null), stored.exercises.map { it.supersetGroupId })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), stored.exercises.map { it.orderIndex })
    }

    @Test
    fun `savePlan keeps percentages and weeks and clears a reference to the own exercise`() = runTest {
        val repository = TrainingPlanRepositoryImpl(FakeTrainingPlanDao())
        val targets = listOf(
            PlannedSet(reps = 5, percent = 65.0, week = 1),
            PlannedSet(reps = 5, percent = 75.0, percentOfExerciseId = 101L, amrap = true, week = 1),
            PlannedSet(reps = 3, percent = 70.0, week = 2)
        )
        val row = PlanExercise(
            exerciseId = 100L, orderIndex = 0, targetSets = 2, targetReps = 5, targetWeightKg = 0.0, setTargets = targets,
            progressionConfig = ProgressionConfig.TrainingMax(ProgressionScheme.TM_CYCLE, WeightStep(2.5, UnitSystem.METRIC, 2.5))
        )

        // The second row was swapped to the exercise its percentage refers to.
        val planId = repository.savePlan(
            TrainingPlan(name = "5/3/1", category = "  Kraft ", exercises = listOf(row, row.copy(exerciseId = 101L, orderIndex = 1)))
        )

        val stored = requireNotNull(repository.getPlanById(planId))
        assertEquals("Kraft", stored.category)
        assertEquals(targets, stored.exercises[0].setTargets)
        assertEquals(targets.map { it.copy(percentOfExerciseId = null) }, stored.exercises[1].setTargets)
        assertEquals(row.progressionConfig, stored.exercises[0].progressionConfig)

        // A training max scheme without a percentage of the own training max is rejected.
        val broken = row.copy(setTargets = List(2) { PlannedSet(reps = 5, weightKg = 60.0) }, targetWeightKg = 60.0)
        assertTrue(runCatching { repository.savePlan(stored.copy(exercises = listOf(broken))) }.isFailure)
        assertEquals(2, requireNotNull(repository.getPlanById(planId)).exercises.size)
    }

    @Test
    fun `savePlan stores cardio without weight reps and progression`() = runTest {
        val dao = FakeTrainingPlanDao().apply { cardioExerciseIds += 300L }
        val repository = TrainingPlanRepositoryImpl(dao)
        val cardio = CardioPlan.setTargets(CardioPlanTarget(2, CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 90)))
        val linear = ProgressionConfig.Linear(step = WeightStep(2.5, UnitSystem.METRIC, 2.5))
        val row = PlanExercise(exerciseId = 300L, orderIndex = 0, targetSets = 3, targetReps = 8, targetWeightKg = 60.0, progressionConfig = linear)

        val planId = repository.savePlan(
            TrainingPlan(
                name = "Mix",
                exercises = listOf(
                    row.copy(setTargets = cardio),
                    row.copy(orderIndex = 1),
                    // Swapped from cardio to strength: the cardio targets must not stay.
                    row.copy(exerciseId = 100L, orderIndex = 2, setTargets = cardio)
                )
            )
        )

        val (withTarget, withoutTarget, strength) = requireNotNull(repository.getPlanById(planId)).exercises
        assertEquals(cardio, withTarget.setTargets)
        assertEquals(listOf(2, 3), listOf(withTarget.targetSets, withoutTarget.targetSets))
        listOf(withTarget, withoutTarget).forEach {
            assertEquals(1, it.targetReps)
            assertEquals(0.0, it.targetWeightKg, 0.0)
            assertEquals(ProgressionConfig.Manual(), it.progressionConfig)
        }
        assertTrue(strength.setTargets.isEmpty())
        assertEquals(linear, strength.progressionConfig)
        assertEquals(60.0, strength.targetWeightKg, 0.0)
    }

    @Test
    fun `savePlan keeps alternatives in order and drops the own exercise and duplicates`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            cardioExerciseIds += listOf(300L, 301L)
            existingExerciseIds += setOf(100L, 101L, 102L, 300L, 301L)
            // Archived alternatives stay: the plan keeps them, the workout leaves them out.
            archivedExerciseIds += 102L
        }
        val repository = TrainingPlanRepositoryImpl(dao)
        val strength = PlanExercise(exerciseId = 100L, orderIndex = 0, alternativeExerciseIds = listOf(101L, 100L, 101L, 102L))
        val cardio = PlanExercise(exerciseId = 300L, orderIndex = 1, alternativeExerciseIds = listOf(301L, 300L))
        val plain = PlanExercise(exerciseId = 101L, orderIndex = 2)

        val planId = repository.savePlan(TrainingPlan(name = "Alternatives", exercises = listOf(strength, cardio, plain)))

        val stored = requireNotNull(repository.getPlanById(planId)).exercises
        assertEquals(listOf(listOf(101L, 102L), listOf(301L), emptyList()), stored.map { it.alternativeExerciseIds })
    }

    @Test
    fun `savePlan rejects unknown alternatives and alternatives of another kind`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            cardioExerciseIds += listOf(300L, 301L)
            existingExerciseIds += setOf(100L, 101L, 300L, 301L)
        }
        val repository = TrainingPlanRepositoryImpl(dao)
        fun plan(exerciseId: Long, vararg alternatives: Long) = TrainingPlan(
            name = "Alternatives",
            exercises = listOf(PlanExercise(exerciseId = exerciseId, orderIndex = 0, alternativeExerciseIds = alternatives.toList()))
        )

        assertFailsWith<IllegalArgumentException> { repository.savePlan(plan(100L, 101L, 999L)) }
        assertFailsWith<IllegalArgumentException> { repository.savePlan(plan(100L, 300L)) }
        assertFailsWith<IllegalArgumentException> { repository.savePlan(plan(300L, 101L)) }
        assertTrue(dao.getAllPlansList().isEmpty())
    }

    @Test
    fun `categories take an existing spelling and are renamed in one go`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            listOf("Reha", "Kraft", null).forEachIndexed { index, category ->
                plans[index + 1L] = TrainingPlanEntity(id = index + 1L, name = "P$index", createdAt = 1L, category = category)
            }
        }
        val repository = TrainingPlanRepositoryImpl(dao)

        repository.setCategory(3L, " kraft ")
        assertEquals(listOf("Reha", "Kraft", "Kraft"), dao.plans.values.map { it.category })
        val saved = repository.savePlan(TrainingPlan(name = "Neu", category = "REHA"))
        assertEquals("Reha", dao.plans.getValue(saved).category)
        repository.renameCategory("reha", "Kraft")
        assertEquals(List(4) { "Kraft" }, dao.plans.values.map { it.category })
        repository.setCategory(3L, null)
        assertEquals(null, dao.plans.getValue(3L).category)
        assertFailsWith<IllegalArgumentException> { repository.renameCategory("Kraft", " ") }
    }

    @Test
    fun `getAllPlans emits again when only a plan exercise changes`() = runTest {
        val dao = FakeTrainingPlanDao()
        val repository = TrainingPlanRepositoryImpl(dao)
        repository.savePlan(
            TrainingPlan(name = "Push", exercises = listOf(PlanExercise(exerciseId = 1L, orderIndex = 0, targetSets = 3, targetReps = 5, targetWeightKg = 100.0)))
        )
        val weights = mutableListOf<Double>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.getAllPlans().collect { plans -> weights += plans.single().exercises.single().targetWeightKg }
        }

        // What accepting a progression suggestion writes: the plan row itself stays as it is.
        val exerciseId = dao.exercisesByPlan.values.single().single().id
        dao.updatePlanExerciseTargetsById(exerciseId, sets = 3, reps = 5, weightKg = 102.5)

        assertEquals(listOf(100.0, 102.5), weights)
    }

    @Test
    fun `deletePlan uses atomic detach-then-delete dao method`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            plans[1L] = TrainingPlanEntity(id = 1L, name = "Push", createdAt = 1L)
        }
        val repository = TrainingPlanRepositoryImpl(dao)

        repository.deletePlan(1L)

        assertEquals(listOf("atomic:1", "detach:1", "delete:1"), dao.operationOrder)
        assertTrue(dao.plans.isEmpty())
    }

    @Test
    fun `deletePlan refuses a plan the running workout uses`() = runTest {
        val dao = FakeTrainingPlanDao().apply {
            plans[1L] = TrainingPlanEntity(id = 1L, name = "Push", createdAt = 1L)
            plans[2L] = TrainingPlanEntity(id = 2L, name = "Pull", createdAt = 1L)
            runningPlanId = 1L
        }
        val repository = TrainingPlanRepositoryImpl(dao)

        assertFailsWith<PlanInUseException> { repository.deletePlan(1L) }
        assertEquals(setOf(1L, 2L), dao.plans.keys)
        assertEquals(listOf("atomic:1"), dao.operationOrder)

        repository.deletePlan(2L)
        assertEquals(setOf(1L), dao.plans.keys)
    }

    private class FakeTrainingPlanDao : TrainingPlanDao {
        var runningPlanId: Long? = null
        override suspend fun isUsedByRunningWorkout(planId: Long): Boolean = planId == runningPlanId
        override suspend fun targetsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.WorkoutPlanTargetEntity> = error("Workout apply is outside this plan CRUD fake")
        override suspend fun setsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.WorkoutSetEntity> = error("Workout apply is outside this plan CRUD fake")
        override suspend fun sessionForApply(sessionId: Long): com.thrym.app.data.local.entity.WorkoutSessionEntity? = error("Workout apply is outside this plan CRUD fake")
        override suspend fun acceptedSuggestionsForApply(sessionId: Long): List<com.thrym.app.data.local.entity.ProgressionSuggestionEntity> = error("Workout apply is outside this plan CRUD fake")
        override suspend fun updateExercise(exercise: PlanExerciseEntity) {
            val list = exercisesByPlan[exercise.planId] ?: error("Plan not found")
            val index = list.indexOfFirst { it.id == exercise.id }
            check(index >= 0)
            list[index] = exercise
        }
        val plans = linkedMapOf<Long, TrainingPlanEntity>()
        val exercisesByPlan = linkedMapOf<Long, MutableList<PlanExerciseEntity>>()
        val operationOrder = mutableListOf<String>()
        private val plansFlow = MutableStateFlow<List<PlanWithExercises>>(emptyList())
        var nextPlanId = 100L
        var nextExerciseId = 1000L
        var failOnInsertExercises = false
        var replacePlanAndExercisesCallCount = 0

        private fun publish() {
            plansFlow.value = plans.values.sortedByDescending { it.createdAt }
                .map { PlanWithExercises(it, exercisesByPlan[it.id].orEmpty().toList()) }
        }

        /** Like Room, which observes both tables of the relation. */
        override fun observePlansWithExercises(): Flow<List<PlanWithExercises>> {
            publish()
            return plansFlow
        }

        override suspend fun getAllPlansList(): List<TrainingPlanEntity> =
            plans.values.sortedBy { it.id }

        override suspend fun getAllPlanExercisesList(): List<PlanExerciseEntity> =
            exercisesByPlan.values.flatten().sortedBy { it.id }

        override suspend fun getPlanById(id: Long): TrainingPlanEntity? = plans[id]

        val cardioExerciseIds = mutableListOf<Long>()

        override suspend fun getCardioExerciseIds(): List<Long> = cardioExerciseIds

        val existingExerciseIds = mutableSetOf<Long>()
        val archivedExerciseIds = mutableSetOf<Long>()

        override suspend fun getExistingExerciseIds(ids: List<Long>): List<Long> = ids.filter { it in existingExerciseIds }

        override suspend fun getArchivedExerciseIds(ids: List<Long>): List<Long> = ids.filter { it in archivedExerciseIds }

        override suspend fun getExercisesForPlan(planId: Long): List<PlanExerciseEntity> =
            exercisesByPlan[planId]?.sortedBy { it.orderIndex } ?: emptyList()

        override suspend fun getPlanExerciseAt(
            planId: Long,
            exerciseId: Long,
            orderIndex: Int
        ): PlanExerciseEntity? = exercisesByPlan[planId]?.firstOrNull {
            it.exerciseId == exerciseId && it.orderIndex == orderIndex
        }

        override suspend fun updatePlanExerciseTargetsById(
            id: Long,
            sets: Int,
            reps: Int,
            weightKg: Double
        ): Int {
            exercisesByPlan.values.forEach { exercises ->
                val index = exercises.indexOfFirst { it.id == id }
                if (index >= 0) {
                    exercises[index] = exercises[index].copy(
                        targetSets = sets,
                        targetReps = reps,
                        targetWeightKg = weightKg
                    )
                    publish()
                    return 1
                }
            }
            return 0
        }

        override suspend fun insertPlan(plan: TrainingPlanEntity): Long {
            val id = nextPlanId++
            plans[id] = plan.copy(id = id)
            publish()
            return id
        }

        override suspend fun replaceAllPlans(plans: List<TrainingPlanEntity>) {
            this.plans.clear()
            plans.forEach { plan ->
                this.plans[plan.id] = plan
            }
            publish()
        }

        override suspend fun updatePlan(plan: TrainingPlanEntity) {
            plans[plan.id] = plan
            publish()
        }

        override suspend fun insertExercise(exercise: PlanExerciseEntity): Long {
            val id = nextExerciseId++
            val list = exercisesByPlan.getOrPut(exercise.planId) { mutableListOf() }
            list.add(exercise.copy(id = id))
            return id
        }

        override suspend fun insertExercises(exercises: List<PlanExerciseEntity>) {
            if (failOnInsertExercises) {
                throw IllegalStateException("insert failed")
            }
            exercises.forEach { insertExercise(it) }
        }

        override suspend fun replaceAllExercises(exercises: List<PlanExerciseEntity>) {
            exercisesByPlan.clear()
            exercises.groupBy { it.planId }.forEach { (planId, list) ->
                exercisesByPlan[planId] = list.toMutableList()
            }
        }

        override suspend fun deleteExercisesForPlan(planId: Long) {
            exercisesByPlan[planId] = mutableListOf()
        }

        override suspend fun deleteAllPlanExercises() {
            exercisesByPlan.clear()
        }

        override suspend fun deletePlan(planId: Long) {
            operationOrder += "delete:$planId"
            plans.remove(planId)
            exercisesByPlan.remove(planId)
            publish()
        }

        override suspend fun detachSessionsFromPlan(planId: Long) {
            operationOrder += "detach:$planId"
        }

        override suspend fun deletePlanAndDetachSessions(planId: Long) {
            operationOrder += "atomic:$planId"
            super.deletePlanAndDetachSessions(planId)
        }

        override suspend fun deleteAllPlans() {
            plans.clear()
            publish()
        }

        override suspend fun getExerciseCountForPlan(planId: Long): Int =
            exercisesByPlan[planId]?.size ?: 0

        override suspend fun replacePlanAndExercises(
            plan: TrainingPlanEntity,
            exercises: List<PlanExerciseEntity>
        ): Long {
            replacePlanAndExercisesCallCount++
            val plansSnapshot = linkedMapOf<Long, TrainingPlanEntity>().apply { putAll(plans) }
            val exercisesSnapshot = linkedMapOf<Long, MutableList<PlanExerciseEntity>>().apply {
                exercisesByPlan.forEach { (existingPlanId, list) ->
                    put(existingPlanId, list.toMutableList())
                }
            }

            return try {
                super.replacePlanAndExercises(plan, exercises)
            } catch (e: Exception) {
                plans.clear()
                plans.putAll(plansSnapshot)
                exercisesByPlan.clear()
                exercisesSnapshot.forEach { (existingPlanId, list) ->
                    exercisesByPlan[existingPlanId] = list.toMutableList()
                }
                publish()
                throw e
            }
        }
    }
}
