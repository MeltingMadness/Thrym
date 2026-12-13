package com.thrym.shared.plans.templates

import com.thrym.shared.backup.BackupWorkoutSet
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.store.DefaultExerciseCatalog
import com.thrym.shared.store.SharedStatePersistence
import com.thrym.shared.store.SharedStateStore
import com.thrym.shared.trainingmax.ProgramException
import com.thrym.shared.trainingmax.TrainingMaxChange
import com.thrym.shared.trainingmax.TrainingPrograms
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The three percentage programs from adding the template to the weights of the started workouts. */
class PlanTemplateTrainingMaxTest {
    private var now = 1_800_000_000_000L
    private val store = SharedStateStore(
        persistence = object : SharedStatePersistence {
            var value: String? = null
            override fun read(): String? = value
            override fun writeAtomically(serialized: String) {
                value = serialized
            }
        },
        seedExercises = DefaultExerciseCatalog.exercises(),
        nowEpochMillis = { now },
    )
    private val data get() = store.snapshot()

    /** As the iOS bridge does it; Android stores the same rows. Returns the plans in training order. */
    private suspend fun install(templateId: String, unit: UnitSystem = UnitSystem.METRIC): List<Long> {
        val template = assertNotNull(PlanTemplateCatalog.find(templateId))
        val names = PlanTemplateNames(templateId, template.workouts.associate { it.dayCode to it.dayCode })
        store.transact { current ->
            TrainingPrograms.withAdvancedWeeks(PlanTemplateInstaller.install(current, templateId, names, unit, now).payload, now)
        }
        now += MINUTE
        return data.metaPlanItems.sortedBy { it.orderIndex }.map { it.trainingPlanId }
    }

    private fun idOf(name: String) = data.exercises.single { it.name == name }.id

    private suspend fun setTrainingMaxes(vararg values: Pair<String, Double>) =
        store.setTrainingMaxes(values.associate { (name, kg) -> idOf(name) to kg })

    /** Starts the plan and returns the weights per card that has percentages. */
    private suspend fun start(planId: Long, unit: UnitSystem = UnitSystem.METRIC): Pair<Long, List<List<Double>>> {
        val session = store.startWorkout("Training", planId, unit = unit)
        return session to data.workoutPlanTargets.filter { it.sessionId == session && it.setTargets.isNotEmpty() }
            .sortedBy { it.orderIndex }
            .map { card -> card.setTargets.map { it.weightKg } }
    }

    /** Does every set with exactly the planned reps. */
    private suspend fun finish(session: Long) {
        data.workoutPlanTargets.filter { it.sessionId == session }.forEach { card ->
            card.setTargets.forEachIndexed { index, set ->
                store.addSet(
                    BackupWorkoutSet(
                        0, session, card.exerciseId, index + 1, set.reps, set.weightKg, "NORMAL", now,
                        planTargetSnapshotId = card.id,
                    ),
                )
            }
        }
        now += MINUTE
        store.finishWorkout(session)
        now += MINUTE
    }

    private val fiveThreeOneMaxes = arrayOf(SQUAT to 90.0, BENCH to 55.0, DEADLIFT to 107.5, PRESS to 45.0)

    @Test
    fun theFirstStartNamesTheMissingTrainingMaxes() = runTest {
        val (squatDay, deadliftDay) = install("fuenf_drei_eins_einsteiger")

        val preparation = TrainingPrograms.prepareStart(data, squatDay, null, null, now)
        assertEquals(listOf(idOf(SQUAT), idOf(BENCH)), preparation.missingExerciseIds)
        assertEquals(Triple(1, 3, 1), Triple(preparation.week, preparation.weekCount, preparation.cycle))
        assertEquals(
            listOf(idOf(DEADLIFT), idOf(PRESS)),
            assertFailsWith<ProgramException> { store.startWorkout("Training", deadliftDay) }.exerciseIds,
        )
    }

    /** The second exercises of nSuns ask for the lift they refer to and not for themselves. */
    @Test
    fun theFirstStartOfNsunsAsksForTheReferredLifts() = runTest {
        val plans = install("nsuns_4")

        assertEquals(
            listOf(listOf(BENCH, PRESS), listOf(SQUAT, DEADLIFT), listOf(BENCH), listOf(DEADLIFT, SQUAT)),
            plans.map { plan ->
                TrainingPrograms.prepareStart(data, plan, null, null, now).missingExerciseIds
                    .map { id -> data.exercises.single { it.id == id }.name }
            },
        )
    }

