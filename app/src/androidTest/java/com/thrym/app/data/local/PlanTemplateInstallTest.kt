package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.data.repository.PlanTemplateRepositoryImpl
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.UnitSystem
import com.thrym.shared.plans.templates.PlanTemplateCatalog
import com.thrym.shared.plans.templates.PlanTemplateNames
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Templates on a real database: foreign keys, readable progression, all or nothing. */
@RunWith(AndroidJUnit4::class)
class PlanTemplateInstallTest {

    private lateinit var database: ThrymDatabase

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        ).build()
        // Without the pull-up every template that uses it has to add an exercise.
        database.exerciseDao().insertAll(ExerciseSeedData.getAll().filter { it.name != "Klimmzug" })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository(metaPlanDao: MetaTrainingPlanDao = database.metaTrainingPlanDao()) =
        PlanTemplateRepositoryImpl(
            RoomTransactionRunner(database), database.exerciseDao(), database.trainingPlanDao(), metaPlanDao
        )

    private fun namesFor(templateId: String) = PlanTemplateNames(
        title = templateId,
        days = PlanTemplateCatalog.find(templateId)!!.workouts.associate { it.dayCode to it.dayCode }
    )

    @Test
    fun everyTemplateCanBeStored() = runBlocking {
        for (template in PlanTemplateCatalog.templates) {
            for (unit in UnitSystem.entries) {
                val installed = repository().installTemplate(template.id, namesFor(template.id), unit)

                val items = installed.metaPlanId
                    ?.let { database.metaTrainingPlanDao().getItemsForMetaPlan(it) }.orEmpty()
                assertEquals(if (template.isMetaPlan) installed.trainingPlanIds else emptyList(), items.map { it.trainingPlanId })
                val stored = installed.trainingPlanIds.map { database.trainingPlanDao().getExercisesForPlan(it) }
                assertEquals(template.workouts.map { it.exercises.size }, stored.map { it.size })
                val configs = stored.flatten().map { it.toDomain().progressionConfig }
                assertFalse("$configs", configs.any { it is ProgressionConfig.Invalid })
                assertEquals(
                    template.workouts.flatMap { it.exercises }.map { it.isManual },
                    configs.map { it is ProgressionConfig.Manual }
                )
            }
        }
        assertEquals(1, database.exerciseDao().getAllExercisesList().count { it.name == "Klimmzug" })
    }

    @Test
    fun aFailureAtTheEndLeavesNothingBehind() = runBlocking {
        val before = database.exerciseDao().getAllExercisesList()
        val realDao = database.metaTrainingPlanDao()
        val failingDao = object : MetaTrainingPlanDao by realDao {
            override suspend fun replaceMetaPlanAndItems(
                plan: MetaTrainingPlanEntity,
                items: List<MetaPlanItemEntity>
            ): Long {
                realDao.replaceMetaPlanAndItems(plan, items)
                error("disk full")
            }
        }

        val result = runCatching {
            repository(failingDao).installTemplate("phat", namesFor("phat"), UnitSystem.METRIC)
        }

        assertEquals("disk full", result.exceptionOrNull()?.message)
        assertEquals(before, database.exerciseDao().getAllExercisesList())
        assertTrue(database.trainingPlanDao().getAllPlansList().isEmpty())
        assertTrue(realDao.getAllMetaPlansList().isEmpty())
        assertTrue(realDao.getAllMetaPlanItemsList().isEmpty())
    }
}
