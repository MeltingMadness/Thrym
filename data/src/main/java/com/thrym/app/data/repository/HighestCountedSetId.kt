package com.thrym.app.data.repository

import com.thrym.app.data.local.dao.ProgressionDao
import kotlinx.serialization.json.Json

/**
 * The highest set id a stored progression outcome refers to, also of sets that were deleted since.
 *
 * Every logged set asks for it inside its write transaction, and the outcomes grow with every
 * workout, so the answer is kept. Whoever inserts or deletes outcomes calls [invalidate] in the
 * same transaction. Transactions run one after the other: nobody can read an answer in between
 * that the change makes wrong, and after a rollback it is only read once more.
 */
class HighestCountedSetId(private val progressionDao: ProgressionDao) {
    @Volatile
    private var kept: Long? = null

    suspend fun get(): Long = kept ?: read(progressionDao).also { kept = it }

    fun invalidate() {
        kept = null
    }

    companion object {
        suspend fun read(progressionDao: ProgressionDao): Long =
            progressionDao.getCountedSetIdsJson()
                .flatMap { ids -> runCatching { Json.decodeFromString<List<Long>>(ids) }.getOrDefault(emptyList()) }
                .maxOrNull() ?: 0L
    }
}
