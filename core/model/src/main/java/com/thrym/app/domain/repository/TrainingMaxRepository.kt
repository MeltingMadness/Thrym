package com.thrym.app.domain.repository

import com.thrym.shared.backup.BackupTrainingMax
import com.thrym.shared.trainingmax.OpenTrainingMaxSuggestion
import com.thrym.shared.trainingmax.ProgramStatus
import com.thrym.shared.trainingmax.WorkoutStartPreparation
import kotlinx.coroutines.flow.Flow

/**
 * Training maxes and the weeks of programs. The rules are in `:shared`
 * (`com.thrym.shared.trainingmax.TrainingPrograms`), the same as on iOS. Weights are suggested in
 * the unit of the app. A rejected request throws `ProgramException`.
 */
interface TrainingMaxRepository {
    /** The whole history, oldest first; `currentTrainingMax(exerciseId)` gives the one that counts. */
    fun observeTrainingMaxes(): Flow<List<BackupTrainingMax>>

    /** Every program with its cycle, its week and the plans done for this week. */
    fun observePrograms(): Flow<List<ProgramStatus>>

    /** The suggestions nobody has decided yet; "later" needs no call. */
    fun observeSuggestions(): Flow<List<OpenTrainingMaxSuggestion>>

    /** What [WorkoutRepository.startWorkout] would need with the same arguments. Writes nothing. */
    suspend fun prepareStart(planId: Long, metaPlanId: Long? = null, week: Int? = null): WorkoutStartPreparation

    /** The first training max to offer, from what was lifted so far, or null without a usable set. */
    suspend fun firstTrainingMaxKg(exerciseId: Long, sharePercent: Double): Double?

    /**
     * Writes one entry per exercise: the first value, a correction, or the decision on a suggestion,
     * also an unchanged value. A running workout keeps its weights.
     */
    suspend fun setTrainingMaxes(valuesKg: Map<Long, Double>)

    /** Takes over the increases nobody has to be asked for; returns the new value per exercise. */
    suspend fun applyAutomaticIncreases(): Map<Long, Double>

    /** "Woche ändern": the week [week] of the current cycle begins now. */
    suspend fun setProgramWeek(metaPlanId: Long, week: Int)
}
