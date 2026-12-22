package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.MuscleGroup
import com.thrym.shared.model.MuscleGroupOrder
import com.thrym.shared.workout.SetLoad

/** How sure the import is that a foreign exercise is the proposed Thrym exercise. */
enum class ExerciseMatchConfidence {
    /** Same name (stored, English or a known alias of the app): imported without asking. */
    CERTAIN,

    /** A similar exercise: preselected, but marked for the user to check. */
    SUGGESTION,

    /** Nothing fits: a new custom exercise is proposed. */
    NONE,
}

/** Where the sets of one foreign exercise go. */
sealed interface ExerciseImportTarget {
    /** An exercise that exists in Thrym already (built-in or custom). */
    data class Existing(val exerciseId: Long) : ExerciseImportTarget

    /**
     * A custom exercise that the import creates. [primaryMuscleGroup], [secondaryMuscleGroups]
     * and [category] are stored keys (`BRUST`, `KURZHANTEL`, …).
     */
    data class NewExercise(
        val name: String,
        val primaryMuscleGroup: String,
        val category: String,
        val secondaryMuscleGroups: List<String> = emptyList(),
        val notes: String = "",
    ) : ExerciseImportTarget
}

/** The proposal for one foreign exercise name. */
data class ExerciseMatch(
    val target: ExerciseImportTarget,
    val confidence: ExerciseMatchConfidence,
)

/**
 * Proposes a Thrym exercise for an exercise name of another app, in this order:
 * 1. an exercise of the user with the same name (case and spacing ignored), custom or built-in;
 * 2. a built-in exercise whose German, English or alias name matches (`BuiltInExerciseNameTable`),
 *    or its name in another app language (`localizedBuiltInNames`, shown name to stored name);
 * 3. the same words after normalizing (umlauts, plural, word order, equipment words);
 * 4. the app's alias table ([ForeignExerciseAliases]), certain or as a suggestion; an alias without
 *    equipment also counts for a name with equipment that its exercise fits;
 * 5. the most similar exercise as a suggestion, but never across different equipment;
 * 6. otherwise a new custom exercise with guessed muscle group and category.
 *
 * The category of a new exercise comes from the equipment the name or the source names (also
 * inside a compound word), else from bodyweight words ("Glute Ham Raise", "Sissy Squat", "Dips"),
 * else EIGENGEWICHT when no set of the exercise carries a load (`hasLoad` false), else from the
 * most similar exercise, else LANGHANTEL. Assisted exercises are always ASSISTIERT.
 *
 * When the source names the equipment separately (Alpha Progression, Boostcamp), steps 1 and 2 only
 * count if the exercise's equipment does not contradict it: "Kreuzheben · Kurzhantel" is not the
 * barbell "Kreuzheben".
 *
 * Assisted exercises (negative weight in the source, or a name that says so) only match an exercise
 * that is assisted too (category `ASSISTIERT`, built-in or custom) or a custom exercise of the same
 * name; else they become their own custom exercise and never mix with the unassisted one. The other
 * way round an unassisted name is never matched to an assisted exercise by similarity. The same
 * holds for cardio: another app's exercise only meets one by its certain name. The proposed
 * name may still be taken; [ForeignImportSession] makes it unique.
 */
