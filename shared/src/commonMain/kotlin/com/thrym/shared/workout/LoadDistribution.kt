package com.thrym.shared.workout

import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupWorkoutSet
import kotlin.math.abs
import kotlin.math.round

/**
 * Where on a plate-loaded machine with several lever arms a part of the load sits. The order of
 * the constants is the display order everywhere: top · mid · bottom.
 *
 * The names are stable identifiers for code and UI state, never stored.
 */
enum class LoadPosition {
    TOP,
    MID,
    BOTTOM,
}

/**
 * The load of one set split over the three positions, in kg. Every part is finite and >= 0 when
 * it comes from [LoadDistribution]; [totalKg] is the set weight.
 */
data class LoadParts(
    val topKg: Double,
    val midKg: Double,
    val bottomKg: Double,
) {
    /** Sum of the three parts; this is the set's `weightKg`. */
    val totalKg: Double get() = LoadDistribution.sum(topKg, midKg, bottomKg)

    operator fun get(position: LoadPosition): Double = when (position) {
        LoadPosition.TOP -> topKg
        LoadPosition.MID -> midKg
        LoadPosition.BOTTOM -> bottomKg
    }

    /** These parts with [position] set to [kg]. */
    fun with(position: LoadPosition, kg: Double): LoadParts = when (position) {
        LoadPosition.TOP -> copy(topKg = kg)
        LoadPosition.MID -> copy(midKg = kg)
        LoadPosition.BOTTOM -> copy(bottomKg = kg)
    }

    /** The parts in display order (top, mid, bottom). */
    fun asList(): List<Double> = listOf(topKg, midKg, bottomKg)

    /** Whether every part is a finite, non-negative weight. */
    val isValid: Boolean get() = asList().all { it.isFinite() && it >= 0.0 }

    companion object {
        val ZERO = LoadParts(0.0, 0.0, 0.0)

        /** A total without a known distribution: everything in "mid". */
        fun allInMid(totalKg: Double): LoadParts = LoadParts(0.0, totalKg, 0.0)
    }
}

/**
 * A set as the load prefill sees it: its type ("NORMAL", "WARMUP", ... as stored), its total and
 * its distribution (null without one). Platforms map their own set models to this.
 */
data class LoadSample(
    val setType: String,
    val weightKg: Double,
    val parts: LoadParts?,
) {
    /** Normal and failure sets are work sets; warm-up, drop and backoff sets are not. */
    val isWorkSet: Boolean get() = setType == "NORMAL" || setType == "FAILURE"
}

/** Where a load prefill came from; the UI may name it ("from last workout"). */
enum class LoadPrefillSource {
    /** The work set at the same position in the previous workout of the exercise. */
    PREVIOUS_SAME_SET,

    /** The last work set of the previous workout (it had fewer work sets). */
    PREVIOUS_LAST_SET,

    /** No previous workout of the exercise: the last work set of the running workout. */
    THIS_WORKOUT,

    /**
     * The fallback total (plan target or the usual prefill): without a model set, or because the
     * slot has a weight of its own.
     */
    FALLBACK,
}

data class LoadPrefill(val parts: LoadParts, val source: LoadPrefillSource)

/** How an edited set's distribution was resolved by [LoadDistribution.reconcileEdit]. */
sealed interface LoadEditResult {
    data class Accepted(val parts: LoadParts?) : LoadEditResult

    /** The client sent new parts that do not add up to the new total. */
    data class Rejected(val reason: String) : LoadEditResult
}

/**
 * Rules of the load distribution ("Lastverteilung"), shared by Android and iOS.
 *
 * A set either has no distribution (all three parts null: older sets, exercises without the
 * switch) or all three parts, each finite and >= 0, whose sum is the set's `weightKg`. The total
 * stays the only weight that volume, records, e1RM, statistics, rolling volume, progression and
 * the foreign import look at.
 */
object LoadDistribution {
    /** Largest difference between the sum of the parts and `weightKg` still accepted (rounding). */
    const val SUM_TOLERANCE_KG = 0.01

    /** Sum of three parts, rounded to 6 decimals so that 0.1 + 0.2 stays 0.3. */
    fun sum(topKg: Double, midKg: Double, bottomKg: Double): Double =
        round((topKg + midKg + bottomKg) * 1_000_000.0) / 1_000_000.0

    /**
     * The stored parts as [LoadParts], or null when none is stored. A part that is missing while
     * another is stored counts as 0 (an empty field is 0); [isConsistent] decides whether such a
     * record is acceptable.
     */
    fun partsOrNull(topKg: Double?, midKg: Double?, bottomKg: Double?): LoadParts? =
        if (topKg == null && midKg == null && bottomKg == null) {
            null
        } else {
            LoadParts(topKg ?: 0.0, midKg ?: 0.0, bottomKg ?: 0.0)
        }

