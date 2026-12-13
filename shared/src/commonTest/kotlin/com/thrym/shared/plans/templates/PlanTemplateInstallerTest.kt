package com.thrym.shared.plans.templates

import com.thrym.shared.backup.BackupExercise
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.BackupProgressionConfig
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.model.UnitSystem
import com.thrym.shared.plans.MetaPlanNames
import com.thrym.shared.store.DefaultExerciseCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanTemplateInstallerTest {

    private val catalog = DefaultExerciseCatalog.exercises()
    private val now = 1_800_000_000_000L
    private val fiveByFive = PlanTemplateNames("5×5 Full Body", mapOf("workout_a" to "Workout A", "workout_b" to "Workout B"))

    private fun payload(exercises: List<BackupExercise> = catalog) = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0,
        exercises = exercises,
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = emptyList(),
        planExercises = emptyList(),
        personalRecords = emptyList(),
    )

    private fun installFiveByFive(current: BackupPayloadV1 = payload(), unit: UnitSystem = UnitSystem.METRIC) =
        PlanTemplateInstaller.install(current, "fuenf_mal_fuenf", fiveByFive, unit, now)

    private fun namesFor(template: PlanTemplate) =
        PlanTemplateNames("Title ${template.id}", template.workouts.associate { it.dayCode to "Day ${it.dayCode}" })

    private fun assertValid(payload: BackupPayloadV1) {
        val result = BackupPayloadValidator.validate(payload, CURRENT_BACKUP_SCHEMA_VERSION)
        assertTrue(result.isValid, result.errors.joinToString())
    }

    /** The exercise the first squat of the installed 5×5 plan points to. */
    private fun PlanTemplateInstallResult.squat(): BackupExercise =
        payload.exercises.single { it.id == planExercises.first().exerciseId }

    @Test
    fun everyTemplateAddsAValidGraphInBothUnits() {
        for (unit in UnitSystem.entries) {
            var current = payload()
            for (template in PlanTemplateCatalog.templates) {
                val result = PlanTemplateInstaller.install(current, template.id, namesFor(template), unit, now)

                assertValid(result.payload)
                assertEquals(catalog, result.payload.exercises, template.id)
                assertEquals(template.workouts.size, result.trainingPlans.size, template.id)
                assertEquals(template.workouts.sumOf { it.exercises.size }, result.planExercises.size, template.id)
                assertEquals(template.isMetaPlan, result.metaPlan != null, template.id)
                assertEquals(current.trainingPlans + result.trainingPlans, result.payload.trainingPlans)
                assertEquals(current.planExercises + result.planExercises, result.payload.planExercises)
                current = result.payload
            }
            assertEquals(18, current.metaTrainingPlans.size)
            assertEquals(65, current.trainingPlans.size)
        }
    }

    @Test
    fun severalWorkoutsBecomeAMetaPlanInOrder() {
        val result = installFiveByFive()

        assertEquals("5×5 Full Body", result.title)
        assertEquals(listOf("5×5 Full Body · Workout A", "5×5 Full Body · Workout B"), result.trainingPlans.map { it.name })
        val metaPlan = assertNotNull(result.metaPlan)
        assertEquals(result.trainingPlans.map { it.id }, result.metaPlanItems.map { it.trainingPlanId })
        assertEquals(listOf(0, 1), result.metaPlanItems.map { it.orderIndex })
        assertTrue(result.metaPlanItems.all { it.metaPlanId == metaPlan.id })
        // Newest first, as Android lists plans, reads A, B.
        assertTrue(result.trainingPlans[0].createdAt > result.trainingPlans[1].createdAt)

        val squat = result.planExercises.first()
        assertEquals("Kniebeuge (Langhantel)", result.squat().name)
        assertEquals(listOf(5, 5, 180), listOf(squat.targetSets, squat.targetReps, squat.restSeconds))
        assertEquals(0.0, squat.targetWeightKg)
        assertEquals(
            BackupProgressionConfig(
                scheme = "LINEAR",
                incrementValue = 5.0,
                incrementUnit = "METRIC",
                incrementKg = 5.0,
                stallThreshold = 3,
                ruleRevision = 2,
            ),
            squat.progression,
        )
    }

    @Test
    fun aSingleWorkoutBecomesAPlainPlan() {
        val result = PlanTemplateInstaller.install(
            payload(), "bodyweight", PlanTemplateNames("Bodyweight", emptyMap()), UnitSystem.METRIC, now,
        )

        assertNull(result.metaPlan)
        assertTrue(result.payload.metaPlanItems.isEmpty())
        assertEquals(listOf("Bodyweight"), result.trainingPlans.map { it.name })
        assertEquals(listOf(1, 1, 2, 2, 3, 3, null, null, null), result.planExercises.map { it.supersetGroupId })
        val pullUp = result.planExercises.first()
        assertEquals("DOUBLE", pullUp.progression.scheme)
        assertEquals(listOf(5, 5, 8), listOf(pullUp.targetReps, pullUp.progression.minReps, pullUp.progression.maxReps))
    }

    @Test
    fun theStepFollowsTheUnit() {
        val plan = installFiveByFive(unit = UnitSystem.IMPERIAL).planExercises

        assertEquals(listOf(10.0, 5.0, 5.0), plan.take(3).map { it.progression.incrementValue })
        assertTrue(plan.all { it.progression.incrementUnit == "IMPERIAL" })
        assertEquals(4.5359, plan.first().progression.incrementKg!!, 0.0001)
    }

    @Test
    fun theThirdTierOfGzclpProgressesByTotalReps() {
        val template = assertNotNull(PlanTemplateCatalog.find("gzclp"))
        val plan = PlanTemplateInstaller.install(payload(), "gzclp", namesFor(template), UnitSystem.METRIC, now).planExercises
        val t3 = plan[2]

        assertEquals("TOTAL_REPS", t3.progression.scheme)
        assertEquals(55L, t3.progression.targetTotalReps)
        assertEquals(listOf(3, 15), listOf(t3.targetSets, t3.targetReps))
        // 3 x 15 as planned stays below 55 and counts as a miss; the first two tiers keep 3.
        assertEquals(listOf(3, 3, 6), plan.take(3).map { it.progression.stallThreshold })
    }

    @Test
    fun theSpeedSetsOfPhatAreStoredWithoutProgression() {
        val template = assertNotNull(PlanTemplateCatalog.find("phat"))
        val plan = PlanTemplateInstaller.install(payload(), "phat", namesFor(template), UnitSystem.METRIC, now).planExercises

        val manual = plan.filter { it.progression.scheme == "MANUAL" }
        assertEquals(List(3) { listOf(6, 3, 90) }, manual.map { listOf(it.targetSets, it.targetReps, it.restSeconds) })
        assertTrue(manual.all { it.progression == BackupProgressionConfig() })
    }

    @Test
    fun percentagesAreStoredWithTheRuleOfTheirProgram() {
        fun rules(id: String, unit: UnitSystem = UnitSystem.METRIC): List<String> {
            val template = assertNotNull(PlanTemplateCatalog.find(id))
            val result = PlanTemplateInstaller.install(payload(), id, namesFor(template), unit, now)
            assertTrue(result.planExercises.all { it.targetWeightKg == 0.0 && it.setTargets.all { set -> set.weightKg == 0.0 } })
            return result.planExercises.filter { it.setTargets.isNotEmpty() }.map { row ->
                val rule = row.progression
                val name = result.payload.exercises.single { it.id == row.exerciseId }.name.substringBefore(" (")
                if (rule == BackupProgressionConfig()) name else "$name ${rule.scheme} ${rule.incrementValue} ${rule.stallThreshold}"
            }
        }

        assertEquals(
            listOf(
                "Kniebeuge TM_CYCLE 5.0 2", "Bankdrücken TM_CYCLE 2.5 2",
                "Kreuzheben TM_CYCLE 5.0 2", "Schulterdrücken TM_CYCLE 2.5 2",
                "Bankdrücken TM_CYCLE 2.5 2", "Kniebeuge TM_CYCLE 5.0 2",
            ),
            rules("fuenf_drei_eins_einsteiger"),
        )
        assertEquals(
            listOf(
                "Schulterdrücken TM_CYCLE 5.0 2", "Schulterdrücken",
                "Kreuzheben TM_CYCLE 10.0 2", "Kreuzheben",
                "Bankdrücken TM_CYCLE 5.0 2", "Bankdrücken",
                "Kniebeuge TM_CYCLE 10.0 2", "Kniebeuge",
            ),
            rules("fuenf_drei_eins_volumen", UnitSystem.IMPERIAL),
        )
        assertEquals(
            listOf(
                "Bankdrücken", "Schulterdrücken TM_AMRAP 2.5 3",
                "Kniebeuge TM_AMRAP 2.5 3", "Sumo Kreuzheben",
                "Bankdrücken TM_AMRAP 2.5 3", "Enges Bankdrücken",
                "Kreuzheben TM_AMRAP 2.5 3", "Frontkniebeuge",
            ),
            rules("nsuns_4"),
        )
    }

    /** The deadlift is only referred to on day 2 and gets its row there, before day 4 uses it. */
    @Test
    fun aReferencePointsToTheExerciseThatWasAdded() {
        val template = assertNotNull(PlanTemplateCatalog.find("nsuns_4"))
        val result = PlanTemplateInstaller.install(
            payload(catalog.filter { it.name != "Kreuzheben" }), "nsuns_4", namesFor(template), UnitSystem.METRIC, now,
        )

        assertValid(result.payload)
        val deadlift = result.addedExercises.single()
        assertEquals("Kreuzheben", deadlift.name)
        val sumo = result.planExercises[3]
        assertEquals(setOf<Long?>(deadlift.id), sumo.setTargets.map { it.percentOfExerciseId }.toSet())
        assertEquals(deadlift.id, result.planExercises[6].exerciseId)
    }

    @Test
    fun aSecondCopyIsNumberedAtTheTitle() {
        val template = assertNotNull(PlanTemplateCatalog.find("fuenf_mal_fuenf"))
        val first = installFiveByFive()
        val second = installFiveByFive(first.payload)

        assertValid(second.payload)
        assertEquals("5×5 Full Body (2)", second.title)
        assertEquals(
            listOf("5×5 Full Body (2) · Workout A", "5×5 Full Body (2) · Workout B"),
            second.trainingPlans.map { it.name },
        )
        assertEquals("Workout A", MetaPlanNames.subPlanTitle(second.trainingPlans[0].name, second.title))
        assertEquals("5×5 Full Body (3)", installFiveByFive(second.payload).title)

        assertFalse(PlanTemplateInstaller.isTitleTaken(template, fiveByFive, listOf("5×5 Full Body (2)")))
        assertTrue(PlanTemplateInstaller.isTitleTaken(template, fiveByFive, listOf(" 5×5 full body")))
    }

    /** Deleting a meta-plan can leave its plans behind. A new copy must not mix with them. */
    @Test
    fun leftoverPlansOfADeletedMetaPlanAlsoNumberTheTitle() {
        val template = assertNotNull(PlanTemplateCatalog.find("fuenf_mal_fuenf"))
        val leftover = installFiveByFive().payload.copy(metaTrainingPlans = emptyList(), metaPlanItems = emptyList())

        assertTrue(PlanTemplateInstaller.isTitleTaken(template, fiveByFive, leftover.trainingPlans.map { it.name }))
        val result = installFiveByFive(leftover)
        assertEquals("5×5 Full Body (2)", result.title)
        assertTrue(result.trainingPlans.all { it.name.startsWith("5×5 Full Body (2) · ") })
    }

    @Test
    fun aDeletedBuiltInComesBackOnce() {
        val result = installFiveByFive(payload(catalog.filter { it.name != "Kniebeuge (Langhantel)" }))

        assertValid(result.payload)
        val row = result.addedExercises.single()
        assertEquals(catalog.maxOf { it.id } + 1L, row.id)
        assertEquals(catalog.single { it.name == "Kniebeuge (Langhantel)" }, row.copy(id = 26L))
        // The squat is in both workouts and points to the same new row.
        assertEquals(listOf(0, 3), result.planExercises.indices.filter { result.planExercises[it].exerciseId == row.id })
    }

    @Test
    fun aBuiltInRenamedToAKnownNameIsRecognized() {
        val renamed = catalog.map { if (it.name == "Kniebeuge (Langhantel)") it.copy(name = "squat (barbell)") else it }

        val result = installFiveByFive(payload(renamed))

        assertEquals(renamed, result.payload.exercises)
        assertEquals("squat (barbell)", result.squat().name)
    }

    /** iOS only: there is nothing left to recognize it by, so the catalog row is added. */
    @Test
    fun aBuiltInWithAnOwnNameIsAddedAgain() {
        val renamed = catalog.map { if (it.name == "Kniebeuge (Langhantel)") it.copy(name = "Tiefe Beuge") else it }

        val result = installFiveByFive(payload(renamed))

        assertValid(result.payload)
        assertEquals(listOf("Kniebeuge (Langhantel)"), result.addedExercises.map { it.name })
        assertEquals("Tiefe Beuge", result.payload.exercises.single { it.id == 26L }.name)
    }

    @Test
    fun anArchivedBuiltInBecomesActiveAgain() {
        val archived = catalog.map { if (it.name == "Kniebeuge (Langhantel)") it.copy(isArchived = true) else it }

        val result = installFiveByFive(payload(archived))

        assertEquals(catalog, result.payload.exercises)
        assertEquals(listOf(26L), result.reactivatedExercises.map { it.id })
        assertTrue(result.addedExercises.isEmpty())
    }

    @Test
    fun anActiveOwnExerciseStandsInForAMissingOrArchivedBuiltIn() {
        val own = catalog.single { it.name == "Kniebeuge (Langhantel)" }.copy(id = 200L, isCustom = true)
        val without = catalog.filter { it.name != own.name }
        val withArchived = catalog.map { if (it.name == own.name) it.copy(isArchived = true) else it }

        for (exercises in listOf(without + own, withArchived + own)) {
            val result = installFiveByFive(payload(exercises))
            assertEquals(exercises, result.payload.exercises)
            assertEquals(own, result.squat())
        }
        // Next to an active built-in the own exercise is not used, an archived own one never.
        assertEquals(26L, installFiveByFive(payload(listOf(own) + catalog)).squat().id)
        assertEquals(1, installFiveByFive(payload(without + own.copy(isArchived = true))).addedExercises.size)
    }

    @Test
    fun incompleteInputIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            PlanTemplateInstaller.install(payload(), "unknown", fiveByFive, UnitSystem.METRIC, now)
        }
        assertFailsWith<IllegalArgumentException> {
            PlanTemplateInstaller.install(payload(), "fuenf_mal_fuenf", fiveByFive.copy(title = " "), UnitSystem.METRIC, now)
        }
        assertFailsWith<IllegalArgumentException> {
            val names = fiveByFive.copy(days = mapOf("workout_a" to "Workout A"))
            PlanTemplateInstaller.install(payload(), "fuenf_mal_fuenf", names, UnitSystem.METRIC, now)
        }
    }
}
