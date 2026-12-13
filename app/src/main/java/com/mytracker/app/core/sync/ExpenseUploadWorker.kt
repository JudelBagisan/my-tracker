package com.mytracker.app.core.sync

import android.content.Context
import androidx.work.*
import com.mytracker.app.core.database.AccountCleanupHook
import com.mytracker.app.core.database.AccountStorage
import com.mytracker.app.feature.auth.EncryptedAuthStore
import com.mytracker.app.feature.auth.SupabaseAuthRepository
import java.util.concurrent.TimeUnit
import com.mytracker.app.feature.shared.SharedRepository
import com.mytracker.app.feature.shared.syncShared
import com.mytracker.app.feature.export.CsvShare
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val ACCOUNT = "account"

internal fun uploadRequest(account: String) = OneTimeWorkRequestBuilder<ExpenseUploadWorker>()
    .setInputData(workDataOf(ACCOUNT to account))
    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
    .build()

/** WorkManager and the Activity must never race two refresh-token clients or DataStore instances. */
internal class UploadRuntime private constructor(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val auth = SupabaseAuthRepository(EncryptedAuthStore(context), scope)
    private val manager = WorkManager.getInstance(context)
    private val status = MutableStateFlow(UploadState())
    val state = status.asStateFlow()
    private val sending = Mutex()
    val storage = AccountStorage(context, scope, listOf(AccountCleanupHook { account ->
        CsvShare.clear()
        manager.cancelUniqueWork(name(account))
        if (status.value.account == account) status.value = UploadState()
    }))

    private fun name(account: String) = "expense-upload-" + AccountStorage.accountFileKey(account)

    fun enqueue(account: String, policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE) {
        if (auth.session.value.userId != account || storage.state.value.accountId != account) return
        try {
            if (status.value.phase != UploadPhase.UPLOADING || status.value.account != account)
                status.value = UploadState(account, UploadPhase.QUEUED)
            manager.enqueueUniqueWork(name(account), policy, uploadRequest(account))
        } catch (_: Exception) {
            // The purchase already committed. Never report a failed save or generate a second operation.
            status.value = UploadState(account, UploadPhase.PAUSED)
        }
    }

    suspend fun upload(account: String, attempt: Int): UploadPhase = sending.withLock {
        fun authorized() = auth.canUpload(account)
        var sharedPhase: UploadPhase? = null
        var calendarPhase: UploadPhase? = null
        val outcome = try {
            auth.restore()
            withTimeoutOrNull(15_000) { auth.session.first { !it.loading } }
            if (!authorized()) UploadPhase.AUTH else {
                currentCoroutineContext().ensureActive()
                storage.openForUpload(account, ::authorized)
                currentCoroutineContext().ensureActive()
                if (!authorized() || storage.state.value.accountId != account) UploadPhase.AUTH else {
                    status.value = UploadState(account, UploadPhase.UPLOADING)
                    val local = storage.repository(account)
                    sharedPhase = syncShared(account, local, SharedRepository(account, auth::sharedRpc), attempt)
                    val cached = local.collections().map { it.kind }
                    if ("expense_book" !in cached || "calendar" !in cached) {
                        val collections = auth.initializeCollections(account)
                        check(authorized())
                        local.cacheCollections(collections)
                    }
                    val expenses = synchronize(account, local, auth, auth, attempt, ::authorized)
                    calendarPhase = syncActivities(account, local, UploadRemote(auth::applyActivity),
                        DownloadRemote(auth::pullActivities), attempt, ::authorized)
                    expenses
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (attempt + 1 < MAX_ATTEMPTS) UploadPhase.RETRYING else UploadPhase.PAUSED
        }
        val events = calendarPhase ?: outcome
        val result = workerResult(workerResult(outcome, events), sharedPhase ?: outcome)
        if (auth.session.value.userId == account) {
            status.value = UploadState(account, outcome, events, sharedPhase ?: outcome)
            if (result == UploadPhase.MORE) enqueue(account)
        }
        result
    }

    companion object {
        @Volatile private var instance: UploadRuntime? = null
        fun get(context: Context): UploadRuntime = instance ?: synchronized(this) {
            instance ?: UploadRuntime(context.applicationContext).also { instance = it }
        }
    }
}

class ExpenseUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val account = inputData.getString(ACCOUNT) ?: return Result.failure()
        return when (UploadRuntime.get(applicationContext).upload(account, runAttemptCount)) {
            UploadPhase.FINISHED, UploadPhase.MORE, UploadPhase.CONFLICT -> Result.success()
            UploadPhase.RETRYING -> Result.retry()
            else -> Result.failure()
        }
    }
}
