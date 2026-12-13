package com.thrym.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.local.entity.TrainingMaxEntity
import com.thrym.app.data.local.entity.WorkoutSessionEntity
import com.thrym.app.data.local.entity.WorkoutSetEntity
import com.thrym.app.data.repository.ExerciseRepositoryImpl
import com.thrym.app.data.repository.MetaTrainingPlanRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.domain.model.MetaTrainingPlan
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Room 18 against the real database: training maxes, references inside the JSON, program position, cardio. */
@RunWith(AndroidJUnit4::class)
class TrainingMaxStorageTest {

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

    private suspend fun exercise(name: String, category: String = "LANGHANTEL"): Long = database.exerciseDao().insert(
        ExerciseEntity(name = name, primaryMuscleGroup = "BRUST", secondaryMuscleGroups = "", category = category, isCustom = true)
    )

    @Test
    fun currentTrainingMaxIsTheLatestEntryThenTheHighestId() = runBlocking {
        val bench = exercise("Bench")
        val dao = database.trainingMaxDao()
        assertNull(dao.getCurrent(bench))
        dao.insert(TrainingMaxEntity(exerciseId = bench, valueKg = 100.0, recordedAt = 2_000L))
        dao.insert(TrainingMaxEntity(exerciseId = bench, valueKg = 90.0, recordedAt = 1_000L))
        assertEquals(100.0, dao.getCurrent(bench)!!.valueKg, 0.0)
        dao.insert(TrainingMaxEntity(exerciseId = bench, valueKg = 102.5, recordedAt = 2_000L))
        assertEquals(102.5, dao.getCurrent(bench)!!.valueKg, 0.0)
        assertEquals(listOf(90.0, 100.0, 102.5), dao.observeAll().first().map { it.valueKg })
    }

    @Test
    fun deletingAnExerciseRespectsPercentageReferencesAndTakesItsTrainingMaxesAlong() = runBlocking {
        val bench = exercise("Bench")
        val closeGrip = exercise("Close Grip")
        val maxes = database.trainingMaxDao()
        maxes.insert(TrainingMaxEntity(exerciseId = bench, valueKg = 100.0, recordedAt = 1_000L))
        val plans = TrainingPlanRepositoryImpl(database.trainingPlanDao())
        val exercises = ExerciseRepositoryImpl(database.exerciseDao())
        val planId = plans.savePlan(
            TrainingPlan(
                name = "Plan",
                exercises = listOf(
                    PlanExercise(
                        exerciseId = closeGrip, orderIndex = 0, targetSets = 1, targetReps = 5, targetWeightKg = 0.0,
                        setTargets = listOf(PlannedSet(reps = 5, percent = 70.0, percentOfExerciseId = bench))
                    )
                )
            )
        )

        // Only the JSON of the other exercise knows bench, so it is archived and keeps its value.
        exercises.deleteCustomExercise(bench)
        assertTrue(database.exerciseDao().getExerciseById(bench)!!.isArchived)
        assertEquals(1, maxes.getAll().size)

        // Deleting the plan keeps the training max; without a reference the exercise really goes.
        plans.deletePlan(planId)
        assertEquals(1, maxes.getAll().size)
        exercises.deleteCustomExercise(bench)
        assertNull(database.exerciseDao().getExerciseById(bench))
        assertTrue(maxes.getAll().isEmpty())
    }

    @Test
    fun savingAMetaPlanKeepsItsProgramPosition() = runBlocking {
        val dao = database.metaTrainingPlanDao()
        val repository = MetaTrainingPlanRepositoryImpl(dao)
        val id = repository.saveMetaPlan(MetaTrainingPlan(name = "Block", category = "Kraft"))
        val form = repository.getMetaPlanById(id)!!
        assertEquals(listOf(1, 1), listOf(form.programCycle, form.programWeek))
        val moved = dao.getMetaPlanById(id)!!.copy(programCycle = 2, programWeek = 3, programWeekStartedAt = 900L, programCycleStartedAt = 700L)
        dao.updateMetaPlan(moved)

        repository.saveMetaPlan(form.copy(name = "Neu"))

        assertEquals(moved.copy(name = "Neu"), dao.getMetaPlanById(id))
    }

    @Test
    fun cardioSetsCountAsTrainingButNotAsWeight() = runBlocking {
        val rowing = exercise("Rowing", "CARDIO")
        val sessionId = database.workoutSessionDao().insert(WorkoutSessionEntity(startTime = 1_000L, endTime = 2_000L, name = "Session"))
        val block = CardioBlock(durationSeconds = 1_200, distanceMeters = 4_000.0)
        val setId = database.workoutSetDao().insert(
            WorkoutSetEntity(sessionId = sessionId, exerciseId = rowing, setNumber = 1, reps = 0, weightKg = 0.0, setType = "NORMAL", completedAt = 1_500L)
                .withCardio(block)
        )

        assertEquals(block, database.workoutSetDao().getSetById(setId)!!.toDomain().cardio)
        assertEquals(rowing, database.workoutSetDao().observeExerciseTrainingSummaries().first().single().exerciseId)
        assertNull(database.workoutSetDao().getMaxWeightForExercise(rowing))
    }
}
