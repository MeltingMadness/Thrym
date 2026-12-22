package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.BackupPersonalRecord
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.backup.WARMUP_SET_TYPE
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignImportSessionTest {

    private val zone = TimeZone.of("Europe/Berlin")
    private val texts = ForeignImportTexts(sourceNote = "Importiert aus Liftin")
    private val catalog = DefaultExerciseCatalog.exercises()
    private fun idOf(name: String): Long = catalog.first { it.name == name }.id

    /** Synthetic Liftin export in German, like a real one: German names, English header. */
    private val csv = """
        Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Bankdrücken;1;x;40 kg;10;;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Bankdrücken;1;;60 kg;8;8;8
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Bankdrücken;2;;62.5 kg;6;8;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Klimmzug hoch (assistiert);1;;-14 kg;8;8;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Klimmzug hoch (assistiert);2;;-12.5 kg;7;8;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Klimmzug hoch (assistiert);3;;0 kg;5;8;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Ab-Crunch an der Maschine ;1;;30 kg;15;15;
        2025-03-03 18:00;1h 2m;Oberkörper 1/2;Ab-Crunch an der Maschine ;2;;30 kg;0;15;
        2025-03-05 07:30;45m;Unterkörper 1/2;Kniebeugen;1;;100 kg;5;5;
        2025-03-05 07:30;45m;Unterkörper 1/2;Kniebeugen;2;;100 kg;5;5;
        2025-03-05 07:30;45m;Unterkörper 1/2;Latzug;1;;55 kg;10;10;
        2025-03-05 07:30;45m;Unterkörper 1/2;Plank;1;;;45s;;
        2025-03-07 12:00;30m;Mobility;Plank;1;;;60s;;
    """.trimIndent() + "\n"

    private fun parsed(text: String = csv): ParsedForeignImport =
        assertIs<ForeignImportResult.Success>(ForeignImport.parse(text.encodeToByteArray(), zone)).import

    private fun millis(dateTime: LocalDateTime): Long = dateTime.toInstant(zone).toEpochMilliseconds()

    private fun payload(
        exercises: List<BackupExercise> = catalog,
        sessions: List<BackupWorkoutSession> = emptyList(),
        sets: List<BackupWorkoutSet> = emptyList(),
        records: List<BackupPersonalRecord> = emptyList(),
    ) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0,
        exercises = exercises,
        workoutSessions = sessions,
        workoutSets = sets,
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = records,
    )

    /** One own Thrym workout with bench press, so ids and records must not collide. */
    private val existingSession = BackupWorkoutSession(
        id = 40, startTime = millis(LocalDateTime(2025, 2, 1, 10, 0)), endTime = millis(LocalDateTime(2025, 2, 1, 11, 0)),
        durationSeconds = 3600, name = "Push", notes = "",
    )
    private val existingSet = BackupWorkoutSet(
        id = 900, sessionId = 40, exerciseId = 1, setNumber = 1, reps = 5, weightKg = 70.0,
        setType = NORMAL_SET_TYPE, completedAt = millis(LocalDateTime(2025, 2, 1, 10, 30)),
    )
    private val existingRecord = BackupPersonalRecord(id = 77, exerciseId = 1, type = "MAX_WEIGHT", value = 70.0, achievedAt = existingSet.completedAt)
    private val current = payload(sessions = listOf(existingSession), sets = listOf(existingSet), records = listOf(existingRecord))

    @Test
    fun setsWithRepsNeverEndUpInACardioExercise() {
        val rower = idOf("Rudergerät")
        val text = csv.replace("Latzug", "Rudergerät")
        val session = ForeignImportSession(current, parsed(text), zone)
        val mapping = session.mappings.single { it.sourceName == "Rudergerät" }
        assertIs<ExerciseImportTarget.NewExercise>(mapping.match.target)

        // Neither the proposal nor a choice from an outdated screen.
        listOf(session.proposedTargets, session.proposedTargets + (mapping.key to ExerciseImportTarget.Existing(rower))).forEach { targets ->
            val merged = session.merge(targets, texts).payload
            assertTrue(merged.workoutSets.none { it.exerciseId == rower })
            val created = merged.exercises.filter { it.id > catalog.maxOf { row -> row.id } }
            assertTrue(created.none { it.category == "CARDIO" || it.name == "Rudergerät" })
            assertTrue(BackupPayloadValidator.validate(merged, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
        }
    }

    @Test
    fun mappingsListEveryExerciseWithItsSetsAndProposal() {
        val session = ForeignImportSession(current, parsed(), zone)
        val byName = session.mappings.associateBy { it.sourceName }
        assertEquals(setOf("Bankdrücken", "Klimmzug hoch (assistiert)", "Ab-Crunch an der Maschine", "Kniebeugen", "Latzug"), byName.keys)
        assertEquals(3, byName.getValue("Bankdrücken").setCount)
        assertEquals(ExerciseMatchConfidence.CERTAIN, byName.getValue("Bankdrücken").match.confidence)
        assertEquals(ExerciseImportTarget.Existing(idOf("Bankdrücken (Langhantel)")), byName.getValue("Bankdrücken").match.target)
        assertTrue(byName.getValue("Klimmzug hoch (assistiert)").isAssisted)
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(idOf("Klimmzug (assistiert)")), ExerciseMatchConfidence.CERTAIN),
            byName.getValue("Klimmzug hoch (assistiert)").match,
        )
        assertEquals(ExerciseMatchConfidence.SUGGESTION, byName.getValue("Latzug").match.confidence)
        assertEquals(ExerciseMatchConfidence.NONE, byName.getValue("Ab-Crunch an der Maschine").match.confidence)
        // Most sets first.
        assertEquals(listOf(3, 3, 2, 1, 1), session.mappings.map { it.setCount })
    }

    @Test
    fun previewCountsWorkoutsSetsAndSkippedRows() {
        val preview = ForeignImportSession(current, parsed(), zone).preview()
        assertEquals(ForeignImportFormat.LIFTIN_CSV, preview.format)
        assertEquals(2, preview.workoutCount)
        assertEquals(10, preview.setCount)
        assertEquals(0, preview.duplicateWorkoutCount)
        assertEquals(1, preview.newExerciseCount)
        assertEquals(millis(LocalDateTime(2025, 3, 3, 18, 0)), preview.firstWorkoutStartMillis)
        assertEquals(millis(LocalDateTime(2025, 3, 5, 7, 30)), preview.lastWorkoutStartMillis)
        assertEquals(
            listOf(
                ForeignImportSkipCount(ForeignImportSkipReason.NOT_COMPLETED, 1),
                ForeignImportSkipCount(ForeignImportSkipReason.TIMED_SET, 2),
                ForeignImportSkipCount(ForeignImportSkipReason.EMPTY_WORKOUT, 1),
            ),
            preview.skipped,
        )
    }

    @Test
    fun mergeAddsWorkoutsWithFreshIdsAndKeepsExistingData() {
        val session = ForeignImportSession(current, parsed(), zone)
        val result = session.merge(session.proposedTargets, texts)
        val merged = result.payload

        assertTrue(BackupPayloadValidator.validate(merged, CURRENT_BACKUP_SCHEMA_VERSION).isValid,
            BackupPayloadValidator.validate(merged, CURRENT_BACKUP_SCHEMA_VERSION).errors.joinToString())
        assertEquals(2, result.workoutCount)
        assertEquals(10, result.setCount)
        assertEquals(1, result.createdExerciseCount)
        // Existing rows are untouched.
        assertTrue(merged.workoutSessions.contains(existingSession))
        assertTrue(merged.workoutSets.contains(existingSet))
        assertTrue(merged.exercises.containsAll(catalog))
        // New ids lie above every existing one.
        val newSessions = merged.workoutSessions - existingSession
        assertEquals(listOf(41L, 42L), newSessions.map { it.id })
        assertTrue((merged.workoutSets - existingSet).all { it.id > 900 })
        assertEquals(merged.workoutSets.size, merged.workoutSets.map { it.id }.toSet().size)
        assertEquals(listOf(catalog.maxOf { it.id } + 1), (merged.exercises - catalog.toSet()).map { it.id })
    }

    @Test
    fun importedWorkoutsAreFinishedFreeWorkouts() {
        val session = ForeignImportSession(current, parsed(), zone)
        val merged = session.merge(session.proposedTargets, texts).payload
        val upper = merged.workoutSessions.first { it.id == 41L }
        assertEquals("Oberkörper 1/2", upper.name)
        assertNull(upper.planId)
        assertEquals(3720L, upper.durationSeconds)
        assertEquals(millis(LocalDateTime(2025, 3, 3, 18, 0)), upper.startTime)
        assertEquals(upper.startTime + 3_720_000L, upper.endTime)
        assertEquals("Importiert aus Liftin", upper.notes)

        val upperSets = merged.workoutSets.filter { it.sessionId == 41L }
        val bench = upperSets.filter { it.exerciseId == idOf("Bankdrücken (Langhantel)") }
        assertEquals(listOf(WARMUP_SET_TYPE, NORMAL_SET_TYPE, NORMAL_SET_TYPE), bench.map { it.setType })
        assertEquals(listOf(1, 2, 3), bench.map { it.setNumber })
        assertEquals(listOf(null, 8.0, null), bench.map { it.rpe })
        assertTrue(upperSets.all { it.completedAt in upper.startTime..upper.endTime!! })
        assertEquals(upper.endTime, upperSets.maxOf { it.completedAt })

        // The support is the negative weight of the set; the last set needed none.
        val assistedSets = upperSets.filter { it.exerciseId == idOf("Klimmzug (assistiert)") }
        assertEquals(listOf(-14.0, -12.5, 0.0), assistedSets.map { it.weightKg })
        assertEquals(listOf(8, 7, 5), assistedSets.map { it.reps })
    }

    @Test
    fun mergeRebuildsRecordsOfTouchedExercisesOnly() {
        val unrelated = BackupPersonalRecord(id = 78, exerciseId = idOf("Beinpresse"), type = "MAX_WEIGHT", value = 200.0, achievedAt = 1)
        val withUnrelated = current.copy(personalRecords = listOf(existingRecord, unrelated))
        val session = ForeignImportSession(withUnrelated, parsed(), zone)
        val merged = session.merge(session.proposedTargets, texts).payload
        val bench = merged.personalRecords.filter { it.exerciseId == 1L }.associateBy { it.type }
        // The own 70 kg stays the best weight; its record keeps its id.
        assertEquals(70.0, bench.getValue("MAX_WEIGHT").value)
        assertEquals(77L, bench.getValue("MAX_WEIGHT").id)
        assertEquals(8.0, bench.getValue("MAX_REPS").value)
        assertTrue(merged.personalRecords.contains(unrelated))
        val squat = merged.personalRecords.filter { it.exerciseId == idOf("Kniebeuge (Langhantel)") }.associateBy { it.type }
        assertEquals(100.0, squat.getValue("MAX_WEIGHT").value)
        assertEquals(1000.0, squat.getValue("MAX_VOLUME").value)
        assertEquals(merged.personalRecords.size, merged.personalRecords.map { it.id }.toSet().size)
    }

    @Test
    fun secondImportOfTheSameFileFindsEveryWorkout() {
        val first = ForeignImportSession(current, parsed(), zone)
        val once = first.merge(first.proposedTargets, texts).payload
        val second = ForeignImportSession(once, parsed(), zone)
        val preview = second.preview()
        assertEquals(0, preview.workoutCount)
        assertEquals(2, preview.duplicateWorkoutCount)
        assertEquals(10, preview.duplicateSetCount)
        assertEquals(0, preview.newExerciseCount)
        val twice = second.merge(second.proposedTargets, texts).payload
        assertEquals(once, twice)
    }

    @Test
    fun renamedNewExerciseStillCountsAsDuplicateOnReimport() {
        val first = ForeignImportSession(current, parsed(), zone)
        val crunchKey = first.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val renamed = first.proposedTargets + (crunchKey to ExerciseImportTarget.NewExercise("Bauchmaschine", "CORE", "MASCHINE"))
        val once = first.merge(renamed, texts).payload
        assertTrue(once.exercises.any { it.name == "Bauchmaschine" })
        assertEquals(0, ForeignImportSession(once, parsed(), zone).preview().workoutCount)
    }

    @Test
    fun otherAssignmentInTheFirstImportStillCountsAsDuplicate() {
        val first = ForeignImportSession(current, parsed(), zone)
        val latzug = first.mappings.first { it.sourceName == "Latzug" }.key
        val bench = first.mappings.first { it.sourceName == "Bankdrücken" }.key
        val chosen = first.proposedTargets +
            (latzug to ExerciseImportTarget.Existing(idOf("Latzug eng"))) +
            (bench to ExerciseImportTarget.NewExercise("Bankdrücken Liftin", "BRUST", "LANGHANTEL"))
        val once = first.merge(chosen, texts).payload

        val second = ForeignImportSession(once, parsed(), zone).preview()

        assertEquals(0, second.workoutCount)
        assertEquals(2, second.duplicateWorkoutCount)
    }

    @Test
    fun ownWorkoutInTheSameMinuteWithOtherExercisesIsNoDuplicate() {
        val sameMinute = existingSession.copy(id = 41, startTime = millis(LocalDateTime(2025, 3, 5, 7, 30)), endTime = millis(LocalDateTime(2025, 3, 5, 8, 0)))
        val sets = (1..3).map { BackupWorkoutSet(950L + it, 41, idOf("Beinpresse"), it, 10, 100.0, NORMAL_SET_TYPE, sameMinute.startTime) }
        val withOwn = current.copy(workoutSessions = current.workoutSessions + sameMinute, workoutSets = current.workoutSets + sets)
        assertEquals(2, ForeignImportSession(withOwn, parsed(), zone).preview().workoutCount)
    }

    @Test
    fun userChoicesDecideTheTargets() {
        val session = ForeignImportSession(current, parsed(), zone)
        val latzug = session.mappings.first { it.sourceName == "Latzug" }.key
        val crunch = session.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val targets = session.proposedTargets +
            (latzug to ExerciseImportTarget.Existing(idOf("Latzug eng"))) +
            (crunch to ExerciseImportTarget.Existing(idOf("Cable Crunch")))
        val result = session.merge(targets, texts)
        assertEquals(0, result.createdExerciseCount)
        val latzugSets = result.payload.workoutSets.filter { it.exerciseId == idOf("Latzug eng") }
        assertEquals(1, latzugSets.size)
        assertEquals(1, result.payload.workoutSets.count { it.exerciseId == idOf("Cable Crunch") })
    }

    @Test
    fun newExerciseWithAnExistingNameUsesTheExistingOne() {
        val session = ForeignImportSession(current, parsed(), zone)
        val crunch = session.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val targets = session.proposedTargets + (crunch to ExerciseImportTarget.NewExercise("cable crunch", "CORE", "KABEL"))
        val result = session.merge(targets, texts)
        assertEquals(0, result.createdExerciseCount)
        assertEquals(1, result.payload.workoutSets.count { it.exerciseId == idOf("Cable Crunch") })
        assertEquals(0, session.preview(targets).newExerciseCount)
    }

    @Test
    fun twoForeignNamesCanShareOneNewExercise() {
        val session = ForeignImportSession(current, parsed(), zone)
        val crunch = session.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val pullUp = session.mappings.first { it.sourceName == "Klimmzug hoch (assistiert)" }.key
        val shared = ExerciseImportTarget.NewExercise("Sammelübung", "CORE", "MASCHINE")
        val result = session.merge(session.proposedTargets + (crunch to shared) + (pullUp to shared.copy(name = " SAMMELÜBUNG ")), texts)
        assertEquals(1, result.createdExerciseCount)
    }

    @Test
    fun newExerciseWithoutLoadIsABodyweightExercise() {
        val text = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2025-03-10 18:00;40m;Beine;Zercher Walk;1;;;12;;
            2025-03-10 18:00;40m;Beine;Zercher Walk;2;;0 kg;10;;
            2025-03-10 18:00;40m;Beine;Zercher Carry;1;;80 kg;10;;
        """.trimIndent() + "\n"
        val session = ForeignImportSession(payload(), parsed(text), zone)
        fun proposal(name: String) = assertIs<ExerciseImportTarget.NewExercise>(
            session.mappings.first { it.sourceName == name }.match.target,
        )
        assertEquals("EIGENGEWICHT", proposal("Zercher Walk").category)
        assertEquals("LANGHANTEL", proposal("Zercher Carry").category)
        val walk = session.mappings.first { it.sourceName == "Zercher Walk" }.key
        assertEquals("EIGENGEWICHT", session.newExerciseProposal(walk)?.category)
    }

    @Test
    fun newExercisesAreSanitized() {
        val session = ForeignImportSession(current, parsed(), zone)
        val crunch = session.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val odd = ExerciseImportTarget.NewExercise("  Bauch  ", "NOPE", "HANTEL", listOf("CORE", "BIZEPS", "BIZEPS", "WADEN", "BRUST", "X"))
        val created = session.merge(session.proposedTargets + (crunch to odd), texts).payload.exercises.first { it.name == "Bauch" }
        assertEquals("BRUST", created.primaryMuscleGroup)
        assertEquals("LANGHANTEL", created.category)
        assertEquals("CORE,BIZEPS,WADEN", created.secondaryMuscleGroups)
    }

    @Test
    fun newExercisesNeverGetTheLegacyLegGroup() {
        val session = ForeignImportSession(current, parsed(), zone)
        val crunch = session.mappings.first { it.sourceName == "Ab-Crunch an der Maschine" }.key
        val legacy = ExerciseImportTarget.NewExercise("Beinmaschine", "BEINE", "MASCHINE", listOf("BEINE", "GESAESS", "QUADRIZEPS"))
        val created = session.merge(session.proposedTargets + (crunch to legacy), texts).payload.exercises.first { it.name == "Beinmaschine" }
        assertEquals("QUADRIZEPS", created.primaryMuscleGroup)
        assertEquals("GESAESS", created.secondaryMuscleGroups)
    }

    @Test
    fun newExerciseNamesMustBeFree() {
        val session = ForeignImportSession(current, parsed(), zone)
        assertEquals(NewExerciseNameProblem.EMPTY, session.newExerciseNameProblem("  "))
        assertEquals(NewExerciseNameProblem.TAKEN, session.newExerciseNameProblem("kreuzheben"))
        assertEquals(NewExerciseNameProblem.TAKEN, session.newExerciseNameProblem("Deadlift"))
        assertNull(session.newExerciseNameProblem("Bauchmaschine"))
    }

    @Test
    fun newExerciseProposalForAnExistingMatch() {
        val session = ForeignImportSession(current, parsed(), zone)
        val latzug = session.mappings.first { it.sourceName == "Latzug" }.key
        val proposal = session.newExerciseProposal(latzug)
        assertEquals("Latzug", proposal?.name)
        assertEquals("RUECKEN", proposal?.primaryMuscleGroup)
    }

    @Test
    fun workoutsKeepTheirLocalWallClockTime() {
        val newYork = TimeZone.of("America/New_York")
        val session = ForeignImportSession(current, parsed(), newYork)
        val merged = session.merge(session.proposedTargets, texts).payload
        assertEquals(
            LocalDateTime(2025, 3, 3, 18, 0).toInstant(newYork).toEpochMilliseconds(),
            merged.workoutSessions.first { it.id == 41L }.startTime,
        )
    }

    /** Alpha Progression (German): one name with two kinds of equipment, and mixed pull-up sets. */
    private val alphaCsv = "\uFEFF" + """
        "Rücken · Einzelnes Training";"2024-03-07 07:05 Uhr";"1:05 Std."
        "1. Kreuzheben · Langhantel · 5 Wdh."
        #;KG;WDH
        1;120;5
        2;120;5
        "2. Kreuzheben · Kurzhantel · 8 Wdh."
        #;KG;WDH
        1;30;8
        "3. Pull-Up · Körpergewicht · 8 Wdh."
        #;KG;WDH
        1;+10;6
        2;-20;8
        3;-;10
    """.trimIndent() + "\n"

    @Test
    fun sameNameWithOtherEquipmentIsAnExerciseOfItsOwn() {
        val session = ForeignImportSession(current, parsed(alphaCsv), zone, assistedNameSuffix = "assistiert")
        val deadlifts = session.mappings.filter { it.sourceName == "Kreuzheben" }.associateBy { it.equipment }
        assertEquals(setOf("Langhantel", "Kurzhantel"), deadlifts.keys)
        assertEquals("Kreuzheben · Kurzhantel", deadlifts.getValue("Kurzhantel").displayName)
        assertEquals(2, deadlifts.getValue("Langhantel").setCount)
        assertEquals(ExerciseImportTarget.Existing(idOf("Kreuzheben")), deadlifts.getValue("Langhantel").match.target)
        val dumbbellTarget = deadlifts.getValue("Kurzhantel").match.target
        assertTrue(dumbbellTarget != ExerciseImportTarget.Existing(idOf("Kreuzheben")))

        val merged = session.merge(session.proposedTargets, texts).payload
        val imported = merged.workoutSets.filter { it.sessionId == 41L }
        assertEquals(listOf(120.0, 120.0), imported.filter { it.exerciseId == idOf("Kreuzheben") }.map { it.weightKg })
    }

    /** What the platforms pass: names in the other app languages with the stored name. */
    private val frenchNames = mapOf(
        "Développé couché (barre)" to "Bankdrücken (Langhantel)",
        "Tractions" to "Klimmzug",
        "Tractions (assistées)" to "Klimmzug (assistiert)",
    )

    private fun frenchCsv(name: String, equipment: String) = alphaCsv
        .replace("Pull-Up · Körpergewicht", "$name · $equipment")

    @Test
    fun aBuiltInExerciseIsKnownByItsNameInEveryAppLanguage() {
        val session = ForeignImportSession(
            current, parsed(frenchCsv("Tractions", "Körpergewicht")), zone,
            assistedNameSuffix = "assistées", localizedBuiltInNames = frenchNames,
        )
        val pullUps = session.mappings.filter { it.sourceName == "Tractions" }.associateBy { it.isAssisted }
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(idOf("Klimmzug")), ExerciseMatchConfidence.CERTAIN),
            pullUps.getValue(false).match,
        )
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(idOf("Klimmzug (assistiert)")), ExerciseMatchConfidence.CERTAIN),
            pullUps.getValue(true).match,
        )
        // Also after the review was built again on newer data.
        assertEquals(session.mappings.map { it.match }, session.rebasedOn(current).mappings.map { it.match })
    }

    @Test
    fun aNewExerciseCannotTakeTheNameOfABuiltInOneInAnotherAppLanguage() {
        // Other equipment, so it is not the built-in one, but its name is taken all the same.
        val session = ForeignImportSession(
            current, parsed(frenchCsv("Développé couché (barre)", "Kurzhantel")), zone,
            assistedNameSuffix = "assistées", localizedBuiltInNames = frenchNames,
        )
        val bench = session.mappings.first { it.sourceName == "Développé couché (barre)" && !it.isAssisted }
        val proposal = assertIs<ExerciseImportTarget.NewExercise>(bench.match.target)
        assertEquals("Développé couché (barre) (Kurzhantel)", proposal.name)
        val review = ForeignImportReview(session)
        assertEquals(
            NewExerciseNameProblem.TAKEN,
            review.setNewExercise(bench.key, proposal.copy(name = " développé  couché (barre)")),
        )
        assertNull(review.setNewExercise(bench.key, proposal.copy(name = "Développé couché à la barre")))
    }

    @Test
    fun onlyAssistedSetsGoToTheAssistedExercise() {
        val session = ForeignImportSession(current, parsed(alphaCsv), zone, assistedNameSuffix = "assistiert")
        val pullUps = session.mappings.filter { it.sourceName == "Pull-Up" }.associateBy { it.isAssisted }
        assertEquals(2, pullUps.getValue(false).setCount)
        assertEquals(1, pullUps.getValue(true).setCount)
        assertEquals(ExerciseImportTarget.Existing(idOf("Klimmzug")), pullUps.getValue(false).match.target)
        val assistedId = idOf("Klimmzug (assistiert)")
        assertEquals(ExerciseImportTarget.Existing(assistedId), pullUps.getValue(true).match.target)

        val preview = session.preview()
        val result = session.merge(session.proposedTargets, texts)
        assertEquals(preview.newExerciseCount, result.createdExerciseCount)
        val imported = result.payload.workoutSets.filter { it.sessionId == 41L }
        assertEquals(listOf(10.0, 0.0), imported.filter { it.exerciseId == idOf("Klimmzug") }.map { it.weightKg })
        assertEquals(listOf(6, 10), imported.filter { it.exerciseId == idOf("Klimmzug") }.map { it.reps })
        assertEquals(listOf(-20.0), imported.filter { it.exerciseId == assistedId }.map { it.weightKg })
        assertEquals(listOf(8), imported.filter { it.exerciseId == assistedId }.map { it.reps })
        assertEquals(listOf(1, 2), imported.filter { it.exerciseId == idOf("Klimmzug") }.map { it.setNumber })

        // The least support is the weight record; support alone has no e1RM and no volume.
        val records = result.payload.personalRecords.filter { it.exerciseId == assistedId }
        assertEquals(mapOf("MAX_WEIGHT" to -20.0, "MAX_REPS" to 8.0), records.associate { it.type to it.value })
        val validation = BackupPayloadValidator.validate(result.payload, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(validation.isValid, validation.errors.joinToString())
    }

    @Test
    fun assistedSetsStayWithTheOwnExerciseOfAnEarlierImport() {
        // Imports from before the built-in assisted exercises created this one.
        val own = BackupExercise(500, "Pull-Up (assistiert)", "RUECKEN", "", "EIGENGEWICHT", isCustom = true)
        val session = ForeignImportSession(payload(exercises = catalog + own), parsed(alphaCsv), zone, assistedNameSuffix = "assistiert")

        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(500), ExerciseMatchConfidence.CERTAIN),
            session.mappings.single { it.sourceName == "Pull-Up" && it.isAssisted }.match,
        )
        val merged = session.merge(session.proposedTargets, texts).payload
        assertEquals(listOf(-20.0), merged.workoutSets.filter { it.exerciseId == 500L }.map { it.weightKg })
    }

    @Test
    fun assistedSetsWithoutABuiltInExerciseCreateAnAssistedOne() {
        val text = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2025-03-10 18:00;40m;Zug;Muscle-Up;1;;0 kg;3;;
            2025-03-10 18:00;40m;Zug;Muscle-Up;2;;5 kg;2;;
            2025-03-10 18:00;40m;Zug;Muscle-Up;3;;-15 kg;6;;
        """.trimIndent() + "\n"
        val session = ForeignImportSession(payload(), parsed(text), zone, assistedNameSuffix = "assistiert")
        val merged = session.merge(session.proposedTargets, texts).payload

        val created = merged.exercises.filter { it.isCustom }.associateBy { it.name }
        assertEquals(setOf("Muscle-Up", "Muscle-Up (assistiert)"), created.keys)
        assertEquals("EIGENGEWICHT", created.getValue("Muscle-Up").category)
        assertEquals("ASSISTIERT", created.getValue("Muscle-Up (assistiert)").category)
        fun weights(name: String) = merged.workoutSets.filter { it.exerciseId == created.getValue(name).id }.map { it.weightKg }
        assertEquals(listOf(0.0, 5.0), weights("Muscle-Up"))
        assertEquals(listOf(-15.0), weights("Muscle-Up (assistiert)"))
    }

    @Test
    fun aWeightWithoutSignIsTheSupportWhenTheNameSaysAssisted() {
        val text = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2025-03-10 18:00;40m;Zug;Assisted Pull-Up;1;;40 kg;8;;
            2025-03-10 18:00;40m;Zug;Assisted Pull-Up;2;;-35 kg;8;;
            2025-03-10 18:00;40m;Zug;Assisted Pull-Up;3;;;5;;
            2025-03-10 18:00;40m;Zug;Klimmzug;1;;40 kg;3;;
        """.trimIndent() + "\n"
        val session = ForeignImportSession(payload(), parsed(text), zone)
        val sets = session.merge(session.proposedTargets, texts).payload.workoutSets

        val assisted = sets.filter { it.exerciseId == idOf("Klimmzug (assistiert)") }.map { it.weightKg }
        assertEquals(listOf(-40.0, -35.0, 0.0), assisted)
        // Never -0.0: boxed doubles tell the two zeros apart.
        assertTrue(assisted.last().equals(0.0))
        assertEquals(listOf(40.0), sets.filter { it.exerciseId == idOf("Klimmzug") }.map { it.weightKg })
    }

    @Test
    fun namesOfArchivedAndBuiltInExercisesAreTaken() {
        val archived = BackupExercise(500, "Jefferson Curl", "RUECKEN", "", "LANGHANTEL", isCustom = true, isArchived = true)
        val session = ForeignImportSession(payload(exercises = catalog + archived), parsed(), zone)
        assertEquals(NewExerciseNameProblem.TAKEN, session.newExerciseNameProblem("jefferson curl"))
        assertEquals(NewExerciseNameProblem.TAKEN, session.newExerciseNameProblem("Pull-Up"))
        assertEquals(NewExerciseNameProblem.TAKEN, session.newExerciseNameProblem("Klimmzug"))
        assertNull(session.newExerciseNameProblem("Jefferson Curl 2"))
        // Every proposed new exercise is really created, under a name nothing else has.
        val result = session.merge(session.proposedTargets, texts)
        assertEquals(session.preview().newExerciseCount, result.createdExerciseCount)
        assertEquals(result.payload.exercises.size, result.payload.exercises.map { it.name.lowercase() }.toSet().size)
    }
}
