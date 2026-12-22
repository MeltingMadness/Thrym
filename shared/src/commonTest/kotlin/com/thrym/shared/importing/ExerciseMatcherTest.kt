package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.model.MuscleGroupOrder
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
        // Alpha Progression plan export: another variant of a machine is only a suggestion.
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV)
        val narrow = alpha.match("Enge Brustpresse", equipment = "Maschine")
        assertEquals(ExerciseMatchConfidence.SUGGESTION, narrow.confidence)
        assertEquals(ExerciseImportTarget.Existing(idOf("Brustpresse (Maschine)")), narrow.target)
    }

    @Test
    fun exercisesOfCatalogVersionFiveAreNoLongerBentToOthers() {
        assertMatches("Pendlay Row", "Pendlay-Rudern", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Crunch", "Crunch", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Crunches", "Crunch", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Cable Crunch", "Cable Crunch", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Preacher Curl", "Preacher Curls (SZ-Stange)", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Preacher Curl Machine", "Preacher Curls (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Hip Adduction", "Adduktion (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Hip Abduction", "Abduktion (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Australian Pull-Up", "Rudern im Hang", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Lateral Raise Machine", "Seitheben (Maschine)", ExerciseMatchConfidence.CERTAIN)
        // A plain squat stays the barbell one.
        assertMatches("Squat", "Kniebeuge (Langhantel)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Bodyweight Squat", "Kniebeuge (Körpergewicht)", ExerciseMatchConfidence.CERTAIN)
        // Alpha Progression names the equipment separately.
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_PLANS_CSV)
        fun target(name: String, equipment: String) = alpha.match(name, equipment).target
        val incline = ExerciseImportTarget.Existing(idOf("Schrägbankpresse (Maschine)"))
        assertEquals(incline, target("Schräge Brustpresse", "Maschine"))
        assertEquals(incline, target("Incline Bench Press", "Machine"))
        assertEquals(
            ExerciseImportTarget.Existing(idOf("Wadenheben stehend (Kurzhantel)")),
            target("Standing Calf Raise", "Dumbbells"),
        )
        assertEquals(ExerciseImportTarget.Existing(idOf("Shrugs (Langhantel)")), target("Shrugs", "Langhantel"))
        assertEquals(ExerciseImportTarget.Existing(idOf("Shrugs (Kurzhantel)")), target("Shrugs", "Kurzhantel"))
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
    fun newBodyweightExercisesGetTheBodyweightCategory() {
        val names = listOf(
            "Nordic Curl", "Sissy Squat", "Glute Ham Raise", "Weighted Pull-Ups", "Chin-Up (eng)",
            "Klimmzüge breit", "Dips an der Bank", "Liegestütze erhöht", "Push-Up mit Klatschen",
            "Plank mit Armheben", "Hanging Leg Raise", "Hanging Knee Raise", "Rückenstrecker",
            "Back Extension 45°", "Inverted Row", "Muscle-Up", "Ring Dips", "Archer Push-Up",
        )
        names.forEach { name ->
            assertEquals("EIGENGEWICHT", matcher.proposeNewExercise(name).category, name)
            // Some are suggestions for a built-in exercise; a new one is bodyweight all the same.
            (matcher.match(name).target as? ExerciseImportTarget.NewExercise)?.let {
                assertEquals("EIGENGEWICHT", it.category, name)
            }
        }
        // Without a Thrym counterpart they are proposed as new ones.
        listOf("Sissy Squat", "Glute Ham Raise").forEach { name ->
            val target = assertIs<ExerciseImportTarget.NewExercise>(matcher.match(name).target, name)
            assertEquals("EIGENGEWICHT", target.category, name)
        }
    }

    @Test
    fun equipmentWordsBeatTheBodyweightGuess() {
        val cases = mapOf(
            "Klimmzug an der Maschine" to "MASCHINE",
            "Dips Maschine" to "MASCHINE",
            "Liegestütze mit Kurzhanteln" to "KURZHANTEL",
            "Nordic Curl Langhantel" to "LANGHANTEL",
            "Kabel Crunch kniend" to "KABEL",
            "Liegestütze an der Multipresse" to "MASCHINE",
            "Dip Maschine Spezial" to "MASCHINE",
            // Compounds the normalizer keeps as one word.
            "Crunchmaschine" to "MASCHINE",
            "Dipmaschine" to "MASCHINE",
            "Beinhebenmaschine" to "MASCHINE",
            "Kabelcrunch" to "KABEL",
        )
        cases.forEach { (name, category) ->
            val target = assertIs<ExerciseImportTarget.NewExercise>(matcher.match(name).target, name)
            assertEquals(category, target.category, name)
        }
        // Suggested for the built-in "Inverted Row"; a new one is a machine exercise all the same.
        assertEquals("MASCHINE", matcher.proposeNewExercise("Smith Inverted Row").category)
        // An equipment line of the source counts like an equipment word in the name.
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_CSV)
        assertEquals("KURZHANTEL", alpha.proposeNewExercise("Nordic Curl", equipment = "Dumbbells").category)
        assertEquals("EIGENGEWICHT", alpha.proposeNewExercise("Zottman Spezial", equipment = "Körpergewicht").category)
        assertEquals("KURZHANTEL", matcher.proposeNewExercise("Pistol Squat", equipment = "Dumbbell").category)
        // Equipment also beats the missing load: a cable crunch without weight stays a cable exercise.
        assertEquals("KABEL", matcher.proposeNewExercise("Kabelcrunch", hasLoad = false).category)
    }

    @Test
    fun newAssistedExercisesGetTheAssistedCategory() {
        listOf("Assisted Pull-Up Machine", "Dips (unterstützt)", "Klimmzug hoch (assistiert)", "Band Pull-Up").forEach { name ->
            assertEquals("ASSISTIERT", matcher.proposeNewExercise(name, isAssisted = true).category, name)
        }
        // A name that says so is enough, e.g. in a plan, which has no sets. It beats the equipment.
        assertEquals("ASSISTIERT", matcher.proposeNewExercise("Assisted Muscle-Up Machine").category)
    }

    @Test
    fun unknownExerciseWithoutHintsStaysBarbell() {
        // No equipment word, no bodyweight word, nothing similar: the editors' default.
        val target = assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Zercher Spezialhebung").target)
        assertEquals("LANGHANTEL", target.category)
    }

    @Test
    fun exerciseWithoutLoadBecomesBodyweight() {
        // No set of the exercise above 0 kg in the file: bodyweight, before the similar exercise.
        assertEquals("EIGENGEWICHT", matcher.proposeNewExercise("Zercher Walk", hasLoad = false).category)
        assertEquals("LANGHANTEL", matcher.proposeNewExercise("Zercher Walk", hasLoad = true).category)
        val target = assertIs<ExerciseImportTarget.NewExercise>(matcher.match("Zercher Walk", hasLoad = false).target)
        assertEquals("EIGENGEWICHT", target.category)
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
        // No built-in assisted exercise of that name.
        val match = matcher.match("Klimmzug breit (assistiert)", isAssisted = true)
        assertEquals(ExerciseMatchConfidence.NONE, match.confidence)
        val target = assertIs<ExerciseImportTarget.NewExercise>(match.target)
        assertEquals("Klimmzug breit (assistiert)", target.name)
        assertEquals("RUECKEN", target.primaryMuscleGroup)
        assertEquals("ASSISTIERT", target.category)
    }

    @Test
    fun assistedSetsGoToTheBuiltInAssistedExercise() {
        mapOf(
            "Klimmzug" to "Klimmzug (assistiert)",
            "Klimmzüge" to "Klimmzug (assistiert)",
            "Klimmzug hoch (assistiert)" to "Klimmzug (assistiert)",
            "Pull-Up" to "Klimmzug (assistiert)",
            "Pull-Up (assisted)" to "Klimmzug (assistiert)",
            "Assisted Pull-Up Machine" to "Klimmzug (assistiert)",
            "Chin-Up" to "Klimmzug (Untergriff, assistiert)",
            "Dips (Brust)" to "Dips (Brust, assistiert)",
            "Triceps Dip" to "Dips (Trizeps, assistiert)",
        ).forEach { (source, expected) ->
            assertEquals(
                ExerciseMatch(ExerciseImportTarget.Existing(idOf(expected)), ExerciseMatchConfidence.CERTAIN),
                matcher.match(source, isAssisted = true),
                source,
            )
        }
    }

    @Test
    fun anOwnAssistedExerciseBeatsTheBuiltInOne() {
        // From an import before the built-in ones existed: its sets must stay together.
        val existing = BackupExercise(700, "Klimmzug hoch (assistiert)", "RUECKEN", "", "EIGENGEWICHT", isCustom = true)
        val again = ExerciseMatcher(catalog + existing, ForeignImportFormat.LIFTIN_CSV)
            .match("Klimmzug hoch (assistiert)", isAssisted = true)
        assertEquals(ExerciseMatch(ExerciseImportTarget.Existing(700), ExerciseMatchConfidence.CERTAIN), again)
    }

    @Test
    fun assistedExerciseDoesNotTakeTheUnassistedBuiltIn() {
        // Neither by the stored nor by the English name, also when the assisted one is archived.
        val archived = catalog.map { if (it.category == "ASSISTIERT") it.copy(isArchived = true) else it }
        val withoutAssisted = ExerciseMatcher(archived, ForeignImportFormat.LIFTIN_CSV)
        listOf("Klimmzug", "Pull-Up", "Pull-Up (unterstützt)").forEach { name ->
            assertIs<ExerciseImportTarget.NewExercise>(withoutAssisted.match(name, isAssisted = true).target, name)
        }
        // A custom exercise of the same name is the user's own choice.
        val ownDips = BackupExercise(710, "Dips", "TRIZEPS", "", "EIGENGEWICHT", isCustom = true)
        assertEquals(
            ExerciseImportTarget.Existing(710),
            ExerciseMatcher(catalog + ownDips, ForeignImportFormat.ALPHA_PROGRESSION_CSV).match("Dips", isAssisted = true).target,
        )
    }

    @Test
    fun setsWithSupportDoNotGoToACustomExerciseWithEquipment() {
        // Its sets hold a moved load; the built-in assisted exercise takes them instead.
        val machine = BackupExercise(740, "Assisted Pull-Up", "RUECKEN", "", "MASCHINE", isCustom = true)
        val match = ExerciseMatcher(catalog + machine, ForeignImportFormat.LIFTIN_CSV).match("Assisted Pull-Up", isAssisted = true)
        assertEquals(ExerciseImportTarget.Existing(catalog.first { it.name == "Klimmzug (assistiert)" }.id), match.target)
    }

    @Test
    fun anUnassistedNameIsNeverMatchedToAnAssistedExerciseBySimilarity() {
        val bandRow = BackupExercise(730, "Rudern am Band", "RUECKEN", "", "EIGENGEWICHT", isCustom = true)
        fun matchWith(category: String, name: String) =
            ExerciseMatcher(listOf(bandRow.copy(category = category)), ForeignImportFormat.LIFTIN_CSV).match(name)

        // Control: the same exercise without support is similar enough for a suggestion.
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(730), ExerciseMatchConfidence.SUGGESTION),
            matchWith("EIGENGEWICHT", "Rudern am Band eng"),
        )
        val unassisted = matchWith("ASSISTIERT", "Rudern am Band eng")
        assertEquals(ExerciseMatchConfidence.NONE, unassisted.confidence)
        assertEquals("LANGHANTEL", assertIs<ExerciseImportTarget.NewExercise>(unassisted.target).category)
        // A name that says "assisted" may be suggested.
        assertEquals(
            ExerciseMatch(ExerciseImportTarget.Existing(730), ExerciseMatchConfidence.SUGGESTION),
            ExerciseMatcher(
                listOf(bandRow.copy(name = "Rudern am Band (assistiert)", category = "ASSISTIERT")),
                ForeignImportFormat.LIFTIN_CSV,
            ).match("Rudern am Band eng (assistiert)"),
        )
        // The built-in names keep their unassisted and not negative exercises.
        assertMatches("Klimmzüge", "Klimmzug", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Chin-Ups", "Klimmzug (Untergriff)", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Dips", "Dips (Brust)", ExerciseMatchConfidence.SUGGESTION)
        val assistedIds = catalog.filter { it.category == "ASSISTIERT" }.map { ExerciseImportTarget.Existing(it.id) }
        listOf("Klimmzug breit", "Pull-Up (Wide)", "Dips an der Bank", "Dip Brust Spezial").forEach { name ->
            assertTrue(matcher.match(name).target !in assistedIds, name)
        }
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
    fun anAliasAlsoCountsWhenTheSourceNamesTheEquipmentSeparately() {
        val cases = listOf(
            listOf("Overhead Press", "Barbell", "Schulterdrücken (Langhantel)", "CERTAIN"),
            listOf("Military Press", "Barbell", "Schulterdrücken (Langhantel)", "CERTAIN"),
            listOf("OHP", "Barbell", "Schulterdrücken (Langhantel)", "CERTAIN"),
            listOf("RDL", "Barbell", "Rumänisches Kreuzheben", "CERTAIN"),
            listOf("Squat", "Barbell", "Kniebeuge (Langhantel)", "CERTAIN"),
            listOf("Bent Over Row", "Barbell", "Langhantelrudern", "CERTAIN"),
            listOf("Pull Up", "Bodyweight", "Klimmzug", "CERTAIN"),
            listOf("Back Extension", "Bodyweight", "Hyperextension", "CERTAIN"),
            listOf("Pec Deck", "Machine", "Butterfly Maschine", "CERTAIN"),
            // A close but not identical exercise stays a suggestion.
            listOf("Lat Pulldown", "Cable", "Latzug breit", "SUGGESTION"),
            listOf("Leg Curl", "Machine", "Beinbeuger liegend", "SUGGESTION"),
            listOf("Dips", "Bodyweight", "Dips (Brust)", "SUGGESTION"),
        )
        listOf(ForeignImportFormat.ALPHA_PROGRESSION_CSV, ForeignImportFormat.BOOSTCAMP_JSON).forEach { format ->
            val withEquipment = ExerciseMatcher(catalog, format)
            cases.forEach { (name, equipment, expected, confidence) ->
                assertEquals(
                    ExerciseMatch(ExerciseImportTarget.Existing(idOf(expected)), ExerciseMatchConfidence.valueOf(confidence)),
                    withEquipment.match(name, equipment),
                    "$name · $equipment ($format)",
                )
            }
        }
        // The same names with the equipment in brackets.
        assertMatches("Overhead Press (Barbell)", "Schulterdrücken (Langhantel)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Wadenheben (Maschine)", "Wadenheben stehend (Maschine)", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Latzug (Kabelzug)", "Latzug breit", ExerciseMatchConfidence.SUGGESTION)
    }

    @Test
    fun anAliasDoesNotCountForOtherEquipment() {
        val alpha = ExerciseMatcher(catalog, ForeignImportFormat.ALPHA_PROGRESSION_CSV)
        assertIs<ExerciseImportTarget.NewExercise>(alpha.match("RDL", "Machine").target)
        assertIs<ExerciseImportTarget.NewExercise>(alpha.match("Overhead Press", "Cable").target)
        // Name and equipment field contradict each other: never certain.
        assertEquals(ExerciseMatchConfidence.SUGGESTION, alpha.match("Bench Press (Barbell)", "Dumbbell").confidence)
        // An alias that names the equipment itself keeps its own exercise.
        assertEquals(
            ExerciseImportTarget.Existing(idOf("Schrägbankpresse (Maschine)")),
            alpha.match("Incline Bench Press", "Machine").target,
        )
    }

    @Test
    fun germanGymNamesDoNotEndUpAtAnotherMovement() {
        // The reverse butterfly trains the rear delts, not the chest like the butterfly machine.
        assertMatches("Butterfly Reverse (Maschine)", "Reverse Fly (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Reverse Butterfly (Maschine)", "Reverse Fly (Maschine)", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Reverse Butterfly", "Reverse Fly (Maschine)", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Butterfly Reverse (Kurzhantel)", "Reverse Fly (Kurzhantel)", ExerciseMatchConfidence.SUGGESTION)
        assertMatches("Butterfly (Maschine)", "Butterfly Maschine", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Rudern (Langhantel)", "Langhantelrudern", ExerciseMatchConfidence.CERTAIN)
        assertMatches("Latzug (Untergriff)", "Latzug eng", ExerciseMatchConfidence.SUGGESTION)
        listOf(ForeignImportFormat.ALPHA_PROGRESSION_CSV, ForeignImportFormat.BOOSTCAMP_JSON).forEach { format ->
            assertEquals(
                ExerciseImportTarget.Existing(idOf("Reverse Fly (Maschine)")),
                ExerciseMatcher(catalog, format).match("Reverse Butterfly", "Machine").target,
                format.name,
            )
        }
    }

    @Test
    fun guessUsesTheSplitLegGroups() {
        assertEquals("QUADRIZEPS", ExerciseMatcher.guessMuscleByKeyword("Pistol Squat"))
        assertEquals("QUADRIZEPS", ExerciseMatcher.guessMuscleByKeyword("Sissy Kniebeuge"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.guessMuscleByKeyword("Nordic Curl"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.guessMuscleByKeyword("Glute Ham Raise"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.guessMuscleByKeyword("Single Leg Romanian Deadlift"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.guessMuscleByKeyword("Kreuzheben mit gestreckten Beinen"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.guessMuscleByKeyword("Seated Good Morning"))
        assertEquals("RUECKEN", ExerciseMatcher.guessMuscleByKeyword("Deficit Deadlift"))
        assertEquals("CORE", ExerciseMatcher.guessMuscleByKeyword("Ab-Crunch an der Maschine"))
        assertEquals("RUECKEN", ExerciseMatcher.guessMuscleByKeyword("Jefferson Curl"))
    }

    @Test
    fun guessesOnlyOfferSelectableGroups() {
        val names = listOf("Pistol Squat", "Nordic Curl", "Leg Press Machine", "Hamstring Curl", "Wall Sit Lunge")
        names.forEach { name ->
            val group = assertNotNull(ExerciseMatcher.guessMuscleByKeyword(name), name)
            assertTrue(MuscleGroupOrder.isSelectableCode(group), "$name → $group")
        }
    }

    @Test
    fun newExerciseNeverBorrowsTheLegacyLegGroup() {
        // An older custom exercise still has BEINE; a similar new one gets QUADRIZEPS instead.
        val legacy = BackupExercise(600, "Sissy Maschine Spezial", "BEINE", "BEINE,GESAESS", "MASCHINE", isCustom = true)
        val withLegacy = ExerciseMatcher(catalog + legacy, ForeignImportFormat.LIFTIN_CSV)
        val proposal = withLegacy.proposeNewExercise("Sissy Maschine Spezial 2")
        assertEquals("QUADRIZEPS", proposal.primaryMuscleGroup)
        val assisted = withLegacy.proposeNewExercise("Sissy Maschine Spezial", isAssisted = true)
        assertEquals("QUADRIZEPS", assisted.primaryMuscleGroup)
        assertEquals(listOf("GESAESS"), assisted.secondaryMuscleGroups)
    }

    @Test
    fun selectableMuscleMapsTheLegacyGroup() {
        assertEquals("QUADRIZEPS", ExerciseMatcher.selectableMuscle("BEINE"))
        assertEquals("BEINBIZEPS", ExerciseMatcher.selectableMuscle(" beinbizeps "))
        assertEquals(null, ExerciseMatcher.selectableMuscle("NOPE"))
        MuscleGroupOrder.SELECTABLE.forEach { assertEquals(it.name, ExerciseMatcher.selectableMuscle(it.name)) }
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