    /** Whether [totalKg] is the sum of [parts] within [SUM_TOLERANCE_KG]. */
    fun matchesTotal(parts: LoadParts, totalKg: Double): Boolean =
        totalKg.isFinite() && abs(parts.totalKg - totalKg) <= SUM_TOLERANCE_KG

    /**
     * Whether a stored record is acceptable: no parts at all, or all three parts, each finite and
     * >= 0, adding up to [weightKg].
     */
    fun isConsistent(weightKg: Double, topKg: Double?, midKg: Double?, bottomKg: Double?): Boolean {
        val stored = listOf(topKg, midKg, bottomKg)
        if (stored.all { it == null }) return true
        if (stored.any { it == null }) return false
        val parts = LoadParts(topKg!!, midKg!!, bottomKg!!)
        return parts.isValid && matchesTotal(parts, weightKg)
    }

    fun isConsistent(set: BackupWorkoutSet): Boolean =
        isConsistent(set.weightKg, set.loadTopKg, set.loadMidKg, set.loadBottomKg)

    /**
     * Parts to keep for an imported or stored record, or null to drop them. A record whose
     * present parts add up to the total and are valid keeps them (a missing part becomes 0);
     * anything else (negative, not finite, a sum that does not match) loses the distribution
     * while the set and its total stay.
     */
    fun sanitizedParts(weightKg: Double, topKg: Double?, midKg: Double?, bottomKg: Double?): LoadParts? {
        val parts = partsOrNull(topKg, midKg, bottomKg) ?: return null
        return parts.takeIf { it.isValid && matchesTotal(it, weightKg) }
    }

    /**
     * Resolves the distribution of an edited set.
     *
     * - New parts that add up to [newWeightKg] are taken.
     * - No parts: the stored parts stay while they still add up to the new total (an edit of the
     *   reps, RPE or a client that does not know the distribution), otherwise they are dropped
     *   (the total was edited in a single weight field, e.g. after the switch was turned off).
     * - Parts that do not add up: if they are the stored parts unchanged, the client edited only
     *   the total, so they are dropped; new parts that do not match are rejected.
     */
    fun reconcileEdit(stored: LoadParts?, newWeightKg: Double, incoming: LoadParts?): LoadEditResult {
        if (incoming == null) {
            return LoadEditResult.Accepted(stored?.takeIf { matchesTotal(it, newWeightKg) })
        }
        if (!incoming.isValid) return LoadEditResult.Rejected("Load parts must be finite and non-negative")
        if (matchesTotal(incoming, newWeightKg)) return LoadEditResult.Accepted(incoming)
        if (incoming == stored) return LoadEditResult.Accepted(null)
        return LoadEditResult.Rejected("Load parts do not add up to the set weight")
    }

    /**
     * The parts to send when a logged set is corrected in the three fields.
     *
     * A set without a distribution ([stored] null) shows its total in "mid" (see [partsOrMid]).
     * As long as the user leaves the three fields as they were prefilled ([fieldsUnchanged]), the
     * correction (reps, RPE …) must not invent a distribution "0 · total · 0": the result is null
     * and the set keeps only its total. Otherwise [entered] is sent as typed.
     */
    fun partsToSave(stored: LoadParts?, entered: LoadParts?, fieldsUnchanged: Boolean): LoadParts? =
        if (stored == null && fieldsUnchanged) null else entered

    /**
     * [entered] (the fields converted to kg) with every position that still shows its prefilled
     * text ([unchanged] true) set back to the exact kg of [original]. A part shown in lb is
     * rounded to two decimals, so 20 kg would come back as 19.9989 kg after a mere reps edit.
     */
    fun keepUnchangedParts(
        entered: LoadParts,
        original: LoadParts,
        unchanged: (LoadPosition) -> Boolean,
    ): LoadParts = LoadPosition.entries.fold(entered) { parts, position ->
        if (unchanged(position)) parts.with(position, original[position]) else parts
    }

