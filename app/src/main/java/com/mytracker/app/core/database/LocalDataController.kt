package com.mytracker.app.core.database

import kotlinx.coroutines.flow.StateFlow

data class LocalDataState(
    val accountId: String? = null,
    val ready: Boolean = false,
    val startDestination: String = "Home",
    val pendingCount: Int = 0,
    val error: String? = null,
)

interface LocalDataController {
    val state: StateFlow<LocalDataState>
    suspend fun switchAccount(accountId: String?)
    suspend fun setStartDestination(accountId: String, destination: String)
    /** Returns pending count without deleting anything, or zero after cleanup. */
    suspend fun prepareLogout(accountId: String, discardPending: Boolean): Int
    suspend fun close()
}

fun interface AccountCleanupHook {
    /** Future workers/reminders register account cancellation here; do not re-enter storage. */
    suspend fun cancelAccountWork(accountId: String)
}
