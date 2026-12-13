package com.mytracker.app.core.database

import kotlinx.coroutines.flow.StateFlow

enum class Appearance { System, Light, Dark }

data class Profile(val name: String = "", val zone: String = "Asia/Manila") {
    val zoneId get() = java.time.ZoneId.of(zone)
}

interface AccountSettings {
    suspend fun cacheProfile(account: String, profile: Profile)
    suspend fun display(account: String, appearance: Appearance, privacy: Boolean)
    suspend fun deleteAccount(account: String, deleteRemote: suspend () -> Unit): Int
}

data class LocalDataState(
    val accountId: String? = null,
    val ready: Boolean = false,
    val startDestination: String = "Home",
    val pendingCount: Int = 0,
    val error: String? = null,
    val profile: Profile = Profile(),
    val appearance: Appearance = Appearance.System,
    val privacy: Boolean = false,
    val otherPending: Int = 0,
) {
    val totalPending get() = pendingCount + otherPending
}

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
