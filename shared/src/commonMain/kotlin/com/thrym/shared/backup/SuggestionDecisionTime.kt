package com.thrym.shared.backup

/**
 * When a progression suggestion created at [createdAtEpochMillis] was decided: now, but never before
 * its creation. The device clock may have been set back in between, and the validator rejects a
 * decision before the creation. Every place that decides a suggestion uses this, on both platforms.
 */
fun suggestionDecisionTime(nowEpochMillis: Long, createdAtEpochMillis: Long): Long =
    maxOf(nowEpochMillis, createdAtEpochMillis)

/**
 * Moves a decision stored before the creation of its suggestion to the creation. Older Android
 * versions stored the bare clock time and wrote it into backups; without this such a backup could
 * not be imported.
 */
fun BackupProgressionSuggestion.withDecisionAfterCreation(): BackupProgressionSuggestion {
    val decidedAt = decidedAtEpochMillis ?: return this
    val valid = suggestionDecisionTime(decidedAt, createdAtEpochMillis)
    return if (valid == decidedAt) this else copy(decidedAtEpochMillis = valid)
}

/** [withDecisionAfterCreation] for every suggestion; the same instance when nothing changes. */
fun BackupPayloadV1.withDecisionsAfterCreation(): BackupPayloadV1 {
    val suggestions = progressionSuggestions.map { it.withDecisionAfterCreation() }
    return if (suggestions == progressionSuggestions) this else copy(progressionSuggestions = suggestions)
}
