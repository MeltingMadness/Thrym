package com.thrym.app.presentation.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeChartAxisTest {
    @Test fun `no volume gives no axis`() {
        assertNull(VolumeChartAxis.forValues(emptyList()))
        assertNull(VolumeChartAxis.forValues(List(8) { 0.0 }))
        assertNull(VolumeChartAxis.forValues(listOf(0.0, Double.NaN, -0.0)))
    }

    @Test fun `small volumes get whole steps of at least one`() {
        assertEquals(VolumeChartAxis(max = 1.0, step = 1.0), VolumeChartAxis.forValues(listOf(0.0, 0.4)))
        assertEquals(VolumeChartAxis(max = 3.0, step = 1.0), VolumeChartAxis.forValues(listOf(0.0, 2.5, 3.0)))
        assertEquals(VolumeChartAxis(max = 8.0, step = 2.0), VolumeChartAxis.forValues(listOf(7.0)))
    }

    @Test fun `large volumes get round steps`() {
        assertEquals(VolumeChartAxis(max = 15_000.0, step = 5_000.0), VolumeChartAxis.forValues(listOf(0.0, 12_000.0, 8_500.0)))
        assertEquals(VolumeChartAxis(max = 4_000.0, step = 1_000.0), VolumeChartAxis.forValues(listOf(4_000.0)))
        assertEquals(VolumeChartAxis(max = 30_000.0, step = 10_000.0), VolumeChartAxis.forValues(listOf(26_431.5)))
    }

    @Test fun `labels without decimals never repeat`() {
        val tops = listOf(0.1, 0.9, 1.0, 1.5, 3.3, 4.2, 9.99, 17.0, 99.0, 101.0, 2_345.6, 87_654.0, 1_234_567.0)
        tops.forEach { top ->
            val axis = VolumeChartAxis.forValues(listOf(0.0, top))!!
            assertTrue("step of $top", axis.step >= 1.0 && axis.step % 1.0 == 0.0)
            assertTrue("top of $top", axis.max >= top && axis.max % axis.step == 0.0)
            val labels = generateSequence(0.0) { it + axis.step }.takeWhile { it <= axis.max }
                .map { "%.0f".format(it) }.toList()
            assertEquals("labels of $top", labels.size, labels.toSet().size)
            assertTrue("steps of $top: $labels", labels.size in 2..7)
        }
    }
}
