package com.thrym.shared.importing

/**
 * Equipment a name or a category stands for. Two exercises with different equipment are never
 * the same exercise ("Kreuzheben (Kurzhantel)" is not "Kreuzheben", which is a barbell lift).
 */
internal enum class ImportEquipment {
    BARBELL,
    DUMBBELL,
    CABLE,
    MACHINE,
    EZ_BAR,
    BODYWEIGHT,
    ;

    companion object {
        /** Equipment of a stored Thrym category (`LANGHANTEL`, `KURZHANTEL`, …). */
        fun ofCategory(category: String): ImportEquipment? = when (category) {
            "LANGHANTEL" -> BARBELL
            "KURZHANTEL" -> DUMBBELL
            "KABEL" -> CABLE
            "MASCHINE" -> MACHINE
            "EIGENGEWICHT", "ASSISTIERT" -> BODYWEIGHT
            else -> null
        }

        /** Thrym category for a piece of equipment; the EZ bar counts as a barbell. */
        fun categoryOf(equipment: ImportEquipment): String = when (equipment) {
            BARBELL, EZ_BAR -> "LANGHANTEL"
            DUMBBELL -> "KURZHANTEL"
            CABLE -> "KABEL"
            MACHINE -> "MASCHINE"
            BODYWEIGHT -> "EIGENGEWICHT"
        }
    }
}

/**
 * A name broken into comparable parts: [core] are the word stems without filler words and
 * equipment, [equipment] what the name says about equipment. Word order does not matter, so
 * "Barbell Bench Press" and "Bench Press (Barbell)" normalize alike.
 */
internal data class NormalizedExerciseName(
    val core: Set<String>,
    val equipment: Set<ImportEquipment>,
) {
    /** One string for exact comparison, independent of word order. */
    val key: String
        get() = (core.sorted() + equipment.map { "#" + it.name }.sorted()).joinToString(" ")

    val coreText: String get() = core.sorted().joinToString(" ")
}

/**
 * Normalizes exercise names of other apps for matching: lower case, umlauts and accents folded,
 * punctuation removed, German and English plural endings cut, equipment words (Kurzhantel,
 * Dumbbell, Langhantel, Barbell, Kabel, Cable, Maschine, Machine, …) collected separately.
 */
internal object ExerciseNameNormalizer {

    private val equipmentWords: Map<String, ImportEquipment> = buildMap {
        listOf("kurzhantel", "kurzhanteln", "dumbbell", "dumbbells", "db", "kh").forEach { put(it, ImportEquipment.DUMBBELL) }
        listOf("langhantel", "langhanteln", "barbell", "barbells", "bb", "lh").forEach { put(it, ImportEquipment.BARBELL) }
        listOf("kabel", "kabelzug", "kabelzuge", "seilzug", "cable", "cables").forEach { put(it, ImportEquipment.CABLE) }
        listOf("maschine", "maschinen", "machine", "machines", "gerat").forEach { put(it, ImportEquipment.MACHINE) }
        listOf("sz", "ez", "szstange").forEach { put(it, ImportEquipment.EZ_BAR) }
        listOf("bodyweight", "eigengewicht", "korpergewicht").forEach { put(it, ImportEquipment.BODYWEIGHT) }
    }

    /** Words that carry no meaning for the comparison. */
    private val fillerWords = setOf(
        "an", "am", "der", "die", "das", "dem", "den", "mit", "im", "in", "auf", "und", "zum", "zur",
        "von", "fur", "the", "with", "on", "at", "a", "an", "and", "of", "to", "for",
        "stange", "bar", "hoch", "griff",
    )

    fun normalize(name: String, extraEquipment: String? = null): NormalizedExerciseName {
        val core = mutableSetOf<String>()
        val equipment = mutableSetOf<ImportEquipment>()
        for (word in words(name)) {
            val kind = equipmentWords[word]
            when {
                kind != null -> equipment += kind
                word in fillerWords -> Unit
                else -> core += stem(word)
            }
        }
        extraEquipment?.let { text ->
            words(text).mapNotNullTo(equipment) { equipmentWords[it] }
        }
        return NormalizedExerciseName(core, equipment)
    }

    /** Lower-case words with umlauts and accents folded (ä → a, ß → ss) and punctuation removed. */
    fun words(text: String): List<String> {
        val folded = buildString {
            for (char in text.lowercase()) {
                append(
                    when (char) {
                        'ä', 'à', 'á', 'â', 'ã', 'å' -> "a"
                        'ö', 'ò', 'ó', 'ô', 'õ' -> "o"
                        'ü', 'ù', 'ú', 'û' -> "u"
                        'é', 'è', 'ê', 'ë' -> "e"
                        'í', 'ì', 'î', 'ï' -> "i"
                        'ß' -> "ss"
                        'ç' -> "c"
                        'ñ' -> "n"
                        else -> if (char.isLetterOrDigit()) char.toString() else " "
                    },
                )
            }
        }
        return folded.split(' ').filter { it.isNotEmpty() }
    }

    /** Folded, punctuation-free text for keyword searches ("rückenstrecken" → "ruckenstrecken"). */
    fun searchText(text: String): String = " " + words(text).joinToString(" ") + " "

    /**
     * Cuts common plural and inflection endings so "Klimmzüge"/"Klimmzug", "Kniebeugen"/
     * "Kniebeuge" and "Curls"/"Curl" meet. Short words stay untouched.
     */
    private fun stem(word: String): String {
        if (word.any { it.isDigit() }) return word
        var stem = word
        if (stem.length >= 4 && stem.endsWith("s") && !stem.endsWith("ss")) stem = stem.dropLast(1)
        for (suffix in listOf("en", "e", "n")) {
            if (stem.endsWith(suffix) && stem.length - suffix.length >= 4) {
                return stem.dropLast(suffix.length)
            }
        }
        return stem
    }

    /**
     * Similarity of two core texts between 0 and 1: the better of word overlap (Jaccard) and
     * letter-pair overlap (Dice), so compounds like "Schulterpresse"/"Schulterdrücken" count.
     */
    fun similarity(left: NormalizedExerciseName, right: NormalizedExerciseName): Double {
        if (left.core.isEmpty() || right.core.isEmpty()) return 0.0
        val shared = left.core.intersect(right.core).size.toDouble()
        val jaccard = shared / left.core.union(right.core).size
        val dice = dice(left.coreText.replace(" ", ""), right.coreText.replace(" ", ""))
        return maxOf(jaccard, dice)
    }

    private fun dice(left: String, right: String): Double {
        if (left.length < 2 || right.length < 2) return if (left == right) 1.0 else 0.0
        val leftPairs = left.windowed(2).groupingBy { it }.eachCount().toMutableMap()
        val rightPairs = right.windowed(2)
        var hits = 0
        for (pair in rightPairs) {
            val remaining = leftPairs[pair] ?: 0
            if (remaining > 0) {
                hits++
                leftPairs[pair] = remaining - 1
            }
        }
        return 2.0 * hits / (left.length - 1 + right.length - 1)
    }
}
