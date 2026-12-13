package com.thrym.shared.progression

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProgressionV2Test {
    private val engine = SharedProgressionEngine()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun failureMarkerCountsAsWorkAndDoesNotItselfMeanAMissedTarget() {
        val result = evaluate(sets = sets(kinds = listOf("NORMAL", "NORMAL", "FAILURE")))
        assertEquals(ProgressionOutcomeType.PROPOSE_CHANGE, result.outcomeType)
        assertEquals(102.5, result.proposedTarget?.weightKg)
        assertEquals(listOf(1L, 2L, 3L), result.countedSetIds)
        assertEquals(1.0, result.reasonArguments["failureMarkedSets"])
    }

    @Test
    fun missedRepsInAFailureSetPreventAnIncrease() {
        val result = evaluate(sets = sets(reps = listOf(8, 8, 7), kinds = listOf("NORMAL", "NORMAL", "FAILURE")))
        assertEquals(ProgressionReasonCode.REPEAT_TARGET, result.reasonCode)
        assertEquals(ProgressionStreakEffect.INCREMENT, result.streakEffect)
        assertNull(result.proposedTarget)
    }

    @Test
    fun warmupDropAndBackoffAreExcludedAndExtraWorkCannotRescueAMiss() {
        val evidence = sets(
            reps = listOf(20, 8, 8, 7, 20, 20, 20),
            kinds = listOf("WARMUP", "NORMAL", "NORMAL", "FAILURE", "DROP_SET", "BACKOFF", "NORMAL")
        )
        val result = evaluate(sets = evidence)
        assertEquals(listOf(2L, 3L, 4L), result.countedSetIds)
        assertEquals(ProgressionReasonCode.REPEAT_TARGET, result.reasonCode)
        assertEquals(1.0, result.reasonArguments["ignoredWarmupSets"])
        assertEquals(1.0, result.reasonArguments["ignoredDropSets"])
        assertEquals(1.0, result.reasonArguments["ignoredBackoffSets"])
        assertEquals(1.0, result.reasonArguments["ignoredExtraSets"])
    }

    @Test
    fun mixedLoadsOnlyConfirmThePlannedLoadWhenEveryWorkSetMeetsIt() {
        val result = evaluate(sets = sets(weights = listOf(100.0, 105.0, 102.5)))
        assertEquals(ProgressionOutcomeType.PROPOSE_CHANGE, result.outcomeType)
        assertEquals(102.5, result.proposedTarget?.weightKg)
        assertEquals(100.0, result.reasonArguments["actualWeightKg"])
        assertEquals(105.0, result.reasonArguments["maxWeightKg"])
    }

    @Test
    fun droppingBelowThePlanInMixedWorkKeepsThePlanWithoutAFailureStreak() {
        val result = evaluate(sets = sets(weights = listOf(100.0, 97.5, 95.0)))
        assertEquals(ProgressionOutcomeType.KEEP_TARGET, result.outcomeType)
        assertEquals("MIXED_LOADS", result.reasonCode.name)
        assertEquals(ProgressionStreakEffect.IGNORE, result.streakEffect)
        assertNull(result.proposedTarget)
    }

    @Test
    fun mixedLoadsWithMissedRepsCannotManufactureAComparableFailure() {
        val result = evaluate(sets = sets(reps = listOf(8, 8, 6), weights = listOf(100.0, 105.0, 102.5)))
        assertEquals("MIXED_LOADS", result.reasonCode.name)
        assertEquals(ProgressionStreakEffect.IGNORE, result.streakEffect)
    }

    @Test
    fun linearWaitsUntilTheConfiguredNumberOfComparableSuccesses() {
        val first = evaluate(config = linear(successes = 2))
        assertEquals("SUCCESS_CONFIRMATION_REQUIRED", first.reasonCode.name)
        assertEquals(ProgressionOutcomeType.KEEP_TARGET, first.outcomeType)
        assertEquals(1.0, first.reasonArguments["successfulSessions"])
        assertEquals(2.0, first.reasonArguments["requiredSuccesses"])
        val second = evaluate(config = linear(successes = 2), history = listOf(history(successful = true)))
        assertEquals(102.5, second.proposedTarget?.weightKg)
        assertEquals(2.0, second.reasonArguments["successfulSessions"])
    }

    @Test
    fun ANonSuccessBreaksTheSuccessChainEvenIfAnOlderWorkoutSucceeded() {
        val result = evaluate(
            config = linear(successes = 2),
            history = listOf(history(successful = false), history(successful = true))
        )
        assertEquals("SUCCESS_CONFIRMATION_REQUIRED", result.reasonCode.name)
        assertEquals(1.0, result.reasonArguments["successfulSessions"])
    }

    @Test
    fun doubleProgressionUsesCompletedRepsBelowTheCeiling() {
        val result = evaluate(
            config = linear().copy(scheme = "DOUBLE", minReps = 8, maxReps = 12),
            sets = sets(reps = listOf(10, 10, 9))
        )
        assertEquals(10, result.proposedTarget?.reps)
        assertEquals(100.0, result.proposedTarget?.weightKg)
    }

    @Test
    fun incompleteAndUnknownWorkCannotAdvanceOrIncrementFailures() {
        val incomplete = evaluate(sets = sets(reps = listOf(8, 8)))
        assertEquals(ProgressionReasonCode.TOO_FEW_WORK_SETS, incomplete.reasonCode)
        val unknown = evaluate(sets = sets(kinds = listOf("NORMAL", "FUTURE_KIND", "NORMAL")))
        assertEquals(ProgressionReasonCode.SET_VALUE_INVALID, unknown.reasonCode)
        assertEquals(ProgressionStreakEffect.IGNORE, unknown.streakEffect)
    }

    @Test
    fun unsupportedThresholdIsRejectedRatherThanSilentlyIgnored() {
        val result = evaluate(config = linear(successes = 0))
        assertEquals(ProgressionReasonCode.CONFIG_INVALID, result.reasonCode)
    }

    @Test
    fun revisionOneKeepsItsHistoricalSetAndMixedWeightRules() {
        val config = linear().copy(ruleRevision = 1)
        val failure = evaluate(config, sets(kinds = listOf("NORMAL", "NORMAL", "FAILURE")))
        assertEquals(ProgressionReasonCode.TOO_FEW_WORK_SETS, failure.reasonCode)
        val mixed = evaluate(config, sets(weights = listOf(100.0, 105.0, 102.5)))
        assertEquals(ProgressionReasonCode.MANUAL_WEIGHT_DEVIATION, mixed.reasonCode)
    }

    @Test
    fun aStepTakesSupportAway() {
        val result = assisted(-20.0)
        assertEquals(ProgressionOutcomeType.PROPOSE_CHANGE, result.outcomeType)
        assertEquals(-17.5, result.proposedTarget?.weightKg)
        assertEquals(-20.0, result.reasonArguments["actualWeightKg"])
    }

    @Test
    fun theLastSupportStepEndsAtTheOwnBodyWeight() {
        // 1 kg of support minus 2.5 kg is 0 kg, not 1.5 kg of added load, and never -0.0.
        listOf(-1.0, -2.5).forEach { assertEquals<Any?>(0.0, assisted(it).proposedTarget?.weightKg) }
        // From 0 kg on the step is an added load.
        assertEquals(2.5, assisted(0.0).proposedTarget?.weightKg)
    }

    @Test
    fun poundStepsReachTheOwnBodyWeightWithoutARest() {
        val pounds = linear().copy(incrementValue = 5.0, incrementUnit = "IMPERIAL", incrementKg = 5.0 / 2.2046226218)
        assertEquals(-15.0, assisted(-20.0 / 2.2046226218, pounds).proposedTarget!!.weightKg * 2.2046226218, 1e-9)
        assertEquals<Any?>(0.0, assisted(-5.0 / 2.2046226218, pounds).proposedTarget?.weightKg)
    }

    @Test
    fun aBackoffAddsSupport() {
        val missed = listOf(8, 8, 6)
        val stalled = listOf(failure(-20.0))
        val config = linear().copy(stallThreshold = 2, backoffPercent = 10.0)

        // 10 % of 20 kg is nearest to one step of 2.5 kg; 20 % of 25 kg are two.
        val one = assisted(-20.0, config, missed, stalled)
        assertEquals(ProgressionReasonCode.STALL_BACKOFF, one.reasonCode)
        assertEquals(-22.5, one.proposedTarget?.weightKg)
        assertEquals(-30.0, assisted(-25.0, config.copy(backoffPercent = 20.0), missed, stalled).proposedTarget?.weightKg)
        // A load still stops at 0 kg.
        val bodyweight = assisted(0.0, config, missed, stalled)
        assertEquals(ProgressionReasonCode.BACKOFF_FLOOR_REACHED, bodyweight.reasonCode)
        assertNull(bodyweight.proposedTarget)
    }

    @Test
    fun mixedSupportIsConfirmedByTheEasiestSet() {
        // Every set at or above the planned -20 kg: the set with the most support counts.
        val confirmed = evaluate(target = -20.0, sets = sets(weights = listOf(-20.0, 0.0, 5.0)))
        assertEquals(-17.5, confirmed.proposedTarget?.weightKg)
        assertEquals(-20.0, confirmed.reasonArguments["minWeightKg"])
        assertEquals(5.0, confirmed.reasonArguments["maxWeightKg"])

        val easier = evaluate(target = -20.0, sets = sets(weights = listOf(-20.0, -25.0, -15.0)))
        assertEquals("MIXED_LOADS", easier.reasonCode.name)
        assertEquals(ProgressionStreakEffect.IGNORE, easier.streakEffect)
        assertNull(easier.proposedTarget)
    }

    @Test
    fun mixedSupportWithoutPlannedWeightStillAdvances() {
        val result = evaluate(target = 0.0, sets = sets(weights = listOf(-20.0, -20.0, -22.5)))
        assertEquals(-20.0, result.proposedTarget?.weightKg)

        // One set without support: 0 kg was the own body weight, and the others fell short of it.
        val partly = evaluate(target = 0.0, sets = sets(weights = listOf(0.0, 0.0, -5.0)))
        assertEquals("MIXED_LOADS", partly.reasonCode.name)
    }

    @Test
    fun brokenSupportValuesAreRejected() {
        assertEquals(ProgressionReasonCode.CONFIG_INVALID, assisted(-1_000.5).reasonCode)
        val brokenSet = evaluate(target = -20.0, sets = sets(weights = listOf(-20.0, -1_000.5, -20.0)))
        assertEquals(ProgressionReasonCode.SET_VALUE_INVALID, brokenSet.reasonCode)
    }

    /** Three sets at the planned [weightKg]. */
    private fun assisted(
        weightKg: Double,
        config: ProgressionConfigInput = linear(),
        reps: List<Int> = listOf(8, 8, 8),
        history: List<ProgressionPreviousOutcomeInput> = emptyList(),
    ) = evaluate(config, sets(reps, List(3) { weightKg }), history, target = weightKg)

    private fun failure(weightKg: Double): ProgressionPreviousOutcomeInput = json.decodeFromString(
        """{"sourceTarget":{"sets":3,"reps":8,"weightKg":$weightKg},"streakEffect":"INCREMENT","successful":false}"""
    )

    private fun linear(successes: Int = 1): ProgressionConfigInput = json.decodeFromString(
        """{"scheme":"LINEAR","incrementValue":2.5,"incrementUnit":"METRIC","incrementKg":2.5,"ruleRevision":2,"successThreshold":$successes}"""
    )

    private fun history(successful: Boolean): ProgressionPreviousOutcomeInput = json.decodeFromString(
        """{"sourceTarget":{"sets":3,"reps":8,"weightKg":100.0},"streakEffect":"RESET","successful":$successful}"""
    )

    private fun evaluate(
        config: ProgressionConfigInput = linear(),
        sets: List<ProgressionSetInput> = sets(),
        history: List<ProgressionPreviousOutcomeInput> = emptyList(),
        target: Double = 100.0,
    ) = engine.evaluate(ProgressionInput(
        sourceTarget = ProgressionPlanTargetInput(99L, 10L, 20L, 30L, 0, target = ProgressionTargetInput(3, 8, target), config = config),
        setsForTarget = sets,
        previousComparableOutcomesNewestFirst = history
    ))

    private fun sets(
        reps: List<Int> = listOf(8, 8, 8),
        weights: List<Double> = List(reps.size) { 100.0 },
        kinds: List<String> = List(reps.size) { "NORMAL" }
    ) = reps.indices.map { index ->
        ProgressionSetInput(
            id = index + 1L, sessionId = 10L, exerciseId = 30L, setNumber = index + 1,
            reps = reps[index], weightKg = weights[index], setType = kinds[index], planTargetSnapshotId = 99L
        )
    }
}
