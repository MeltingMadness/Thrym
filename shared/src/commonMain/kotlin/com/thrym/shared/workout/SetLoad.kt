package com.thrym.shared.workout

import kotlin.math.abs

/**
 * What the weight of a set or a target means, shared by Android and iOS.
 *
 * Exercises with equipment store the moved load. Bodyweight exercises store the difference to the
 * body: 0 kg is the plain exercise, +10 kg an added load, -20 kg the support of a band or an
 * assisted machine. So "more" is always the harder set, also for support: -10 kg beats -20 kg,
 * and a progression step of 5 kg takes 5 kg of support away.
 *
 * The user never types a sign. In an assisted exercise (category `ASSISTIERT`) the field asks for
 * the support, see [entersAssistance], and [signedWeightKg] stores it as a negative weight.
 *
 * Sums and percentages need care with a negative weight: a volume goes through [volumeKg], a
 * lighter target through [reducedKg].
 */
object SetLoad {
    const val CATEGORY_BODYWEIGHT = "EIGENGEWICHT"
    const val CATEGORY_ASSISTED = "ASSISTIERT"

    /** Endurance exercises: their sets carry a [CardioBlock] instead of weight and reps. */
    const val CATEGORY_CARDIO = "CARDIO"

    /** More support than any body weighs; keeps a broken value out of the store. */
    const val MAX_ASSISTANCE_KG = 1_000.0

    /** Whether the weight of an exercise of [category] (stored code) counts from the body weight. */
    fun isRelativeToBody(category: String): Boolean =
        normalized(category).let { it == CATEGORY_BODYWEIGHT || it == CATEGORY_ASSISTED }

    /**
     * Whether a record of [type] (stored code) says something about an exercise of [category]. With
     * the body as the load only the difference to it is stored, so a 1RM or a volume means nothing.
     */
    fun isMeaningfulRecord(category: String, type: String): Boolean =
        !isRelativeToBody(category) || type !in setOf("MAX_E1RM", "MAX_VOLUME")

    /** Whether exercises of [category] (stored code) are done with support. */
    fun isAssisted(category: String): Boolean = normalized(category) == CATEGORY_ASSISTED

    /** Whether exercises of [category] (stored code) record cardio instead of weight and reps. */
    fun isCardio(category: String): Boolean = normalized(category) == CATEGORY_CARDIO

    /** Whether [weightKg] may be stored as the weight of a set or a target. */
    fun isValidWeightKg(weightKg: Double): Boolean = weightKg.isFinite() && weightKg >= -MAX_ASSISTANCE_KG

    /** Weight × reps; support moves no extra load, so it adds 0 kg like a plain bodyweight set. */
    fun volumeKg(weightKg: Double, reps: Int): Double = if (weightKg < 0.0) 0.0 else weightKg * reps

    /**
     * Whether the weight field stands for support. [weightKg] is the weight it is prefilled with:
     * a stored sign always wins, so a set with support can be corrected in any exercise and a set
     * with an added load stays one. 0 kg means support only in an assisted exercise.
     */
    fun entersAssistance(category: String, weightKg: Double): Boolean =
        weightKg < 0.0 || (weightKg == 0.0 && isAssisted(category))

    /**
     * The prefill a set of an earlier workout gives a new one. In an assisted exercise an added load
     * does not carry over: those sets may be older than its category. A positive plan target or a
     * set of the running workout does count, see [entersAssistance].
     */
    fun prefillKg(category: String, weightKg: Double): Double =
        if (isAssisted(category) && weightKg > 0.0) 0.0 else weightKg

    /**
     * [weightKg] if a new set of [category] may start from it, else null: support left over from an
     * earlier category means nothing in an exercise with equipment, and the field would go on asking
     * for support. An already stored set keeps its sign when it is edited.
     */
    fun usableKg(category: String, weightKg: Double): Double? =
        weightKg.takeIf { it >= 0.0 || isRelativeToBody(category) }

    /**
     * Whether the weight field of a warm-up set added to individual set targets stands for support:
     * always in an assisted exercise, elsewhere like the first set ([firstSetAssistance]).
     */
    fun warmUpEntersAssistance(category: String, firstSetAssistance: Boolean): Boolean =
        isAssisted(category) || firstSetAssistance

    /**
     * Whether a plan target of 0 kg is meant as the own body weight. Elsewhere 0 kg means that the
     * plan sets no weight and the last workout decides. But once the support of the last workout
     * ([previousKg]) is at most one progression step ([incrementKg]) away from 0 kg, the progression
     * has led there, and falling back to the old support would undo its last step.
     */
    fun isBodyweightTarget(targetKg: Double, previousKg: Double?, incrementKg: Double?): Boolean =
        targetKg == 0.0 && previousKg != null && previousKg < 0.0 &&
            incrementKg != null && previousKg + incrementKg >= -restToleranceKg(incrementKg)

    /**
     * The step a progression really took from [weightKg], in the unit of [step] ([stepKg] is the
     * same step in kg): smaller than the configured one when only a rest of support was left.
     */
    fun takenStep(step: Double, stepKg: Double, weightKg: Double): Double =
        if (weightKg < 0.0 && stepKg > 0.0 && weightKg + stepKg > restToleranceKg(stepKg)) step * (-weightKg / stepKg) else step

    /**
     * The weight a step of [stepKg] leads to from [weightKg], where [increasedKg] is the plain sum.
     * Less support ends at the own body weight: a step never turns the rest into added load, and a
     * rest that only comes from rounding between kg and lb counts as none.
     */
    fun afterStepKg(weightKg: Double, increasedKg: Double, stepKg: Double): Double =
        if (weightKg < 0.0 && increasedKg >= -restToleranceKg(stepKg)) 0.0 else increasedKg

    /**
     * The weight a proposal is compared with. A target of 0 kg that only means "no weight set" is no
     * starting point for support: going from there to -17.5 kg would look like a step back, so the
     * weight really used ([actualKg]) takes its place.
     */
    fun comparisonKg(targetKg: Double, proposedKg: Double, actualKg: Double?): Double =
        if (targetKg == 0.0 && proposedKg < 0.0 && actualKg != null && actualKg < 0.0) actualKg else targetKg

    /** The number the field shows for a stored weight: never negative. */
    fun enteredKg(weightKg: Double): Double = abs(weightKg)

    /** The weight to store for the number in the field. */
    fun signedWeightKg(enteredKg: Double, assistance: Boolean): Double =
        if (assistance && enteredKg > 0.0) -enteredKg else enteredKg

    /** [weightKg] made easier by [fraction] (0.15 = 15 %): less load, or more support. */
    fun reducedKg(weightKg: Double, fraction: Double): Double =
        if (weightKg < 0.0) weightKg * (1.0 + fraction) else weightKg * (1.0 - fraction)

    /**
     * Rest of support that counts as none. Covers fields rounded to one decimal in kg or lb over a
     * whole series of steps, but stays well below a small step.
     */
    private fun restToleranceKg(stepKg: Double): Double = minOf(0.1, stepKg / 4.0)

    private fun normalized(category: String): String = category.trim().uppercase()
}
