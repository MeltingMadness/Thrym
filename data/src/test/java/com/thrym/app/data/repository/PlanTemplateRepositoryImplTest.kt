package com.thrym.app.data.repository

import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.local.entity.PlanExerciseEntity
import com.thrym.app.data.local.entity.TrainingPlanEntity
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.shared.plans.templates.PlanTemplateNames
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Links between the new rows under the ids Room assigns. The rollback needs a real database. */
class PlanTemplateRepositoryImplTest {

    private val names = PlanTemplateNames("5×5", mapOf("workout_a" to "A", "workout_b" to "B"))

    @Test
    fun `new rows are linked by the ids Room assigned`() {
        val squat = "Kniebeuge (Langhantel)"
        val tables = FakeTables(seeded().filter { it.name != squat })

        val installed = runBlocking { tables.repository().installTemplate("fuenf_mal_fuenf", names, UnitSystem.METRIC) }

        assertEquals(InstalledPlanTemplate("5×5", metaPlanId = 900L, trainingPlanIds = listOf(500L, 501L)), installed)
        assertEquals(listOf("5×5 · A", "5×5 · B"), tables.plans.map { it.name })
        assertEquals(listOf(500L, 501L), tables.metaItems.map { it.trainingPlanId })
        val added = tables.exercises.single { it.name == squat }
        assertEquals(300L, added.id)
        assertEquals(listOf(300L, 300L), tables.planExercises.values.map { it.first().exerciseId })
        assertEquals(1, tables.transactions)
    }

    @Test
    fun `archived built-in is reactivated and an existing title numbered`() {
        val tables = FakeTables(
            seeded().map { if (it.name == "Klimmzug") it.copy(isArchived = true) else it },
            TrainingPlanEntity(id = 7L, name = "Zu Hause", createdAt = 1L)
        )

        val installed = runBlocking {
            tables.repository().installTemplate("bodyweight", PlanTemplateNames("Zu Hause", emptyMap()), UnitSystem.IMPERIAL)
        }

        assertEquals("Zu Hause (2)", installed.title)
        assertNull(installed.metaPlanId)
        assertEquals(seeded(), tables.exercises)
        assertTrue(tables.planExercises.getValue(500L).all { it.progression.incrementUnit == "IMPERIAL" })
    }

    private fun seeded(): List<ExerciseEntity> =
        ExerciseSeedData.getAll().mapIndexed { index, exercise -> exercise.copy(id = index + 1L) }

    /** Assigns ids far from the ones the installer counts, so a mix-up shows. */
    private class FakeTables(var exercises: List<ExerciseEntity>, vararg existingPlans: TrainingPlanEntity) {
        val plans = mutableListOf(*existingPlans)
        val planExercises = linkedMapOf<Long, List<PlanExerciseEntity>>()
        var metaItems = emptyList<MetaPlanItemEntity>()
        var transactions = 0
        private var nextExerciseId = 300L
        private var nextPlanId = 500L

        private val exerciseDao = mockk<ExerciseDao>().also { dao ->
            coEvery { dao.getAllExercisesList() } answers { exercises }
            coEvery { dao.insert(any()) } answers {
                nextExerciseId++.also { exercises = exercises + firstArg<ExerciseEntity>().also(::requireNew).copy(id = it) }
            }
            coEvery { dao.updateExercise(any()) } answers {
                val row = firstArg<ExerciseEntity>()
                exercises = exercises.map { if (it.id == row.id) row else it }
            }
        }
        private val planDao = mockk<TrainingPlanDao>().also { dao ->
            coEvery { dao.getAllPlansList() } answers { plans.toList() }
            coEvery { dao.replacePlanAndExercises(any(), any()) } answers {
                val plan = firstArg<TrainingPlanEntity>()
                check(plan.id == 0L) { "Room assigns the id of a new plan" }
                nextPlanId++.also {
                    plans += plan.copy(id = it)
                    planExercises[it] = secondArg()
                }
            }
        }
        private val metaPlanDao = mockk<MetaTrainingPlanDao>().also { dao ->
            coEvery { dao.getAllMetaPlansList() } returns emptyList()
            coEvery { dao.replaceMetaPlanAndItems(any(), any()) } answers {
                check(firstArg<MetaTrainingPlanEntity>().id == 0L) { "Room assigns the id of a new meta-plan" }
                metaItems = secondArg()
                900L
            }
        }

        fun repository() = PlanTemplateRepositoryImpl(
            transactionRunner = object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T {
                    transactions += 1
                    return block()
                }
            },
            exerciseDao = exerciseDao,
            trainingPlanDao = planDao,
            metaTrainingPlanDao = metaPlanDao,
            clock = { 1_000L }
        )

        private fun requireNew(row: ExerciseEntity) = check(row.id == 0L) { "Room assigns the id of a new exercise" }
    }
}
