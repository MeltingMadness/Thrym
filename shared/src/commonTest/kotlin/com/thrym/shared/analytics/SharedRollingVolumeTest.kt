package com.thrym.shared.analytics

import com.thrym.shared.backup.BackupMetaTrainingPlan
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupTrainingPlan
import com.thrym.shared.backup.BackupWorkoutSession
import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.backup.DROP_SET_TYPE
import com.thrym.shared.backup.FAILURE_SET_TYPE
import com.thrym.shared.backup.NORMAL_SET_TYPE
import com.thrym.shared.backup.WARMUP_SET_TYPE
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SharedRollingVolumeTest {

    private val now = epoch("2026-09-30T12:00:00Z")
    private val day = 86_400_000L

    @Test
    fun `windows are local calendar days in the requested time zone`() {
        // 00:30 UTC on September 1 is still August 31 in Los Angeles.
        val start = epoch("2026-09-01T00:30:00Z")
        val payload = payload(
            sessions = listOf(session(1L, start)),
            sets = listOf(set(1L, 1L, start, weightKg = 100.0, reps = 10)),
        )

        val utc = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.DAYS_30)!!
        val la = SharedRollingVolume.compute(payload, now, "America/Los_Angeles").window(RollingVolumeRange.DAYS_30)!!

        assertEquals("2026-09-01", utc.startDate)
        assertEquals("2026-09-30", utc.endDate)
        assertEquals("2026-08-02", utc.previousStartDate)
        assertEquals("2026-08-31", utc.previousEndDate)
        assertEquals(1_000.0, utc.volumeKg)
        assertEquals(0.0, utc.previousVolumeKg)

        assertEquals(0.0, la.volumeKg)
        assertEquals(1_000.0, la.previousVolumeKg)
    }

    @Test
    fun `a DST change does not shift a set between windows`() {
        // Berlin leaves summer time on October 25. 30 × 24 h before now would reach back to
        // October 11, 11:00 local time; the calendar window starts on October 12.
        val nowBerlin = epoch("2026-11-10T10:00:00Z")
        val lateOnOctober11 = epoch("2026-10-11T21:30:00Z") // 23:30 CEST
        val earlyOnOctober12 = epoch("2026-10-11T22:30:00Z") // 00:30 CEST
        val payload = payload(
            sessions = listOf(session(1L, lateOnOctober11), session(2L, earlyOnOctober12)),
            sets = listOf(
                set(1L, 1L, lateOnOctober11, weightKg = 50.0, reps = 10),
                set(2L, 2L, earlyOnOctober12, weightKg = 100.0, reps = 10),
            ),
        )

        val window = SharedRollingVolume.compute(payload, nowBerlin, "Europe/Berlin")
            .window(RollingVolumeRange.DAYS_30)!!

        assertEquals("2026-10-12", window.startDate)
        assertEquals(1_000.0, window.volumeKg)
        assertEquals(500.0, window.previousVolumeKg)
    }

    @Test
    fun `only valid work sets of completed sessions count`() {
        val at = now - 2 * day
        val payload = payload(
            sessions = listOf(
                session(1L, at),
                session(2L, at, end = null), // still running
                session(3L, now + day), // starts in the future
            ),
            sets = listOf(
                set(1L, 1L, at, weightKg = 100.0, reps = 5),
                set(2L, 1L, at, setType = WARMUP_SET_TYPE, weightKg = 60.0, reps = 5),
                set(3L, 1L, at, setType = "MYSTERY", weightKg = 60.0, reps = 5),
                set(4L, 1L, at, setType = DROP_SET_TYPE, weightKg = 80.0, reps = 5),
                set(5L, 1L, at, setType = FAILURE_SET_TYPE, weightKg = 90.0, reps = 2),
                set(6L, 1L, at, weightKg = 100.0, reps = 0),
                set(7L, 1L, at, weightKg = Double.NaN, reps = 5),
                set(8L, 1L, at, weightKg = -1_000.5, reps = 5), // more support than any body weighs
                set(9L, 1L, now + 60_000L, weightKg = 100.0, reps = 5), // completed in the future
                set(10L, 1L, at, weightKg = 0.0, reps = 12), // bodyweight without extra load
                set(11L, 2L, at, weightKg = 100.0, reps = 5),
                set(12L, 3L, now + day, weightKg = 100.0, reps = 5),
                set(13L, 1L, at, weightKg = -20.0, reps = 10), // 20 kg of support
            ),
        )

        val window = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.DAYS_30)!!

        assertEquals(500.0 + 400.0 + 180.0, window.volumeKg)
        // Normal, drop, failure, the bodyweight set and the assisted one: five work sets.
        assertEquals(5, window.workSets)
        assertEquals(1, window.sessions)
    }

    @Test
    fun `rolling kg volume matches the eight-week trend for the same sets`() {
        val sessions = listOf(session(1L, now - 3 * day), session(2L, now - day))
        val sets = listOf(
            set(1L, 1L, now - 3 * day, weightKg = 82.5, reps = 8),
            set(2L, 1L, now - 3 * day, setType = WARMUP_SET_TYPE, weightKg = 40.0, reps = 10),
            set(3L, 2L, now - day, setType = "BACKOFF", weightKg = 70.0, reps = 10),
            set(4L, 2L, now - day, setType = "UNKNOWN", weightKg = 70.0, reps = 10),
        )
        val payload = payload(sessions = sessions, sets = sets)

        val bins = SharedTrainingAnalytics.summarize(payload, now, "UTC").weeklyVolume
        val window = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.DAYS_30)!!

        assertEquals(bins.sumOf { it.volumeKg }, window.volumeKg)
        assertEquals(660.0 + 700.0, window.volumeKg)
    }

    @Test
    fun `steady training gives the same average per week in every window`() {
        // One 1,000 kg set every day for two years.
        val days = 730
        val sessions = (0 until days).map { session(it.toLong() + 1, now - it * day) }
        val sets = (0 until days).map { set(it.toLong() + 1, it.toLong() + 1, now - it * day, weightKg = 100.0, reps = 10) }
        val result = SharedRollingVolume.compute(payload(sessions = sessions, sets = sets), now, "UTC")

        for (window in result.windows) {
            assertEquals(7_000.0, window.perWeekKg, 1e-6, "${window.range}")
        }
        val ninety = result.window(RollingVolumeRange.DAYS_90)!!
        assertEquals(90_000.0, ninety.volumeKg)
        assertEquals(90, ninety.coveredDays)
        assertEquals(RollingVolumeComparison.AVAILABLE, ninety.comparison)
        assertEquals(0.0, ninety.changePercent)
        assertEquals(RollingVolumeTrend.STABLE, ninety.trend)
        assertEquals(7_000.0, ninety.previousPerWeekKg!!, 1e-6)
    }

    @Test
    fun `change against the previous period uses a three percent band`() {
        fun windowFor(currentKg: Double): TrainingRollingVolumeWindow {
            val payload = payload(
                sessions = listOf(session(1L, now - 40 * day), session(2L, now - 5 * day)),
                sets = listOf(
                    set(1L, 1L, now - 40 * day, weightKg = 1_000.0, reps = 10),
                    set(2L, 2L, now - 5 * day, weightKg = currentKg / 10, reps = 10),
                ),
            )
            // History must reach back to the start of the previous 30 days.
            val early = payload.copy(
                workoutSessions = payload.workoutSessions + session(3L, now - 70 * day),
                workoutSets = payload.workoutSets + set(3L, 3L, now - 70 * day, weightKg = 1.0, reps = 1),
            )
            return SharedRollingVolume.compute(early, now, "UTC").window(RollingVolumeRange.DAYS_30)!!
        }

        val stableUp = windowFor(10_300.0)
        assertEquals(3.0, stableUp.changePercent!!, 1e-9)
        assertEquals(RollingVolumeTrend.STABLE, stableUp.trend)

        assertEquals(RollingVolumeTrend.UP, windowFor(10_400.0).trend)
        assertEquals(RollingVolumeTrend.STABLE, windowFor(9_700.0).trend)
        val down = windowFor(9_600.0)
        assertEquals(-4.0, down.changePercent!!, 1e-9)
        assertEquals(RollingVolumeTrend.DOWN, down.trend)
    }

    @Test
    fun `an empty previous period gives no percentage instead of dividing by zero`() {
        // Trained 100 days ago, then nothing until five days ago.
        val payload = payload(
            sessions = listOf(session(1L, now - 100 * day), session(2L, now - 5 * day)),
            sets = listOf(
                set(1L, 1L, now - 100 * day, weightKg = 100.0, reps = 10),
                set(2L, 2L, now - 5 * day, weightKg = 100.0, reps = 10),
            ),
        )

        val window = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.DAYS_30)!!

        assertEquals(RollingVolumeComparison.EMPTY_PREVIOUS_PERIOD, window.comparison)
        assertEquals(0.0, window.previousVolumeKg)
        assertNull(window.changePercent)
        assertNull(window.trend)
    }

    @Test
    fun `bodyweight only previous period has sets but no kg and stays without percentage`() {
        val payload = payload(
            sessions = listOf(session(1L, now - 100 * day), session(2L, now - 40 * day), session(3L, now - 5 * day)),
            sets = listOf(
                set(1L, 1L, now - 100 * day, weightKg = 0.0, reps = 10),
                set(2L, 2L, now - 40 * day, weightKg = 0.0, reps = 10),
                set(3L, 3L, now - 5 * day, weightKg = 10.0, reps = 10),
            ),
        )

        val window = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.DAYS_30)!!

        assertEquals(1, window.previousWorkSets)
        assertEquals(RollingVolumeComparison.EMPTY_PREVIOUS_PERIOD, window.comparison)
        assertNull(window.changePercent)
    }

    @Test
    fun `history shorter than the previous period is not compared and the average starts at the first training`() {
        // First training 40 days ago (inclusive: 41 calendar days up to today).
        val payload = payload(
            sessions = listOf(session(1L, now - 40 * day), session(2L, now - day)),
            sets = listOf(
                set(1L, 1L, now - 40 * day, weightKg = 100.0, reps = 10),
                set(2L, 2L, now - day, weightKg = 100.0, reps = 10),
            ),
        )

        val result = SharedRollingVolume.compute(payload, now, "UTC")
        assertEquals("2026-08-21", result.firstTrainingDate)

        val thirty = result.window(RollingVolumeRange.DAYS_30)!!
        assertEquals(RollingVolumeComparison.INCOMPLETE_HISTORY, thirty.comparison)
        assertNull(thirty.changePercent)
        assertEquals(30, thirty.coveredDays)

        val ninety = result.window(RollingVolumeRange.DAYS_90)!!
        assertEquals(41, ninety.coveredDays)
        assertEquals(2_000.0, ninety.volumeKg)
        assertEquals(2_000.0 / (41.0 / 7.0), ninety.perWeekKg, 1e-9)
        assertEquals(RollingVolumeComparison.INCOMPLETE_HISTORY, ninety.comparison)
    }

    @Test
    fun `all time has no previous period and counts the weeks since the first training`() {
        val payload = payload(
            sessions = listOf(session(1L, now - 69 * day), session(2L, now)),
            sets = listOf(
                set(1L, 1L, now - 69 * day, weightKg = 100.0, reps = 10),
                set(2L, 2L, now, weightKg = 100.0, reps = 10),
            ),
        )

        val window = SharedRollingVolume.compute(payload, now, "UTC").window(RollingVolumeRange.ALL_TIME)!!

        assertEquals("2026-07-23", window.startDate)
        assertEquals(70, window.coveredDays)
        assertEquals(10.0, window.weeks)
        assertEquals(200.0, window.perWeekKg)
        assertEquals(RollingVolumeComparison.NO_PREVIOUS_PERIOD, window.comparison)
        assertNull(window.previousVolumeKg)
        assertNull(window.previousPerWeekKg)
        assertNull(window.previousWorkSets)
        assertNull(window.changePercent)
        assertNull(window.trend)
    }

    @Test
    fun `a first training today counts as one week and not as a seventh of one`() {
        val payload = payload(
            sessions = listOf(session(1L, now)),
            sets = listOf(set(1L, 1L, now, weightKg = 100.0, reps = 10)),
        )

        val result = SharedRollingVolume.compute(payload, now, "UTC")

        for (window in result.windows) {
            assertEquals(1_000.0, window.perWeekKg, "${window.range}")
        }
    }

    @Test
    fun `without any training every window is empty and nothing is compared`() {
        val result = SharedRollingVolume.compute(payload(), now, "UTC")

        assertNull(result.firstTrainingDate)
        assertEquals(RollingVolumeRange.entries, result.windows.map { it.range })
        for (window in result.windows) {
            assertEquals(0.0, window.volumeKg)
            assertEquals(0.0, window.perWeekKg)
            assertEquals(0, window.workSets)
            assertNull(window.changePercent)
        }
        assertNull(result.window(RollingVolumeRange.ALL_TIME)!!.startDate)
        assertEquals(RollingVolumeComparison.INCOMPLETE_HISTORY, result.window(RollingVolumeRange.DAYS_30)!!.comparison)
    }

    @Test
    fun `plan and meta plan filters select sessions and list only trained plans`() {
        val payload = payload(
            sessions = listOf(
                session(1L, now - 2 * day, planId = 1L),
                session(2L, now - 3 * day, planId = 2L, metaPlanId = 5L),
                session(3L, now - 4 * day, planId = 1L, metaPlanId = 5L),
                session(4L, now - 50 * day), // free workout
            ),
            sets = listOf(
                set(1L, 1L, now - 2 * day, weightKg = 100.0, reps = 1),
                set(2L, 2L, now - 3 * day, weightKg = 200.0, reps = 1),
                set(3L, 3L, now - 4 * day, weightKg = 400.0, reps = 1),
                set(4L, 4L, now - 50 * day, weightKg = 800.0, reps = 1),
            ),
            plans = listOf(
                BackupTrainingPlan(1L, "push", 0L),
                BackupTrainingPlan(2L, "Beine", 0L),
                BackupTrainingPlan(3L, "Never trained", 0L),
            ),
            metaPlans = listOf(
                BackupMetaTrainingPlan(5L, "Rotation", 0L),
                BackupMetaTrainingPlan(6L, "Unused", 0L),
            ),
        )

        val all = SharedRollingVolume.compute(payload, now, "UTC")
        assertEquals(700.0, all.window(RollingVolumeRange.DAYS_30)!!.volumeKg)
        assertEquals(1_500.0, all.window(RollingVolumeRange.ALL_TIME)!!.volumeKg)
        assertEquals(
            listOf(
                RollingVolumePlanOption(RollingVolumePlanKind.META_PLAN, 5L, "Rotation"),
                RollingVolumePlanOption(RollingVolumePlanKind.PLAN, 2L, "Beine"),
                RollingVolumePlanOption(RollingVolumePlanKind.PLAN, 1L, "push"),
            ),
            all.planOptions,
        )

        // A plan counts inside and outside its meta plan rotation.
        val plan = SharedRollingVolume.compute(payload, now, "UTC", RollingVolumeFilter.plan(1L))
        assertEquals(RollingVolumeFilter.plan(1L), plan.filter)
        assertEquals(500.0, plan.window(RollingVolumeRange.DAYS_30)!!.volumeKg)
        assertEquals(2, plan.window(RollingVolumeRange.DAYS_30)!!.sessions)
        // The first training follows the filter.
        assertEquals("2026-09-26", plan.firstTrainingDate)
        // Options stay the same, so the picker does not shrink to the selected plan.
        assertEquals(all.planOptions, plan.planOptions)

        val meta = SharedRollingVolume.compute(payload, now, "UTC", RollingVolumeFilter.metaPlan(5L))
        assertEquals(600.0, meta.window(RollingVolumeRange.DAYS_30)!!.volumeKg)

        val unknown = SharedRollingVolume.compute(payload, now, "UTC", RollingVolumeFilter.plan(99L))
        assertNull(unknown.firstTrainingDate)
        assertEquals(0.0, unknown.window(RollingVolumeRange.ALL_TIME)!!.volumeKg)
    }

    @Test
    fun `deload sessions count and are flagged per period`() {
        val payload = payload(
            sessions = listOf(
                session(1L, now - 70 * day),
                session(2L, now - 40 * day, isDeload = true),
                session(3L, now - 5 * day, isDeload = false),
            ),
            sets = listOf(
                set(1L, 1L, now - 70 * day, weightKg = 100.0, reps = 10),
                set(2L, 2L, now - 40 * day, weightKg = 50.0, reps = 10),
                set(3L, 3L, now - 5 * day, weightKg = 100.0, reps = 10),
            ),
        )

        val result = SharedRollingVolume.compute(payload, now, "UTC")
        val thirty = result.window(RollingVolumeRange.DAYS_30)!!
        assertFalse(thirty.containsDeload)
        assertTrue(thirty.previousContainsDeload)
        assertEquals(500.0, thirty.previousVolumeKg)
        assertEquals(100.0, thirty.changePercent)

        val ninety = result.window(RollingVolumeRange.DAYS_90)!!
        assertTrue(ninety.containsDeload)
        assertEquals(2_500.0, ninety.volumeKg)
    }

    @Test
    fun `trend thresholds are inclusive at three percent`() {
        assertEquals(RollingVolumeTrend.STABLE, SharedRollingVolume.trendFor(3.0))
        assertEquals(RollingVolumeTrend.STABLE, SharedRollingVolume.trendFor(-3.0))
        assertEquals(RollingVolumeTrend.STABLE, SharedRollingVolume.trendFor(0.0))
        assertEquals(RollingVolumeTrend.UP, SharedRollingVolume.trendFor(3.01))
        assertEquals(RollingVolumeTrend.DOWN, SharedRollingVolume.trendFor(-3.01))
    }

    @Test
    fun `view setting round-trips and falls back part by part`() {
        val view = RollingVolumeView(RollingVolumeRange.DAYS_365, RollingVolumeDisplayMode.CHANGE)
        assertEquals("DAYS_365|CHANGE", view.encode())
        assertEquals(view, RollingVolumeView.decode(view.encode()))
        assertEquals(RollingVolumeView(), RollingVolumeView.decode(null))
        assertEquals(RollingVolumeView(), RollingVolumeView.decode("garbage"))
        assertEquals(
            RollingVolumeView(RollingVolumeRange.ALL_TIME, RollingVolumeDisplayMode.PER_WEEK),
            RollingVolumeView.decode("ALL_TIME|SOMETHING"),
        )
    }

    @Test
    fun `result encodes to JSON with enum names and explicit nulls`() {
        val json = Json { encodeDefaults = true; explicitNulls = true }
        val text = json.encodeToString(
            TrainingRollingVolume.serializer(),
            SharedRollingVolume.compute(payload(), now, "UTC", RollingVolumeFilter.metaPlan(5L)),
        )
        assertTrue("\"range\":\"ALL_TIME\"" in text, text)
        assertTrue("\"comparison\":\"NO_PREVIOUS_PERIOD\"" in text, text)
        assertTrue("\"filter\":{\"planId\":null,\"metaPlanId\":5}" in text, text)
        assertTrue("\"changePercent\":null" in text, text)
    }

    private fun payload(
        sessions: List<BackupWorkoutSession> = emptyList(),
        sets: List<BackupWorkoutSet> = emptyList(),
        plans: List<BackupTrainingPlan> = emptyList(),
        metaPlans: List<BackupMetaTrainingPlan> = emptyList(),
    ) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = 15,
        appVersion = "test",
        exportedAtEpochMillis = 0L,
        exercises = emptyList(),
        workoutSessions = sessions,
        workoutSets = sets,
        trainingPlans = plans,
        planExercises = emptyList(),
        personalRecords = emptyList(),
        metaTrainingPlans = metaPlans,
    )

    private fun session(
        id: Long,
        start: Long,
        end: Long? = start + 3_600_000L,
        planId: Long? = null,
        metaPlanId: Long? = null,
        isDeload: Boolean? = null,
    ) = BackupWorkoutSession(
        id = id,
        startTime = start,
        endTime = end,
        durationSeconds = 3_600L,
        name = "Workout",
        notes = "",
        planId = planId,
        metaPlanId = metaPlanId,
        isDeload = isDeload,
    )

    private fun set(
        id: Long,
        sessionId: Long,
        completedAt: Long,
        setType: String = NORMAL_SET_TYPE,
        weightKg: Double = 100.0,
        reps: Int = 8,
    ) = BackupWorkoutSet(
        id = id,
        sessionId = sessionId,
        exerciseId = 1L,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = setType,
        completedAt = completedAt,
    )

    private fun epoch(value: String): Long = Instant.parse(value).toEpochMilliseconds()
}
