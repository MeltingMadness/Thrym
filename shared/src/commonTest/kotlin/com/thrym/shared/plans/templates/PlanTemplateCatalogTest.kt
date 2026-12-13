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
            "ppl_3" to listOf("push" to 6, "pull" to 6, "legs" to 6),
            "ppl_kurzhantel" to listOf("push" to 5, "pull" to 6, "legs" to 5),
            "bodyweight" to listOf("full_body" to 9),
            "ok_uk_4" to listOf("lower" to 6, "upper" to 6),
            "phul" to listOf("upper_power" to 7, "lower_power" to 5, "upper_hypertrophy" to 7, "lower_hypertrophy" to 6),
            "po_beine_4" to listOf("lower_a" to 5, "upper_a" to 5, "lower_b" to 4, "upper_b" to 5),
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

    /** Their weight follows the strength day, so only they go without suggestions. */
    @Test
    fun onlyTheSpeedSetsOfPhatAreManual() {
        val manual = PlanTemplateCatalog.templates.flatMap { template ->
            template.workouts.flatMap { workout ->
                workout.exercises.filter { it.scheme == PlanTemplateScheme.MANUAL }
                    .map { "${template.id}/${workout.dayCode}/${it.exerciseName} ${it.sets}x${it.minReps}" }
            }
        }

        assertEquals(
            listOf(
                "phat/back_shoulders/Langhantelrudern 6x3",
                "phat/legs_hypertrophy/Kniebeuge (Langhantel) 6x3",
                "phat/chest_arms/Bankdrücken (Kurzhantel) 6x3",
            ),
            manual,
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
