package com.thrym.app.presentation.history

import com.thrym.app.domain.model.IntensitySystem
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.presentation.common.LoadPartsInput
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.workout.LoadDistribution
import com.thrym.shared.workout.LoadParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

class HistorySetInputTest {

    private fun parse(
        weight: String = "82,5",
        reps: String = "8",
        intensity: String = "",
        unit: UnitSystem = UnitSystem.METRIC,
        system: IntensitySystem = IntensitySystem.RPE,
        currentRpe: Double? = 7.0,
        assistance: Boolean = false
    ) = parseHistorySetInput(weight, reps, intensity, unit, system, currentRpe, assistance = assistance)

    @Test
    fun `Komma als Dezimaltrenner und leere Intensitaet werden akzeptiert`() {
        assertEquals(
            HistorySetInputResult.Valid(HistorySetInput(reps = 8, weightKg = 82.5, rpe = null)),
            parse()
        )
    }

    @Test
    fun `RIR wird als RPE gespeichert`() {
        val result = parse(intensity = "2", system = IntensitySystem.RIR) as HistorySetInputResult.Valid
        assertEquals(8.0, result.input.rpe!!, 0.0)
    }

    @Test
    fun `ohne Intensitaets-Erfassung bleibt die gespeicherte RPE erhalten`() {
        val result = parse(intensity = "", system = IntensitySystem.OFF) as HistorySetInputResult.Valid
        assertEquals(7.0, result.input.rpe!!, 0.0)
    }

    @Test
    fun `Pfund werden in Kilogramm umgerechnet`() {
        val result = parse(weight = "100", unit = UnitSystem.IMPERIAL) as HistorySetInputResult.Valid
        assertEquals(45.36, result.input.weightKg, 0.01)
    }

    /** The repository refuses such a set; the dialog has to name the field instead of a failed save. */
    @Test
    fun `0 Wiederholungen sind eine ungueltige Wiederholungszahl`() {
        assertEquals(HistorySetInputResult.InvalidReps, parse(reps = "0"))
        assertEquals(HistorySetInputResult.InvalidReps, parse(reps = "-1"))
        assertEquals(1, (parse(reps = "1") as HistorySetInputResult.Valid).input.reps)
    }

    @Test
    fun `nur ein Satz bis zum Versagen darf 0 Wiederholungen haben`() {
        fun result(type: SetType) = parseHistorySetInput(
            "80", "0", "", UnitSystem.METRIC, IntensitySystem.RPE, null,
            set = WorkoutSet(sessionId = 1, exerciseId = 1, setNumber = 1, reps = 5, weightKg = 80.0, setType = type)
        )

        assertEquals(0, (result(SetType.FAILURE) as HistorySetInputResult.Valid).input.reps)
        assertEquals(HistorySetInputResult.InvalidReps, result(SetType.NORMAL))
    }

    @Test
    fun `Intensitaet ausserhalb der Skala wird benannt, ein importierter Wert darf bleiben`() {
        assertEquals(HistorySetInputResult.InvalidIntensity, parse(intensity = "0"))
        assertEquals(HistorySetInputResult.InvalidIntensity, parse(intensity = "10", system = IntensitySystem.RIR))
        assertEquals(0.0, (parse(intensity = "0", currentRpe = 0.0) as HistorySetInputResult.Valid).input.rpe!!, 0.0)
    }

    @Test
    fun `Unterstuetzung wird ohne Vorzeichen eingegeben und negativ gespeichert`() {
        val result = parse(weight = "20", assistance = true) as HistorySetInputResult.Valid
        assertEquals(-20.0, result.input.weightKg, 0.0)
        assertEquals(HistorySetInputResult.InvalidWeight, parse(weight = "-20", assistance = true))
    }

    @Test
    fun `keine Unterstuetzung wird als null ohne Vorzeichen gespeichert`() {
        val result = parse(weight = "0", assistance = true) as HistorySetInputResult.Valid
        // equals() on boxed doubles tells 0.0 from -0.0.
        assertEquals(0.0 as Any, result.input.weightKg as Any)
    }

    @Test
    fun `ungueltige Eingaben werden benannt`() {
        assertEquals(HistorySetInputResult.InvalidWeight, parse(weight = "-5"))
        assertEquals(HistorySetInputResult.InvalidWeight, parse(weight = "abc"))
        assertEquals(HistorySetInputResult.InvalidReps, parse(reps = "8,5"))
        assertEquals(HistorySetInputResult.InvalidIntensity, parse(intensity = "11"))
    }

    @Test
    fun `Lastverteilung ergibt das Gesamtgewicht und die Teile in kg`() {
        val result = parseHistorySetInput(
            weightText = "999",
            repsText = "10",
            intensityText = "",
            unitSystem = UnitSystem.METRIC,
            intensitySystem = IntensitySystem.OFF,
            currentRpe = null,
            loadPartsInput = LoadPartsInput(top = "20", mid = "22,5", bottom = "")
        ) as HistorySetInputResult.Valid
        assertEquals(42.5, result.input.weightKg, 0.0)
        assertEquals(LoadParts(20.0, 22.5, 0.0), result.input.loadParts)
    }

