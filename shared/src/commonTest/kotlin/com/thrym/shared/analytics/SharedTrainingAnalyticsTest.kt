package com.thrym.shared.analytics

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupMetaPlanItem
import com.thrym.shared.backup.BackupMetaPlanSkip
import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPersonalRecord
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.DROP_SET_TYPE
import com.thrym.shared.backup.FAILURE_SET_TYPE
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.backup.WARMUP_SET_TYPE
import com.thrym.shared.model.MuscleGroupOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SharedTrainingAnalyticsTest {

    @Test
    fun `calendar boundaries use requested timezone`() {
        val sessionStart = epoch("2026-09-01T00:30:00Z")
        val payload = payload(
            exercises = listOf(exercise()),
            sessions = listOf(session(id = 1L, start = sessionStart)),
            sets = listOf(
                set(
                    id = 1L,
                    sessionId = 1L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = sessionStart,
                ),
            ),
        )

        val utc = summarize(payload, "UTC")
        val losAngeles = summarize(payload, "America/Los_Angeles")

        // September 1 is in the previous Monday-based week when `now` is
        // September 9. The month boundary is the behavior under test here.
        assertEquals(0, utc.workoutsThisWeek)
        assertEquals(1, utc.workoutsThisMonth)
        assertEquals("2026-09-01", utc.lastSessionDate)
        assertEquals(0, losAngeles.workoutsThisWeek)
        assertEquals(0, losAngeles.workoutsThisMonth)
        assertEquals("2026-08-31", losAngeles.lastSessionDate)

        // At the UTC Monday boundary the same instant belongs to Sunday in
        // Los Angeles. The current-week count must follow that local date.
        val weekBoundaryPayload = payload(
            exercises = listOf(exercise()),
            sessions = listOf(
                session(id = 2L, start = epoch("2026-09-06T23:30:00Z")),
            ),
            sets = listOf(
                set(
                    id = 2L,
                    sessionId = 2L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = epoch("2026-09-06T23:31:00Z"),
                ),
            ),
        )
        val utcWeekBoundary = summarize(
            weekBoundaryPayload,
            "UTC",
            nowEpochMillis = epoch("2026-09-07T00:30:00Z"),
        )
        val losAngelesWeekBoundary = summarize(
            weekBoundaryPayload,
            "America/Los_Angeles",
            nowEpochMillis = epoch("2026-09-07T00:30:00Z"),
        )
        assertEquals(0, utcWeekBoundary.workoutsThisWeek)
        assertEquals(1, losAngelesWeekBoundary.workoutsThisWeek)
    }

    @Test
    fun `weighted muscle volume counts work set types and excludes warmup and active sessions`() {
        val now = epoch("2026-09-09T12:00:00Z")
        val payload = payload(
            exercises = listOf(exercise(primary = "BRUST", secondary = "TRIZEPS,SCHULTERN")),
            sessions = listOf(
                session(id = 1L, start = epoch("2026-09-08T10:00:00Z")),
                session(id = 2L, start = epoch("2026-09-08T11:00:00Z"), end = null),
            ),
            sets = listOf(
                set(1L, 1L, NORMAL_SET_TYPE, completedAt = epoch("2026-09-08T10:01:00Z")),
                set(2L, 1L, DROP_SET_TYPE, completedAt = epoch("2026-09-08T10:02:00Z")),
                set(3L, 1L, FAILURE_SET_TYPE, completedAt = epoch("2026-09-08T10:03:00Z")),
                set(4L, 1L, WARMUP_SET_TYPE, completedAt = epoch("2026-09-08T10:04:00Z")),
                set(5L, 2L, NORMAL_SET_TYPE, completedAt = epoch("2026-09-08T11:01:00Z")),
            ),
        )

        val result = SharedTrainingAnalytics.summarize(payload, now, "UTC")
        val chest = result.muscleVolumes.first { it.muscleGroup == "BRUST" }
        val triceps = result.muscleVolumes.first { it.muscleGroup == "TRIZEPS" }
        val shoulders = result.muscleVolumes.first { it.muscleGroup == "SCHULTERN" }

        assertEquals(3.0, chest.weeklySets)
        assertEquals(1.5, triceps.weeklySets)
        assertEquals(1.5, shoulders.weeklySets)
        assertEquals(1, result.weeklyVolume.last().workoutCount)
        assertEquals(3 * 100.0 * 8.0, result.weeklyVolume.last().volumeKg)

        val history = result.exerciseStatistics.single()
        val session = history.sessions.single()
        assertEquals(100.0, session.maxWeightKg)
        assertEquals(8, session.maxReps)
        assertEquals(100.0 * (1.0 + 8.0 / 30.0), session.maxE1rmKg)
        assertEquals(3 * 100.0 * 8.0, session.volumeKg)
    }

    @Test
    fun `assisted sets keep their support but give no tonnage and no e1rm`() {
        val first = epoch("2026-09-01T10:00:00Z")
        val second = epoch("2026-09-08T10:00:00Z")
        val payload = payload(
            exercises = listOf(exercise(primary = "RUECKEN").copy(category = "ASSISTIERT")),
            sessions = listOf(session(id = 1L, start = first), session(id = 2L, start = second)),
            sets = listOf(
                set(1L, 1L, NORMAL_SET_TYPE, completedAt = first, weightKg = -20.0, reps = 8),
                set(2L, 2L, NORMAL_SET_TYPE, completedAt = second, weightKg = -15.0, reps = 8),
                set(3L, 2L, NORMAL_SET_TYPE, completedAt = second + 1, weightKg = -15.0, reps = 6),
                set(4L, 2L, NORMAL_SET_TYPE, completedAt = second + 2, weightKg = -1_000.5, reps = 6),
            ),
        )

        val result = summarize(payload, "UTC")

        assertTrue(result.weeklyVolume.all { it.volumeKg == 0.0 })
        assertEquals(1, result.weeklyVolume.last().workoutCount)
        val statistics = result.exerciseStatistics.single()
        assertEquals(listOf(-20.0, -15.0), statistics.sessions.map { it.maxWeightKg })
        assertTrue(statistics.sessions.all { it.volumeKg == 0.0 && it.maxE1rmKg == 0.0 })
        assertEquals(listOf(-15.0, -15.0, -20.0), statistics.recentSets.map { it.weightKg })
        assertTrue(statistics.recentSets.all { it.volumeKg == 0.0 && it.e1rmKg == 0.0 })
        assertEquals(0.0, statistics.bestE1rmKg)
        assertEquals(0.0, statistics.e1rmDeltaPercent)
        // 5 kg less support is a gain.
        assertEquals(5.0, statistics.lastWorkoutComparison?.weightDeltaKg)
    }

    @Test
    fun `exercise statistics expose progression comparison and bounded recent sets`() {
        val firstSessionStart = epoch("2026-09-01T10:00:00Z")
        val latestSessionStart = epoch("2026-09-08T10:00:00Z")
        val payload = payload(
            exercises = listOf(exercise()),
            sessions = listOf(
                session(id = 1L, start = firstSessionStart),
                session(id = 2L, start = latestSessionStart),
            ),
            sets = listOf(
                set(
                    id = 1L,
                    sessionId = 1L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = firstSessionStart,
                    weightKg = 80.0,
                    reps = 5,
                ),
                set(
                    id = 2L,
                    sessionId = 2L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = latestSessionStart,
                    weightKg = 90.0,
                    reps = 3,
                ),
                set(
                    id = 3L,
                    sessionId = 2L,
                    setType = FAILURE_SET_TYPE,
                    completedAt = latestSessionStart + 60_000L,
                    weightKg = 100.0,
                    reps = 1,
                ),
                set(
                    id = 4L,
                    sessionId = 2L,
                    setType = WARMUP_SET_TYPE,
                    completedAt = latestSessionStart + 120_000L,
                    weightKg = 200.0,
                    reps = 10,
                ),
            ) + (1..51).map { index ->
                set(
                    id = 100L + index,
                    sessionId = 1L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = firstSessionStart + index * 60_000L,
                    weightKg = 1.0,
                    reps = 1,
                )
            },
        )

        val stats = SharedTrainingAnalytics.summarize(
            payload = payload,
            nowEpochMillis = epoch("2026-09-09T12:00:00Z"),
            timeZoneId = "UTC",
        ).exerciseStatistics.single()

        assertEquals(93.3333, stats.firstE1rmKg, 0.0001)
        assertEquals(100.0, stats.latestE1rmKg, 0.0001)
        assertEquals(100.0, stats.bestE1rmKg, 0.0001)
        assertEquals(6.6667, stats.e1rmDeltaKg, 0.0001)
        assertEquals(7.1429, stats.e1rmDeltaPercent, 0.0001)

        val comparison = stats.lastWorkoutComparison
        requireNotNull(comparison)
        assertEquals(20.0, comparison.weightDeltaKg, 0.0001)
        assertEquals(-2, comparison.repsDelta)
        assertEquals(6.6667, comparison.e1rmDeltaKg, 0.0001)
        assertEquals(7.1429, comparison.e1rmDeltaPercent, 0.0001)
        assertEquals(370.0 - 451.0, comparison.volumeDeltaKg, 0.0001)

        assertEquals(50, stats.recentSets.size)
        assertEquals(3L, stats.recentSets.first().id)
        assertEquals(100L + 4L, stats.recentSets.last().id)
        assertEquals(FAILURE_SET_TYPE, stats.recentSets.first().setType)
        assertTrue(stats.recentSets.all { it.setType != WARMUP_SET_TYPE })
        assertTrue(stats.recentSets.zipWithNext().all { (left, right) ->
            left.completedAtEpochMillis >= right.completedAtEpochMillis
        })
    }

    @Test
    fun `exercise statistics leave out sets that do not count but weekly volume keeps them`() {
        val first = epoch("2026-09-01T10:00:00Z")
        val second = epoch("2026-09-03T10:00:00Z")
        val third = epoch("2026-09-08T10:00:00Z")
        val result = summarize(
            payload(
                exercises = listOf(exercise()),
                sessions = listOf(
                    session(id = 1L, start = first),
                    session(id = 2L, start = second),
                    session(id = 3L, start = third),
                ),
                sets = listOf(
                    set(1L, 1L, NORMAL_SET_TYPE, completedAt = first, weightKg = 80.0, reps = 5),
                    set(2L, 2L, NORMAL_SET_TYPE, completedAt = second, weightKg = 90.0, reps = 3),
                    set(
                        3L,
                        3L,
                        NORMAL_SET_TYPE,
                        completedAt = third,
                        weightKg = 200.0,
                        reps = 5,
                        excludedFromExerciseHistory = true,
                    ),
                ),
            ),
            timeZoneId = "UTC",
        )

        val stats = result.exerciseStatistics.single()
        assertEquals(listOf(1L, 2L), stats.sessions.map { it.sessionId })
        assertEquals(99.0, stats.bestE1rmKg, 0.0001)
        assertTrue(stats.recentSets.none { it.sessionId == 3L })
        // The workout as a whole still moved the weight.
        assertEquals(1670.0, result.weeklyVolume.sumOf { it.volumeKg }, 0.0001)
    }

    @Test
    fun `deload e1rm trend skips sets that do not count but rpe and failures keep them`() {
        val starts = listOf("2026-08-25", "2026-09-01", "2026-09-08").map { epoch("${it}T10:00:00Z") }
        val readiness = summarize(
            payload(
                exercises = listOf(exercise()),
                sessions = starts.mapIndexed { index, start -> session(id = index + 1L, start = start) },
                sets = listOf(
                    set(1L, 1L, NORMAL_SET_TYPE, completedAt = starts[0], weightKg = 100.0, reps = 5),
                    set(2L, 2L, NORMAL_SET_TYPE, completedAt = starts[1], weightKg = 100.0, reps = 5),
                    set(
                        3L,
                        3L,
                        NORMAL_SET_TYPE,
                        completedAt = starts[2],
                        weightKg = 60.0,
                        reps = 5,
                        excludedFromExerciseHistory = true,
                    ),
                    set(
                        4L,
                        3L,
                        FAILURE_SET_TYPE,
                        completedAt = starts[2] + 60_000L,
                        weightKg = 60.0,
                        reps = 5,
                        excludedFromExerciseHistory = true,
                    ),
                ),
            ),
            timeZoneId = "UTC",
        ).readiness

        assertEquals(3, readiness.sessionCount)
        assertEquals(0.0, readiness.strongestExerciseChangePercent)
        assertFalse(TrainingReadinessSignal.E1RM_DROP in readiness.signals)
        // One failure out of four work sets: the workout as a whole keeps them.
        assertEquals(0.25, readiness.failureRate, 1e-9)
    }

    @Test
    fun `historical muscle volume follows local week boundary`() {
        val now = epoch("2026-09-07T00:30:00Z")
        val payload = payload(
            exercises = listOf(exercise()),
            sessions = listOf(session(id = 1L, start = epoch("2026-09-06T23:30:00Z"))),
            sets = listOf(
                set(
                    id = 1L,
                    sessionId = 1L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = epoch("2026-09-06T23:31:00Z"),
                ),
            ),
        )

        val utc = SharedTrainingAnalytics.forWeek(
            payload = payload,
            weekStart = "2026-09-07",
            nowEpochMillis = now,
            timeZoneId = "UTC",
        )
        val losAngeles = SharedTrainingAnalytics.forWeek(
            payload = payload,
            weekStart = "2026-09-07",
            nowEpochMillis = now,
            timeZoneId = "America/Los_Angeles",
        )

        assertEquals("2026-09-07", utc.weekStart)
        assertEquals("2026-09-07", utc.currentWeekStart)
        assertEquals(0, utc.completedWorkoutCount)
        assertEquals(0.0, utc.volumes.first { it.muscleGroup == "BRUST" }.weeklySets)

        // The same instant is Sunday in Los Angeles. There, the current week
        // starts on August 31 and includes the completed work set.
        assertEquals("2026-08-31", losAngeles.weekStart)
        assertEquals("2026-08-31", losAngeles.currentWeekStart)
        assertEquals(1, losAngeles.completedWorkoutCount)
        assertEquals(1.0, losAngeles.volumes.first { it.muscleGroup == "BRUST" }.weeklySets)
    }

    @Test
    fun `historical muscle volume clamps future requests to current week`() {
        val now = epoch("2026-09-09T12:00:00Z")
        val payload = payload(
            exercises = listOf(exercise()),
            sessions = listOf(session(id = 1L, start = epoch("2026-09-08T10:00:00Z"))),
            sets = listOf(
                set(
                    id = 1L,
                    sessionId = 1L,
                    setType = NORMAL_SET_TYPE,
                    completedAt = epoch("2026-09-08T10:01:00Z"),
                ),
            ),
        )

        val result = SharedTrainingAnalytics.forWeek(
            payload = payload,
            weekStart = "2026-09-20",
            nowEpochMillis = now,
            timeZoneId = "UTC",
        )

        assertEquals("2026-09-07", result.weekStart)
        assertEquals("2026-09-07", result.currentWeekStart)
        assertEquals(1, result.completedWorkoutCount)
        assertEquals(MuscleGroupOrder.SELECTABLE_CODES, result.volumes.map { it.muscleGroup })
        assertEquals(1.0, result.volumes.first { it.muscleGroup == "BRUST" }.weeklySets)
    }

    @Test
    fun `muscle volume lists the split leg groups with their own landmarks`() {
        val now = epoch("2026-09-09T12:00:00Z")
        val payload = payload(
            exercises = listOf(exercise(primary = "QUADRIZEPS", secondary = "GESAESS,BEINBIZEPS")),
            sessions = listOf(session(id = 1L, start = epoch("2026-09-08T10:00:00Z"))),
            sets = listOf(set(id = 1L, sessionId = 1L, setType = NORMAL_SET_TYPE, completedAt = epoch("2026-09-08T10:01:00Z"))),
        )

        val volumes = SharedTrainingAnalytics.summarize(payload, now, "UTC").muscleVolumes

        assertEquals(
            listOf(
                "BRUST", "RUECKEN", "SCHULTERN", "BIZEPS", "TRIZEPS", "UNTERARME",
                "QUADRIZEPS", "BEINBIZEPS", "GESAESS", "WADEN", "CORE",
            ),
            volumes.map { it.muscleGroup },
        )
        val quads = volumes.single { it.muscleGroup == "QUADRIZEPS" }
        assertEquals(1.0, quads.weeklySets)
        assertEquals(listOf(8.0, 15.0, 20.0), listOf(quads.mev, quads.mav, quads.mrv))
        val hamstrings = volumes.single { it.muscleGroup == "BEINBIZEPS" }
        assertEquals(0.5, hamstrings.weeklySets)
        assertEquals(listOf(4.0, 10.0, 16.0), listOf(hamstrings.mev, hamstrings.mav, hamstrings.mrv))
    }

    @Test
    fun `legacy BEINE gets a row only while old data adds volume`() {
        val now = epoch("2026-09-09T12:00:00Z")
        val legacy = payload(
            exercises = listOf(exercise(primary = "BEINE", secondary = "GESAESS")),
            sessions = listOf(session(id = 1L, start = epoch("2026-09-08T10:00:00Z"))),
            sets = listOf(set(id = 1L, sessionId = 1L, setType = NORMAL_SET_TYPE, completedAt = epoch("2026-09-08T10:01:00Z"))),
        )

        val volumes = SharedTrainingAnalytics.summarize(legacy, now, "UTC").muscleVolumes
        val previousWeek = SharedTrainingAnalytics.forWeek(legacy, "2026-08-31", now, "UTC").volumes

        val legs = volumes.single { it.muscleGroup == "BEINE" }
        assertEquals(1.0, legs.weeklySets)
        assertEquals(listOf(10.0, 16.0, 22.0), listOf(legs.mev, legs.mav, legs.mrv))
        // Next to the other leg groups.
        assertEquals("BEINE", volumes[volumes.indexOfFirst { it.muscleGroup == "QUADRIZEPS" } - 1].muscleGroup)
        assertEquals(MuscleGroupOrder.SELECTABLE_CODES, previousWeek.map { it.muscleGroup })
    }

    @Test
    fun `weekly volume keeps eight chronological empty bins`() {
        val now = epoch("2026-09-09T12:00:00Z")
        val result = SharedTrainingAnalytics.summarize(
            payload(),
            now,
            "UTC",
            weekStartsSunday = true,
        )

        assertEquals(8, result.weeklyVolume.size)
        assertEquals("2026-07-19", result.weeklyVolume.first().weekStart)
        assertEquals("2026-09-06", result.weeklyVolume.last().weekStart)
        assertEquals(List(8) { 0.0 }, result.weeklyVolume.map { it.volumeKg })
        assertEquals(List(8) { 0 }, result.weeklyVolume.map { it.workoutCount })
    }

    @Test
    fun `readiness does not invent scores with insufficient data`() {
        val start = epoch("2026-09-08T10:00:00Z")
        val result = SharedTrainingAnalytics.summarize(
            payload(
                exercises = listOf(exercise()),
                sessions = listOf(session(id = 1L, start = start)),
                sets = listOf(set(1L, 1L, NORMAL_SET_TYPE, completedAt = start)),
            ),
            nowEpochMillis = epoch("2026-09-09T12:00:00Z"),
            timeZoneId = "UTC",
        )

        assertEquals(TrainingReadinessStatus.INSUFFICIENT_DATA, result.readiness.status)
        assertNull(result.readiness.fatigueScore)
        assertNull(result.readiness.readinessScore)
        assertEquals(false, result.readiness.deloadRecommended)
    }

    @Test
    fun `meta rotation chooses oldest event and exposes next plan`() {
        val p1 = BackupTrainingPlan(10L, "Push", 0L)
        val p2 = BackupTrainingPlan(20L, "Pull", 0L)
        val sessionStart = epoch("2026-09-01T10:00:00Z")
        val result = SharedTrainingAnalytics.summarize(
            payload(
                sessions = listOf(
                    session(id = 1L, start = sessionStart, planId = 10L, metaPlanId = 50L),
                ),
                trainingPlans = listOf(p1, p2),
                metaPlans = listOf(BackupMetaTrainingPlan(50L, "Upper", 0L)),
                metaItems = listOf(
                    BackupMetaPlanItem(1L, 50L, 10L, 0),
                    BackupMetaPlanItem(2L, 50L, 20L, 1),
                ),
                metaSkips = listOf(BackupMetaPlanSkip(1L, 50L, 20L, epoch("2026-09-08T10:00:00Z"))),
            ),
            nowEpochMillis = epoch("2026-09-09T12:00:00Z"),
            timeZoneId = "UTC",
        )

        val suggestion = result.metaRotationSuggestions.single()
        assertEquals(10L, suggestion.nextTrainingPlanId)
        assertEquals(listOf(10L, 20L), suggestion.orderedTrainingPlanIds)
        assertEquals(true, suggestion.canSkip)
    }

    @Test
    fun `most recently used meta plan is suggested first and the others keep their order`() {
        val metaPlans = listOf(50L, 51L, 52L, 53L).map { BackupMetaTrainingPlan(it, "Meta $it", it) }
        // 53 is the newest but has no workout left, so it has no suggestion at all.
        val items = listOf(50L, 51L, 52L).map { BackupMetaPlanItem(it, it, 10L, 0) }
        fun order(
            sessions: List<BackupWorkoutSession> = emptyList(),
            skips: List<BackupMetaPlanSkip> = emptyList(),
        ) = summarize(
            payload(
                trainingPlans = listOf(BackupTrainingPlan(10L, "Push", 0L)),
                metaPlans = metaPlans,
                metaItems = items,
                sessions = sessions,
                metaSkips = skips,
            ),
            timeZoneId = "UTC",
        ).metaRotationSuggestions.map { it.metaPlanId }

        assertEquals(listOf(52L, 50L, 51L), order())

        val trained = session(1L, epoch("2026-09-01T10:00:00Z"), planId = 10L, metaPlanId = 50L)
        val open = session(2L, epoch("2026-09-09T10:00:00Z"), end = null, planId = 10L, metaPlanId = 52L)
        assertEquals(listOf(50L, 51L, 52L), order(sessions = listOf(trained, open)))

        val skipped = BackupMetaPlanSkip(1L, 51L, 10L, epoch("2026-09-02T10:00:00Z"))
        val future = BackupMetaPlanSkip(2L, 52L, 10L, epoch("2026-09-20T10:00:00Z"))
        assertEquals(
            listOf(51L, 50L, 52L),
            order(sessions = listOf(trained), skips = listOf(skipped, future)),
        )
    }

    /** Only the added load is stored there, so a 1RM or a volume from it means nothing. */
    @Test
    fun `recent records leave out the 1RM and volume of bodyweight exercises`() {
        val records = listOf("MAX_E1RM", "MAX_VOLUME", "MAX_WEIGHT", "MAX_REPS").flatMapIndexed { index, type ->
            listOf(1L, 2L).map { BackupPersonalRecord(id = index * 2 + it, exerciseId = it, type = type, value = 10.0, achievedAt = 1_000L - index) }
        }
        val result = summarize(
            payload(exercises = listOf(exercise().copy(category = "EIGENGEWICHT"), exercise().copy(id = 2L)), records = records),
            timeZoneId = "UTC",
        ).recentRecords

        assertEquals(listOf("MAX_WEIGHT"), result.filter { it.exerciseId == 1L }.map { it.type })
        // The ones left out make room for others: five are shown.
        assertEquals(listOf("MAX_E1RM", "MAX_VOLUME", "MAX_WEIGHT", "MAX_REPS"), result.filter { it.exerciseId == 2L }.map { it.type })
    }

    private fun summarize(
        payload: BackupPayloadV1,
        timeZoneId: String,
        nowEpochMillis: Long = epoch("2026-09-09T12:00:00Z"),
    ): TrainingAnalytics =
        SharedTrainingAnalytics.summarize(
            payload = payload,
            nowEpochMillis = nowEpochMillis,
            timeZoneId = timeZoneId,
        )

    private fun payload(
        exercises: List<BackupExercise> = emptyList(),
        sessions: List<BackupWorkoutSession> = emptyList(),
        sets: List<BackupWorkoutSet> = emptyList(),
        trainingPlans: List<BackupTrainingPlan> = emptyList(),
        metaPlans: List<BackupMetaTrainingPlan> = emptyList(),
        metaItems: List<BackupMetaPlanItem> = emptyList(),
        metaSkips: List<BackupMetaPlanSkip> = emptyList(),
        records: List<BackupPersonalRecord> = emptyList(),
    ) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = 12,
        appVersion = "test",
        exportedAtEpochMillis = 0L,
        exercises = exercises,
        workoutSessions = sessions,
        workoutSets = sets,
        trainingPlans = trainingPlans,
        planExercises = emptyList(),
        personalRecords = records,
        metaTrainingPlans = metaPlans,
        metaPlanItems = metaItems,
        metaPlanSkips = metaSkips,
    )

    private fun exercise(
        primary: String = "BRUST",
        secondary: String = "",
    ) = BackupExercise(
        id = 1L,
        name = "Bench",
        primaryMuscleGroup = primary,
        secondaryMuscleGroups = secondary,
        category = "LANGHANTEL",
        isCustom = false,
    )

    private fun session(
        id: Long,
        start: Long,
        end: Long? = start + 3_600_000L,
        planId: Long? = null,
        metaPlanId: Long? = null,
    ) = BackupWorkoutSession(
        id = id,
        startTime = start,
        endTime = end,
        durationSeconds = 3_600L,
        name = "Workout",
        notes = "",
        planId = planId,
        metaPlanId = metaPlanId,
    )

    private fun set(
        id: Long,
        sessionId: Long,
        setType: String,
        completedAt: Long,
        weightKg: Double = 100.0,
        reps: Int = 8,
        excludedFromExerciseHistory: Boolean = false,
    ) = BackupWorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = 1L,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = setType,
        completedAt = completedAt,
        excludedFromExerciseHistory = excludedFromExerciseHistory,
    )

    private fun epoch(value: String): Long = Instant.parse(value).toEpochMilliseconds()
}
