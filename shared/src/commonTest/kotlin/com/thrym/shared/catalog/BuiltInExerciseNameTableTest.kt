package com.thrym.shared.catalog

import com.thrym.shared.store.DefaultExerciseCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The resources on both platforms are checked against this table by JVM tests in the app module
 * (`BuiltInExerciseNameTableSyncTest`), which can read the repository files.
 */
class BuiltInExerciseNameTableTest {

    @Test
    fun tableListsTheDefaultCatalogInOrder() {
        assertEquals(
            DefaultExerciseCatalog.exercises().map { it.name },
            BuiltInExerciseNameTable.entries.map { it.canonicalName },
        )
    }

    @Test
    fun englishNamesAreUnique() {
        val english = BuiltInExerciseNameTable.entries.map { it.englishName }
        assertEquals(english.size, english.toSet().size)
    }

    @Test
    fun findMatchesCanonicalAndEnglishNamesIgnoringCaseAndSpacing() {
        assertEquals("Kreuzheben", BuiltInExerciseNameTable.find("  deadlift ")?.canonicalName)
        assertEquals("Kreuzheben", BuiltInExerciseNameTable.find("KREUZHEBEN")?.canonicalName)
        assertEquals(
            "Antirotations-Kabelzug (einarmig)",
            BuiltInExerciseNameTable.find("single-arm  anti-rotation cable pull")?.canonicalName,
        )
        assertEquals("Pallof Press", BuiltInExerciseNameTable.find("pallof press")?.canonicalName)
        assertNull(BuiltInExerciseNameTable.find("Landmine Press (einarmig)"))
    }

    @Test
    fun forCanonicalNameIsExact() {
        assertEquals("Ab Wheel", BuiltInExerciseNameTable.forCanonicalName("Ab-Roller")?.englishName)
        assertNull(BuiltInExerciseNameTable.forCanonicalName("ab-roller"))
        assertNull(BuiltInExerciseNameTable.forCanonicalName("Ab Wheel"))
    }
}
