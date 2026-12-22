package com.thrym.app.domain.repository

import kotlinx.coroutines.flow.StateFlow

/** What the user has to know about the database file. */
enum class DatabaseCondition {
    OK,

    /** Damage was found while the app was running. The file is set aside at the next start. */
    RESTART_NEEDED,

    /** A damaged file was set aside, the app runs on a fresh database. Stays until acknowledged. */
    DAMAGED_FILE_SET_ASIDE,
}

interface DatabaseCare {
    /** Known as soon as the database was opened for the first time. */
    val condition: StateFlow<DatabaseCondition>

    /** The user has seen that a damaged file was set aside. */
    suspend fun acknowledge()
}
