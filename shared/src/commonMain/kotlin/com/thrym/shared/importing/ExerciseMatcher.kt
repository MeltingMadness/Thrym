package com.thrym.shared.importing

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.model.MuscleGroup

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
 * 2. a built-in exercise whose German, English or alias name matches (`BuiltInExerciseNameTable`);
 * 3. the same words after normalizing (umlauts, plural, word order, equipment words);
 * 4. the app's alias table ([ForeignExerciseAliases]), certain or as a suggestion;
 * 5. the most similar exercise as a suggestion, but never across different equipment;
 * 6. otherwise a new custom exercise with guessed muscle group and category.
 *
 * Assisted exercises (negative weight in the source) only match an exercise of the same name; else
 * they become their own custom exercise, because their sets are stored with 0 kg and must not mix
 * with the unassisted exercise's records.
 */
class ExerciseMatcher(
    exercises: List<BackupExercise>,
    private val format: ForeignImportFormat,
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
            Candidate(exercise, normalized, normalized.equipment + listOfNotNull(categoryEquipment))
        }
    }

    private val aliases: Map<String, ForeignExerciseAlias> = buildMap {
        ForeignExerciseAliases.forFormat(format).forEach { alias ->
            val key = ExerciseNameNormalizer.normalize(alias.sourceName).key
            if (key !in this) put(key, alias)
        }
    }

    fun match(sourceName: String, equipment: String? = null, isAssisted: Boolean = false): ExerciseMatch {
        val name = sourceName.trim()
        byMatchKey[BuiltInExerciseNameTable.matchKey(name)]?.let { return certain(it) }
        if (isAssisted) return assistedMatch(name)

        BuiltInExerciseNameTable.find(name)?.let { builtIn ->
            builtInByCanonicalName[builtIn.canonicalName]?.let { return certain(it) }
        }
        val normalized = ExerciseNameNormalizer.normalize(name, equipment)
        candidates.firstOrNull { it.name.key == normalized.key }?.let { return certain(it.exercise) }
        aliases[normalized.key]?.let { alias ->
            builtInByCanonicalName[alias.canonicalName]?.let { exercise ->
                return ExerciseMatch(
                    ExerciseImportTarget.Existing(exercise.id),
                    if (alias.isCertain) ExerciseMatchConfidence.CERTAIN else ExerciseMatchConfidence.SUGGESTION,
                )
            }
        }
        val best = bestCandidate(normalized)
        if (best != null && best.second >= SUGGESTION_THRESHOLD) {
            return ExerciseMatch(ExerciseImportTarget.Existing(best.first.exercise.id), ExerciseMatchConfidence.SUGGESTION)
        }
        return ExerciseMatch(newExercise(name, normalized, best), ExerciseMatchConfidence.NONE)
    }

    /** A new custom exercise named [sourceName], with muscle group and category guessed. */
    fun proposeNewExercise(sourceName: String, equipment: String? = null, isAssisted: Boolean = false): ExerciseImportTarget.NewExercise {
        val name = sourceName.trim()
        if (isAssisted) return assistedNewExercise(name)
        val normalized = ExerciseNameNormalizer.normalize(name, equipment)
        return newExercise(name, normalized, bestCandidate(normalized))
    }

    private fun assistedMatch(name: String): ExerciseMatch {
        val normalized = ExerciseNameNormalizer.normalize(name)
        // Another spelling of an assisted exercise the user already has, e.g. from an earlier import.
        activeExercises.firstOrNull { it.isCustom && ExerciseNameNormalizer.normalize(it.name).key == normalized.key }
            ?.let { return certain(it) }
        return ExerciseMatch(assistedNewExercise(name), ExerciseMatchConfidence.NONE)
    }

    private fun assistedNewExercise(name: String): ExerciseImportTarget.NewExercise {
        val baseName = ExerciseNameNormalizer.normalize(stripAssistWords(name))
        val best = bestCandidate(baseName)?.takeIf { it.second >= GUESS_THRESHOLD }?.first?.exercise
        return ExerciseImportTarget.NewExercise(
            name = name,
            primaryMuscleGroup = best?.primaryMuscleGroup ?: guessMuscle(name),
            secondaryMuscleGroups = best?.secondaryMuscleGroups.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
            category = best?.category ?: "EIGENGEWICHT",
        )
    }

    private fun bestCandidate(normalized: NormalizedExerciseName): Pair<Candidate, Double>? =
        candidates
            .filter { compatibleEquipment(normalized.equipment, it.equipment) }
            .map { it to ExerciseNameNormalizer.similarity(normalized, it.name) }
            .maxWithOrNull(compareBy<Pair<Candidate, Double>> { it.second }.thenBy { -it.first.exercise.id })

    private fun newExercise(
        name: String,
        normalized: NormalizedExerciseName,
        best: Pair<Candidate, Double>?,
    ): ExerciseImportTarget.NewExercise {
        val similar = best?.takeIf { it.second >= GUESS_THRESHOLD }?.first?.exercise
        val ownEquipment = normalized.equipment.firstOrNull()
        return ExerciseImportTarget.NewExercise(
            name = name,
            primaryMuscleGroup = guessMuscleByKeyword(name) ?: similar?.primaryMuscleGroup ?: FALLBACK_MUSCLE,
            category = ownEquipment?.let(ImportEquipment::categoryOf) ?: similar?.category ?: FALLBACK_CATEGORY,
        )
    }

    private fun certain(exercise: BackupExercise) =
        ExerciseMatch(ExerciseImportTarget.Existing(exercise.id), ExerciseMatchConfidence.CERTAIN)

    private data class Candidate(
        val exercise: BackupExercise,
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

        private val assistWords = setOf(
            "assistiert", "unterstutzt", "assisted", "assist", "assistance", "band", "maschine", "machine",
        )

        /**
         * Muscle groups by keyword, first rule wins. Each rule lists stored keys in order of
         * preference; the first one that exists in [MuscleGroup] is taken, so a finer group can
         * come first and an older one stays the fallback.
         */
        private val muscleKeywords: List<Pair<List<String>, List<String>>> = listOf(
            listOf("beinbeuger", "leg curl", "hamstring", "nordic") to listOf("BEINBIZEPS", "BEINE"),
            listOf("jefferson", "ruckenstreck", "hyperext", "back extension", "good morning") to listOf("RUECKEN"),
            listOf("wade", "waden", "calf") to listOf("WADEN"),
            listOf("crunch", "bauch", "sit up", "situp", "plank", "twist", "leg raise", "beinheben", "ab wheel", "rollout") to listOf("CORE"),
            listOf("hip thrust", "glute", "gesass", "abduktion", "abduction", "huftstoss") to listOf("GESAESS"),
            listOf("trizeps", "triceps", "tricep", "pushdown", "french press", "skull", "dip") to listOf("TRIZEPS"),
            listOf("unterarm", "wrist", "forearm") to listOf("UNTERARME"),
            listOf("curl", "bizeps", "biceps", "bicep") to listOf("BIZEPS"),
            listOf("seitheben", "lateral", "schulter", "shoulder", "overhead", "military", "arnold", "frontheben", "front raise", "reverse fly", "rear delt", "face pull") to listOf("SCHULTERN"),
            listOf("kniebeug", "squat", "beinpresse", "leg press", "ausfallschritt", "lunge", "beinstreck", "leg extension", "hackenschmidt") to listOf("QUADRIZEPS", "BEINE"),
            listOf("kreuzheben", "deadlift", "rudern", "row", "latzug", "pulldown", "klimmzug", "pull up", "pullup", "chin", "rucken", "back") to listOf("RUECKEN"),
            listOf("bank", "bench", "brust", "chest", "fly", "fliegende", "butterfly", "pec", "push up", "pushup", "liegestutz") to listOf("BRUST"),
        )

        private fun stripAssistWords(name: String): String =
            ExerciseNameNormalizer.words(name).filterNot { it in assistWords }.joinToString(" ")

        /** Muscle group for a name by keyword, or null if no keyword fits. */
        internal fun guessMuscleByKeyword(name: String): String? {
            val text = ExerciseNameNormalizer.searchText(name)
            val known = MuscleGroup.entries.map { it.name }.toSet()
            for ((keywords, groups) in muscleKeywords) {
                if (keywords.any { text.contains(" $it") }) {
                    groups.firstOrNull { it in known }?.let { return it }
                }
            }
            return null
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
