package com.thrym.app.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.thrym.app.data.local.entity.MetaPlanItemEntity
import com.thrym.app.data.local.entity.MetaPlanSkipEntity
import com.thrym.app.data.local.entity.MetaTrainingPlanEntity
import com.thrym.app.domain.error.PlanInUseException
import com.thrym.app.domain.util.resolveMetaPlanRotation
import com.thrym.shared.plans.MetaPlanMember
import com.thrym.shared.plans.MetaPlanMembership
import com.thrym.shared.plans.PlanCategories
import kotlinx.coroutines.flow.Flow

data class MetaTrainingPlanWithItems(
    @Embedded val metaPlan: MetaTrainingPlanEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "metaPlanId"
    )
    val items: List<MetaPlanItemEntity>
)

@Dao
interface MetaTrainingPlanDao {

    @Query("SELECT * FROM meta_training_plans ORDER BY createdAt DESC")
    fun getAllMetaPlans(): Flow<List<MetaTrainingPlanEntity>>

    @Transaction
    @Query("SELECT * FROM meta_training_plans ORDER BY createdAt DESC")
    fun getAllMetaPlansWithItems(): Flow<List<MetaTrainingPlanWithItems>>

    @Query("SELECT * FROM meta_training_plans ORDER BY id ASC")
    suspend fun getAllMetaPlansList(): List<MetaTrainingPlanEntity>

    @Query("SELECT * FROM meta_plan_items ORDER BY id ASC")
    suspend fun getAllMetaPlanItemsList(): List<MetaPlanItemEntity>

    @Query("SELECT * FROM meta_training_plans WHERE id = :id")
    suspend fun getMetaPlanById(id: Long): MetaTrainingPlanEntity?

    @Transaction
    @Query("SELECT * FROM meta_training_plans WHERE id = :id")
    suspend fun getMetaPlanWithItemsById(id: Long): MetaTrainingPlanWithItems?

    @Query("SELECT * FROM meta_plan_items WHERE metaPlanId = :metaPlanId ORDER BY orderIndex ASC")
    suspend fun getItemsForMetaPlan(metaPlanId: Long): List<MetaPlanItemEntity>

    /**
     * Every finished workout and every skip of a meta plan. Not only the last ones: which of them
     * lie in the future is known only when they are read, see [getLastRotationEventsForMetaPlan].
     */
    @Query(
        """
        SELECT planId AS trainingPlanId, metaPlanId, startTime AS lastEventAt
        FROM workout_sessions
        WHERE endTime IS NOT NULL AND planId IS NOT NULL AND metaPlanId IS NOT NULL
        UNION ALL
        SELECT trainingPlanId, metaPlanId, skippedAt AS lastEventAt
        FROM meta_plan_skips
        """
    )
    fun observeRotationEvents(): Flow<List<LastMetaPlanRotationEventRow>>

    /**
     * Events after [now] come from a clock that was ahead. They do not count, or their workout
     * would stay at the end of the rotation until that time has come (as in the iOS store).
     */
    @Query(
        """
        SELECT trainingPlanId, metaPlanId, MAX(eventAt) AS lastEventAt
        FROM (
            SELECT planId AS trainingPlanId, metaPlanId, startTime AS eventAt
            FROM workout_sessions
            WHERE endTime IS NOT NULL AND planId IS NOT NULL AND metaPlanId IS NOT NULL
              AND metaPlanId = :metaPlanId
            UNION ALL
            SELECT trainingPlanId, metaPlanId, skippedAt AS eventAt
            FROM meta_plan_skips
            WHERE metaPlanId = :metaPlanId
        )
        WHERE eventAt <= :now
        GROUP BY trainingPlanId, metaPlanId
        """
    )
    suspend fun getLastRotationEventsForMetaPlan(metaPlanId: Long, now: Long): List<LastMetaPlanRotationEventRow>

    @Query("SELECT EXISTS(SELECT 1 FROM workout_sessions WHERE endTime IS NULL)")
    suspend fun hasActiveSession(): Boolean

    @Insert
    suspend fun insertMetaPlanSkip(skip: MetaPlanSkipEntity)

    @Query("SELECT * FROM meta_plan_skips ORDER BY id ASC")
    suspend fun getAllMetaPlanSkipsList(): List<MetaPlanSkipEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAllMetaPlanSkips(skips: List<MetaPlanSkipEntity>)

