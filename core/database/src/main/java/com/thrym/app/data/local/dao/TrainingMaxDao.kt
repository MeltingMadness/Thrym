package com.thrym.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.thrym.app.data.local.entity.TrainingMaxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrainingMaxDao {

    /** The whole history, oldest first. */
    @Query("SELECT * FROM training_maxes ORDER BY recordedAt ASC, id ASC")
    suspend fun getAll(): List<TrainingMaxEntity>

    @Query("SELECT * FROM training_maxes ORDER BY recordedAt ASC, id ASC")
    fun observeAll(): Flow<List<TrainingMaxEntity>>

    /** The training max of the exercise that counts now, or null if none was ever set. */
    @Query("SELECT * FROM training_maxes WHERE exerciseId = :exerciseId ORDER BY recordedAt DESC, id DESC LIMIT 1")
    suspend fun getCurrent(exerciseId: Long): TrainingMaxEntity?

    @Insert
    suspend fun insert(trainingMax: TrainingMaxEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(trainingMaxes: List<TrainingMaxEntity>)

    @Query("DELETE FROM training_maxes")
    suspend fun deleteAll()
}
