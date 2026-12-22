package com.thrym.app.crash

import com.thrym.shared.report.ReportEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashReportsTest {
    @get:Rule val folder = TemporaryFolder()

    private val environment = ReportEnvironment("Thrym 1.5.0 (15)", "Android 15 (API 35)", "Google Pixel 8")
    private val file by lazy { File(folder.root, "crash-report.txt") }
    private val reports by lazy { CrashReports(file, environment) }
    private val passedOn = mutableListOf<Throwable>()
    private val handler by lazy { reports.handlerBefore { _, error -> passedOn += error } }

    @Test
    fun `Bericht nennt Umgebung, Klassen und Codestellen, aber keine Meldung`() {
        val error = IllegalStateException(
            "Notiz: Knie zwickt",
            IllegalArgumentException("Kniebeuge 142,5 kg")
        )

        handler.uncaughtException(Thread.currentThread(), error)

        assertEquals("the crash stays a crash", listOf<Throwable>(error), passedOn)
        val text = reports.take().orEmpty()
        assertTrue(text, text.startsWith("Thrym 1.5.0 (15)\nAndroid 15 (API 35)\nGoogle Pixel 8\n"))
        assertTrue(text, text.contains("\n\njava.lang.IllegalStateException\ncom.thrym.app.crash.CrashReportsTest."))
        assertTrue(text, text.contains("\nCaused by: java.lang.IllegalArgumentException\n"))
        assertFalse(text, text.contains("Knie"))
        assertFalse(text, text.contains("142,5"))
    }

    @Test
    fun `nur der neueste Absturz, und nur einmal`() {
        handler.uncaughtException(Thread.currentThread(), IllegalStateException())
        handler.uncaughtException(Thread.currentThread(), ArithmeticException())

        val text = reports.take().orEmpty()
        assertTrue(text, text.contains("ArithmeticException"))
        assertFalse(text, text.contains("IllegalStateException"))
        assertNull(reports.take())
    }

    @Test
    fun `ohne schreibbare Datei wird der Absturz trotzdem weitergegeben`() {
        val error = IllegalStateException()
        val unwritable = CrashReports(File(folder.root, "missing/crash-report.txt"), environment)

        unwritable.handlerBefore { _, passed -> passedOn += passed }
            .uncaughtException(Thread.currentThread(), error)

        assertEquals(listOf<Throwable>(error), passedOn)
        assertNull(unwritable.take())
    }

    @Test(timeout = 10_000)
    fun `im Kreis verkettete Ursachen enden`() {
        val outer = IllegalStateException()
        val inner = IllegalArgumentException(outer)
        outer.initCause(inner)

        handler.uncaughtException(Thread.currentThread(), outer)

        assertEquals(listOf<Throwable>(outer), passedOn)
        assertEquals(3, reports.take().orEmpty().split("Caused by: ").size - 1)
    }
}