class ExerciseMatcher(
    exercises: List<BackupExercise>,
    private val format: ForeignImportFormat,
    localizedBuiltInNames: Map<String, String> = emptyMap(),
) {
    private val exercises = exercises.sortedBy { it.id }
    private val byMatchKey: Map<String, BackupExercise> = buildMap {
        // Active exercises win over archived ones with the same name.
        exercises.sortedWith(compareBy<BackupExercise> { !it.isArchived }.thenByDescending { it.id })
            .forEach { put(BuiltInExerciseNameTable.matchKey(it.name), it) }
    }
    private val builtInByCanonicalName: Map<String, BackupExercise> =
        this.exercises.filter { !it.isCustom }.associateBy { it.name }
    private val activeExercises = this.exercises.filterNot { it.isArchived }
    private val canonicalNameByLocalizedKey: Map<String, String> =
        localizedBuiltInNames.mapKeys { BuiltInExerciseNameTable.matchKey(it.key) }

    /** Candidate names per exercise: the stored name, and for built-ins the English name and aliases. */
    private val candidates: List<Candidate> = activeExercises.flatMap { exercise ->
        val names = if (exercise.isCustom) {
            listOf(exercise.name)
        } else {
            BuiltInExerciseNameTable.forCanonicalName(exercise.name)?.allNames ?: listOf(exercise.name)
        }
        val categoryEquipment = ImportEquipment.ofCategory(exercise.category)
        names.distinct().map { name ->
            val normalized = ExerciseNameNormalizer.normalize(name)
            Candidate(exercise, name, normalized, normalized.equipment + listOfNotNull(categoryEquipment))
        }
    }

    private val aliases: Map<String, ForeignExerciseAlias> = buildMap {
        ForeignExerciseAliases.forFormat(format).forEach { alias ->
            val key = ExerciseNameNormalizer.normalize(alias.sourceName).key
            if (key !in this) put(key, alias)
        }
    }

    fun match(
        sourceName: String,
        equipment: String? = null,
        isAssisted: Boolean = false,
        hasLoad: Boolean = true,
    ): ExerciseMatch {
        val name = sourceName.trim()
        if (isAssisted) return assistedMatch(name)
        val sourceEquipment = equipment?.let { ExerciseNameNormalizer.normalize("", it).equipment }.orEmpty()
        byMatchKey[BuiltInExerciseNameTable.matchKey(name)]
            ?.takeIf { fitsEquipment(it, sourceEquipment) }
            ?.let { return certain(it) }

        builtInName(name)?.let { canonicalName ->
            builtInByCanonicalName[canonicalName]
                ?.takeIf { fitsEquipment(it, sourceEquipment) }
                ?.let { return certain(it) }
        }
        val normalized = ExerciseNameNormalizer.normalize(name, equipment)
        candidates.firstOrNull { it.name.key == normalized.key }?.let { return certain(it.exercise) }
        aliasTarget(normalized)?.let { (alias, exercise) ->
            return ExerciseMatch(
                ExerciseImportTarget.Existing(exercise.id),
                if (alias.isCertain) ExerciseMatchConfidence.CERTAIN else ExerciseMatchConfidence.SUGGESTION,
            )
        }
        val best = bestCandidate(normalized, withAssisted = namesAssistance(name))
        if (best != null && best.second >= SUGGESTION_THRESHOLD) {
            return ExerciseMatch(ExerciseImportTarget.Existing(best.first.exercise.id), ExerciseMatchConfidence.SUGGESTION)
        }
        return ExerciseMatch(newExercise(name, normalized, best, hasLoad), ExerciseMatchConfidence.NONE)
    }

    /**
     * The alias for [normalized] with its exercise. Most aliases name no equipment ("Overhead
     * Press"), so the name also counts without its own as long as the exercise fits that
     * equipment. Two kinds of equipment contradict each other ("Bench Press (Barbell)" ·
     * Dumbbell) and stay a matter of similarity. An alias with the same equipment ("Incline Bench
     * Press (Machine)") goes first.
     */
    private fun aliasTarget(normalized: NormalizedExerciseName): Pair<ForeignExerciseAlias, BackupExercise>? {
        fun lookUp(name: NormalizedExerciseName) =
            aliases[name.key]?.let { alias -> builtInByCanonicalName[alias.canonicalName]?.let { alias to it } }
        return lookUp(normalized)
            ?: lookUp(normalized.copy(equipment = emptySet())).takeIf { normalized.equipment.size == 1 }
                ?.takeIf { (_, exercise) -> fitsEquipment(exercise, normalized.equipment) }
    }

    /**
     * A new custom exercise named [sourceName], with muscle group and category guessed. [hasLoad]
     * is false when no imported set of the exercise has a weight above 0 kg.
     */
    fun proposeNewExercise(
        sourceName: String,
        equipment: String? = null,
        isAssisted: Boolean = false,
        hasLoad: Boolean = true,
    ): ExerciseImportTarget.NewExercise {
        val name = sourceName.trim()
        if (isAssisted) return assistedNewExercise(name)
        val normalized = ExerciseNameNormalizer.normalize(name, equipment)
        return newExercise(name, normalized, bestCandidate(normalized), hasLoad)
    }

    private fun assistedMatch(name: String): ExerciseMatch {
        // An exercise of the same name, e.g. from an earlier import (archived ones too, as
        // for unassisted names), else another spelling of an active one.
        byMatchKey[BuiltInExerciseNameTable.matchKey(name)]?.takeIf(::canBeAssisted)?.let { return certain(it) }
        // The name an earlier import gave it ("Pull-Up (assisted)" for "Pull-Up") also counts.
        val normalized = ExerciseNameNormalizer.normalize(name)
        val core = coreWithoutAssistance(name)
        // Custom exercises first: they are the user's own choice, e.g. from before the built-in ones.
        candidates.filter { canBeAssisted(it.exercise) }.sortedBy { !it.exercise.isCustom }.firstOrNull { candidate ->
            candidate.name.key == normalized.key ||
                (core.isNotEmpty() && namesAssistance(candidate.rawName) && coreWithoutAssistance(candidate.rawName) == core)
        }?.let { return certain(it.exercise) }
        // A name of another app language stands for the stored name ("Tractions" for "Klimmzug").
        canonicalNameByLocalizedKey[BuiltInExerciseNameTable.matchKey(name)]?.takeIf { it != name }
            ?.let(::assistedMatch)?.takeIf { it.confidence == ExerciseMatchConfidence.CERTAIN }
            ?.let { return it }
        return ExerciseMatch(assistedNewExercise(name), ExerciseMatchConfidence.NONE)
    }

    /** Stored name of the built-in exercise that is called [name] in any app language or by an alias. */
    private fun builtInName(name: String): String? =
        BuiltInExerciseNameTable.find(name)?.canonicalName
            ?: canonicalNameByLocalizedKey[BuiltInExerciseNameTable.matchKey(name)]

    /**
     * Whether sets with support fit [exercise]. Not a custom exercise with equipment: its sets hold
     * a moved load, and a negative weight among them would read as a drop.
     */
    private fun canBeAssisted(exercise: BackupExercise): Boolean =
        SetLoad.isAssisted(exercise.category) || (exercise.isCustom && SetLoad.isRelativeToBody(exercise.category))

    /** False when [sourceEquipment] names equipment and [exercise] stands for other equipment. */
    private fun fitsEquipment(exercise: BackupExercise, sourceEquipment: Set<ImportEquipment>): Boolean {
        if (sourceEquipment.isEmpty()) return true
        val own = ExerciseNameNormalizer.normalize(exercise.name).equipment + listOfNotNull(ImportEquipment.ofCategory(exercise.category))
        return compatibleEquipment(sourceEquipment, own)
    }

    private fun assistedNewExercise(name: String): ExerciseImportTarget.NewExercise {
        val baseName = ExerciseNameNormalizer.normalize(stripAssistWords(name))
        val best = bestCandidate(baseName)?.takeIf { it.second >= GUESS_THRESHOLD }?.first?.exercise
        val primary = best?.primaryMuscleGroup?.let(::selectableMuscle) ?: guessMuscle(name)
        return ExerciseImportTarget.NewExercise(
            name = name,
            primaryMuscleGroup = primary,
            secondaryMuscleGroups = best?.secondaryMuscleGroups.orEmpty().split(',')
                .mapNotNull(::selectableMuscle)
                .filter { it != primary }
                .distinct(),
            category = SetLoad.CATEGORY_ASSISTED,
        )
    }

    private fun bestCandidate(
        normalized: NormalizedExerciseName,
        withAssisted: Boolean = false,
    ): Pair<Candidate, Double>? =
        candidates
            .filter { withAssisted || !SetLoad.isAssisted(it.exercise.category) }
            .filterNot { SetLoad.isCardio(it.exercise.category) }
            .filter { compatibleEquipment(normalized.equipment, it.equipment) }
            .map { it to ExerciseNameNormalizer.similarity(normalized, it.name) }
            .maxWithOrNull(compareBy<Pair<Candidate, Double>> { it.second }.thenBy { -it.first.exercise.id })

    private fun newExercise(
        name: String,
        normalized: NormalizedExerciseName,
        best: Pair<Candidate, Double>?,
        hasLoad: Boolean,
    ): ExerciseImportTarget.NewExercise {
        val similar = best?.takeIf { it.second >= GUESS_THRESHOLD }?.first?.exercise
        return ExerciseImportTarget.NewExercise(
            name = name,
            primaryMuscleGroup = guessMuscleByKeyword(name)
                ?: similar?.primaryMuscleGroup?.let(::selectableMuscle)
                ?: FALLBACK_MUSCLE,
            category = guessCategory(name, normalized, similar, hasLoad),
        )
    }

    /**
     * Category of a new (unassisted) exercise, first hint wins:
     * 1. support when the name says so ("Assisted Pull-Up");
     * 2. equipment the name or the source's equipment line names (Kurzhantel, Barbell, Kabel,
     *    Machine, Smith, Bodyweight, …), also inside a compound word ("Crunchmaschine");
     * 3. a bodyweight exercise by keyword (Klimmzug, Dips, Push-Up, Nordic Curl, …);
     * 4. EIGENGEWICHT when no imported set of the exercise has a weight above 0 kg ([hasLoad]);
     * 5. the category of a similar exercise;
     * 6. else LANGHANTEL, the editors' default for a new exercise.
     * Exercises with assisted sets are always ASSISTIERT ([assistedNewExercise]).
     */
    private fun guessCategory(
        name: String,
        normalized: NormalizedExerciseName,
        similar: BackupExercise?,
        hasLoad: Boolean,
    ): String {
        if (namesAssistance(name)) return SetLoad.CATEGORY_ASSISTED
        normalized.equipment.firstOrNull()?.let { return ImportEquipment.categoryOf(it) }
        for (word in ExerciseNameNormalizer.words(name)) {
            compoundEquipment.firstOrNull { word.contains(it.first) }?.let { return ImportEquipment.categoryOf(it.second) }
        }
        val text = ExerciseNameNormalizer.searchText(name)
        if (bodyweightKeywords.any { text.contains(" $it") }) return BODYWEIGHT_CATEGORY
        if (!hasLoad) return BODYWEIGHT_CATEGORY
        return similar?.category ?: FALLBACK_CATEGORY
    }

    private fun certain(exercise: BackupExercise) =
        ExerciseMatch(ExerciseImportTarget.Existing(exercise.id), ExerciseMatchConfidence.CERTAIN)

    private data class Candidate(
        val exercise: BackupExercise,
        val rawName: String,
        val name: NormalizedExerciseName,
        val equipment: Set<ImportEquipment>,
    )

    companion object {
        /** From here on the most similar exercise is offered as a suggestion. */
        const val SUGGESTION_THRESHOLD = 0.72

        /** From here on the most similar exercise lends its muscle group to a new exercise. */
        private const val GUESS_THRESHOLD = 0.45

        private const val FALLBACK_MUSCLE = "BRUST"
        private const val FALLBACK_CATEGORY = "LANGHANTEL"
        private const val BODYWEIGHT_CATEGORY = "EIGENGEWICHT"

        /**
         * Equipment inside a word, so compounds the normalizer keeps as one word still beat the
         * bodyweight guess ("Crunchmaschine", "Dipmaschine", "Kabelcrunch"), plus machines the
         * normalizer does not count as equipment words at all (Smith, Multipresse).
         */
        private val compoundEquipment = listOf(
            "kurzhantel" to ImportEquipment.DUMBBELL,
            "langhantel" to ImportEquipment.BARBELL,
            "kabel" to ImportEquipment.CABLE,
            "seilzug" to ImportEquipment.CABLE,
            "maschine" to ImportEquipment.MACHINE,
            "machine" to ImportEquipment.MACHINE,
            "smith" to ImportEquipment.MACHINE,
            "multipresse" to ImportEquipment.MACHINE,
        )

        /**
         * Exercises done with the own body as load (extra load counts as "body weight + x kg"),
         * matched at a word start like [muscleKeywords]. Only asked when the name and the source
         * name no equipment: "Dip Machine" stays a machine.
         */
        private val bodyweightKeywords = listOf(
            "klimmzug", "pull up", "pullup", "chin up", "chinup", "muscle up", "dip", "liegestutz",
            "push up", "pushup", "plank", "nordic", "sissy", "glute ham", "ghr", "hanging", "hangend",
            "leg raise", "beinheben", "knee raise", "knieheben", "toes to bar", "hyperext",
            "back extension", "ruckenstreck", "inverted row", "sit up", "situp", "crunch", "burpee",
            "mountain climber", "pistol", "l sit", "hollow", "dead bug", "bird dog", "superman",
            "ab wheel", "ab roller", "rollout", "air squat", "wall sit", "handstand", "unterarmstutz",
        )

        private val assistWords = setOf(
            "assistiert", "unterstutzt", "assisted", "assist", "assistance", "band", "maschine", "machine",
        )

        /**
         * Muscle groups by keyword, first rule wins. Every group is one the editors offer for a
         * new choice ([MuscleGroupOrder.SELECTABLE_CODES]); the legacy BEINE never appears here.
         * Hamstring-dominant hinges come before the general deadlift rule.
         */
        private val muscleKeywords: List<Pair<List<String>, String>> = listOf(
            listOf(
                "beinbeuger", "leg curl", "hamstring", "nordic", "rumanisch", "romanian", "rdl",
                "stiff leg", "gestreckt", "glute ham", "good morning",
            ) to "BEINBIZEPS",
            listOf("jefferson", "ruckenstreck", "hyperext", "back extension") to "RUECKEN",
            listOf("wade", "waden", "calf") to "WADEN",
            listOf("crunch", "bauch", "sit up", "situp", "plank", "twist", "leg raise", "beinheben", "ab wheel", "rollout") to "CORE",
            listOf("hip thrust", "glute", "gesass", "abduktion", "abduction", "huftstoss") to "GESAESS",
            listOf("trizeps", "triceps", "tricep", "pushdown", "french press", "skull", "dip") to "TRIZEPS",
            listOf("unterarm", "wrist", "forearm") to "UNTERARME",
            listOf("curl", "bizeps", "biceps", "bicep") to "BIZEPS",
            listOf("seitheben", "lateral", "schulter", "shoulder", "overhead", "military", "arnold", "frontheben", "front raise", "reverse fly", "rear delt", "face pull") to "SCHULTERN",
            listOf("kniebeug", "squat", "beinpresse", "leg press", "ausfallschritt", "lunge", "beinstreck", "leg extension", "hackenschmidt") to "QUADRIZEPS",
            listOf("kreuzheben", "deadlift", "rudern", "row", "latzug", "pulldown", "klimmzug", "pull up", "pullup", "chin", "rucken", "back") to "RUECKEN",
            listOf("bank", "bench", "brust", "chest", "fly", "fliegende", "butterfly", "pec", "push up", "pushup", "liegestutz") to "BRUST",
        )

        /** Words that mark a name itself as the assisted variant ("Klimmzug (assistiert)"). */
        private val assistedNameWords = setOf("assistiert", "unterstutzt", "assisted")

        private fun stripAssistWords(name: String): String =
            ExerciseNameNormalizer.words(name).filterNot { it in assistWords }.joinToString(" ")

        /** The word stems of [name] without equipment and without the words for "assisted". */
        private fun coreWithoutAssistance(name: String): Set<String> =
            ExerciseNameNormalizer.normalize(
                ExerciseNameNormalizer.words(name).filterNot { it in assistedNameWords }.joinToString(" "),
            ).core

        /** True when [name] itself says it is the assisted variant of an exercise. */
        internal fun namesAssistance(name: String): Boolean =
            ExerciseNameNormalizer.words(name).any { it in assistedNameWords }

        /** Muscle group for a name by keyword, or null if no keyword fits. */
        internal fun guessMuscleByKeyword(name: String): String? {
            val text = ExerciseNameNormalizer.searchText(name)
            return muscleKeywords.firstOrNull { (keywords, _) -> keywords.any { text.contains(" $it") } }?.second
        }

        /**
         * [code] as a group a new exercise may get: a selectable group stays, the legacy BEINE
         * becomes QUADRIZEPS (most leg exercises are quad-dominant, and catalog version 3 moved
         * most built-in leg exercises there), anything else is null. A new exercise of the import
         * thus never starts with a group the editors no longer offer, even if it borrows the
         * group of an older custom exercise.
         */
        internal fun selectableMuscle(code: String): String? {
            val normalized = code.trim().uppercase()
            return when {
                MuscleGroupOrder.isSelectableCode(normalized) -> normalized
                normalized == MuscleGroup.BEINE.name -> MuscleGroup.QUADRIZEPS.name
                else -> null
            }
        }

        private fun guessMuscle(name: String): String = guessMuscleByKeyword(name) ?: FALLBACK_MUSCLE

        /** Different equipment on both sides rules a candidate out; missing equipment does not. */
        private fun compatibleEquipment(source: Set<ImportEquipment>, candidate: Set<ImportEquipment>): Boolean =
            source.isEmpty() || candidate.isEmpty() || source.intersect(candidate).isNotEmpty() ||
                // The EZ bar is a barbell for the category, so "SZ-Curls" (LANGHANTEL) fits "EZ Curl".
                (ImportEquipment.EZ_BAR in source && ImportEquipment.BARBELL in candidate) ||
                (ImportEquipment.EZ_BAR in candidate && ImportEquipment.BARBELL in source)
    }
}
