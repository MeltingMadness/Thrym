package com.thrym.app.presentation.progression

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.thrym.app.domain.model.ProgressionReasonCode
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.util.WeightFormatting
import com.thrym.app.presentation.common.plainLoadText
import com.thrym.shared.workout.SetLoad
import com.thrym.core.designsystem.R
import com.thrym.feature.progression.R as ProgressionR
import java.text.NumberFormat
import kotlin.math.abs

@Composable
fun ProgressionReasonText(
    item: ProgressionReviewItemUi,
    displayUnitSystem: UnitSystem
): String {
    val arguments = item.reasonArguments
    return when (item.reasonCode) {
        ProgressionReasonCode.SUCCESS_CONFIRMATION_REQUIRED -> {
            val achieved = arguments.validWholeNumber("successfulSessions")
            val required = arguments.validWholeNumber("requiredSuccesses")
            if (achieved != null && required != null && achieved in 1 until required && required in 2..6) {
                stringResource(ProgressionR.string.review_success_confirmation, achieved, required)
            } else unavailableReason()
        }
        ProgressionReasonCode.MIXED_LOADS -> stringResource(ProgressionR.string.review_mixed_loads)
        ProgressionReasonCode.REP_TARGET_ADVANCED ->
            stringResource(R.string.progression_review_reason_rep_advanced)

        ProgressionReasonCode.LOAD_ADVANCED -> loadAdvancedText(item, displayUnitSystem)
        ProgressionReasonCode.TOTAL_REPS_COMPLETED -> totalRepsCompletedText(item, displayUnitSystem)
        ProgressionReasonCode.RPE_WITHIN_TARGET -> rpeWithinTargetText(item, displayUnitSystem)
        ProgressionReasonCode.REPEAT_TARGET -> repeatTargetText(arguments)

        ProgressionReasonCode.STALL_BACKOFF -> {
            val percent = arguments.validNumber("backoffPercent")
            if (percent != null && percent in 1.0..30.0) {
                stringResource(
                    R.string.progression_review_reason_stall_backoff,
                    formatNumber(percent)
                )
            } else {
                unavailableReason()
            }
        }

        ProgressionReasonCode.MANUAL_WEIGHT_DEVIATION -> {
            val expected = arguments.validNumber("expectedWeightKg")
            val actual = arguments.validNumber("actualWeightKg")
            if (expected != null && actual != null && SetLoad.isValidWeightKg(expected) && SetLoad.isValidWeightKg(actual)) {
                stringResource(
                    if (item.countedSets.size == item.source.sets &&
                        isHistoricalPlanWeightDeviation(item.countedSets, item.source.weightKg, expected, actual))
                        ProgressionR.string.review_legacy_weight_comparison
                    else R.string.progression_review_reason_weight_deviation,
                    plainLoadText(expected, displayUnitSystem),
                    plainLoadText(actual, displayUnitSystem)
                )
            } else {
                unavailableReason()
            }
        }

        ProgressionReasonCode.TOO_FEW_WORK_SETS -> {
            val target = arguments.validWholeNumber("targetSets")
            val actual = arguments.validWholeNumber("actualWorkSets")
            if (target != null && target in 1L..Int.MAX_VALUE && actual != null && actual in 0L..Int.MAX_VALUE) {
                pluralStringResource(
                    R.plurals.progression_review_reason_too_few_sets,
                    target.toInt(),
                    target.toInt(),
                    actual.toInt()
                )
            } else {
                unavailableReason()
            }
        }

        ProgressionReasonCode.RPE_MISSING ->
            stringResource(R.string.progression_review_reason_rpe_missing)
        ProgressionReasonCode.RPE_INVALID ->
            stringResource(R.string.progression_review_reason_rpe_invalid)
        ProgressionReasonCode.CONFIG_INVALID ->
            stringResource(R.string.progression_review_reason_config_invalid)
        ProgressionReasonCode.RULE_REVISION_UNSUPPORTED ->
            stringResource(R.string.progression_review_reason_revision_unsupported)
        ProgressionReasonCode.MANUAL_SCHEME ->
            stringResource(R.string.progression_review_reason_manual)
        ProgressionReasonCode.SET_NUMBER_INVALID ->
            stringResource(R.string.progression_review_reason_set_number_invalid)
        ProgressionReasonCode.SET_VALUE_INVALID ->
            stringResource(R.string.progression_review_reason_set_value_invalid)

        ProgressionReasonCode.BACKOFF_FLOOR_REACHED -> {
            val percent = arguments.validNumber("backoffPercent")
            if (percent != null && percent in 1.0..30.0) {
                stringResource(
                    R.string.progression_review_reason_backoff_floor,
                    formatNumber(percent)
                )
            } else {
                unavailableReason()
            }
        }
    }
}

