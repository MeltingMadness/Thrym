package com.thrym.app.presentation.common

import com.thrym.app.domain.model.UnitSystem
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PlateGroupsTest {

    @Test
    fun `in pounds every plate size names its kg and what that is in lb`() {
        assertEquals(
            listOf(
                PlateGroup(count = 2, stamped = "20 kg", converted = "44.1 lb"),
                PlateGroup(count = 1, stamped = "1.25 kg", converted = "2.8 lb")
            ),
            plateGroups(listOf(20.0, 20.0, 1.25), UnitSystem.IMPERIAL, Locale.US)
        )
    }

    @Test
    fun `in kg the numbers on the plates are enough`() {
        assertEquals(emptyList<PlateGroup>(), plateGroups(listOf(20.0, 1.25), UnitSystem.METRIC, Locale.US))
    }
}