    /**
     * Prefill of the three inputs for the next set of an exercise with the switch on.
     *
     * The model set ("Vorbild-Satz") comes from the previous workout of the exercise
     * ([previousSets], the same history the single weight field uses):
     * 1. the work set at the same position: the n-th work set, n being the number of work sets
     *    already logged today ([currentSets]);
     * 2. otherwise (the previous workout had fewer work sets) its last work set;
     * 3. without a previous workout, the last work set of the running workout.
     *
     * A model set with a distribution gives its three parts; one without (logged before the
     * switch was turned on) puts its total into "mid". Without a model set, [fallbackTotalKg]
     * (the plan target or whatever the single field would show) goes into "mid". Plan targets are
     * totals and never redistributed; a different target stays a hint next to the inputs.
     *
     * All this is for work sets. A planned warm-up or backoff set ([slotKind], the stored type of the
     * slot) weighs something else: only a set of the same kind at the same position in the previous
     * workout is its model. Otherwise it keeps its own weight ([fallbackTotalKg]), distributed like
     * the last set with that weight if there is one, else in "mid".
     *
     * With percentages of a training max in the plan ([usesPercent]) every workout has other weights,
     * so nothing earlier is a model and the calculated weight ([fallbackTotalKg]) goes into "mid".
     *
     * Work sets are normal and failure sets. Both lists are in logging order (set number, then
     * completion).
     */
    fun prefill(
        currentSets: List<LoadSample>,
        previousSets: List<LoadSample>,
        fallbackTotalKg: Double,
        slotKind: String = "NORMAL",
        usesPercent: Boolean = false,
    ): LoadPrefill {
        val fallback = fallbackTotalKg.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        if (usesPercent) return LoadPrefill(LoadParts.allInMid(fallback), LoadPrefillSource.FALLBACK)
        if (slotKind == "WARMUP" || slotKind == "BACKOFF") {
            previousSets.filter { it.setType == slotKind }.getOrNull(currentSets.count { it.setType == slotKind })?.let {
                return LoadPrefill(it.partsOrMid(), LoadPrefillSource.PREVIOUS_SAME_SET)
            }
            val sameWeight = (previousSets + currentSets).lastOrNull { it.parts != null && matchesTotal(it.parts, fallback) }
            return LoadPrefill(partsOrMid(fallback, sameWeight?.parts), LoadPrefillSource.FALLBACK)
        }
        val currentWork = currentSets.filter { it.isWorkSet }
        val previousWork = previousSets.filter { it.isWorkSet }
        previousWork.getOrNull(currentWork.size)?.let {
            return LoadPrefill(it.partsOrMid(), LoadPrefillSource.PREVIOUS_SAME_SET)
        }
        previousWork.lastOrNull()?.let { return LoadPrefill(it.partsOrMid(), LoadPrefillSource.PREVIOUS_LAST_SET) }
        currentWork.lastOrNull()?.let { return LoadPrefill(it.partsOrMid(), LoadPrefillSource.THIS_WORKOUT) }
        return LoadPrefill(LoadParts.allInMid(fallback), LoadPrefillSource.FALLBACK)
    }

    /** The parts to show for a stored set: its distribution, or its total in "mid". */
    fun partsOrMid(weightKg: Double, parts: LoadParts?): LoadParts = parts ?: LoadParts.allInMid(weightKg)

    private fun LoadSample.partsOrMid(): LoadParts = partsOrMid(weightKg, parts)
}

/**
 * Drops load distributions that are not consistent (see [LoadDistribution.sanitizedParts]),
 * keeping every set and its total. Backups are cleaned with this before validation, so an
 * inconsistent distribution never aborts an import. Returns the payload unchanged (same
 * instance) when nothing had to be dropped.
 */
fun BackupPayloadV1.withConsistentLoadDistributions(): BackupPayloadV1 {
    var changed = false
    val sets = workoutSets.map { set ->
        if (!set.hasLoadParts) return@map set
        val parts = LoadDistribution.sanitizedParts(
            set.weightKg,
            set.loadTopKg,
            set.loadMidKg,
            set.loadBottomKg,
        )
        val cleaned = set.withLoadParts(parts)
        if (cleaned != set) changed = true
        cleaned
    }
    return if (changed) copy(workoutSets = sets) else this
}

/**
 * Builds the visible and spoken text of a set with a distribution. Number formatting and the
 * words are the platform's (locale, unit, string resources); this object fixes the structure so
 * both apps read the same: "50 kg (20 · 20 · 10)", always top · mid · bottom.
 */
object LoadDistributionFormatter {
    const val SEPARATOR = " · "

    /**
     * The parts a set shows in brackets behind its load text, or null to show the load text
     * alone: without a distribution, and for a distribution of 0 kg in total ("0 · 0 · 0" says
     * nothing). Both apps put the brackets behind their usual load text, so a bodyweight
     * exercise keeps "Bodyweight + 50 kg (20 · 20 · 10)".
     */
    fun shownParts(parts: LoadParts?): LoadParts? = parts?.takeIf { it.totalKg > 0.0 }

    /** "20 · 20 · 10"; [formatPart] formats one part (in the display unit, without the unit). */
    fun compactParts(parts: LoadParts, formatPart: (Double) -> String): String =
        LoadPosition.entries.joinToString(SEPARATOR) { formatPart(parts[it]) }

    /** "50 kg (20 · 20 · 10)"; [totalText] is the formatted total with its unit. */
    fun display(totalText: String, parts: LoadParts, formatPart: (Double) -> String): String =
        "$totalText (${compactParts(parts, formatPart)})"

    /**
     * Arguments of the spoken text in this order: total, top, mid, bottom. The platform
     * template names the three positions in full, e.g. "50 kg, top 20, mid 20,
     * bottom 10".
     */
    fun accessibilityArguments(totalText: String, parts: LoadParts, formatPart: (Double) -> String): List<String> =
        listOf(totalText) + LoadPosition.entries.map { formatPart(parts[it]) }
}