@Composable
private fun loadAdvancedText(item: ProgressionReviewItemUi, displayUnitSystem: UnitSystem): String {
    val step = item.validConfiguredStep() ?: return unavailableReason()
    return stringResource(
        R.string.progression_review_reason_load_advanced,
        formatNumber(step.originalValue),
        WeightFormatting.unitLabel(step.originalUnit)
    )
}

@Composable
private fun totalRepsCompletedText(item: ProgressionReviewItemUi, displayUnitSystem: UnitSystem): String {
    val achieved = item.reasonArguments.validWholeNumber("achievedTotalReps")
    val target = item.reasonArguments.validWholeNumber("targetTotalReps")
    val step = item.validConfiguredStep()
    return if (achieved != null && achieved >= 0L && target != null && target > 0L && step != null) {
        stringResource(
            R.string.progression_review_reason_total_completed,
            achieved.toString(),
            target.toString(),
            formatNumber(step.originalValue),
            WeightFormatting.unitLabel(step.originalUnit)
        )
    } else {
        unavailableReason()
    }
}

@Composable
private fun rpeWithinTargetText(item: ProgressionReviewItemUi, displayUnitSystem: UnitSystem): String {
    val highest = item.reasonArguments.validNumber("highestRpe")
    val target = item.reasonArguments.validNumber("targetRpe")
    val tolerance = item.reasonArguments.validNumber("tolerance")
    val step = item.validConfiguredStep()
    return if (
        highest != null && highest in 1.0..10.0 &&
        target != null && target in 1.0..10.0 &&
        tolerance != null && tolerance in 0.0..2.0 &&
        step != null
    ) {
        stringResource(
            R.string.progression_review_reason_rpe_within_target,
            formatNumber(highest),
            formatNumber(target),
            formatNumber(tolerance),
            formatNumber(step.originalValue),
            WeightFormatting.unitLabel(step.originalUnit)
        )
    } else {
        unavailableReason()
    }
}

@Composable
private fun repeatTargetText(arguments: Map<String, Double>): String {
    val highestRpe = arguments.validNumber("highestRpe")
    if (highestRpe != null && highestRpe in 1.0..10.0) {
        return stringResource(
            R.string.progression_review_reason_repeat_rpe,
            formatNumber(highestRpe)
        )
    }

    val targetReps = arguments.validWholeNumber("targetReps")
    val actualReps = arguments.validWholeNumber("actualReps")
    if (targetReps != null && targetReps in 1L..Int.MAX_VALUE && actualReps != null && actualReps in 0L..Int.MAX_VALUE) {
        return pluralStringResource(
            R.plurals.progression_review_reason_repeat_reps,
            targetReps.toInt(),
            targetReps.toInt(),
            actualReps.toInt()
        )
    }

    val achievedTotal = arguments.validWholeNumber("achievedTotalReps")
    val targetTotal = arguments.validWholeNumber("targetTotalReps")
    if (achievedTotal != null && achievedTotal >= 0L && targetTotal != null && targetTotal > 0L) {
        return stringResource(
            R.string.progression_review_reason_repeat_total,
            achievedTotal.toString(),
            targetTotal.toString()
        )
    }

    return unavailableReason()
}

private fun ProgressionReviewItemUi.validConfiguredStep() = configuredStep?.takeIf { step ->
    val argumentValue = reasonArguments.validNumber("stepOriginalValue")
    argumentValue != null &&
        step.originalValue.isFinite() &&
        step.originalValue > 0.0 &&
        abs(argumentValue - step.originalValue) <= STEP_TOLERANCE
}?.let { step ->
    // The last step out of support may be smaller than the configured one.
    val actualWeightKg = reasonArguments.validNumber("actualWeightKg") ?: return@let step
    step.copy(originalValue = SetLoad.takenStep(step.originalValue, step.kilograms, actualWeightKg))
}

private fun Map<String, Double>.validNumber(key: String): Double? =
    get(key)?.takeIf(Double::isFinite)

private fun Map<String, Double>.validWholeNumber(key: String): Long? {
    val value = validNumber(key) ?: return null
    if (value < Long.MIN_VALUE.toDouble() || value > Long.MAX_VALUE.toDouble()) return null
    val whole = value.toLong()
    return whole.takeIf { it.toDouble() == value }
}

private fun formatNumber(value: Double): String = NumberFormat.getNumberInstance().apply {
    maximumFractionDigits = 2
    minimumFractionDigits = 0
    isGroupingUsed = false
}.format(value)

@Composable
private fun unavailableReason(): String =
    stringResource(R.string.progression_review_reason_unavailable)

private const val STEP_TOLERANCE = 0.000001
