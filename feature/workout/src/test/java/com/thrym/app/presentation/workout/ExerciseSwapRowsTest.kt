package com.thrym.app.presentation.workout

import com.thrym.app.domain.model.Exercise
import com.thrym.app.domain.model.ExerciseCategory
import com.thrym.app.domain.model.MuscleGroup
import com.thrym.app.domain.model.PlanExercise
import com.thrym.app.domain.model.ProgressionConfig
import com.thrym.app.domain.model.ProgressionScheme
import com.thrym.app.domain.model.ProgressionTarget
import com.thrym.app.domain.model.SetType
import com.thrym.app.domain.model.TrainingPlan
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.model.WeightStep
import com.thrym.app.domain.model.WorkoutPlanTarget
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.app.presentation.cardio.cardioSummary
import com.thrym.core.designsystem.R
import com.thrym.shared.plans.PlannedSet
import com.thrym.shared.workout.CardioBlock
import com.thrym.shared.workout.ReplacementDecision
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows, chips, picker and finish choices of a slot whose exercise was replaced in the workout. */
class ExerciseSwapRowsTest {

    private val a = Exercise(id = 7, name = "Bankdruecken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.LANGHANTEL)
    private val b = Exercise(id = 8, name = "Kurzhantel-Bankdruecken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.KURZHANTEL)
    private val c = Exercise(id = 9, name = "Archiviert", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE, isArchived = true)
    private val d = Exercise(id = 10, name = "Dips", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.EIGENGEWICHT)
    private val x = Exercise(id = 11, name = "Rudern", primaryMuscleGroup = MuscleGroup.RUECKEN, category = ExerciseCategory.CARDIO)
    private val e12 = Exercise(id = 12, name = "Fliegende", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE)
    private val e13 = Exercise(id = 13, name = "Liegestuetz", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.EIGENGEWICHT)
    private val byId = listOf(a, b, c, d, x, e12, e13).associateBy { it.id }

    private val step = WeightStep(originalValue = 2.5, originalUnit = UnitSystem.METRIC, kilograms = 2.5)

    private fun slot(
        id: Long = 41,
        exerciseId: Long = 7,
        orderIndex: Int = 0,
        sets: Int = 3,
        reps: Int = 8,
        weightKg: Double = 100.0,
        config: ProgressionConfig = ProgressionConfig.Manual(),
        setTargets: List<PlannedSet> = emptyList(),
        restSeconds: Int? = null,
        supersetGroupId: Int? = null,
        replacement: Long? = null,
        counts: Boolean? = replacement?.let { true },
        alternatives: List<Long> = emptyList()
    ) = WorkoutPlanTarget(
        id = id,
        sessionId = 1,
        planId = 3,
        exerciseId = exerciseId,
        orderIndex = orderIndex,
        supersetGroupId = supersetGroupId,
        target = ProgressionTarget(sets, reps, weightKg),
        config = config,
        setTargets = setTargets,
        restSeconds = restSeconds,
        replacementExerciseId = replacement,
        replacementCountsForHistory = counts,
        alternativeExerciseIds = alternatives
    )

    private fun set(
        id: Long,
        exerciseId: Long,
        snapshotId: Long?,
        setType: SetType = SetType.NORMAL,
        reps: Int = 8,
        weightKg: Double = 100.0,
        cardio: CardioBlock? = null,
        excluded: Boolean = false
    ) = WorkoutSet(
        id = id,
        sessionId = 1,
        exerciseId = exerciseId,
        setNumber = id.toInt(),
        reps = reps,
        weightKg = weightKg,
        setType = setType,
        completedAt = LocalDateTime.of(2026, 12, 1, 18, 0).plusMinutes(id),
        planTargetSnapshotId = snapshotId,
        cardio = cardio,
        excludedFromExerciseHistory = excluded
    )

    /** The row of a slot whose exercise [original] was replaced by [replacement]. */
    private fun replacedRow(
        target: WorkoutPlanTarget,
        original: Exercise,
        replacement: Exercise,
        priorSets: List<WorkoutSet> = emptyList(),
        sets: List<WorkoutSet> = emptyList(),
        countsForHistory: Boolean = true,
        previousSession: PreviousExerciseSessionUi? = null,
        blocked: Set<Long> = emptySet()
    ): ExerciseWithSets {
        val derived = replacementTarget(target, priorSets)
        return ExerciseWithSets(
            key = WorkoutExerciseKey.Planned(target.id),
            exercise = replacement,
            sets = sets,
            planTarget = derived,
            originalPlanTarget = target,
            previousSession = previousSession,
            replaced = ReplacedSlotUi(
                original = original,
                countsForHistory = countsForHistory,
                priorSets = priorSets,
                priorSlotCount = target.loggingSlots().size - derived.loggingSlots().size
            ),
            swapChips = swapChips(target, byId, blocked)
        )
    }

    @Test
    fun `replacementTarget zieht die Arbeitssaetze von A ab und leert Gewicht und Coach`() {
        val target = slot(
            sets = 3,
            config = ProgressionConfig.RpeRir(8.0, 0.5, step),
            restSeconds = 90,
            supersetGroupId = 2
        )

        val derived = replacementTarget(
            target,
            listOf(set(1, 7, 41, SetType.WARMUP), set(2, 7, 41))
        )

        assertEquals(ProgressionTarget(2, 8, 0.0), derived.target)
        assertEquals(ProgressionConfig.Manual(), derived.config)
        assertEquals(90, derived.restSeconds)
        assertEquals(2, derived.supersetGroupId)
        assertEquals(41L, derived.id)
    }

    @Test
    fun `replacementTarget mit Satzvorgaben nimmt die offenen Eintraege nur mit Wiederholungen`() {
        val target = slot(
            setTargets = listOf(
                PlannedSet("WARMUP", 10, 40.0),
                PlannedSet(reps = 8, weightKg = 100.0),
                PlannedSet(reps = 6, weightKg = 110.0, percent = 80.0, percentOfExerciseId = 7),
                PlannedSet(reps = 4, weightKg = 120.0, amrap = true)
            )
        )

        val derived = replacementTarget(target, listOf(set(1, 7, 41)))

        assertEquals(listOf(PlannedSet("WARMUP", 10), PlannedSet(reps = 6), PlannedSet(reps = 4)), derived.setTargets)
        assertEquals(2, derived.target.sets)
    }

    @Test
    fun `replacementTarget laesst einen Aufwaermsatz offen, den A schon gemacht hat, nur wenn er nicht geplant war`() {
        val target = slot(setTargets = listOf(PlannedSet("WARMUP", 10, 40.0), PlannedSet(reps = 8, weightKg = 100.0)))

        val derived = replacementTarget(target, listOf(set(1, 7, 41, SetType.WARMUP)))

        // A's warm-up filled the planned warm-up, so B has only the work set left.
        assertEquals(listOf(PlannedSet(reps = 8)), derived.setTargets)
    }

    @Test
    fun `replacementTarget behaelt das Cardio-Ziel`() {
        val block = CardioBlock(durationSeconds = 600)
        val target = slot(setTargets = listOf(PlannedSet(reps = 0, cardio = block), PlannedSet(reps = 0, cardio = block)))

        val derived = replacementTarget(target, listOf(set(1, 7, 41, reps = 0, weightKg = 0.0, cardio = block)))

        assertEquals(listOf(PlannedSet(reps = 0, cardio = CardioBlock(durationSeconds = 600))), derived.setTargets)
    }

    @Test
    fun `replacementTarget ohne Saetze von A uebernimmt alle Saetze`() {
        assertEquals(3, replacementTarget(slot(sets = 3), emptyList()).target.sets)
    }

    @Test
    fun `swapChips zeigt Alternativen ohne archivierte, ohne andere Art und ohne Ersatz an anderem Platz`() {
        val chips = swapChips(slot(alternatives = listOf(8, 9, 10, 11, 8)), byId, blockedIds = setOf(10))

        assertEquals(listOf(8L), chips.map { it.exercise.id })
        assertTrue(chips.none { it.backToOriginal })
    }

    @Test
    fun `swapChips auf ersetztem Platz beginnt mit Zurueck zu A und laesst B weg`() {
        val chips = swapChips(slot(replacement = 8, alternatives = listOf(8, 10)), byId, emptySet())

        assertEquals(listOf(7L to true, 10L to false), chips.map { it.exercise.id to it.backToOriginal })
    }

    private fun swapRows(): List<ExerciseWithSets> {
        val slot41 = slot(id = 41, replacement = 8, alternatives = listOf(8, 10))
        val slot42 = slot(id = 42, exerciseId = 10, orderIndex = 1, replacement = 12)
        return listOf(
            replacedRow(slot41, a, b, blocked = setOf(12)),
            replacedRow(slot42, d, e12, blocked = setOf(8)),
            ExerciseWithSets(key = WorkoutExerciseKey.AdHoc(13), exercise = e13, sets = emptyList())
        )
    }

    @Test
    fun `swapPickerOffer bietet nur gleiche Art an und sperrt A, B und Ersatz anderswo`() {
        val offer = swapRows().swapPickerOffer(WorkoutExerciseKey.Planned(41))!!

        assertEquals(a, offer.original)
        assertFalse(offer.isOffered(a))
        assertFalse(offer.isOffered(b))
        assertFalse(offer.isOffered(x))
        assertFalse(offer.isOffered(e12))
        assertTrue(offer.isOffered(e13))
        assertEquals(listOf(10L), offer.pinnedIds)
    }

    @Test
    fun `swapPickerOffer auf unersetztem Platz bietet die Uebung selbst nicht an`() {
        val target = slot(id = 43, exerciseId = 10, alternatives = listOf(13))
        val rows = listOf(
            ExerciseWithSets(
                key = WorkoutExerciseKey.Planned(43),
                exercise = d,
                sets = emptyList(),
                planTarget = target,
                originalPlanTarget = target,
                swapChips = swapChips(target, byId, emptySet())
            )
        )

        val offer = rows.swapPickerOffer(WorkoutExerciseKey.Planned(43))!!

        assertFalse(offer.isOffered(d))
        assertTrue(offer.isOffered(a))
        assertEquals(listOf(13L), offer.pinnedIds)
        assertNull(rows.swapPickerOffer(WorkoutExerciseKey.Planned(99)))
    }

    @Test
    fun `activeReplacementIds nennt nur aktuelle Ersatzuebungen`() {
        assertEquals(setOf(8L, 12L), swapRows().activeReplacementIds())
    }

    @Test
    fun `plannedSlotCount zaehlt die Saetze von A mit`() {
        val row = replacedRow(slot(sets = 3), a, b, priorSets = listOf(set(1, 7, 41)))

        assertEquals(2, row.planTarget!!.target.sets)
        assertEquals(1, row.replaced!!.priorSlotCount)
        assertEquals(3, row.plannedSlotCount())

        val plain = slot(sets = 3)
        val unreplaced = ExerciseWithSets(WorkoutExerciseKey.Planned(41), a, emptyList(), planTarget = plain)
        assertEquals(plain.loggingSlots().size, unreplaced.plannedSlotCount())
    }

    @Test
    fun `forSummary teilt einen ersetzten Platz in A und B`() {
        val prior = listOf(set(1, 7, 41))
        val bSets = listOf(set(2, 8, null))
        val row = replacedRow(slot(sets = 3), a, b, priorSets = prior, sets = bSets)
        val adHoc = ExerciseWithSets(WorkoutExerciseKey.AdHoc(13), e13, listOf(set(3, 13, null)))

        val summary = listOf(row, adHoc).forSummary()

        assertEquals(3, summary.size)
        val aRow = summary[0]
        assertEquals(a, aRow.exercise)
        assertNull(aRow.planTarget)
        assertEquals(prior, aRow.sets)
        assertNull(aRow.replaced)
        assertEquals(row, summary[1])
        assertEquals(adHoc, summary[2])
        assertEquals(prior + bSets, row.sessionSets)

        assertEquals(listOf(replacedRow(slot(sets = 3), a, b)), listOf(replacedRow(slot(sets = 3), a, b)).forSummary())
    }

    @Test
    fun `Kopfzeile zaehlt die Saetze von A vor dem Tausch mit`() {
        val prior = listOf(set(1, 7, 41, reps = 5, weightKg = 100.0))
        val swapped = replacedRow(slot(sets = 3), a, b, priorSets = prior)

        assertEquals(1, listOf(swapped).loggedSetCount())
        assertEquals(500.0, listOf(swapped).loggedVolumeKg(), 0.0)

        val withB = replacedRow(slot(sets = 3), a, b, priorSets = prior, sets = listOf(set(2, 8, null, reps = 10, weightKg = 20.0)))
        val adHoc = ExerciseWithSets(WorkoutExerciseKey.AdHoc(13), e13, listOf(set(3, 13, null, reps = 4, weightKg = 10.0)))

        assertEquals(3, listOf(withB, adHoc).loggedSetCount())
        assertEquals(740.0, listOf(withB, adHoc).loggedVolumeKg(), 0.0)
    }

    @Test
    fun `Kopfzeile nimmt Cardio von A vor dem Tausch mit`() {
        val runA = Exercise(id = 20, name = "Laufen", primaryMuscleGroup = MuscleGroup.BEINE, category = ExerciseCategory.CARDIO)
        val prior = listOf(set(1, 20, 41, reps = 0, weightKg = 0.0, cardio = CardioBlock(durationSeconds = 600)))
        val row = ExerciseWithSets(
            key = WorkoutExerciseKey.Planned(41),
            exercise = x,
            sets = listOf(set(2, 11, null, reps = 0, weightKg = 0.0, cardio = CardioBlock(durationSeconds = 300))),
            replaced = ReplacedSlotUi(original = runA, countsForHistory = true, priorSets = prior, priorSlotCount = 1)
        )

        val summary = cardioSummary(listOf(row).cardioLogged(), UnitSystem.METRIC)!!

        assertTrue(summary.isOnlyCardio)
        assertEquals(900, summary.total.seconds)
    }

    @Test
    fun `replacedSlotChoices nimmt den Plan beim Beenden`() {
        val row = replacedRow(slot(replacement = 8), a, b)
        val planWithAlternative = TrainingPlan(
            id = 3,
            name = "Plan",
            exercises = listOf(PlanExercise(exerciseId = 7, orderIndex = 0, alternativeExerciseIds = listOf(8)))
        )
        val planWithout = planWithAlternative.copy(exercises = listOf(PlanExercise(exerciseId = 7, orderIndex = 0)))

        val choice = replacedSlotChoices(listOf(row), planWithAlternative).single()
        assertEquals(41L, choice.targetId)
        assertEquals(b, choice.replacement)
        assertEquals(a, choice.original)
        assertEquals(listOf(ReplacementDecision.KEEP_PLAN, ReplacementDecision.REPLACE_IN_PLAN), choice.options)

        assertEquals(
            listOf(ReplacementDecision.REMEMBER_AS_ALTERNATIVE, ReplacementDecision.REPLACE_IN_PLAN, ReplacementDecision.KEEP_PLAN),
            replacedSlotChoices(listOf(row), planWithout).single().options
        )
    }

    @Test
    fun `replacedSlotChoices zeigt keine Zeile, wenn der Platz im Plan fehlt`() {
        val row = replacedRow(slot(replacement = 8), a, b)
        val otherExercise = TrainingPlan(id = 3, name = "Plan", exercises = listOf(PlanExercise(exerciseId = 10, orderIndex = 0)))

        assertTrue(replacedSlotChoices(listOf(row), null).isEmpty())
        assertTrue(replacedSlotChoices(listOf(row), otherExercise).isEmpty())
    }

    @Test
    fun `replacedSlotChoices bietet bei Trainingsmaximum kein Ersetzen im Plan an`() {
        val plan = TrainingPlan(id = 3, name = "Plan", exercises = listOf(PlanExercise(exerciseId = 7, orderIndex = 0)))
        val tmRow = replacedRow(slot(replacement = 8, config = ProgressionConfig.TrainingMax(ProgressionScheme.TM_CYCLE, step)), a, b)

        assertFalse(ReplacementDecision.REPLACE_IN_PLAN in replacedSlotChoices(listOf(tmRow), plan).single().options)
    }

    @Test
    fun `sessionOrderRows laesst eine Uebung weg, die gerade Ersatz ist`() {
        assertEquals(
            listOf("planned-41", "adhoc-10"),
            sessionOrderRows(listOf(slot(replacement = 8)), listOf(b, d)).map { it.key }
        )
    }

    @Test
    fun `Entwurf fuer B ohne Verlauf bleibt leer`() {
        val row = replacedRow(slot(replacement = 8, counts = false), a, b, countsForHistory = false)

        val draft = row.planSlotDraft(PlannedSet(reps = 8, weightKg = 100.0), UnitSystem.METRIC)

        assertEquals("", draft.entry.text)
        assertEquals("", draft.reps)
        assertEquals("8", draft.repsPlaceholder)
        assertNull(draft.weightSource)
        assertNull(draft.goal)
    }

    @Test
    fun `Entwurf fuer B mit Verlauf nimmt B's letztes Training, nie das Plangewicht`() {
        val previous = PreviousExerciseSessionUi(
            sessionId = 50,
            sessionStart = LocalDateTime.of(2026, 11, 1, 18, 0),
            sets = listOf(set(90, 8, null, weightKg = 40.0)),
            lastWorkSetWeightKg = 40.0
        )
        val row = replacedRow(slot(replacement = 8, weightKg = 100.0), a, b, previousSession = previous)

        val draft = row.planSlotDraft(PlannedSet(reps = 8, weightKg = 100.0), UnitSystem.METRIC)
        assertEquals("40", draft.entry.text)
        assertEquals(PlanSlotWeightSource.LAST_WORKOUT, draft.weightSource)
        assertEquals("8", draft.reps)

        val afterSet = row.copy(sets = listOf(set(2, 8, null, reps = 7, weightKg = 42.5)))
            .planSlotDraft(PlannedSet(reps = 8, weightKg = 100.0), UnitSystem.METRIC)
        assertEquals(PlanSlotWeightSource.LAST_SET, afterSet.weightSource)
        assertEquals(42.5, afterSet.prefillKg!!, 0.0)
        assertEquals("7", afterSet.reps)
    }

    @Test
    fun `Kommende Zeile von B nennt kein Koerpergewicht fuer eine Uebung mit Geraet`() {
        val planned = PlannedSet(reps = 8, weightKg = 0.0)
        val separate = replacedRow(slot(replacement = 8, counts = false), a, b, countsForHistory = false)
        assertNull(separate.upcomingSlotWeightKg(planned, UnitSystem.METRIC))

        val zeroSet = separate.copy(sets = listOf(set(2, 8, null, weightKg = 0.0)))
        assertNull(zeroSet.upcomingSlotWeightKg(planned, UnitSystem.METRIC))

        val withSet = separate.copy(sets = listOf(set(2, 8, null, weightKg = 22.5)))
        assertEquals(22.5, withSet.upcomingSlotWeightKg(planned, UnitSystem.METRIC)!!, 0.0)

        // A bodyweight exercise does mean 0 kg once it has done so.
        val dips = replacedRow(slot(replacement = 10), a, d, sets = listOf(set(3, 10, null, weightKg = 0.0)))
        assertEquals(0.0, dips.upcomingSlotWeightKg(planned, UnitSystem.METRIC)!!, 0.0)
        assertNull(replacedRow(slot(replacement = 10), a, d).upcomingSlotWeightKg(planned, UnitSystem.METRIC))

        // An unreplaced slot shows the plan's weight.
        val plain = ExerciseWithSets(WorkoutExerciseKey.Planned(41), a, emptyList(), planTarget = slot())
        assertEquals(100.0, plain.upcomingSlotWeightKg(PlannedSet(reps = 8, weightKg = 100.0), UnitSystem.METRIC)!!, 0.0)
    }

    @Test
    fun `Quelle der Werte von B nennt nie den Plan`() {
        val planned = PlannedSet(reps = 8, weightKg = 100.0)
        val separate = replacedRow(slot(replacement = 8, counts = false), a, b, countsForHistory = false)
        assertNull(separate.planSlotValueSource(separate.planSlotDraft(planned, UnitSystem.METRIC)))

        val previous = PreviousExerciseSessionUi(
            sessionId = 50,
            sessionStart = LocalDateTime.of(2026, 11, 1, 18, 0),
            sets = listOf(set(90, 8, null, weightKg = 40.0)),
            lastWorkSetWeightKg = 40.0
        )
        val withHistory = replacedRow(slot(replacement = 8), a, b, previousSession = previous)
        assertEquals(
            R.string.workout_value_source_last_workout,
            withHistory.planSlotValueSource(withHistory.planSlotDraft(planned, UnitSystem.METRIC))
        )
        val afterSet = separate.copy(sets = listOf(set(2, 8, null, weightKg = 22.5)))
        assertEquals(
            R.string.workout_value_source_last_set,
            afterSet.planSlotValueSource(afterSet.planSlotDraft(planned, UnitSystem.METRIC))
        )

        val plain = ExerciseWithSets(WorkoutExerciseKey.Planned(41), a, emptyList(), planTarget = slot())
        assertEquals(R.string.workout_value_source_plan, plain.planSlotValueSource(plain.planSlotDraft(planned, UnitSystem.METRIC)))
    }

    @Test
    fun `Vorher-Zeile zaehlt nur die Arbeitssaetze von A`() {
        val warmupOnly = replacedRow(slot(sets = 3), a, b, priorSets = listOf(set(1, 7, 41, SetType.WARMUP)))
        assertEquals(0, warmupOnly.priorWorkSetCount())

        val mixed = replacedRow(
            slot(sets = 3), a, b,
            priorSets = listOf(set(1, 7, 41, SetType.WARMUP), set(2, 7, 41), set(3, 7, 41, SetType.DROP_SET))
        )
        assertEquals(2, mixed.priorWorkSetCount())

        assertEquals(0, ExerciseWithSets(WorkoutExerciseKey.AdHoc(13), e13, listOf(set(4, 13, null))).priorWorkSetCount())
    }

    @Test
    fun `Hinweis zaehlt nicht zum Verlauf auf ersetztem Platz und auf freier Zeile mit gekennzeichneten Saetzen`() {
        assertTrue(replacedRow(slot(replacement = 8, counts = false), a, b, countsForHistory = false).showsHistoryExclusionNote())
        assertFalse(replacedRow(slot(replacement = 8), a, b).showsHistoryExclusionNote())

        // After "back to A" or a swap on to C, B's sets stand as an added exercise and keep their flag.
        val leftSlot = ExerciseWithSets(WorkoutExerciseKey.AdHoc(8), b, listOf(set(5, 8, null, excluded = true)))
        assertTrue(leftSlot.showsHistoryExclusionNote())
        assertFalse(ExerciseWithSets(WorkoutExerciseKey.AdHoc(8), b, listOf(set(5, 8, null))).showsHistoryExclusionNote())
        assertFalse(ExerciseWithSets(WorkoutExerciseKey.AdHoc(8), b, emptyList()).showsHistoryExclusionNote())
    }

    @Test
    fun `createdExerciseHandling`() {
        assertEquals(CreatedExerciseHandling.TICK, createdExerciseHandling(singleSelection = false, offered = true))
        assertEquals(CreatedExerciseHandling.SELECT_AND_CLOSE, createdExerciseHandling(singleSelection = true, offered = true))
        assertNull(createdExerciseHandling(singleSelection = true, offered = false))
    }

    @Test
    fun `the volume leaves warm-ups out, as the history does`() {
        val row = ExerciseWithSets(
            key = WorkoutExerciseKey.AdHoc(7),
            exercise = a,
            sets = listOf(
                set(1, 7, null, SetType.WARMUP, reps = 10, weightKg = 40.0),
                set(2, 7, null, SetType.NORMAL, reps = 5, weightKg = 100.0),
                set(3, 7, null, SetType.FAILURE, reps = 4, weightKg = 100.0),
                set(4, 7, null, SetType.BACKOFF, reps = 10, weightKg = 50.0)
            )
        )
        assertEquals(1_400.0, listOf(row).loggedVolumeKg(), 0.0)
        assertEquals(1_400.0, row.sets.workVolumeKg(), 0.0)
        // The number of sets keeps them.
        assertEquals(4, listOf(row).loggedSetCount())
    }

    @Test
    fun `an exercise with two cards counts once in the summary`() {
        // "5/3/1 mit 5×10" has the press twice: as part 1 and as part 2.
        val press = listOf(41L, 42L).map { id ->
            ExerciseWithSets(WorkoutExerciseKey.Planned(id), a, listOf(set(id, 7, id)), planTarget = slot(id = id))
        }
        val other = ExerciseWithSets(WorkoutExerciseKey.AdHoc(13), e13, listOf(set(3, 13, null)))
        val open = ExerciseWithSets(WorkoutExerciseKey.AdHoc(12), e12, emptyList())
        assertEquals(2, (press + other + open).trainedExerciseCount())
    }
}
