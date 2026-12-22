package com.thrym.app.crash

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.MailTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.thrym.app.presentation.common.reportMailIntent
import com.thrym.core.designsystem.R
import com.thrym.shared.report.ReportEnvironment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CrashReportPromptTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val file by lazy { File(ui.activity.cacheDir, "crash-report-test.txt") }
    private val crashReports by lazy { CrashReports(file, ReportEnvironment("Thrym", "Android", "Test")) }

    @After fun clean() {
        file.delete()
    }

    @Test fun reportIsShownInFullAndOnlyOnce() {
        crash()
        val restoration = StateRestorationTester(ui)
        restoration.setContent { CrashReportPrompt(crashReports) { false } }
        ui.onNodeWithText(text(R.string.report_crash_title)).assertExists()
        assertNull("shown, so it is gone from the device", crashReports.take())

        ui.onNodeWithText(text(R.string.report_view)).performClick()
        restoration.emulateSavedInstanceStateRestore()

        ui.onNodeWithTag("report_text").assertTextContains("java.lang.IllegalStateException", substring = true)
        ui.onNodeWithText(text(R.string.report_send)).assertExists()
        ui.onNodeWithText(text(R.string.report_discard)).performClick()
        ui.onNodeWithTag("report_text").assertDoesNotExist()
    }

    @Test fun runningWorkoutIsNotInterruptedAndTheReportWaits() {
        crash()
        ui.setContent { CrashReportPrompt(crashReports) { true } }
        ui.waitForIdle()

        ui.onNodeWithText(text(R.string.report_crash_title)).assertDoesNotExist()
        assertNotNull(crashReports.take())
    }

    @Test fun mailCarriesRecipientSubjectAndTheWholeText() {
        val report = "Thrym 1.5.0 (15)\n\na.b\$c(D.kt:1) & 100 % + ä?"
        val intent = reportMailIntent("Thrym: Absturzbericht", report)

        val mail = MailTo.parse(intent.dataString.orEmpty())
        assertEquals("support@m4zworks.de", mail.to)
        assertEquals("Thrym: Absturzbericht", mail.subject)
        assertEquals(report, mail.body.orEmpty().replace("\r\n", "\n"))
        assertEquals("Thrym: Absturzbericht", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(report, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertFalse("the address already names the recipient", intent.hasExtra(Intent.EXTRA_EMAIL))
    }

    private fun crash() = crashReports.handlerBefore(null)
        .uncaughtException(Thread.currentThread(), IllegalStateException("Kniebeuge 120 kg"))

    private fun text(id: Int) = ui.activity.getString(id)
}
