package com.thrym.app.presentation.dashboard

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Y axis of a volume chart: from 0 to [max] in steps of [step]. Both are whole numbers (step 1,
 * 2 or 5 times a power of ten, at least 1), so labels without decimals never repeat, even for
 * tiny volumes.
 */
internal data class VolumeChartAxis(val max: Double, val step: Double) {
    companion object {
        /** About this many steps from 0 to the top. */
        private const val TARGET_STEPS = 4

        /** The axis for [values], or null when none is above zero and the chart would be empty. */
        fun forValues(values: List<Double>): VolumeChartAxis? {
            val top = values.filter { it.isFinite() }.maxOrNull() ?: return null
            if (top <= 0.0) return null
            val step = niceStep(top / TARGET_STEPS)
            return VolumeChartAxis(max = ceil(top / step) * step, step = step)
        }

        private fun niceStep(raw: Double): Double {
            if (raw <= 1.0) return 1.0
            val magnitude = 10.0.pow(floor(log10(raw)))
            val nice = when (raw / magnitude) {
                in 0.0..1.0 -> 1.0
                in 1.0..2.0 -> 2.0
                in 2.0..5.0 -> 5.0
                else -> 10.0
            }
            return nice * magnitude
        }
    }
}
