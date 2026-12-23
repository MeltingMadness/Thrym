package com.thrym.shared.report

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportTextTest {
    private val environment = ReportEnvironment("Thrym 1.5.0 (15)", "Android 15 (API 35)", "Google Pixel 8")
    private val time = 1_798_049_700_123L

    @Test
    fun crashReportListsEnvironmentAndCauses() {
        val text = ReportText.crash(
            environment,
            time,
            listOf(CrashCause("a.Outer", listOf("a.b(C.kt:1)", "a.c(C.kt:2)")), CrashCause("a.Inner", listOf("a.d(C.kt:3)"))),
        )

        assertEquals(
            """
            Thrym 1.5.0 (15)
            Android 15 (API 35)
            Google Pixel 8
            2026-12-23T18:15:00Z

            a.Outer
            a.b(C.kt:1)
            a.c(C.kt:2)
            Caused by: a.Inner
            a.d(C.kt:3)
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun endlessCrashStaysShort() {
        val frames = List(1_000) { "frame$it" }
        val text = ReportText.crash(environment, time, List(10) { CrashCause("a.Error$it", frames) })

        assertTrue(text.contains("frame39\n… 960"))
        assertFalse(text.contains("frame40"))
        assertTrue(text.contains("a.Error3"))
        assertFalse(text.contains("a.Error4"))
    }

    @Test
    fun nativeFrameKeepsOffsetButNoInstallLocation() {
        assertEquals(
            "0 ThrymIOS 0x105086eab ThrymIOS + 10776235",
            ReportText.nativeFrame("0   ThrymIOS          0x105086eab        /private/var/A1-B2/ThrymIOS.app/ThrymIOS + 10776235 "),
        )
        assertEquals(
            "6 ThrymIOS 0x1 init + 971 (ThrymApp.swift:11:56)",
            ReportText.nativeFrame("6   ThrymIOS   0x1   init + 971 (/src/iosApp/ThrymApp.swift:11:56)"),
        )
    }

    @Test
    fun problemReportStartsWithTheUsersWords() {
        assertEquals(
            "Timer stumm\n\nSeit heute\n\nThrym 1.5.0 (15)\nAndroid 15 (API 35)\nGoogle Pixel 8\n2026-12-23T18:15:00Z",
            ReportText.problem(environment, time, " Timer stumm ", "Seit heute\n"),
        )
        assertTrue(ReportText.problem(environment, time, "Timer stumm", " ").startsWith("Timer stumm\n\nThrym"))
    }

    @Test
    fun mailtoEscapesEverythingThatCouldEndTheField() {
        assertEquals(
            "mailto:support@m4zworks.de?subject=A%3A%20%C3%A9&body=x%26cc%3Dy%3F%23%25%2B%0D%0A%E7%BB%84",
            ReportText.mailtoUri("A: é", "x&cc=y?#%+\n组"),
        )
    }
}