    @Test
    fun `Lastverteilung in Pfund wird pro Teil umgerechnet`() {
        val result = parseHistorySetInput(
            weightText = "",
            repsText = "10",
            intensityText = "",
            unitSystem = UnitSystem.IMPERIAL,
            intensitySystem = IntensitySystem.OFF,
            currentRpe = null,
            loadPartsInput = LoadPartsInput(top = "45", mid = "45", bottom = "10")
        ) as HistorySetInputResult.Valid
        val parts = result.input.loadParts!!
        assertEquals(20.41, parts.topKg, 0.01)
        assertEquals(4.54, parts.bottomKg, 0.01)
        assertEquals(parts.totalKg, result.input.weightKg, 0.0)
    }

    @Test
    fun `ungueltiger Teil der Lastverteilung ist ein ungueltiges Gewicht`() {
        assertEquals(
            HistorySetInputResult.InvalidWeight,
            parseHistorySetInput(
                weightText = "50",
                repsText = "10",
                intensityText = "",
                unitSystem = UnitSystem.METRIC,
                intensitySystem = IntensitySystem.OFF,
                currentRpe = null,
                loadPartsInput = LoadPartsInput(top = "-5", mid = "20", bottom = "10")
            )
        )
    }

    private fun storedSet(weightKg: Double, parts: LoadParts? = null): WorkoutSet {
        val set = WorkoutSet(
            sessionId = 1, exerciseId = 1, setNumber = 1, reps = 8, weightKg = weightKg,
            completedAt = LocalDateTime.of(2026, 12, 1, 18, 0)
        )
        return parts?.let { set.withLoadPartsAndTotal(it) } ?: set
    }

    /** Parses [set] with the three fields as the dialog prefills them, only the reps changed. */
    private fun parseRepsOnly(set: WorkoutSet, unit: UnitSystem): HistorySetInputResult.Valid {
        val prefill = LoadPartsInput.fromParts(LoadDistribution.partsOrMid(set.weightKg, set.loadParts), unit, Locale.GERMANY)
        return parseHistorySetInput(
            weightText = "",
            repsText = "12",
            intensityText = "",
            unitSystem = unit,
            intensitySystem = IntensitySystem.OFF,
            currentRpe = null,
            loadPartsInput = prefill,
            set = set,
            locale = Locale.GERMANY
        ) as HistorySetInputResult.Valid
    }

    @Test
    fun `unveraendertes Gewicht behaelt in Pfund seine exakten Kilogramm`() {
        fun weightKg(text: String, set: WorkoutSet, assistance: Boolean = false) = (parseHistorySetInput(
            weightText = text, repsText = "12", intensityText = "", unitSystem = UnitSystem.IMPERIAL,
            intensitySystem = IntensitySystem.OFF, currentRpe = null, set = set, assistance = assistance, locale = Locale.GERMANY
        ) as HistorySetInputResult.Valid).input.weightKg

        assertEquals(80.0, weightKg("176,37", storedSet(weightKg = 80.0)), 0.0)
        assertEquals(-20.0, weightKg("44,09", storedSet(weightKg = -20.0), assistance = true), 0.0)
        assertEquals(81.65, weightKg("180", storedSet(weightKg = 80.0)), 0.01)
    }

    @Test
    fun `alter Satz ohne Verteilung bekommt beim Korrigieren der Wiederholungen keine Verteilung`() {
        val set = storedSet(weightKg = 100.0)
        val result = parseRepsOnly(set, UnitSystem.METRIC)
        assertNull(result.input.loadParts)
        assertEquals(100.0, result.input.weightKg, 0.0)
        assertEquals(12, result.input.reps)

        // In lb as well: the total stays exactly as stored.
        val pounds = parseRepsOnly(storedSet(weightKg = 45.359237), UnitSystem.IMPERIAL)
        assertNull(pounds.input.loadParts)
        assertEquals(45.359237, pounds.input.weightKg, 0.0)
    }

    @Test
    fun `alter Satz ohne Verteilung bekommt eine, sobald ein Feld geaendert wird`() {
        val set = storedSet(weightKg = 100.0)
        val result = parseHistorySetInput(
            weightText = "",
            repsText = "8",
            intensityText = "",
            unitSystem = UnitSystem.METRIC,
            intensitySystem = IntensitySystem.OFF,
            currentRpe = null,
            loadPartsInput = LoadPartsInput(top = "40", mid = "40", bottom = "20"),
            set = set,
            locale = Locale.GERMANY
        ) as HistorySetInputResult.Valid
        assertEquals(LoadParts(40.0, 40.0, 20.0), result.input.loadParts)
        assertEquals(100.0, result.input.weightKg, 0.0)
    }

    @Test
    fun `unveraenderte Teile in Pfund behalten ihre exakten Kilogramm`() {
        val set = storedSet(weightKg = 100.0, parts = LoadParts(40.0, 40.0, 20.0))
        val result = parseRepsOnly(set, UnitSystem.IMPERIAL)
        assertEquals(LoadParts(40.0, 40.0, 20.0), result.input.loadParts)
        assertEquals(100.0, result.input.weightKg, 0.0)
    }

    @Test
    fun `ohne Lastverteilung bleibt der Satz ohne Teile`() {
        val result = parse() as HistorySetInputResult.Valid
        assertEquals(null, result.input.loadParts)
    }
}
