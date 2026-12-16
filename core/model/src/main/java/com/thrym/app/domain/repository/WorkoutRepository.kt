package com.thrym.app.domain.repository

import com.thrym.app.domain.model.CompletedSessionStart
import androidx.paging.PagingData
import com.thrym.app.domain.model.CompletedWorkoutSummary
import com.thrym.app.domain.model.PreviousExerciseSession
import com.thrym.app.domain.model.PreviousSessionScope
import com.thrym.app.domain.model.WorkoutSession
import com.thrym.app.domain.model.WorkoutSet
import com.thrym.shared.readinessdata.SetIntention
import com.thrym.shared.workout.ReplacementDecisionInput
import kotlinx.coroutines.flow.Flow

interface WorkoutRepository {
    /**
     * Starts a workout or returns the running one. The targets of the plan are frozen with it,
     * percentages of a training max with the weight they mean now. A plan that belongs to exactly
     * one program starts in it, also without [metaPlanId]. [week] is the choice for a plan with
     * weeks outside of a program. [TrainingMaxRepository.prepareStart] tells beforehand what is
     * missing.
     *
     * @throws com.thrym.shared.trainingmax.ProgramException if a training max or a choice is
     * missing; nothing is written then
     */
    suspend fun startWorkout(
        name: String = "",
        planId: Long? = null,
        metaPlanId: Long? = null,
        week: Int? = null
    ): Long
    /**
     * Finishes the workout. Finishing is idempotent: a retry cannot move the completion time and
     * ignores its [decisions]. The decisions for replaced slots change the current plan in the
     * same transaction; a decision whose slot no longer matches the plan is skipped silently, so
     * finishing always works.
     */
    suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())
    suspend fun getActiveSession(): WorkoutSession?
    fun observeActiveSession(): Flow<WorkoutSession?>
    /**
     * Inserts [set] and, in the same transaction, stores [intention] for the new row.
     *
     * [SetIntention.UNKNOWN] carries no information and stores no record, so a set
     * logged without an answer stays "unknown" instead of fake-neutral. Writing both
     * together keeps a logged set and its intention from ever diverging.
     */
    suspend fun addSet(set: WorkoutSet, intention: SetIntention = SetIntention.UNKNOWN): Long

    /**
     * Brings back a set removed by undo, like [addSet]. [WorkoutSet.excludedFromExerciseHistory]
     * of [set] is its original flag; it applies unless other free sets of the exercise in the
     * session already decide it, and a replaced slot follows it, so every exercise keeps one flag
     * per workout. [addSet] instead derives the flag itself and ignores the caller's value.
     */
    suspend fun restoreSet(set: WorkoutSet, intention: SetIntention = SetIntention.UNKNOWN): Long

    /**
     * Replaces the exercise of the plan slot [targetId] in the running workout [sessionId] with
     * [replacementExerciseId], or goes back to the planned exercise with `null`. The slot keeps
     * its planned exercise; the replacement and whether its sets count toward its history are
     * stored on the target, no set changes.
     *
     * [countsForHistory] is the answer to "use the history of X?", `null` when nobody was asked
     * (counts). Free sets of the replacement already in this session decide instead.
     *
     * @throws IllegalStateException if the workout is not running or the slot is not its own
     * @throws IllegalArgumentException for the planned exercise itself, an unknown or archived
     * exercise, another kind (strength/cardio) or an exercise that already replaces another slot
     */
    suspend fun replaceExercise(
        sessionId: Long,
        targetId: Long,
        replacementExerciseId: Long?,
        countsForHistory: Boolean?
    )

    /**
     * Whether [exerciseId] has a set of a finished workout that counts toward its history, of
     * any set type. With only warm-ups in that history the prefill can stay empty.
     */
    suspend fun hasCountedHistory(exerciseId: Long): Boolean

    /**
     * Updates [set] and, in the same transaction, applies the tri-state [intention].
     *
     * `null` (the default) leaves any stored intention untouched, so a caller that only
     * edits reps/weight can never erase an answer the user made earlier. An explicit
     * [SetIntention.UNKNOWN] removes the record, and a concrete value replaces it.
     */
    suspend fun updateSet(set: WorkoutSet, intention: SetIntention? = null)

    /**
     * Streams the stored intention per durable set id. A set without a record resolves to
     * [SetIntention.UNKNOWN]; the map never invents an answer for legacy data.
     */
    fun observeSetIntentions(): Flow<Map<Long, SetIntention>>

    suspend fun deleteSet(setId: Long)

    /**
     * Corrects a set of a completed session (history edit). Records are rebuilt and pending
     * progression suggestions of that session become stale, since they were derived from
     * the old values. [intention] follows the same tri-state rule as [updateSet].
     */
    suspend fun updateCompletedSet(set: WorkoutSet, intention: SetIntention? = null)

    /** Removes a set from a completed session with the same record/suggestion rules. */
    suspend fun deleteCompletedSet(setId: Long)

    /** Replaces the session notes; blank text removes the note. */
    suspend fun updateSessionNotes(sessionId: Long, notes: String)
    fun getSetsForSession(sessionId: Long): Flow<List<WorkoutSet>>
    suspend fun getSetsForSessionList(sessionId: Long): List<WorkoutSet>
    suspend fun getSetsForSessionsList(sessionIds: List<Long>): List<WorkoutSet>
    fun getAllCompletedSessions(): Flow<List<WorkoutSession>>
    fun getPagedCompletedSessions(): Flow<PagingData<WorkoutSession>>
    fun getPagedCompletedWorkoutSummaries(): Flow<PagingData<CompletedWorkoutSummary>>
    /**
     * Streams completed workout summaries after applying the filters in the database query.
     * Keeping the predicates in the PagingSource is important: filtering a collected
     * PagingData would only inspect the page that has already been loaded.
     *
     * [searchQuery] matches the session name, its notes, the plan name and the names or
     * notes of exercises trained in the session; blank means no text filter.
     * [matchingExerciseNames] are stored exercise names that count as a match as well, so a
     * built-in exercise is also found by its localized name (the database only stores the
     * German canonical name). They are only used together with a non-blank [searchQuery].
     */
    fun getPagedCompletedWorkoutSummaries(
        planId: Long?,
        fromEpochMillis: Long?,
        toEpochMillis: Long?,
        searchQuery: String? = null,
        matchingExerciseNames: List<String> = emptyList()
    ): Flow<PagingData<CompletedWorkoutSummary>>
    suspend fun getSessionById(id: Long): WorkoutSession?
    fun observeSessionById(id: Long): Flow<WorkoutSession?>
    suspend fun deleteSession(sessionId: Long)
    suspend fun getExerciseIdsForSession(sessionId: Long): List<Long>
    suspend fun getSetCountForSession(sessionId: Long): Int
    suspend fun getTotalVolumeForSession(sessionId: Long): Double
    suspend fun getCompletedSessionCountSince(sinceEpochMillis: Long): Int
    /** Counts completed sessions whose start timestamps are inside the bounded window. */
    suspend fun getCompletedSessionCountBetween(sinceEpochMillis: Long, untilEpochMillis: Long): Int =
        getCompletedSessionCountSince(sinceEpochMillis)
    suspend fun getLastCompletedSession(): WorkoutSession?
    /** Returns the latest completed session whose start is not in the future. */
    suspend fun getLastCompletedSessionBefore(untilEpochMillis: Long): WorkoutSession? =
        getLastCompletedSession()
    suspend fun getAllCompletedSessionsList(): List<WorkoutSession>
    /** Start and deload flag of every completed session, without loading whole sessions. */
    suspend fun getCompletedSessionStarts(): List<CompletedSessionStart> =
        getAllCompletedSessionsList().map { CompletedSessionStart(it.startTime, it.isDeload) }
    suspend fun getPreviousSessionDataForExercises(
        currentSessionId: Long,
        exerciseIds: List<Long>,
        scope: PreviousSessionScope = PreviousSessionScope.Global
    ): Map<Long, PreviousExerciseSession>
    fun observeLastSessionPerPlan(): Flow<List<com.thrym.app.domain.model.LastPlanSession>>
    fun observeLastSessionPerMetaPlanSubPlan(): Flow<List<com.thrym.app.domain.model.LastMetaPlanSession>>
}
