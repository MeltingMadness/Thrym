package com.thrym.app.data.licenses

import com.thrym.shared.licenses.OpenSourceLicense
import com.thrym.shared.licenses.OpenSourceLicenses
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The license texts on the "Open-source licenses" screen are copies of the files in the
 * repository. This keeps them identical.
 */
class OpenSourceLicensesTextTest {

    private val repoRoot: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun apacheTextMatchesLicenseFile() {
        assertEquals(File(repoRoot, "LICENSE").readText(), OpenSourceLicense.APACHE_2_0.text)
    }

    @Test
    fun oflTextMatchesGeistLicenseFile() {
        assertEquals(File(repoRoot, "docs/licenses/Geist-OFL.txt").readText(), OpenSourceLicense.OFL_1_1.text)
    }

    @Test
    fun everyPlatformListsItsComponentsAndLicenses() {
        val android = OpenSourceLicenses.forAndroid()
        val ios = OpenSourceLicenses.forIos()
        assertTrue(android.any { it.name.startsWith("AndroidX") })
        assertTrue(ios.none { it.name.startsWith("AndroidX") })
        assertTrue(ios.any { it.license == OpenSourceLicense.OFL_1_1 })
        assertEquals(
            listOf(OpenSourceLicense.APACHE_2_0, OpenSourceLicense.OFL_1_1),
            OpenSourceLicenses.licensesOf(android)
        )
    }
}
