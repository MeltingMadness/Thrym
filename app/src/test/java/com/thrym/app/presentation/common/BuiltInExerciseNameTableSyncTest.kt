package com.thrym.app.presentation.common

import com.thrym.core.designsystem.R
import com.thrym.shared.catalog.BuiltInExerciseNameTable
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * Keeps the shared name table (`BuiltInExerciseNameTable` in :shared, used by the catalog upgrades
 * and later by imports from other apps) in sync with the display names both platforms ship:
 * Android's `exercise_names.xml` and iOS's `Exercises.xcstrings`.
 */
class BuiltInExerciseNameTableSyncTest {

    private val root: File = generateSequence(File(".").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    private val table = BuiltInExerciseNameTable.entries

    @Test
    fun `table covers exactly the Android built-ins`() {
        assertEquals(BuiltInExerciseNames.canonicalNames, table.map { it.canonicalName }.toSet())
        assertEquals(table.size, BuiltInExerciseNames.canonicalNames.size)
    }

    @Test
    fun `English names match the Android resources`() {
        val englishById = stringsById("core/designsystem/src/main/res/values/exercise_names.xml")

        for (entry in table) {
            val resId = requireNotNull(BuiltInExerciseNames.resIdFor(entry.canonicalName)) { entry.canonicalName }
            assertEquals(entry.canonicalName, entry.englishName, englishById[resId])
        }
    }

    @Test
    fun `German and English names match the iOS exercise catalog`() {
        val catalog = Json.parseToJsonElement(File(root, "iosApp/ThrymIOS/Exercises.xcstrings").readText())
            .jsonObject.getValue("strings").jsonObject

        assertEquals(table.map { it.canonicalName }.toSet(), catalog.keys)
        for (entry in table) {
            val localizations = catalog.getValue(entry.canonicalName).jsonObject.getValue("localizations").jsonObject
            fun value(language: String) = localizations.getValue(language).jsonObject
                .getValue("stringUnit").jsonObject.getValue("value").jsonPrimitive.content
            assertEquals(entry.canonicalName, value("de"))
            assertEquals(entry.canonicalName, entry.englishName, value("en"))
        }
    }

    private fun stringsById(path: String): Map<Int, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(root, path))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index) as Element
            R.string::class.java.getField(node.getAttribute("name")).getInt(null) to node.textContent
        }
    }
}
