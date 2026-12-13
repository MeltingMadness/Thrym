package com.thrym.app.presentation.common

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetaPlanExpansionTest {

    @Test
    fun `only a single meta plan starts expanded`() {
        val expansion = MetaPlanExpansion()

        assertTrue(expansion.isExpanded(1L, metaPlanCount = 1))
        assertFalse(expansion.isExpanded(1L, metaPlanCount = 2))
    }

    @Test
    fun `the choice of the user wins over the default and survives saving`() {
        val expansion = MetaPlanExpansion()
        expansion.toggle(1L, metaPlanCount = 1)
        expansion.toggle(2L, metaPlanCount = 2)

        val saved = with(MetaPlanExpansion.Saver) { SaverScope { true }.save(expansion) }!!
        val restored = MetaPlanExpansion.Saver.restore(saved)!!

        assertFalse(restored.isExpanded(1L, metaPlanCount = 1))
        assertTrue(restored.isExpanded(2L, metaPlanCount = 2))
        assertFalse(restored.isExpanded(3L, metaPlanCount = 2))
    }

    @Test
    fun `an expanded meta plan stays open when it is not the only one`() {
        val expansion = MetaPlanExpansion()

        expansion.expand(1L)
        expansion.expand(1L)

        assertTrue(expansion.isExpanded(1L, metaPlanCount = 2))
        assertFalse(expansion.isExpanded(2L, metaPlanCount = 2))
    }
}