    @Query("DELETE FROM meta_plan_skips")
    suspend fun deleteAllMetaPlanSkips()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMetaPlan(plan: MetaTrainingPlanEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAllMetaPlans(plans: List<MetaTrainingPlanEntity>)

    @Update
    suspend fun updateMetaPlan(plan: MetaTrainingPlanEntity)

    /** Changes only the category; items, week and cycle stay. */
    @Transaction
    suspend fun setMetaPlanCategory(metaPlanId: Long, category: String?) {
        val plans = getAllMetaPlansList()
        val plan = checkNotNull(plans.firstOrNull { it.id == metaPlanId }) { "Meta plan $metaPlanId does not exist" }
        val resolved = PlanCategories.resolve(category, plans.filterNot { it.id == metaPlanId }.map { it.category })
        if (resolved != plan.category) updateMetaPlan(plan.copy(category = resolved))
    }

    /** Renames a category on every meta-plan that has it, see [PlanCategories.renamed]. */
    @Transaction
    suspend fun renameMetaPlanCategory(from: String, to: String) {
        val plans = getAllMetaPlansList()
        PlanCategories.renamed(plans.map { it.category }, from, to).forEachIndexed { index, category ->
            if (category != plans[index].category) updateMetaPlan(plans[index].copy(category = category))
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<MetaPlanItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAllItems(items: List<MetaPlanItemEntity>)

    @Query("DELETE FROM meta_plan_items WHERE metaPlanId = :metaPlanId")
    suspend fun deleteItemsForMetaPlan(metaPlanId: Long)

    @Query("DELETE FROM meta_plan_items")
    suspend fun deleteAllMetaPlanItems()

    @Query("DELETE FROM meta_training_plans WHERE id = :metaPlanId")
    suspend fun deleteMetaPlan(metaPlanId: Long)

    @Query("UPDATE workout_sessions SET metaPlanId = NULL WHERE metaPlanId = :metaPlanId")
    suspend fun detachSessionsFromMetaPlan(metaPlanId: Long)

    /**
     * Atomically detaches referencing workout sessions before deleting the meta-plan.
     * Sessions keep their own data and simply lose the meta-plan reference, which keeps
     * the database and backups valid even for an active session.
     */
    @Transaction
    suspend fun deleteMetaPlanAndDetachSessions(metaPlanId: Long) {
        detachSessionsFromMetaPlan(metaPlanId)
        deleteMetaPlan(metaPlanId)
    }

    @Query("UPDATE workout_sessions SET planId = NULL WHERE planId IN (:planIds)")
    suspend fun detachSessionsFromPlans(planIds: List<Long>)

    @Query("SELECT EXISTS(SELECT 1 FROM workout_sessions WHERE endTime IS NULL AND planId IN (:planIds))")
    suspend fun arePlansUsedByRunningWorkout(planIds: List<Long>): Boolean

    @Query("DELETE FROM training_plans WHERE id IN (:planIds)")
    suspend fun deletePlans(planIds: List<Long>)

    /**
     * Deletes the meta-plan together with the plans no other meta-plan uses. Which plans these
     * are is decided inside the transaction, so a stale dialog cannot take a plan that was added
     * to another meta-plan meanwhile. Each plan goes with the same consequences as in
     * [TrainingPlanDao.deletePlanAndDetachSessions]; if the running workout uses one of them,
     * nothing is deleted.
     */
    @Transaction
    suspend fun deleteMetaPlanWithExclusivePlans(metaPlanId: Long) {
        val planIds = MetaPlanMembership.exclusivePlanIds(
            metaPlanId = metaPlanId,
            members = getAllMetaPlanItemsList().map { MetaPlanMember(it.metaPlanId, it.trainingPlanId) }
        )
        if (arePlansUsedByRunningWorkout(planIds)) {
            throw PlanInUseException("A training plan of meta plan $metaPlanId is used by the running workout")
        }
        deleteMetaPlanAndDetachSessions(metaPlanId)
        detachSessionsFromPlans(planIds)
        deletePlans(planIds)
    }

    @Query("DELETE FROM meta_training_plans")
    suspend fun deleteAllMetaPlans()

    /**
     * Saves a meta plan and its items. The program position of an existing one is read again
     * inside the transaction: a form opened before the last workout must not turn the week back.
     */
    @Transaction
    suspend fun replaceMetaPlanAndItems(
        plan: MetaTrainingPlanEntity,
        items: List<MetaPlanItemEntity>
    ): Long {
        val metaPlanId = if (plan.id == 0L) {
            insertMetaPlan(plan)
        } else {
            val stored = checkNotNull(getMetaPlanById(plan.id)) { "Meta plan ${plan.id} does not exist" }
            updateMetaPlan(
                plan.copy(
                    programCycle = stored.programCycle,
                    programWeek = stored.programWeek,
                    programWeekStartedAt = stored.programWeekStartedAt,
                    programCycleStartedAt = stored.programCycleStartedAt
                )
            )
            plan.id
        }

        deleteItemsForMetaPlan(metaPlanId)
        val normalizedItems = items.mapIndexed { index, item ->
            item.copy(
                id = 0L,
                metaPlanId = metaPlanId,
                orderIndex = index
            )
        }
        insertItems(normalizedItems)

        return metaPlanId
    }

    /**
     * Persists a skip only when the expected sub-plan is still the current rotation
     * target. All reads and the insert run inside one Room transaction so stale UI
     * state and double taps cannot produce a second effective event. During a workout
     * nothing is skipped: it is the current one of the rotation.
     */
    @Transaction
    suspend fun skipCurrentSubPlanIfCurrent(
        metaPlanId: Long,
        expectedTrainingPlanId: Long,
        skippedAt: Long
    ): Boolean {
        if (hasActiveSession()) return false
        // A workout can be in a meta plan more than once and counts only once here.
        val orderedIds = getItemsForMetaPlan(metaPlanId)
            .sortedBy { it.orderIndex }
            .map { it.trainingPlanId }
            .distinct()
        if (orderedIds.size < 2) return false

        val anchors = getLastRotationEventsForMetaPlan(metaPlanId, skippedAt)
            .associate { it.trainingPlanId to it.lastEventAt }
        val current = resolveMetaPlanRotation(orderedIds, anchors).firstOrNull()
        if (current != expectedTrainingPlanId) return false

        val greatestAnchor = anchors.values.maxOrNull()
        val effectiveSkippedAt = if (greatestAnchor != null && skippedAt <= greatestAnchor) {
            greatestAnchor + 1L
        } else {
            skippedAt
        }

        insertMetaPlanSkip(
            MetaPlanSkipEntity(
                metaPlanId = metaPlanId,
                trainingPlanId = expectedTrainingPlanId,
                skippedAt = effectiveSkippedAt
            )
        )
        return true
    }
}
