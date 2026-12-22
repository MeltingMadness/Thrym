package com.thrym.shared.importing

import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.BackupPlanExercise
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignPlanImportSessionTest {

    private val catalog = DefaultExerciseCatalog.exercises()
    private val german = ForeignPlanImportTexts(dayLabel = "Tag")
    private val english = ForeignPlanImportTexts(dayLabel = "Day")
    private val now = 1_800_000_000_000L

    private fun parsed(text: String = ForeignPlanImportFixtures.GERMAN_CSV): ParsedPlanImport =
        assertIs<ForeignImportResult.PlansSuccess>(ForeignImport.parse(text.encodeToByteArray())).import

    private fun payload(
        plans: List<BackupTrainingPlan> = emptyList(),
        planExercises: List<BackupPlanExercise> = emptyList(),
        metaPlans: List<BackupMetaTrainingPlan> = emptyList(),
        metaItems: List<BackupMetaPlanItem> = emptyList(),
    ) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0,
        exercises = catalog,
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = plans,
        planExercises = planExercises,
        personalRecords = emptyList(),
        metaTrainingPlans = metaPlans,
        metaPlanItems = metaItems,
    )

    private fun session(current: BackupPayloadV1 = payload(), text: String = ForeignPlanImportFixtures.GERMAN_CSV) =
        ForeignPlanImportSession(current, parsed(text), assistedNameSuffix = "assistiert")

    private fun assertValid(merged: BackupPayloadV1) {
        val result = BackupPayloadValidator.validate(merged, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(result.isValid, result.errors.joinToString())
    }

    @Test
    fun aNewExerciseCannotTakeTheNameOfABuiltInOneInAnotherAppLanguage() {
        val names = mapOf("Développé couché (barre)" to "Bankdrücken (Langhantel)")
        val review = ForeignPlanImportReview(
            ForeignPlanImportSession(payload(), parsed(), localizedBuiltInNames = names).rebasedOn(payload()),
        )
        val row = review.rows().first()
        val draft = assertNotNull(review.newExerciseDraft(row.key))
        assertEquals(
            NewExerciseNameProblem.TAKEN,
            review.setNewExercise(row.key, draft.copy(name = "Développé couché (barre)")),
        )
    }

    @Test
    fun listsTheImportablePlansAndPreselectsTheNewest() {
        val session = session()

        assertEquals(listOf("Herbstblock", "Sanft A/B", "Probewoche"), session.plans.map { it.name })
        assertEquals(listOf(2, 2, 1), session.plans.map { it.dayCount })
        assertEquals(listOf(10, 4, 1), session.plans.map { it.exerciseCount })
        assertEquals(listOf(12, 8, 1), session.plans.map { it.durationWeeks })
        assertEquals(LocalDate(2026, 9, 10), session.plans[0].startDate)
        assertEquals(setOf(0), session.defaultSelection)
    }

    @Test
    fun preselectsTheLatestStartDateWhereverItIsInTheFile() {
        val text = """
            "Alt · 2 Wochen";2024-01-01
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"

            "Ohne Datum · 2 Wochen";irgendwann
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"

            "Neu · 2 Wochen";2026-03-01
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"
        """.trimIndent()

        assertEquals(setOf(2), session(text = text).defaultSelection)
    }

    @Test
    fun plansWithoutImportableDaysAreNotOffered() {
        val text = """
            "Leer · 2 Wochen";2026-05-01
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"0 Sätze";"8 Wdh"

            "Voll · 2 Wochen";2026-01-01
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel";"3 Sätze";"8 Wdh"
            "Tag 2 · B"
            "1. Bankdrücken · Langhantel";"0 Sätze";"8 Wdh"
        """.trimIndent()
        val session = session(text = text)

        assertEquals(listOf("Voll"), session.plans.map { it.name })
        assertEquals(setOf(0), session.defaultSelection)
        assertEquals(
            listOf(
                ForeignPlanImportNote(ForeignPlanImportNoteReason.ZERO_SET_EXERCISES, 1),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.EMPTY_DAYS, 1),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.EMPTY_PLANS, 1),
            ),
            session.preview(setOf(0), emptyMap()).notes,
        )
    }

    @Test
    fun mappingsCoverOnlyTheSelectedPlans() {
        val session = session()

        val newest = session.mappings(setOf(0)).map { it.displayName }.toSet()
        val all = session.mappings(setOf(0, 1, 2)).map { it.displayName }.toSet()

        assertTrue("Kniebeugen · Langhantel" in newest)
        assertFalse("Latzug · Kabelzug" in newest)
        assertFalse("Beinpresse dual · Maschine" in all, "an exercise with 0 sets is not mapped")
        assertTrue("Latzug · Kabelzug" in all)
        val squat = session.mappings(setOf(0)).first { it.sourceName == "Kniebeugen" }
        assertEquals(4, squat.setCount)
        assertEquals(1, squat.workoutCount)
        assertIs<ExerciseImportTarget.Existing>(squat.match.target)
        // The same name with other equipment is its own exercise.
        assertEquals(2, session.mappings(setOf(0)).count { it.sourceName == "Wadenheben im Stehen" })
    }

    @Test
    fun previewCountsPlansMetaPlansAndNotesOfTheSelection() {
        val session = session()

        val newest = session.preview(setOf(0), emptyMap())
        assertEquals(1, newest.selectedPlanCount)
        assertEquals(2, newest.trainingPlanCount)
        assertEquals(1, newest.metaPlanCount)
        assertEquals(10, newest.planExerciseCount)
        assertEquals(
            listOf(
                ForeignPlanImportNote(ForeignPlanImportNoteReason.ZERO_SET_EXERCISES, 1),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED, 1),
            ),
            newest.notes,
        )

        val all = session.preview(setOf(0, 1, 2), emptyMap())
        assertEquals(5, all.trainingPlanCount)
        assertEquals(2, all.metaPlanCount)
        assertEquals(15, all.planExerciseCount)
        assertEquals(
            listOf(
                ForeignPlanImportNote(ForeignPlanImportNoteReason.ZERO_SET_EXERCISES, 2),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED, 2),
            ),
            all.notes,
        )
        assertEquals(0, session.preview(emptySet(), emptyMap()).trainingPlanCount)
    }

    @Test
    fun aPlanRowOnACardioExerciseHasBlocksInsteadOfReps() {
        val session = session(text = ForeignPlanImportFixtures.ENGLISH_CSV.replace("Pull-Up", "Schwimmen"))
        val merged = session.merge(session.plans.indices.toSet(), emptyMap(), german, now).payload
        val swimming = merged.exercises.single { it.name == "Schwimmen" }

        assertValid(merged)
        assertEquals("CARDIO", swimming.category)
        val row = merged.planExercises.single { it.exerciseId == swimming.id }
        assertEquals(3, row.targetSets)
        assertEquals(1, row.targetReps)
    }

    @Test
    fun mergeCreatesOnePlanPerDayAndAMetaPlanPerMultiDayPlan() {
        val session = session()
        val result = session.merge(setOf(0, 1, 2), emptyMap(), german, now)
        val merged = result.payload

        assertValid(merged)
        assertEquals(5, result.trainingPlanCount)
        assertEquals(2, result.metaPlanCount)
        assertEquals(15, result.planExerciseCount)
        // Oldest first, so the newest plan of the file is the newest in Thrym.
        assertEquals(
            listOf(
                "Probewoche",
                "Sanft A/B · Tag 1: A",
                "Sanft A/B · Tag 2: B",
                "Herbstblock · Tag 1: SCHWERE BEINE & BRUST",
                "Herbstblock · Tag 2: ZIEHEN",
            ),
            merged.trainingPlans.map { it.name },
        )
        assertEquals(listOf("Sanft A/B", "Herbstblock"), merged.metaTrainingPlans.map { it.name })
        assertEquals(merged.trainingPlans.map { it.name }, result.trainingPlanNames)
        assertEquals((1L..5L).toList(), merged.trainingPlans.map { it.id })
        // Android lists plans newest first: the newest plan on top, its days from Tag 1 down.
        assertEquals(5, merged.trainingPlans.map { it.createdAt }.distinct().size)
        assertEquals(
            listOf(
                "Herbstblock · Tag 1: SCHWERE BEINE & BRUST",
                "Herbstblock · Tag 2: ZIEHEN",
                "Sanft A/B · Tag 1: A",
                "Sanft A/B · Tag 2: B",
                "Probewoche",
            ),
            merged.trainingPlans.sortedByDescending { it.createdAt }.map { it.name },
        )

        val herbst = merged.metaTrainingPlans.single { it.name == "Herbstblock" }
        val items = merged.metaPlanItems.filter { it.metaPlanId == herbst.id }.sortedBy { it.orderIndex }
        assertEquals(listOf(0, 1), items.map { it.orderIndex })
        assertEquals(
            listOf("Herbstblock · Tag 1: SCHWERE BEINE & BRUST", "Herbstblock · Tag 2: ZIEHEN"),
            items.map { item -> merged.trainingPlans.single { it.id == item.trainingPlanId }.name },
        )
        // No meta-plan for the plan with one day.
        val single = merged.trainingPlans.single { it.name == "Probewoche" }
        assertTrue(merged.metaPlanItems.none { it.trainingPlanId == single.id })
    }

    @Test
    fun mergeTakesSetsRepsSupersetsAndLeavesDropSetsAndZeroSetsOut() {
        val merged = session().merge(setOf(0), emptyMap(), german, now).payload
        val planIds = merged.trainingPlans.associate { it.name to it.id }
        fun exercisesOf(name: String) = merged.planExercises.filter { it.planId == planIds.getValue(name) }.sortedBy { it.orderIndex }

        val day1 = exercisesOf("Herbstblock · Tag 1: SCHWERE BEINE & BRUST")
        assertEquals(listOf(0, 1, 2, 3, 4), day1.map { it.orderIndex })
        assertEquals(listOf(4, 3, 3, 3, 1), day1.map { it.targetSets })
        assertEquals(listOf(8, 10, 15, 12, 10), day1.map { it.targetReps })
        assertEquals(listOf(null, null, 1, 1, null), day1.map { it.supersetGroupId })
        assertTrue(day1.all { it.targetWeightKg == 0.0 && it.setTargets.isEmpty() && it.restSeconds == null })
        assertTrue(day1.all { it.progression == BackupProgressionConfig() })

        val day2 = exercisesOf("Herbstblock · Tag 2: ZIEHEN")
        // Rows with drop sets keep their work sets only; the 0-set exercise is gone.
        assertEquals(listOf(4, 3, 3, 3, 3), day2.map { it.targetSets })
        assertEquals(listOf(null, null, 1, 1, 1), day2.map { it.supersetGroupId })
        assertEquals(5, day2.size)
    }

    @Test
    fun supersetsFollowThePlanEditor() {
        val text = """
            "S · 1 Woche";2026-01-01
            "Tag 1 · A"
            "1. Kniebeugen · Langhantel · Superset 3";"3 Sätze";"8 Wdh"
            "2. Bankdrücken · Langhantel · Superset 3";"3 Sätze";"8 Wdh"
            "3. Rudern · Kabelzug · Superset 5";"3 Sätze";"8 Wdh"
            "4. Latzug · Kabelzug";"3 Sätze";"8 Wdh"
            "5. Curl · Kurzhanteln · Superset 3";"3 Sätze";"8 Wdh"
            "6. Dips · Körpergewicht · Superset 3";"3 Sätze";"8 Wdh"
            "7. Plank · Körpergewicht · Superset 4";"0 Sätze";"8 Wdh"
            "8. Crunch · Maschine · Superset 4";"3 Sätze";"8 Wdh"
        """.trimIndent()

        val merged = session(text = text).merge(setOf(0), emptyMap(), german, now).payload

        assertValid(merged)
        assertEquals("S", merged.trainingPlans.single().name)
        // Runs of the same label with two or more exercises, numbered per plan; single labels dropped.
        assertEquals(listOf(1, 1, null, null, 2, 2, null), merged.planExercises.sortedBy { it.orderIndex }.map { it.supersetGroupId })
    }

    @Test
    fun takenNamesGetANumberAcrossPlansAndMetaPlans() {
        val current = payload(
            plans = listOf(
                BackupTrainingPlan(7, "probewoche", 1),
                BackupTrainingPlan(8, "Herbstblock · Tag 2: ZIEHEN", 1),
            ),
            metaPlans = listOf(BackupMetaTrainingPlan(3, "Herbstblock", 1)),
        )

        val result = session(current).merge(setOf(0, 2), emptyMap(), german, now)

        assertValid(result.payload)
        assertEquals(
            listOf("Probewoche (2)", "Herbstblock · Tag 1: SCHWERE BEINE & BRUST", "Herbstblock · Tag 2: ZIEHEN (2)"),
            result.trainingPlanNames,
        )
        assertEquals(listOf("Herbstblock (2)"), result.metaPlanNames)
        assertEquals(listOf(9L, 10L, 11L), result.payload.trainingPlans.drop(2).map { it.id })
        assertEquals(4L, result.payload.metaTrainingPlans.last().id)
    }

    @Test
    fun aSecondImportOfTheSameFileNumbersItsNames() {
        val first = session().merge(setOf(0), emptyMap(), german, now).payload

        val second = session(first).merge(setOf(0), emptyMap(), german, now + 1000)

        assertValid(second.payload)
        assertEquals(listOf("Herbstblock (2)"), second.metaPlanNames)
        assertEquals(
            listOf("Herbstblock · Tag 1: SCHWERE BEINE & BRUST (2)", "Herbstblock · Tag 2: ZIEHEN (2)"),
            second.trainingPlanNames,
        )
        assertEquals(0, second.createdExerciseCount, "the exercises of the first import are reused")
    }

    @Test
    fun englishExportGetsEnglishDayNamesRangesAndTimeNotes() {
        val session = session(text = ForeignPlanImportFixtures.ENGLISH_CSV)
        val preview = session.preview(setOf(0, 1), emptyMap())
        assertEquals(
            listOf(
                ForeignPlanImportNote(ForeignPlanImportNoteReason.DROP_SETS_NOT_IMPORTED, 2),
                ForeignPlanImportNote(ForeignPlanImportNoteReason.TIME_GOALS_NOT_IMPORTED, 1),
            ),
            preview.notes,
        )

        val result = session.merge(setOf(0, 1), emptyMap(), english, now)

        assertValid(result.payload)
        assertEquals(listOf("Single Day", "Push Pull · Day 1: Push", "Push Pull · Day 2 Pull"), result.trainingPlanNames)
        val push = result.payload.trainingPlans.single { it.name == "Push Pull · Day 1: Push" }
        val pushExercises = result.payload.planExercises.filter { it.planId == push.id }.sortedBy { it.orderIndex }
        assertEquals(listOf(6, 12, 15), pushExercises.map { it.targetReps })
        assertEquals(listOf(null, 1, 1), pushExercises.map { it.supersetGroupId })
        val pull = result.payload.trainingPlans.single { it.name == "Push Pull · Day 2 Pull" }
        assertEquals(
            listOf(8, ForeignPlanImportSession.DEFAULT_REPS),
            result.payload.planExercises.filter { it.planId == pull.id }.sortedBy { it.orderIndex }.map { it.targetReps },
        )
    }

    @Test
    fun dayNamesGetTheDayNumberUnlessTheyHaveOne() {
        fun name(number: Int, day: String, texts: ForeignPlanImportTexts = german) =
            ForeignPlanImportSession.dayName(number, day, texts)

        assertEquals("Tag 1: A", name(1, "A"))
        assertEquals("Tag 1: HEAVY", name(1, "Tag 1: HEAVY"))
        assertEquals("Tag 2-Brust, Triceps", name(1, "Tag 2-Brust, Triceps"))
        assertEquals("Day 3", name(3, "Day 3"))
        assertEquals("Tag 4", name(4, ""))
        assertEquals("Day 1: Legs", name(1, "Legs", english))
    }

    @Test
    fun newExercisesAreCreatedOnceAndUserTargetsWin() {
        val session = session()
        val mappings = session.mappings(setOf(0))
        val squat = mappings.first { it.sourceName == "Kniebeugen" }
        val newOnes = mappings.filter { it.match.target is ExerciseImportTarget.NewExercise }
        val bench = catalog.first { it.name == "Bankdrücken (Langhantel)" }

        val result = session.merge(setOf(0), mapOf(squat.key to ExerciseImportTarget.Existing(bench.id)), german, now)

        assertValid(result.payload)
        assertEquals(newOnes.size, result.createdExerciseCount)
        assertEquals(newOnes.size, session.preview(setOf(0), emptyMap()).newExerciseCount)
        val day1 = result.payload.trainingPlans.first()
        assertEquals(bench.id, result.payload.planExercises.first { it.planId == day1.id && it.orderIndex == 0 }.exerciseId)
        val created = result.payload.exercises.drop(catalog.size)
        assertTrue(created.all { it.isCustom && it.id > catalog.maxOf { e -> e.id } })
        assertNull(created.firstOrNull { it.name.isBlank() })
    }
}
