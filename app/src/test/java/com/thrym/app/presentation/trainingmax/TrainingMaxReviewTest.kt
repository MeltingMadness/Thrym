package com.thrym.app.presentation.trainingmax

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.FailurePolicy
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.fakes.FakeExerciseRepository
import com.thrym.app.fakes.FakeProgressionRepository
import com.thrym.app.fakes.FakeTrainingMaxRepository
import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.TrainingMaxChange
import com.thrym.shared.trainingmax.TrainingMaxReason
import com.thrym.shared.trainingmax.TrainingMaxSuggestion
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrainingMaxReviewTest {
    private val trainingMaxes = FakeTrainingMaxRepository()
    private val targets = FakeProgressionRepository()
    private val exercises = FakeExerciseRepository().apply {
        addExercise(barbell(SQUAT, "Kniebeuge"))
        addExercise(barbell(BENCH, "Bankdrücken (Langhantel)"))
    }

    private fun TestScope.review() = TrainingMaxReview(trainingMaxes, targets, exercises, backgroundScope)

    @Test
    fun `Ergebnis des 1+-Satzes nennt Mindestzahl und Schwelle der Karte`() = runTest {
        trainingMaxes.suggestions.value = listOf(afterWorkout(SQUAT, sessionId = 4), afterWorkout(BENCH, sessionId = 3))
        targets.targets.value = listOf(card(SQUAT))
        val review = review()
        review.observe { it.suggestion.sourceSessionId == 4L }
        runCurrent()

        val item = review.state.value.items.single()
        assertEquals(ExerciseName("Kniebeuge", false), item.exercise)
        assertEquals(1, item.topSetMinimum)
        assertEquals(3, item.stallThreshold)
        assertNull(review.state.value.completedCycle)
    }

    @Test
    fun `am Zyklusende stehen alle Uebungen des Programms mit dem beendeten Zyklus da`() = runTest {
        trainingMaxes.programs.value = listOf(
            ProgramStatus(metaPlanId = 2, cycle = 3, week = 1, weekCount = 3, donePlanIds = emptyList())
        )
        trainingMaxes.suggestions.value = listOf(afterCycle(SQUAT), afterCycle(BENCH))
        val review = review()
        review.observe { it.metaPlanId == 2L }
        runCurrent()

        assertEquals(listOf(SQUAT, BENCH), review.state.value.items.map { it.suggestion.exerciseId })
        assertEquals(2, review.state.value.completedCycle)
    }

    @Test
    fun `eine Entscheidung speichert einmal und schliesst den Vorschlag`() = runTest {
        trainingMaxes.suggestions.value = listOf(afterCycle(SQUAT), afterCycle(BENCH))
        val review = review()
        review.observe { true }
        runCurrent()

        review.decide(mapOf(SQUAT to 127.5))
        review.decide(mapOf(SQUAT to 130.0))
        runCurrent()

        assertEquals(listOf(mapOf(SQUAT to 127.5)), trainingMaxes.savedTrainingMaxes)
        assertEquals(listOf(BENCH), review.state.value.items.map { it.suggestion.exerciseId })
        assertEquals(TrainingMaxReviewMessage.SAVED, review.state.value.message)
    }

    @Test
    fun `spaeter speichert nichts`() = runTest {
        trainingMaxes.suggestions.value = listOf(afterCycle(SQUAT))
        val review = review()
        review.observe { true }
        runCurrent()
        review.postpone()
        runCurrent()

        assertTrue(review.state.value.isPostponed)
        assertTrue(trainingMaxes.savedTrainingMaxes.isEmpty())
        assertEquals(1, trainingMaxes.suggestions.value.size)
    }

    @Test
    fun `alle uebernehmen laesst Uebungen offen, bei denen man selbst waehlen muss`() = runTest {
        val choice = afterCycle(BENCH).let { it.copy(suggestion = it.suggestion.copy(reason = TrainingMaxReason.TOP_SET_MISSING)) }
        trainingMaxes.suggestions.value = listOf(afterCycle(SQUAT), choice)
        val review = review()
        review.observe { true }
        runCurrent()

        assertEquals(listOf(SQUAT), review.state.value.acceptable.map { it.suggestion.exerciseId })
        assertEquals(listOf(SQUAT, BENCH), review.state.value.items.map { it.suggestion.exerciseId })
    }

    @Test
    fun `ein Fehler beim Speichern laesst den Vorschlag offen`() = runTest {
        mockkObject(AppLogger)
        every { AppLogger.e(any(), any(), any()) } returns Unit
        try {
            trainingMaxes.suggestions.value = listOf(afterCycle(SQUAT))
            trainingMaxes.failSave = true
            val review = review()
            review.observe { true }
            runCurrent()
            review.decide(mapOf(SQUAT to 130.0))
            runCurrent()

            assertEquals(TrainingMaxReviewMessage.SAVE_FAILED, review.state.value.message)
            assertEquals(1, review.state.value.items.size)
            assertTrue(!review.state.value.isBusy)
        } finally {
            unmockkObject(AppLogger)
        }
    }

    @Test
    fun `automatisch uebernommene Erhoehungen nennen den alten und den neuen Wert`() = runTest {
        trainingMaxes.trainingMaxes.value = listOf(BackupTrainingMax(id = 1, exerciseId = SQUAT, valueKg = 127.5, recordedAt = 1))
        trainingMaxes.automaticIncreases = mapOf(SQUAT to 130.0)
        val review = review()
        review.applyAutomaticIncreases()

        assertEquals(
            listOf(AppliedTrainingMax(ExerciseName("Kniebeuge", false), fromKg = 127.5, toKg = 130.0)),
            review.state.value.applied
        )
    }

    private fun afterWorkout(exerciseId: Long, sessionId: Long) = OpenTrainingMaxSuggestion(
        metaPlanId = null,
        suggestion = suggestion(exerciseId, "TM_AMRAP", TrainingMaxReason.REPS_REACHED).copy(sourceSessionId = sessionId, topSetReps = 3)
    )

    private fun afterCycle(exerciseId: Long) =
        OpenTrainingMaxSuggestion(metaPlanId = 2, suggestion = suggestion(exerciseId, "TM_CYCLE", TrainingMaxReason.CYCLE_COMPLETED))

    private fun suggestion(exerciseId: Long, scheme: String, reason: TrainingMaxReason) = TrainingMaxSuggestion(
        exerciseId = exerciseId,
        scheme = scheme,
        currentKg = 127.5,
        suggested = TrainingMaxChange.INCREASE,
        reason = reason,
        increasedKg = 130.0,
        reducedKg = 112.5,
        decisionNotBefore = 1
    )

    private fun card(exerciseId: Long) = WorkoutPlanTarget(
        id = 1,
        sessionId = 4,
        planId = 1,
        exerciseId = exerciseId,
        orderIndex = 0,
        supersetGroupId = null,
        target = ProgressionTarget(sets = 2, reps = 5, weightKg = 95.0),
        config = ProgressionConfig.TrainingMax(
            scheme = ProgressionScheme.TM_AMRAP,
            step = WeightStep(originalValue = 2.5, originalUnit = UnitSystem.METRIC, kilograms = 2.5),
            failurePolicy = FailurePolicy(stallThreshold = 3)
        ),
        setTargets = listOf(
            PlannedSet(reps = 5, weightKg = 95.0, percent = 75.0, trainingMaxKg = 127.5),
            PlannedSet(reps = 1, weightKg = 120.0, percent = 95.0, trainingMaxKg = 127.5, amrap = true)
        )
    )

    private companion object {
        const val SQUAT = 7L
        const val BENCH = 8L

        fun barbell(id: Long, name: String) = Exercise(
            id = id, name = name, primaryMuscleGroup = MuscleGroup.QUADRIZEPS, category = ExerciseCategory.LANGHANTEL
        )
    }
}