    @Test
    fun theBeginnerProgramRunsItsThreeWeeksAndSuggestsMore() = runTest {
        val plans = install("fuenf_drei_eins_einsteiger")
        setTrainingMaxes(*fiveThreeOneMaxes)
        val squat = listOf(
            listOf(57.5, 67.5, 77.5) + List(5) { 57.5 },
            listOf(62.5, 72.5, 80.0) + List(5) { 62.5 },
            listOf(67.5, 77.5, 85.0) + List(5) { 67.5 },
        )
        val bench = listOf(
            listOf(35.0, 42.5, 47.5) + List(5) { 35.0 },
            listOf(37.5, 45.0, 50.0) + List(5) { 37.5 },
            listOf(42.5, 47.5, 52.5) + List(5) { 42.5 },
        )
        val deadlift = listOf(
            listOf(70.0, 80.0, 92.5) + List(5) { 70.0 },
            listOf(75.0, 85.0, 97.5) + List(5) { 75.0 },
            listOf(80.0, 92.5, 102.5) + List(5) { 80.0 },
        )
        val press = listOf(
            listOf(30.0, 35.0, 37.5) + List(5) { 30.0 },
            listOf(32.5, 35.0, 40.0) + List(5) { 32.5 },
            listOf(35.0, 37.5, 42.5) + List(5) { 35.0 },
        )

        for (week in 0..2) {
            val expected = listOf(listOf(squat[week], bench[week]), listOf(deadlift[week], press[week]), listOf(bench[week], squat[week]))
            plans.forEachIndexed { day, plan ->
                val (session, weights) = start(plan)
                assertEquals(expected[day], weights, "week ${week + 1}, day ${day + 1}")
                finish(session)
            }
        }

        val status = TrainingPrograms.statuses(data).single()
        assertEquals(2 to 1, status.cycle to status.week)
        val suggestions = TrainingPrograms.openSuggestions(data, UnitSystem.METRIC).map { it.suggestion }
        assertTrue(suggestions.all { it.suggested == TrainingMaxChange.INCREASE })
        assertEquals(
            mapOf(idOf(SQUAT) to 95.0, idOf(BENCH) to 57.5, idOf(DEADLIFT) to 112.5, idOf(PRESS) to 47.5),
            suggestions.associate { it.exerciseId to it.suggestedKg },
        )
    }

    @Test
    fun theVolumeProgramHasItsFiveByTenAsACardOfItsOwn() = runTest {
        val plans = install("fuenf_drei_eins_volumen")
        setTrainingMaxes(*fiveThreeOneMaxes)
        val program = data.metaTrainingPlans.single().id

        val topSets = listOf(
            listOf(listOf(30.0, 35.0, 37.5), listOf(70.0, 80.0, 92.5), listOf(35.0, 42.5, 47.5), listOf(57.5, 67.5, 77.5)),
            listOf(listOf(32.5, 35.0, 40.0), listOf(75.0, 85.0, 97.5), listOf(37.5, 45.0, 50.0), listOf(62.5, 72.5, 80.0)),
            listOf(listOf(35.0, 37.5, 42.5), listOf(80.0, 92.5, 102.5), listOf(42.5, 47.5, 52.5), listOf(67.5, 77.5, 85.0)),
        )
        val volume = listOf(22.5, 55.0, 27.5, 45.0)
        topSets.forEachIndexed { week, days ->
            store.setProgramWeek(program, week + 1)
            now += MINUTE
            plans.forEachIndexed { day, plan ->
                val resolved = TrainingPrograms.resolveStart(data, plan, program, null, UnitSystem.METRIC, now).exercises
                assertEquals(
                    listOf(days[day], List(5) { volume[day] }),
                    resolved.filter { it.setTargets.isNotEmpty() }.map { card -> card.setTargets.map { it.weightKg } },
                    "week ${week + 1}, day ${day + 1}",
                )
            }
        }
    }

    @Test
    fun nsunsCalculatesTheSecondExercisesWithTheReferredLifts() = runTest {
        val plans = install("nsuns_4")
        setTrainingMaxes(SQUAT to 127.5, DEADLIFT to 162.5, BENCH to 90.0, PRESS to 55.0)

        val weights = plans.map { plan -> start(plan).also { (session, _) -> finish(session) }.second }

        assertEquals(
            listOf(
                listOf(
                    listOf(57.5, 67.5, 77.5, 77.5, 77.5, 72.5, 67.5, 62.5, 57.5),
                    listOf(27.5, 32.5) + List(6) { 37.5 },
                ),
                listOf(
                    listOf(95.0, 107.5, 120.0, 115.0, 107.5, 102.5, 95.0, 90.0, 82.5),
                    listOf(82.5, 97.5) + List(6) { 115.0 },
                ),
                listOf(
                    listOf(67.5, 77.5, 85.0, 80.0, 77.5, 72.5, 67.5, 62.5, 57.5),
                    listOf(35.0, 45.0) + List(6) { 55.0 },
                ),
                listOf(
                    listOf(122.5, 137.5, 155.0, 147.5, 137.5, 130.0, 122.5, 115.0, 105.0),
                    listOf(45.0, 57.5) + List(6) { 70.0 },
                ),
            ),
            weights,
        )
        // One rep in the 1+ sets keeps the training max; the press has none and goes by all its sets.
        val suggestion = TrainingPrograms.openSuggestions(data, UnitSystem.METRIC).single().suggestion
        assertEquals(idOf(PRESS) to 57.5, suggestion.exerciseId to suggestion.suggestedKg)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val SQUAT = "Kniebeuge (Langhantel)"
        const val BENCH = "Bankdrücken (Langhantel)"
        const val DEADLIFT = "Kreuzheben"
        const val PRESS = "Schulterdrücken (Langhantel)"
    }
}
