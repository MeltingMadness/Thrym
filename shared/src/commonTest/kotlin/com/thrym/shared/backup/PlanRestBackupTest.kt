package com.thrym.shared.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Per-exercise rest time is an additive schema-16 field of plans and their snapshots. */
class PlanRestBackupTest {

    /** The same settings the iOS store and the Android export use. */
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    @Test
    fun planRestBelongsToSchemaSixteen() {
        assertEquals(16, PLAN_REST_BACKUP_SCHEMA_VERSION)
        assertTrue(CURRENT_BACKUP_SCHEMA_VERSION >= PLAN_REST_BACKUP_SCHEMA_VERSION)
    }

    @Test
    fun restTimeRoundTripsAndValidatesInSchemaSixteen() {
        val source = payload(planRest = 150, targetRest = 90)

        val decoded = json.decodeFromString<BackupPayloadV1>(json.encodeToString(source))

        assertEquals(150, decoded.planExercises.single().restSeconds)
        assertEquals(90, decoded.workoutPlanTargets.single().restSeconds)
        val result = BackupPayloadValidator.validate(decoded, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(result.isValid, result.errors.joinToString())
    }

    @Test
    fun missingRestTimeIsOmittedSoOldExportsKeepTheirShape() {
        val encoded = json.encodeToString(payload(planRest = null, targetRest = null))

        assertFalse("restSeconds" in encoded, encoded)
        val decoded = json.decodeFromString<BackupPayloadV1>(encoded)
        assertNull(decoded.planExercises.single().restSeconds)
        assertNull(decoded.workoutPlanTargets.single().restSeconds)
    }

    @Test
    fun olderSchemaMustNotCarryRestTime() {
        listOf(payload(planRest = 60, targetRest = null), payload(planRest = null, targetRest = 60)).forEach { payload ->
            val legacy = payload.copy(schemaVersion = 15)
            val result = BackupPayloadValidator.validate(legacy, CURRENT_BACKUP_SCHEMA_VERSION)
            assertFalse(result.isValid)
            assertTrue(result.errors.any { "rest" in it }, result.errors.joinToString())
        }
        val legacyWithout = payload(planRest = null, targetRest = null).copy(schemaVersion = 15)
        assertTrue(BackupPayloadValidator.validate(legacyWithout, CURRENT_BACKUP_SCHEMA_VERSION).isValid)
    }

    @Test
    fun restTimeOutsideTheEditorRangeIsRejected() {
        listOf(0, -15, 10, 20, 605, 615, 3600).forEach { seconds ->
            assertFalse(
                BackupPayloadValidator.validate(payload(planRest = seconds, targetRest = null), CURRENT_BACKUP_SCHEMA_VERSION).isValid,
                "plan rest $seconds must be rejected",
            )
            assertFalse(
                BackupPayloadValidator.validate(payload(planRest = null, targetRest = seconds), CURRENT_BACKUP_SCHEMA_VERSION).isValid,
                "snapshot rest $seconds must be rejected",
            )
        }
        listOf(15, 600).forEach { seconds ->
            assertTrue(BackupPayloadValidator.validate(payload(planRest = seconds, targetRest = seconds), CURRENT_BACKUP_SCHEMA_VERSION).isValid)
        }
    }

    private fun payload(planRest: Int?, targetRest: Int?) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "1.0",
        exportedAtEpochMillis = 1000L,
        exercises = listOf(
            BackupExercise(
                id = 1L,
                name = "Bankdruecken",
                primaryMuscleGroup = "BRUST",
                secondaryMuscleGroups = "",
                category = "LANGHANTEL",
                isCustom = false,
            ),
        ),
        workoutSessions = listOf(
            BackupWorkoutSession(
                id = 10L,
                startTime = 1000L,
                endTime = 2000L,
                durationSeconds = 1L,
                name = "Push",
                notes = "",
                planId = 5L,
            ),
        ),
        workoutSets = emptyList(),
        trainingPlans = listOf(BackupTrainingPlan(id = 5L, name = "Push", createdAt = 1000L)),
        planExercises = listOf(
            BackupPlanExercise(
                id = 15L,
                planId = 5L,
                exerciseId = 1L,
                orderIndex = 0,
                targetSets = 3,
                targetReps = 8,
                targetWeightKg = 80.0,
                restSeconds = planRest,
            ),
        ),
        personalRecords = emptyList(),
        workoutPlanTargets = listOf(
            BackupWorkoutPlanTarget(
                id = 30L,
                sessionId = 10L,
                planId = 5L,
                exerciseId = 1L,
                orderIndex = 0,
                target = BackupProgressionTarget(sets = 3, reps = 8, weightKg = 80.0),
                progression = BackupProgressionConfig(),
                restSeconds = targetRest,
            ),
        ),
    )
}
