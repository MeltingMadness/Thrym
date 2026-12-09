package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ExerciseMatcherTest {

    private val catalog = DefaultExerciseCatalog.exercises()
    private val custom = BackupExercise(500, "Jefferson Curl", "RUECKEN", "", "LANGHANTEL", isCustom = true)
    private val matcher = ExerciseMatcher(catalog + custom, ForeignImportFormat.LIFTIN_CSV)

    private fun idOf(name: String): Long = catalog.first { it.name == name }.id

    private fun assertMatches(source: String, expected: String, confidence: ExerciseMatchConfidence) {
        val match = matcher.match(source)
        assertEquals(confidence, match.confidence, "confidence of $source")
        assertEquals(ExerciseImportTarget.Existing(idOf(expected)), match.target, "target of $source")
    }

    @Test
    fun storedNameMatchesCertainly() {
        assertMatches("Kreuzheben", "Kreuzheben", ExerciseMatchConfidence.CERTAIN)
        assertMatches("  seitheben (kurzhantel) ", "Seitheben (Kurzhantel)", ExerciseMatchConfidence.CERTAIN)
    }

    @Test
    fun englishNamesAndWordOrderMatchCertainly() {
        assertMatches("Deadlift", "Kreuzheben", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Barbell Bench Press", "Bankdrücken (Langhantel)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Dumbbell Lateral Raises", "Seitheben (Kurzhantel)", ExerciseMatchConfidence.CERTAIN)
    }

    @Test
    fun pluralsUmlautsAndEquipmentSpellingsAreFolded() {
        assertMatches("Klimmzüge", "Klimmzug", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Schrägbankdrücken (Kurzhanteln)", "Schrägbankdrücken (Kurzhantel)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Face Pull", "Face Pulls", ExerciseMatchConfidence.CERTAIN)
    }

    @Test
    fun liftinAliasesAreCertainOrSuggested() {
        assertMatches("Glute Drive", "Hip Thrust (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Kniebeugen", "Kniebeuge (Langhantel)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Rudern am Kabelzug im Sitzen", "Kabelrudern sitzend", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Latzug", "Latzug breit", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Rückenstrecken (Maschine)", "Hyperextension", ExerciseMatchConfidence.SUGGESTION)
    }

    @Test
    fun similarNamesBecomeSuggestions() {
        assertMatches("Schrägbankdrücken Kurzhantel eng", "Schrägbankdrücken (Kurzhantel)", ExerciseMatchConfidence.SUGGESTION)
    }

    @Test
    fun differentEquipmentIsNeverSuggested() {
        val match = matcher.match("Kreuzheben (Kurzhantel)")
        assertEquals(ExerciseMatchConfidence.NONE, match.confidence)
        val target = assertIs<ExerciseImportTarget.NewExercise>(match.target)
        assertEquals("Kreuzheben (Kurzhantel)", target.name)
        assertEquals("KURZHANTEL", target.category)
        assertEquals("RUECKEN", target.primaryMuscleGroup)

        val machineCrunch = assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Ab-Crunch an der Maschine").target)
        assertEquals("MASCHINE", machineCrunch.category)
        assertEquals("CORE", machineCrunch.primaryMuscleGroup)
    }

    @Test
    fun unknownExerciseIsANewOneWithGuessedMuscle() {
        val target = assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Bizepscurl (Maschine)").target)
        assertEquals("BIZEPS", target.primaryMuscleGroup)
        assertEquals("MASCHINE", target.category)
    }

    @Test
    fun ownCustomExerciseMatchesByName() {
        val match = matcher.match("jefferson curl")
        assertEquals(ExerciseMatch(ExerciseImportTarget.Existing(500), ExerciseMatchConfidence.CERTAIN), match)
    }

    @Test
    fun archivedExerciseOnlyMatchesItsExactName() {
        val archived = BackupExercise(600, "Kurzhantel Rudern auf Schrägbank", "RUECKEN", "", "KURZHANTEL", isCustom = true, isArchived = true)
        val withArchived = ExerciseMatcher(catalog + archived, ForeignImportFormat.LIFTIN_CSV)
        assertEquals(ExerciseImportTarget.Existing(600), withArchived.match("Kurzhantel Rudern auf Schrägbank").target)
    }

    @Test
    fun assistedExerciseBecomesItsOwnExercise() {
        val match = matcher.match("Klimmzug hoch (assistiert)", isAssisted = true)
        assertEquals(ExerciseMatchConfidence.NONE, match.confidence)
        val target = assertIs<ExerciseImportTarget.NewExercise>(match.target)
        assertEquals("Klimmzug hoch (assistiert)", target.name)
        assertEquals("RUECKEN", target.primaryMuscleGroup)
        assertEquals("EIGENGEWICHT", target.category)

        val existing = BackupExercise(700, "Klimmzug hoch (assistiert)", "RUECKEN", "", "EIGENGEWICHT", isCustom = true)
        val again = ExerciseMatcher(catalog + existing, ForeignImportFormat.LIFTIN_CSV)
            .match("Klimmzug hoch (assistiert)", isAssisted = true)
        assertEquals(ExerciseMatch(ExerciseImportTarget.Existing(700), ExerciseMatchConfidence.CERTAIN), again)
    }

    @Test
    fun assistedExerciseDoesNotTakeTheUnassistedBuiltIn() {
        // Neither by the stored nor by the English name: 0-kg sets would spoil its records.
        assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Klimmzug", isAssisted = true).target)
        assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Pull-Up", isAssisted = true).target)
        assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Pull-Up (assisted)", isAssisted = true).target)
        // A custom exercise of the same name is the user's own choice.
        val ownDips = BackupExercise(710, "Dips", "TRIZEPS", "", "EIGENGEWICHT", isCustom = true)
        assertEquals(
            ExerciseImportTarget.Existing(710),
            ExerciseMatcher(catalog + ownDips, ForeignImportFormat.ALPHA_PROGRESSION_CSV).match("Dips", isAssisted = true).target,
        )
    }

    @Test
    fun assistedExerciseFindsTheNameOfAnEarlierImport() {
        val earlier = BackupExercise(720, "Pull-Up (assistiert)", "RUECKEN", "", "EIGENGEWICHT", isCustom = true)
        val again = ExerciseMatcher(catalog + earlier, ForeignImportFormat.ALPHA_PROGRESSION_CSV)
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(720), ExerciseMatchConfidence.CERTAIN),
            again.match("Pull-Up", equipment = "Bodyweight", isAssisted = true),
        )
        // Not for the unassisted sets of the same name.
        assertEquals(ExerciseImportTarget.Existing(idOf("Klimmzug")), again.match("Pull-Up", equipment = "Bodyweight").target)
    }

    @Test
    fun sameNameWithOtherEquipmentIsNotCertain() {
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_CSV)
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(idOf("Kreuzheben")), ExerciseMatchConfidence.CERTAIN),
            alpha.match("Kreuzheben", equipment = "Langhantel"),
        )
        assertEquals(ExerciseImportTarget.Existing(idOf("Kreuzheben")), alpha.match("Deadlift").target)
        val dumbbell = alpha.match("Kreuzheben", equipment = "Kurzhantel")
        assertTrue(dumbbell.target != ExerciseImportTarget.Existing(idOf("Kreuzheben")))
        assertTrue(dumbbell.confidence != ExerciseMatchConfidence.CERTAIN)
    }

    @Test
    fun equipmentFieldOfTheSourceCounts() {
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_CSV)
        assertEquals(
            ExerciseImportTarget.Existing(idOf("Schrägbankdrücken (Kurzhantel)")),
            alpha.match("Incline Bench Press", equipment = "Dumbbells").target,
        )
        assertEquals(
            ExerciseImportTarget.Existing(idOf("Schrägbankdrücken (Langhantel)")),
            alpha.match("Incline Bench Press", equipment = "Barbell").target,
        )
    }

    @Test
    fun guessPrefersFinerMuscleGroupsOnlyWhenTheyExist() {
        // A squat prefers QUADRIZEPS and falls back to BEINE while that group does not exist.
        val legs = if (MuscleGroup.entries.any { it.name == "QUADRIZEPS" }) "QUADRIZEPS" else "BEINE"
        assertEquals(legs, ExerciseMatcher.guessMuscleByKeyword("Pistol Squat"))
        assertEquals("CORE", ExerciseMatcher.guessMuscleByKeyword("Ab-Crunch an der Maschine"))
        assertEquals("RUECKEN", ExerciseMatcher.guessMuscleByKeyword("Jefferson Curl"))
    }

    @Test
    fun everyAliasPointsToABuiltInExercise() {
        ForeignExerciseAliases.all.forEach { alias ->
            assertNotNull(
                BuiltInExerciseNameTable.forCanonicalName(alias.canonicalName),
                "${alias.sourceName} → ${alias.canonicalName} is not built in",
            )
        }
    }

    @Test
    fun aliasesOfOneAppDoNotContradictEachOther() {
        ForeignImportFormat.entries.forEach { format ->
            val byKey = mutableMapOf<String, ForeignExerciseAlias>()
            ForeignExerciseAliases.forFormat(format).forEach { alias ->
                val key = ExerciseNameNormalizer.normalize(alias.sourceName).key
                val earlier = byKey.put(key, alias)
                if (earlier != null && earlier.canonicalName != alias.canonicalName) {
                    // The app's own table comes first and wins; that is only fine across tables.
                    assertTrue(
                        ForeignExerciseAliases.forFormat(format).indexOf(earlier) <
                            ForeignExerciseAliases.forFormat(format).indexOf(alias),
                    )
                }
            }
        }
    }

    @Test
    fun aliasesNeverShadowAnExactBuiltInName() {
        val builtInKeys = BuiltInExerciseNameTable.entries
            .flatMap { entry -> entry.allNames.map { ExerciseNameNormalizer.normalize(it).key to entry.canonicalName } }
            .toMap()
        ForeignExerciseAliases.all.forEach { alias ->
            val key = ExerciseNameNormalizer.normalize(alias.sourceName).key
            val builtIn = builtInKeys[key] ?: return@forEach
            if (builtIn != alias.canonicalName) fail("${alias.sourceName} is also the name of $builtIn")
        }
    }
}
