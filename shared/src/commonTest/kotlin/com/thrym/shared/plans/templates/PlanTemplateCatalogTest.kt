package com.thrym.shared.plans.templates

import com.thrym.shared.catalog.BuiltInExerciseNameTable
import com.thrym.shared.plans.PlanRestTime
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanTemplateCatalogTest {

    private fun template(id: String) = assertNotNull(PlanTemplateCatalog.find(id), id)

    private fun exercise(templateId: String, dayCode: String, name: String) =
        template(templateId).workouts.single { it.dayCode == dayCode }.exercises.single { it.exerciseName == name }

    /** Day codes are the link to the texts of both platforms; they must not change. */
    @Test
    fun listsTheProgramsWithTheirDaysAndExerciseCounts() {
        val expected = listOf(
            "ganzkoerper_2" to listOf("workout_a" to 4, "workout_b" to 4),
            "ganzkoerper_3" to listOf("workout_a" to 6, "workout_b" to 6, "workout_c" to 7),
            "fuenf_mal_fuenf" to listOf("workout_a" to 3, "workout_b" to 3),
            "wkm" to listOf("te_1" to 3, "te_2" to 3),
            "gzclp" to listOf("day_1" to 3, "day_2" to 3, "day_3" to 3, "day_4" to 3),
            "fuenf_drei_eins_einsteiger" to listOf("day_1" to 5, "day_2" to 5, "day_3" to 5),
            "ppl_3" to listOf("push" to 6, "pull" to 6, "legs" to 6),
            "ppl_kurzhantel" to listOf("push" to 5, "pull" to 6, "legs" to 5),
            "bodyweight" to listOf("full_body" to 9),
            "ok_uk_4" to listOf("lower" to 6, "upper" to 6),
            "phul" to listOf("upper_power" to 7, "lower_power" to 5, "upper_hypertrophy" to 7, "lower_hypertrophy" to 6),
            "po_beine_4" to listOf("lower_a" to 5, "upper_a" to 5, "lower_b" to 4, "upper_b" to 5),
            "fuenf_drei_eins_volumen" to listOf("press" to 3, "deadlift" to 3, "bench" to 3, "squat" to 3),
            "nsuns_4" to listOf("day_1" to 2, "day_2" to 2, "day_3" to 2, "day_4" to 2),
            "ppl_ok_uk_5" to listOf("push" to 5, "pull" to 5, "legs" to 5, "upper" to 6, "lower" to 6),
            "phat" to listOf(
                "upper_power" to 8, "lower_power" to 7, "back_shoulders" to 8, "legs_hypertrophy" to 9, "chest_arms" to 10,
            ),
            "split_5" to listOf("chest" to 5, "back" to 5, "shoulders" to 5, "legs" to 6, "arms" to 6),
            "ppl_6" to listOf("pull_a" to 6, "push_a" to 7, "legs_a" to 5, "pull_b" to 6, "push_b" to 7, "legs_b" to 5),
            "arnold_6" to listOf("chest_back" to 7, "shoulders_arms" to 8, "legs" to 6),
        )

        assertEquals(
            expected,
            PlanTemplateCatalog.templates.map { template ->
                template.id to template.workouts.map { it.dayCode to it.exercises.size }
            },
        )
        assertNull(PlanTemplateCatalog.find("unknown"))
    }

    @Test
    fun everyExerciseIsBuiltInAndItsTargetsAreOnesTheEditorOffers() {
        val builtIn = DefaultExerciseCatalog.exercises().map { it.name }.toSet()
        for (template in PlanTemplateCatalog.templates) {
            assertEquals(template.workouts.size, template.workouts.map { it.dayCode }.distinct().size, template.id)
            for (workout in template.workouts) {
                for (exercise in workout.exercises) {
                    val label = "${template.id}/${workout.dayCode}/${exercise.exerciseName}"
                    assertTrue(exercise.exerciseName in builtIn, label)
                    assertNotNull(BuiltInExerciseNameTable.forCanonicalName(exercise.exerciseName), label)
                    assertTrue(PlanRestTime.isValid(exercise.restSeconds), label)
                    assertTrue(exercise.sets in 1..10 && exercise.minReps in 1..exercise.maxReps, label)
                }
            }
        }
    }

    /** The plan editor only knows runs of at least two exercises, numbered 1, 2, … in order. */
    @Test
    fun supersetsAreNumberedRuns() {
        for (template in PlanTemplateCatalog.templates) {
            for (workout in template.workouts) {
                val groups = workout.exercises.mapNotNull { it.supersetGroup }
                assertEquals(groups.sorted(), groups, "${template.id}/${workout.dayCode}")
                assertEquals((1..groups.distinct().size).toList(), groups.distinct(), "${template.id}/${workout.dayCode}")
                for (group in groups.distinct()) {
                    val positions = workout.exercises.indices.filter { workout.exercises[it].supersetGroup == group }
                    assertTrue(positions.size >= 2, "${template.id}/${workout.dayCode}")
                    assertEquals((positions.first()..positions.last()).toList(), positions)
                }
            }
        }
        assertEquals(
            listOf(1, 1, 2, 2, 3, 3, null, null, null),
            template("bodyweight").workouts.single().exercises.map { it.supersetGroup },
        )
    }

    @Test
    fun theSchemeFollowsFromTheReps() {
        assertEquals(PlanTemplateScheme.DOUBLE, exercise("ganzkoerper_2", "workout_a", "Kniebeuge (Langhantel)").scheme)
        assertEquals(PlanTemplateScheme.LINEAR, exercise("fuenf_mal_fuenf", "workout_b", "Kreuzheben").scheme)
        val t3 = exercise("gzclp", "day_1", "Latzug breit")
        assertEquals(PlanTemplateScheme.TOTAL_REPS, t3.scheme)
        assertEquals(55, t3.totalRepsTarget)
    }

    /** Their weight follows another workout or a training max that another card decides about. */
    @Test
    fun onlySetsThatFollowAnotherWeightAreManual() {
        val manual = PlanTemplateCatalog.templates.flatMap { template ->
            template.workouts.flatMap { workout ->
                workout.exercises.filter { it.scheme == PlanTemplateScheme.MANUAL }
                    .map { "${template.id}/${workout.dayCode}/${it.exerciseName} ${it.sets}x${it.minReps}" }
            }
        }

        assertEquals(
            listOf(
                "fuenf_drei_eins_volumen/press/Schulterdrücken (Langhantel) 5x10",
                "fuenf_drei_eins_volumen/deadlift/Kreuzheben 5x10",
                "fuenf_drei_eins_volumen/bench/Bankdrücken (Langhantel) 5x10",
                "fuenf_drei_eins_volumen/squat/Kniebeuge (Langhantel) 5x10",
                "nsuns_4/day_1/Bankdrücken (Langhantel) 9x8",
                "nsuns_4/day_2/Sumo Kreuzheben 8x5",
                "nsuns_4/day_3/Enges Bankdrücken 8x6",
                "nsuns_4/day_4/Frontkniebeuge 8x5",
                "phat/back_shoulders/Langhantelrudern 6x3",
                "phat/legs_hypertrophy/Kniebeuge (Langhantel) 6x3",
                "phat/chest_arms/Bankdrücken (Kurzhantel) 6x3",
            ),
            manual,
        )
    }

    @Test
    fun onlyTheThreeProgramsUseATrainingMax() {
        assertEquals(
            listOf("fuenf_drei_eins_einsteiger", "fuenf_drei_eins_volumen", "nsuns_4"),
            PlanTemplateCatalog.templates.filter { it.usesTrainingMax }.map { it.id },
        )
    }

    /** Reps@percent: "5@65", "5x5@65" for several equal sets, "5+@85" for an open-ended one. */
    private fun PlanTemplateExercise.weekTexts(): List<Pair<Int?, String>> = weeks.map { week ->
        week.number to week.groups.joinToString(" ") { (count, set) ->
            (if (count > 1) "${count}x" else "") + "${set.reps}${if (set.amrap) "+" else ""}@${set.percent.toInt()}"
        }
    }

    @Test
    fun thePreviewReadsTheSetsByWeek() {
        val beginner = template("fuenf_drei_eins_einsteiger").workouts.flatMap { it.exercises }
            .filter { it.scheme == PlanTemplateScheme.TM_CYCLE }
        assertEquals(6, beginner.size)
        for (exercise in beginner) {
            assertEquals(
                listOf<Pair<Int?, String>>(
                    1 to "5@65 5@75 5+@85 5x5@65",
                    2 to "3@70 3@80 3+@90 5x5@70",
                    3 to "5@75 3@85 1+@95 5x5@75",
                ),
                exercise.weekTexts(),
            )
            assertEquals(8, exercise.sets)
        }

        val (main, volume, assistance) = template("fuenf_drei_eins_volumen").workouts.single { it.dayCode == "squat" }.exercises
        assertEquals(
            listOf<Pair<Int?, String>>(1 to "5@65 5@75 5+@85", 2 to "3@70 3@80 3+@90", 3 to "5@75 3@85 1+@95"),
            main.weekTexts(),
        )
        assertEquals(listOf(null to "5x10@50"), volume.weekTexts())
        assertTrue(assistance.weeks.isEmpty())
    }

    @Test
    fun nsunsHasTheSetsOfTheFourDayVersion() {
        val lines = template("nsuns_4").workouts.flatMap { it.exercises }.map { exercise ->
            val sets = exercise.weekTexts().single()
            assertNull(sets.first)
            "${exercise.exerciseName} ${exercise.scheme}${exercise.trainingMaxOf?.let { " of $it" }.orEmpty()}: ${sets.second}"
        }

        assertEquals(
            listOf(
                "Bankdrücken (Langhantel) MANUAL: 8@65 6@75 3x4@85 5@80 6@75 7@70 8+@65",
                "Schulterdrücken (Langhantel) TM_AMRAP: 6@50 5@60 3@70 5@70 7@70 4@70 6@70 8@70",
                "Kniebeuge (Langhantel) TM_AMRAP: 5@75 3@85 1+@95 3@90 3@85 3@80 5@75 5@70 5+@65",
                "Sumo Kreuzheben MANUAL of Kreuzheben: 5@50 5@60 3@70 5@70 7@70 4@70 6@70 8@70",
                "Bankdrücken (Langhantel) TM_AMRAP: 5@75 3@85 1+@95 3@90 5@85 3@80 5@75 3@70 5+@65",
                "Enges Bankdrücken MANUAL of Bankdrücken (Langhantel): 6@40 5@50 3@60 5@60 7@60 4@60 6@60 8@60",
                "Kreuzheben TM_AMRAP: 5@75 3@85 1+@95 3@90 3@85 3@80 3@75 3@70 3+@65",
                "Frontkniebeuge MANUAL of Kniebeuge (Langhantel): 5@35 5@45 3@55 5@55 7@55 4@55 6@55 8@55",
            ),
            lines,
        )
    }

    @Test
    fun theDayFilterCountsEveryNumberOfARange() {
        fun idsFor(days: Int) = PlanTemplateCatalog.templates.filter { it.suitsDaysPerWeek(days) }.map { it.id }

        assertEquals(listOf("ganzkoerper_2", "ok_uk_4"), idsFor(2))
        assertEquals(listOf("ppl_3", "ppl_kurzhantel", "ppl_ok_uk_5", "phat", "split_5", "arnold_6"), idsFor(5))
        assertEquals(listOf("ppl_3", "ppl_kurzhantel", "ppl_6", "arnold_6"), idsFor(6))
        assertEquals(listOf("bodyweight"), PlanTemplateCatalog.templates.filterNot { it.isMetaPlan }.map { it.id })
    }
}
