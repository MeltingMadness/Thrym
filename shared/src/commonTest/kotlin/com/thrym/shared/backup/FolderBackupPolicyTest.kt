package com.thrym.shared.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderBackupPolicyTest {
    private val tag = "k3x9ab"
    private val day = 24 * 60 * 60 * 1000L
    private val start = 1_798_000_000_000L

    @Test
    fun nameAndTimestampBelongTogether() {
        val name = FolderBackupPolicy.fileName(tag, start)
        assertEquals("thrym-auto-k3x9ab-20261223T042640Z.json", name)
        assertEquals(start, FolderBackupPolicy.timestampOf(name, tag))
    }

    @Test
    fun foreignFilesHaveNoTimestamp() {
        val foreign = listOf(
            "thrym-backup-2026-12-22.json",
            FolderBackupPolicy.fileName("zzzzzz", start),
            "thrym-auto-k3x9ab-20261322T181500Z.json",
            "thrym-auto-k3x9ab-20261222T181500Z.json.tmp",
            "thrym-auto-k3x9ab-20261222T181500Z (1).json",
        )
        foreign.forEach { assertNull(FolderBackupPolicy.timestampOf(it, tag), it) }
        assertEquals(emptyList(), FolderBackupPolicy.expired(foreign, tag, FolderBackupPolicy.fileName(tag, start)))
    }

    @Test
    fun keepsTheNewestTenAndOnePerMonth() {
        // One backup per day for 500 days.
        val names = (0 until 500).map { FolderBackupPolicy.fileName(tag, start + it * day) }
        val kept = names - FolderBackupPolicy.expired(names, tag, names.last()).toSet()
        assertTrue(kept.containsAll(names.takeLast(10)))
        assertEquals(12, kept.map { it.substring(18, 24) }.distinct().size)
        // The newest of the current month is one of the ten.
        assertTrue(kept.size in 20..22, "${kept.size}")
    }

    @Test
    fun theFileJustWrittenStaysWhenTheClockWasSetBack() {
        val names = (0 until 30).map { FolderBackupPolicy.fileName(tag, start + it * 1000L) }
        val written = FolderBackupPolicy.fileName(tag, start - 1000L)
        assertTrue(written !in FolderBackupPolicy.expired(names + written, tag, written))
    }

    @Test
    fun hintAppearsFromTheThirdWorkoutUntilAnsweredOrAFolderIsChosen() {
        assertFalse(FolderBackupPolicy.isHintDue(2, folderChosen = false, hintDismissed = false))
        assertTrue(FolderBackupPolicy.isHintDue(3, folderChosen = false, hintDismissed = false))
        assertTrue(FolderBackupPolicy.isHintDue(200, folderChosen = false, hintDismissed = false))
        assertFalse(FolderBackupPolicy.isHintDue(3, folderChosen = true, hintDismissed = false))
        assertFalse(FolderBackupPolicy.isHintDue(3, folderChosen = false, hintDismissed = true))
    }

    @Test
    fun catchUpIsDueUntilTheNewestWorkoutIsInTheFolder() {
        assertFalse(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = null, newestWorkoutEndMillis = null, nowMillis = 9L))
        assertTrue(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = null, newestWorkoutEndMillis = 5L, nowMillis = 9L))
        assertTrue(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = 4L, newestWorkoutEndMillis = 5L, nowMillis = 9L))
        assertFalse(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = 6L, newestWorkoutEndMillis = 5L, nowMillis = 9L))
    }

    @Test
    fun aWorkoutThatEndsInTheFutureIsNotSavedAgainAtEveryStart() {
        assertTrue(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = null, newestWorkoutEndMillis = 50L, nowMillis = 9L))
        assertFalse(FolderBackupPolicy.isCatchUpDue(lastSuccessMillis = 8L, newestWorkoutEndMillis = 50L, nowMillis = 9L))
    }
}
