package com.thrym.shared.cardio

import com.thrym.shared.model.UnitSystem
import com.thrym.shared.workout.CardioBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardioInputTest {
    private val metric = UnitSystem.METRIC
    private val pace = CardioProfile.PACE

    private fun minutes(text: String) = CardioTime.parse(text, CardioPlainNumber.MINUTES)
    private fun seconds(text: String) = CardioTime.parse(text, CardioPlainNumber.SECONDS)
    private fun steady(time: String = "", distance: String = "") = CardioDraft(time = time, distance = distance)
    private fun intervals(rounds: String, work: String, rest: String, distance: String = "") =
        CardioDraft(isInterval = true, distance = distance, rounds = rounds, work = work, rest = rest)

    @Test
    fun aPlainNumberTakesTheUnitOfItsField() {
        assertEquals(1_800, minutes("30"))
        assertEquals(30, seconds("30"))
        assertEquals(5_400, minutes(" 90 "))
        assertEquals(90, seconds("90"))
    }

    @Test
    fun aSeparatorMeansTheSameInEveryField() {
        listOf("1:30", "1.30", "1,30", "1：30").forEach { text ->
            assertEquals(90, minutes(text), text)
            assertEquals(90, seconds(text), text)
        }
        assertEquals(3_900, minutes("1:05:00"))
        assertEquals(5_400, minutes("90:00"))
        assertEquals(30, minutes(":30"))
        assertEquals(0, seconds("0"))
    }

    @Test
    fun halfTypedAndImpossibleTimesAreRejected() {
        listOf("", " ", "1:3", "1,5", "1:", "1:60", "1:60:00", "1:2:3:4", "-5", "5 min", "1::30", "999999", "25:00:00")
            .forEach { assertNull(minutes(it), it) }
        assertEquals(CardioBlock.MAX_SECONDS, minutes("24:00:00"))
    }

    @Test
    fun formattedTimesAreReadBackInEveryField() {
        mapOf(45 to "0:45", 90 to "1:30", 1_800 to "30:00", 3_900 to "1:05:00").forEach { (value, text) ->
            assertEquals(text, CardioTime.format(value))
            assertEquals(value, minutes(text))
            assertEquals(value, seconds(text))
        }
    }

    @Test
    fun shortTimesDropEmptySeconds() {
        assertEquals(CardioShortTime("30", inHours = false), CardioTime.short(1_800))
        assertEquals(CardioShortTime("12:30", inHours = false), CardioTime.short(750))
        assertEquals(CardioShortTime("1:30", inHours = true), CardioTime.short(5_400))
        assertEquals(CardioShortTime("1:05:09", inHours = true), CardioTime.short(3_909))
        assertEquals(CardioTimeParts(1, 5, 9), CardioTime.parts(3_909))
    }

    @Test
    fun distancesAreReadInTheirUnit() {
        val km = CardioDistanceUnit.KILOMETERS
        assertEquals(5_250.0, CardioDistance.parseMeters("5,25", km))
        assertEquals(5_250.0, CardioDistance.parseMeters("5.25", km))
        assertEquals(500.0, CardioDistance.parseMeters(",5", km))
        assertEquals(1_609.344, CardioDistance.parseMeters("1", CardioDistanceUnit.MILES))
        assertEquals(1_500.0, CardioDistance.parseMeters("1.500", CardioDistanceUnit.METERS))
        assertEquals(1_500.0, CardioDistance.parseMeters("1500", CardioDistanceUnit.METERS))
        listOf("", "0", ",", "1,2,3", "fünf", "-1", "9999999").forEach { assertNull(CardioDistance.parseMeters(it, km), it) }
        assertNull(CardioDistance.parseMeters("10,5", CardioDistanceUnit.METERS))
    }

    @Test
    fun distancesAreWrittenWithoutTrailingZeros() {
        assertEquals("5", CardioDistance.inputText(5_000.0, CardioDistanceUnit.KILOMETERS, ","))
        assertEquals("5,2", CardioDistance.inputText(5_200.0, CardioDistanceUnit.KILOMETERS, ","))
        assertEquals("3.11", CardioDistance.inputText(5_000.0, CardioDistanceUnit.MILES, "."))
        assertEquals("2000", CardioDistance.inputText(2_000.0, CardioDistanceUnit.METERS, ","))
    }

    @Test
    fun aSteadyBlockNeedsTimeOrDistance() {
        assertEquals(CardioBlock(durationSeconds = 1_800), CardioInput.read(steady("30"), pace, metric).block)
        assertEquals(CardioBlock(distanceMeters = 5_000.0), CardioInput.read(steady(distance = "5"), pace, metric).block)
        assertEquals(CardioReading(problem = CardioProblem.MISSING, field = CardioField.TIME), CardioInput.read(steady(), pace, metric))
        assertEquals(CardioReading(problem = CardioProblem.INVALID, field = CardioField.TIME), CardioInput.read(steady("0", "5"), pace, metric))
        assertEquals(CardioReading(problem = CardioProblem.INVALID, field = CardioField.DISTANCE), CardioInput.read(steady("30", "x"), pace, metric))
    }

    @Test
    fun intervalsNeedAllThreeValuesButAllowNoRest() {
        val read = { draft: CardioDraft -> CardioInput.read(draft, CardioProfile.SPRINT_INTERVALS, metric) }
        assertEquals(
            CardioBlock(distanceMeters = 2_000.0, rounds = 8, workSeconds = 30, restSeconds = 0),
            read(intervals("8", "30", "0", "2")).block,
        )
        assertEquals(CardioReading(problem = CardioProblem.MISSING, field = CardioField.ROUNDS), read(intervals("", "", "")))
        assertEquals(CardioReading(problem = CardioProblem.MISSING, field = CardioField.REST), read(intervals("8", "30", "")))
        assertEquals(CardioReading(problem = CardioProblem.INVALID, field = CardioField.ROUNDS), read(intervals("0", "30", "30")))
        assertEquals(CardioReading(problem = CardioProblem.INVALID, field = CardioField.WORK), read(intervals("8", "0", "30")))
    }

    @Test
    fun onlyTheValuesOfTheChosenModeAreRead() {
        val both = intervals("8", "30", "1:30").copy(time = "20")
        assertEquals(CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 90), CardioInput.read(both, pace, metric).block)
        assertEquals(CardioBlock(durationSeconds = 1_200), CardioInput.read(both.copy(isInterval = false), pace, metric).block)
    }

    @Test
    fun editingKeepsWhatWasNotTouched() {
        val stored = CardioBlock(durationSeconds = 1_800, distanceMeters = 5_003.7)
        val draft = CardioInput.draftOf(stored, pace, UnitSystem.IMPERIAL, ".")
        assertEquals("3.11", draft.distance)
        assertEquals(stored, CardioInput.read(draft, pace, UnitSystem.IMPERIAL, stored).block)
        assertEquals(
            stored.copy(durationSeconds = 1_860),
            CardioInput.read(draft.copy(time = "31"), pace, UnitSystem.IMPERIAL, stored).block,
        )

        val timed = CardioBlock(durationSeconds = 1_000, rounds = 8, workSeconds = 30, restSeconds = 90)
        val timedDraft = CardioInput.draftOf(timed, pace, metric, ",")
        assertEquals(timed, CardioInput.read(timedDraft, pace, metric, timed).block)
        assertNull(CardioInput.read(timedDraft.copy(rounds = "10"), pace, metric, timed).block?.durationSeconds)
    }

    @Test
    fun prefillTakesThePlanThenLastTimeAndNeverTheDistance() {
        val last = CardioBlock(durationSeconds = 1_500, distanceMeters = 4_000.0)
        val planned = CardioBlock(durationSeconds = 1_800)

        assertEquals(CardioPrefill(CardioDraft(time = "30:00"), 4_000.0), CardioInput.prefill(planned, last, pace))
        assertEquals(CardioPrefill(CardioDraft(time = "25:00"), 4_000.0), CardioInput.prefill(null, last, pace))
        assertEquals(CardioPrefill(CardioDraft(), null), CardioInput.prefill(null, null, pace))
        val distanceOnly = CardioInput.prefill(CardioBlock(distanceMeters = 5_000.0), last, pace)
        assertEquals(CardioPrefill(CardioDraft(time = "25:00"), 5_000.0, isDistanceHintPlanned = true), distanceOnly)
        assertEquals("", distanceOnly.draft.distance)
    }

    @Test
    fun onlySprintIntervalsStartWithIntervals() {
        assertTrue(CardioInput.prefill(null, null, CardioProfile.SPRINT_INTERVALS).draft.isInterval)
        assertFalse(CardioInput.prefill(null, null, pace).draft.isInterval)
        assertFalse(CardioInput.prefill(CardioBlock(durationSeconds = 600), null, CardioProfile.SPRINT_INTERVALS).draft.isInterval)
        assertEquals(
            CardioDraft(isInterval = true, rounds = "8", work = "0:30", rest = "0:00"),
            CardioInput.prefill(CardioBlock(rounds = 8, workSeconds = 30, restSeconds = 0), null, pace).draft,
        )
    }

    @Test
    fun lastTimeIsTheSameBlockThenTheOneBefore() {
        val (a, b, c) = listOf(600, 700, 800).map { CardioBlock(durationSeconds = it) }
        assertEquals(b, CardioInput.lastFor(1, listOf(a, b), listOf(c)))
        assertEquals(c, CardioInput.lastFor(2, listOf(a, b), listOf(c)))
        assertEquals(b, CardioInput.lastFor(2, listOf(a, b), emptyList()))
        assertNull(CardioInput.lastFor(0, emptyList(), emptyList()))
    }

    @Test
    fun unitsFollowExerciseAndSetting() {
        val imperial = UnitSystem.IMPERIAL
        assertEquals(CardioProfile.ROW, CardioProfile.forExercise("Rudergerät"))
        assertEquals(CardioProfile.ROW, CardioProfile.forExercise("Ski-Ergometer"))
        assertEquals(CardioProfile.SWIM, CardioProfile.forExercise("Schwimmen"))
        assertEquals(CardioProfile.BIKE, CardioProfile.forExercise("Air Bike"))
        assertEquals(CardioProfile.SPRINT_INTERVALS, CardioProfile.forExercise("Sprintintervalle"))
        assertEquals(CardioProfile.PACE, CardioProfile.forExercise("Laufband"))
        assertEquals(CardioProfile.PACE, CardioProfile.forExercise("Meine Hunderunde"))

        assertEquals(CardioDistanceUnit.MILES, pace.distanceUnit(imperial))
        assertEquals(CardioDistanceUnit.METERS, CardioProfile.ROW.distanceUnit(imperial))
        assertEquals(CardioRateUnit.MINUTES_PER_MILE, pace.rateUnit(imperial))
        assertEquals(CardioRateUnit.KILOMETERS_PER_HOUR, CardioProfile.BIKE.rateUnit(metric))
        assertEquals(CardioRateUnit.MINUTES_PER_100_METERS, CardioProfile.SWIM.rateUnit(imperial))
    }
}
