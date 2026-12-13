package com.thrym.app.presentation.progression

import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.workout.SetLoad
import kotlin.math.abs

/** A real zero (no added weight) and assistance are valid; absent/mixed evidence is unknown. */
fun uniformCountedWeightKg(sets: List<WorkoutSet>): Double? {
    val first = sets.firstOrNull()?.weightKg ?: return null
    if (!SetLoad.isValidWeightKg(first)) return null
    return first.takeIf {
        sets.all { set ->
            (set.setType == SetType.NORMAL || set.setType == SetType.FAILURE) && SetLoad.isValidWeightKg(set.weightKg) &&
                abs(set.weightKg - first) <= 0.1
        }
    }
}

/** Older results compared a uniform trained load against a plan default. */
fun isHistoricalPlanWeightDeviation(
    sets: List<WorkoutSet>,
    plannedWeightKg: Double,
    expectedWeightKg: Double?,
    actualWeightKg: Double?
): Boolean {
    val trained = uniformCountedWeightKg(sets) ?: return false
    val expected = expectedWeightKg?.takeIf(SetLoad::isValidWeightKg) ?: return false
    val actual = actualWeightKg?.takeIf(SetLoad::isValidWeightKg) ?: return false
    return plannedWeightKg.isFinite() && abs(plannedWeightKg - expected) <= 0.1 &&
        abs(trained - actual) <= 0.1 && abs(trained - expected) > 0.1
}
