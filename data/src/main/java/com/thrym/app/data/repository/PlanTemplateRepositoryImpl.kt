package com.thrym.app.data.repository

import com.thrym.app.data.backup.BackupPayloadV1
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.dao.MetaTrainingPlanDao
import com.thrym.app.data.local.dao.TrainingPlanDao
import com.thrym.app.domain.model.UnitSystem
import com.thrym.app.domain.repository.InstalledPlanTemplate
import com.thrym.app.domain.repository.PlanTemplateRepository
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import com.thrym.shared.plans.templates.PlanTemplateInstaller
import com.thrym.shared.plans.templates.PlanTemplateNames

/**
 * Installs a template in one Room transaction. Reading, deciding and writing happen inside it, so
 * two taps cannot both get the same name. Only new rows are written; this is not an import, and
 * the recovery points of the backup stay as they are.
 */
class PlanTemplateRepositoryImpl(
    private val transactionRunner: TransactionRunner,
    private val exerciseDao: ExerciseDao,
    private val trainingPlanDao: TrainingPlanDao,
    private val metaTrainingPlanDao: MetaTrainingPlanDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** Begins the first week of an installed program. Null only in tests without programs. */
    private val trainingMaxRepository: TrainingMaxRepositoryImpl? = null
) : PlanTemplateRepository {

    override suspend fun installTemplate(
        templateId: String,
        names: PlanTemplateNames,
        unitSystem: UnitSystem
    ): InstalledPlanTemplate = trainingMaxRepository.advancingWeeksIfPresent { install(templateId, names, unitSystem) }

    private suspend fun install(
        templateId: String,
        names: PlanTemplateNames,
        unitSystem: UnitSystem
    ): InstalledPlanTemplate = transactionRunner.runInTransaction {
        val result = PlanTemplateInstaller.install(
            payload = readPlanGraph(),
            templateId = templateId,
            names = names,
            unit = com.thrym.shared.model.UnitSystem.valueOf(unitSystem.name),
            nowMillis = clock()
        )

        // Room assigns the ids of all new rows; the ids of the result only link them.
        val newExerciseIds = result.addedExercises.associate { exercise ->
            exercise.id to exerciseDao.insert(exercise.toEntity().copy(id = 0L))
        }
        result.reactivatedExercises.forEach { exerciseDao.updateExercise(it.toEntity()) }
        val planIds = result.trainingPlans.associate { plan ->
            plan.id to trainingPlanDao.replacePlanAndExercises(
                plan = plan.toEntity().copy(id = 0L),
                exercises = result.planExercises.filter { it.planId == plan.id }.map { planExercise ->
                    planExercise.copy(
                        setTargets = planExercise.setTargets.map { set ->
                            set.copy(percentOfExerciseId = set.percentOfExerciseId?.let { newExerciseIds[it] ?: it })
                        }
                    ).toEntity().copy(
                        id = 0L,
                        exerciseId = newExerciseIds[planExercise.exerciseId] ?: planExercise.exerciseId
                    )
                }
            )
        }
        val metaPlanId = result.metaPlan?.let { metaPlan ->
            metaTrainingPlanDao.replaceMetaPlanAndItems(
                plan = metaPlan.toEntity().copy(id = 0L),
                items = result.metaPlanItems.map { item ->
                    item.toEntity().copy(id = 0L, trainingPlanId = planIds.getValue(item.trainingPlanId))
                }
            )
        }
        InstalledPlanTemplate(result.title, metaPlanId, planIds.values.toList())
    }

    /** The part of the data the installer looks at: exercises and the names of all plans. */
    private suspend fun readPlanGraph() = BackupPayloadV1(
        formatVersion = 1,
        schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
        appVersion = "",
        exportedAtEpochMillis = 0L,
        exercises = exerciseDao.getAllExercisesList().map { it.toBackup() },
        workoutSessions = emptyList(),
        workoutSets = emptyList(),
        trainingPlans = trainingPlanDao.getAllPlansList().map { it.toBackup() },
        planExercises = emptyList(),
        personalRecords = emptyList(),
        metaTrainingPlans = metaTrainingPlanDao.getAllMetaPlansList().map { it.toBackup() }
    )
}
