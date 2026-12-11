package com.thrym.shared.importing

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.model.ExerciseCategory
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignPlanImportReviewTest {

    private val catalog = DefaultExerciseCatalog.exercises()
    private val texts = ForeignPlanImportTexts("Tag")

    private fun payload(plans: List<BackupTrainingPlan> = emptyList()) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0,
        exercises = catalog,
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = plans,
        planExercises = emptyList(),
        personalRecords = emptyList(),
    )

    private fun review(current: BackupPayloadV1 = payload()): ForeignPlanImportReview {
        val parsed = assertIs<ForeignImportResult.PlansSuccess>(
            ForeignImport.parse(ForeignPlanImportFixtures.GERMAN_CSV.encodeToByteArray()),
        ).import
        return ForeignPlanImportReview(ForeignPlanImportSession(current, parsed))
    }

    @Test
    fun startsWithTheNewestPlanAndItsExercises() {
        val review = review()

        assertEquals(listOf(true, false, false), review.plans().map { it.isSelected })
        assertEquals(setOf(0), review.selection)
        assertFalse(review.rows().any { it.sourceName == "Latzug · Kabelzug" })
        assertEquals(1, review.preview().selectedPlanCount)
    }

    @Test
    fun togglingPlansChangesRowsAndPreview() {
        val review = review()

        assertTrue(review.togglePlan(1))
        assertEquals(setOf(0, 1), review.selection)
        assertTrue(review.rows().any { it.sourceName == "Latzug · Kabelzug" })
        assertEquals(4, review.preview().trainingPlanCount)

        assertTrue(review.togglePlan(0))
        assertEquals(setOf(1), review.selection)
        assertFalse(review.rows().any { it.sourceName == "Kniebeugen · Langhantel" })
        assertFalse(review.togglePlan(7))
        assertTrue(review.setPlanSelected(1, false))
        assertEquals(emptySet(), review.selection)
        assertEquals(emptyList(), review.rows())
        assertEquals(0, review.merge(texts, 1L).trainingPlanCount)
    }

    @Test
    fun exerciseChoicesSurviveDeselectingTheirPlan() {
        val review = review()
        val row = review.rows().first { it.sourceName == "Kniebeugen · Langhantel" }
        val bench = catalog.first { it.name == "Bankdrücken (Langhantel)" }

        assertTrue(review.chooseExisting(row.key, bench.id))
        review.togglePlan(0)
        assertFalse(review.chooseExisting(row.key, bench.id), "not in the selection")
        review.togglePlan(0)

        val again = review.rows().first { it.key == row.key }
        assertEquals(ExerciseImportTarget.Existing(bench.id), again.target)
        assertTrue(again.isChangedByUser)
        val result = review.merge(texts, 1L)
        assertTrue(result.payload.planExercises.any { it.exerciseId == bench.id })
    }

    @Test
    fun newExercisesUseTheSameRulesAsTheWorkoutImport() {
        val review = review()
        val row = review.rows().first { it.sourceName == "Kniebeugen · Langhantel" }
        val draft = review.newExerciseDraft(row.key)!!

        assertEquals(NewExerciseNameProblem.TAKEN, review.setNewExercise(row.key, draft.copy(name = "Bankdrücken (Langhantel)")))
        assertEquals(NewExerciseNameProblem.EMPTY, review.setNewExercise(row.key, draft.copy(name = " ")))
        val own = ExerciseImportTarget.NewExercise("Meine Kniebeuge", MuscleGroup.QUADRIZEPS.name, ExerciseCategory.LANGHANTEL.name)
        assertNull(review.setNewExercise(row.key, own))
        assertTrue(review.rows().first { it.key == row.key }.createsExercise)

        val merged = review.merge(texts, 1L).payload
        val created = merged.exercises.single { it.name == "Meine Kniebeuge" }
        assertTrue(merged.planExercises.any { it.exerciseId == created.id })
    }

    @Test
    fun rebaseKeepsSelectionAndChoices() {
        val review = review()
        review.togglePlan(2)
        val row = review.rows().first { it.sourceName == "Kniebeugen · Langhantel" }
        val bench = catalog.first { it.name == "Bankdrücken (Langhantel)" }
        review.chooseExisting(row.key, bench.id)

        val rebased = review.rebasedOn(payload(plans = listOf(BackupTrainingPlan(1, "Probewoche", 1))))

        assertEquals(setOf(0, 2), rebased.selection)
        assertEquals(ExerciseImportTarget.Existing(bench.id), rebased.rows().first { it.key == row.key }.target)
        assertTrue("Probewoche (2)" in rebased.merge(texts, 1L).trainingPlanNames)
    }
}
