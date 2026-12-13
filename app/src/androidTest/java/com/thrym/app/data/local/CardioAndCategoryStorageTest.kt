package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.MetaTrainingPlanRepositoryImpl
import com.thrym.app.data.repository.StatisticsRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.shared.cardio.CardioPlan
import com.thrym.shared.cardio.CardioPlanTarget
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The queries behind cardio and plan categories against the real database. */
@RunWith(AndroidJUnit4::class)
class CardioAndCategoryStorageTest {

    private lateinit var database: ThrymDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            ThrymDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() = database.close()

    private suspend fun exercise(name: String, category: String): Long = database.exerciseDao().insert(
        ExerciseEntity(name = name, primaryMuscleGroup = "BRUST", secondaryMuscleGroups = "", category = category, isCustom = true)
    )

    private suspend fun session(start: Long, end: Long?): Long =
        database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = start, endTime = end, name = "Session"))

    private suspend fun set(sessionId: Long, exerciseId: Long, at: Long, block: CardioBlock?): Long {
        val row = WorkoutSetEntity(
            sessionId = sessionId, exerciseId = exerciseId, setNumber = 1, reps = if (block == null) 5 else 0,
            weightKg = if (block == null) 60.0 else 0.0, setType = "NORMAL", completedAt = at
        )
        return database.workoutSetDao().insert(if (block == null) row else row.withCardio(block))
    }

    @Test
    fun cardioSetsComeFromFinishedWorkoutsOnly() = runBlocking {
        val run = exercise("Run", "CARDIO")
        val row = exercise("Row", "CARDIO")
        val bench = exercise("Bench", "LANGHANTEL")
        val first = session(1_000L, 2_000L)
        val open = session(3_000L, null)
        val timed = CardioBlock(durationSeconds = 600)
        val distance = CardioBlock(distanceMeters = 2_000.0)
        val intervals = CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 0)
        val later = set(first, run, 1_800L, distance)
        val earlier = set(first, run, 1_500L, timed)
        val rowing = set(first, row, 1_900L, intervals)
        set(first, bench, 1_600L, null)
        set(open, run, 3_500L, timed)
        val statistics = StatisticsRepositoryImpl(database.personalRecordDao(), database.workoutSetDao())

        val all = statistics.getCardioSets(10_000L)
        assertEquals(listOf(earlier, later, rowing), all.map { it.setId })
        assertEquals(listOf(timed, distance, intervals), all.map { it.block })
        assertEquals(listOf(rowing), statistics.getCardioSets(10_000L, row).map { it.setId })
        assertEquals(listOf(earlier), statistics.getCardioSets(1_500L, run).map { it.setId })
        assertNull(database.workoutSetDao().getMaxRepsForExercise(run))
    }

    @Test
    fun aCardioPlanIsStoredWithItsTarget() = runBlocking {
        val run = exercise("Run", "CARDIO")
        val plans = TrainingPlanRepositoryImpl(database.trainingPlanDao())
        val targets = CardioPlan.setTargets(CardioPlanTarget(2, CardioBlock(durationSeconds = 1_800, distanceMeters = 5_000.0)))

        val id = plans.savePlan(
            TrainingPlan(name = "Lauf", exercises = listOf(PlanExercise(exerciseId = run, orderIndex = 0, targetReps = 12, targetWeightKg = 40.0, setTargets = targets)))
        )

        val stored = plans.getPlanById(id)!!.exercises.single()
        assertEquals(targets, stored.setTargets)
        assertEquals(listOf(2, 1), listOf(stored.targetSets, stored.targetReps))
        assertEquals(0.0, stored.targetWeightKg, 0.0)
    }

    @Test
    fun categoriesOfPlansAndMetaPlansAreRenamedApart() = runBlocking {
        val plans = TrainingPlanRepositoryImpl(database.trainingPlanDao())
        val metaPlans = MetaTrainingPlanRepositoryImpl(database.metaTrainingPlanDao())
        val first = plans.savePlan(TrainingPlan(name = "A", category = "Reha"))
        val second = plans.savePlan(TrainingPlan(name = "B"))
        val meta = metaPlans.saveMetaPlan(MetaTrainingPlan(name = "M", category = "Reha"))
        val before = database.metaTrainingPlanDao().getMetaPlanById(meta)!!
            .copy(programCycle = 2, programWeek = 3, programWeekStartedAt = 900L, programCycleStartedAt = 700L)
        database.metaTrainingPlanDao().updateMetaPlan(before)

        plans.setCategory(second, "reha")
        plans.renameCategory("Reha", "Kraft")

        assertEquals(listOf("Kraft", "Kraft"), listOf(first, second).map { plans.getPlanById(it)!!.category })
        assertEquals(before, database.metaTrainingPlanDao().getMetaPlanById(meta))
        metaPlans.renameCategory("reha", "Aufbau")
        assertEquals(before.copy(category = "Aufbau"), database.metaTrainingPlanDao().getMetaPlanById(meta))
        metaPlans.setCategory(meta, null)
        assertEquals(before.copy(category = null), database.metaTrainingPlanDao().getMetaPlanById(meta))
    }
}
