package com.thrym.shared.plans

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AlternativeExerciseIdsTest {
    @Test fun encodesInOrderWithoutSpaces() {
        assertEquals("[1002,1003]", AlternativeExerciseIds.encode(listOf(1002L, 1003L)))
        assertEquals("[3,2]", AlternativeExerciseIds.encode(listOf(3L, 2L)))
    }

    @Test fun emptyListIsTheColumnDefault() {
        assertEquals("[]", AlternativeExerciseIds.encode(emptyList()))
        assertEquals(emptyList(), AlternativeExerciseIds.decode("[]"))
        assertEquals(emptyList(), AlternativeExerciseIds.decode(""))
    }

    @Test fun decodeRoundTripsEncode() {
        val ids = listOf(7L, 1L, 7L)
        assertEquals(ids, AlternativeExerciseIds.decode(AlternativeExerciseIds.encode(ids)))
    }

    @Test fun rejectsMalformedText() {
        assertFailsWith<IllegalArgumentException> { AlternativeExerciseIds.decode("[1,") }
    }
}
