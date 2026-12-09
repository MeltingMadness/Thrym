package com.thrym.shared.importing

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignImportReviewTest {

    private val zone = TimeZone.of("Europe/Berlin")
    private val catalog = DefaultExerciseCatalog.exercises()

    private val csv = """
        Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
        2025-03-03 18:00;1h;Upper;Bankdrücken;1;;60 kg;8;8;
        2025-03-03 18:00;1h;Upper;Latzug;1;;55 kg;10;10;
        2025-03-03 18:00;1h;Upper;Latzug;2;;55 kg;9;10;
        2025-03-03 18:00;1h;Upper;Jefferson Curl;1;;20 kg;10;10;
    """.trimIndent() + "\n"

    private fun review(): ForeignImportReview {
        val parsed = assertIs<ForeignImportResult.Success>(ForeignImport.parse(csv.encodeToByteArray(), zone)).import
        val current = BackupPayloadV1(
            formatVersion = 1,
            schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
            appVersion = "",
            exportedAtEpochMillis = 0,
            exercises = catalog,
            workoutSessions = emptyList(),
            workoutSets = emptyList(),
            trainingPlans = emptyList(),
            planExercises = emptyList(),
            personalRecords = emptyList(),
        )
        return ForeignImportReview(ForeignImportSession(current, parsed, zone))
    }

    private fun ForeignImportReview.row(source: String) = rows().single { it.sourceName == source }

    @Test
    fun rowsAreSortedBySetCountAndOnlySuggestionsNeedACheck() {
        val review = review()

        assertEquals("Latzug", review.rows().first().sourceName)
        assertTrue(review.row("Latzug").needsCheck)
        assertFalse(review.row("Bankdrücken").needsCheck)
        assertEquals("Bankdrücken (Langhantel)", review.row("Bankdrücken").targetName)
        assertFalse(review.row("Bankdrücken").targetIsCustom)
        assertTrue(review.row("Jefferson Curl").createsExercise)
        assertFalse(review.row("Jefferson Curl").needsCheck)
    }

    @Test
    fun confirmingOrChoosingRemovesTheCheckMarker() {
        val review = review()
        review.confirmSuggestion(review.row("Latzug").key)
        assertFalse(review.row("Latzug").needsCheck)

        val other = review()
        val narrow = catalog.first { it.name == "Latzug eng" }.id
        assertTrue(other.chooseExisting(other.row("Latzug").key, narrow))
        assertEquals("Latzug eng", other.row("Latzug").targetName)
        assertFalse(other.row("Latzug").needsCheck)
        assertFalse(other.chooseExisting(other.row("Latzug").key, 999_999))
        assertFalse(other.chooseExisting("unknown", narrow))
    }

    @Test
    fun newExerciseIsCleanedAndCountedInThePreview() {
        val review = review()
        val key = review.row("Bankdrücken").key
        val draft = review.newExerciseDraft(key)!!
        assertEquals("Bankdrücken", draft.name)

        assertEquals(NewExerciseNameProblem.TAKEN, review.setNewExercise(key, draft.copy(name = "Kreuzheben")))
        assertIs<ExerciseImportTarget.Existing>(review.row("Bankdrücken").target)

        assertNull(
            review.setNewExercise(
                key,
                draft.copy(name = "  Bankdrücken Liftin ", primaryMuscleGroup = "BRUST", secondaryMuscleGroups = listOf("BRUST", "TRIZEPS")),
            ),
        )
        val target = assertIs<ExerciseImportTarget.NewExercise>(review.row("Bankdrücken").target)
        assertEquals("Bankdrücken Liftin", target.name)
        assertEquals(listOf("TRIZEPS"), target.secondaryMuscleGroups)
        assertEquals(2, review.preview().newExerciseCount)
        assertEquals(2, review.merge(ForeignImportTexts("x", "y")).createdExerciseCount)
    }

    @Test
    fun rebasingKeepsTheChoicesThatStillWork() {
        val review = review()
        val latzug = review.row("Latzug").key
        val curl = review.row("Jefferson Curl").key
        val bench = review.row("Bankdrücken").key
        val pulldown = catalog.first { it.name == "Latzug eng" }.id
        assertTrue(review.chooseExisting(latzug, pulldown))
        assertNull(review.setNewExercise(curl, ExerciseImportTarget.NewExercise("Jefferson Curls", "RUECKEN", "LANGHANTEL")))
        review.confirmSuggestion(bench)

        // Meanwhile the user created an exercise with the name chosen for the new one.
        val own = com.thrym.shared.backup.BackupExercise(900, "Jefferson Curls", "RUECKEN", "", "LANGHANTEL", isCustom = true)
        val newer = review.session.current.copy(exercises = review.session.current.exercises + own)
        val rebased = review.rebasedOn(newer)

        assertEquals(newer, rebased.session.current)
        assertEquals(review.rows().map { it.key }, rebased.rows().map { it.key })
        assertEquals(ExerciseImportTarget.Existing(pulldown), rebased.targets[latzug])
        assertTrue(rebased.row("Latzug").isChangedByUser)
        // The name is taken now: the row falls back to the new proposal, which is the new exercise.
        assertEquals(ExerciseImportTarget.Existing(900), rebased.targets[curl])
        assertTrue(rebased.row("Bankdrücken").isChangedByUser)
    }
}
