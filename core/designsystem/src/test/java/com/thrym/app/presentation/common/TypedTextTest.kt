package com.thrym.app.presentation.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedTextTest {
    private val reported = mutableListOf<String>()
    private val field = TypedText("") { reported += it }

    @Test
    fun `ein spaeter zurueckkommender Stand nimmt keine Buchstaben weg`() {
        field.type("T")
        field.type("Tu")
        field.onStored("T")
        assertEquals("Tu", field.text)
        field.type("Tur")
        field.type("Turm")
        // The states in between are skipped.
        field.onStored("Turm")
        assertEquals("Turm", field.text)
        assertEquals(listOf("T", "Tu", "Tur", "Turm"), reported)
    }

    @Test
    fun `eine Aenderung von aussen ersetzt den Text`() {
        field.onStored("Push")
        assertEquals("Push", field.text)
        field.type("Push A")
        field.onStored("Push A")
        field.onStored("")
        assertEquals("", field.text)
    }

    @Test
    fun `ein geloeschter und neu getippter Buchstabe gilt als angekommen`() {
        field.type("A")
        field.type("AB")
        field.type("A")
        field.onStored("A")
        // Nothing is on its way any more, so this comes from somewhere else.
        field.onStored("AB")
        assertEquals("AB", field.text)
    }

    @Test
    fun `was nicht angenommen wird verschwindet wieder`() {
        field.onStored("Push")
        field.type("Push A")
        field.showStored()
        assertEquals("Push", field.text)
    }
}
