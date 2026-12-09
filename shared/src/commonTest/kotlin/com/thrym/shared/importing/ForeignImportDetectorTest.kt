package com.thrym.shared.importing

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ForeignImportDetectorTest {

    private fun detect(text: String) = ForeignImportDetector.detect(text.encodeToByteArray())

    private fun formatOf(text: String): ForeignImportFormat =
        assertIs<ForeignImportDetection.Detected>(detect(text)).format

    private fun rejectionOf(text: String): ForeignImportFailure =
        assertIs<ForeignImportDetection.Rejected>(detect(text)).failure

    @Test
    fun recognisesEachSupportedFormat() {
        assertEquals(ForeignImportFormat.LIFTIN_CSV, formatOf(ForeignImportFixtures.LIFTIN_CSV))
        assertEquals(ForeignImportFormat.ALPHA_PROGRESSION_CSV, formatOf(ForeignImportFixtures.ALPHA_PROGRESSION_EN_CSV))
        assertEquals(ForeignImportFormat.ALPHA_PROGRESSION_CSV, formatOf(ForeignImportFixtures.ALPHA_PROGRESSION_DE_CSV))
        assertEquals(ForeignImportFormat.BOOSTCAMP_JSON, formatOf(ForeignImportFixtures.BOOSTCAMP_JSON))
    }

    @Test
    fun recognisesLiftinBehindABomAndWithWindowsLineEnds() {
        val text = "﻿" + ForeignImportFixtures.LIFTIN_CSV.replace("\n", "\r\n")

        val result = assertIs<ForeignImportResult.Success>(ForeignImport.parse(text.encodeToByteArray()))

        assertEquals(ForeignImportFormat.LIFTIN_CSV, result.import.format)
        assertEquals(3, result.import.workouts.size)
        assertEquals(LiftinCsvParser.parse(ForeignImportFixtures.LIFTIN_CSV), result.import)
    }

    @Test
    fun refusesThrymBackupsWithTheirOwnReason() {
        val backup = """{"formatVersion": 1, "schemaVersion": 15, "workoutSessions": [], "exercises": []}"""

        assertEquals(ForeignImportFailureReason.THRYM_BACKUP, rejectionOf(backup).reason)
    }

    @Test
    fun refusesUnknownFilesAndNamesTheSupportedApps() {
        val strong = """
            Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps
            2024-01-05 18:00:00,Push,1h,Floor Press,1,60,8
        """.trimIndent()

        val failure = rejectionOf(strong)

        assertEquals(ForeignImportFailureReason.UNSUPPORTED_FORMAT, failure.reason)
        assertEquals(listOf("Liftin", "Alpha Progression", "Boostcamp"), failure.supportedApps)
        assertEquals(ForeignImportFailureReason.UNSUPPORTED_FORMAT, rejectionOf("""{"workouts": []}""").reason)
        assertEquals(ForeignImportFailureReason.UNSUPPORTED_FORMAT, rejectionOf("{not json").reason)
        assertEquals(ForeignImportFailureReason.UNSUPPORTED_FORMAT, rejectionOf("hello\nworld").reason)
    }

    @Test
    fun refusesEmptyAndOversizedFiles() {
        assertEquals(ForeignImportFailureReason.EMPTY_FILE, rejectionOf("").reason)
        assertEquals(ForeignImportFailureReason.EMPTY_FILE, rejectionOf(" \n\r\n").reason)
        val tooLarge = ForeignImportDetector.detect(ByteArray(ForeignImportDetector.MAX_FILE_BYTES + 1))
        assertEquals(ForeignImportFailureReason.FILE_TOO_LARGE, assertIs<ForeignImportDetection.Rejected>(tooLarge).failure.reason)
    }

    @Test
    fun aRecognisedFileWithoutReadableWorkoutsFailsWithItsWarnings() {
        val csv = """
            Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
            2024-01-08 18:30;1h;R;Curl;1;;10 kg;0;;
        """.trimIndent()

        val failure = assertIs<ForeignImportResult.Failure>(ForeignImport.parse(csv.encodeToByteArray())).failure

        assertEquals(ForeignImportFailureReason.NO_WORKOUTS, failure.reason)
        assertEquals(ForeignImportFormat.LIFTIN_CSV, failure.format)
        assertEquals(listOf(ImportWarningReason.NOT_COMPLETED), failure.warnings.map { it.reason })
    }

    @Test
    fun parseUsesTheTimeZoneOnlyForBoostcamp() {
        val result = ForeignImport.parse(ForeignImportFixtures.BOOSTCAMP_JSON.encodeToByteArray(), TimeZone.UTC)

        val success = assertIs<ForeignImportResult.Success>(result)
        assertEquals(ImportTextEncoding.UTF_8, success.encoding)
        assertEquals(2, success.import.workouts.size)
    }
}
