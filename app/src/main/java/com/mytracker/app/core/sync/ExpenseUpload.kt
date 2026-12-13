package com.mytracker.app.core.sync

import com.mytracker.app.core.database.PendingOperation
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

data class UploadReceipt(val operationId: String, val bookId: String, val expenseId: String, val revision: Long)

interface UploadQueue {
    suspend fun head(): PendingOperation?
    suspend fun acknowledge(operation: PendingOperation, receipt: UploadReceipt)
}

fun interface UploadRemote {
    suspend fun apply(account: String, operation: String, payload: JsonObject): JsonObject
}

enum class UploadPhase {
    IDLE, QUEUED, UPLOADING, RETRYING, PAUSED, AUTH, INVALID, CONFLICT, FINISHED, MORE
}

data class UploadState(val account: String? = null, val phase: UploadPhase = UploadPhase.IDLE,
    val activityPhase: UploadPhase = phase, val sharedPhase: UploadPhase = phase) {
    fun label(pending: Int): String = when {
        phase == UploadPhase.AUTH -> "Sign in again to sync"
        phase == UploadPhase.CONFLICT -> "Review changes in Expenses"
        phase == UploadPhase.INVALID -> "Change rejected · Saved locally"
        phase == UploadPhase.PAUSED -> "Sync paused · Try again"
        phase == UploadPhase.RETRYING -> "Waiting to retry"
        phase == UploadPhase.UPLOADING -> "Syncing expenses…"
        pending > 0 -> "$pending queued for upload"
        phase == UploadPhase.QUEUED || phase == UploadPhase.MORE -> "Sync scheduled"
        phase == UploadPhase.FINISHED -> "Expenses synced"
        else -> "No pending uploads"
    }
}

internal const val MAX_ATTEMPTS = 5

/** Send an immutable snapshot, release Room during I/O, then commit only a matching receipt. */
internal suspend fun drainUploads(
    account: String, queue: UploadQueue, remote: UploadRemote, attempt: Int,
    authorized: () -> Boolean, batchSize: Int = 25,
): UploadPhase {
    fun transient() = if (attempt + 1 < MAX_ATTEMPTS) UploadPhase.RETRYING else UploadPhase.PAUSED
    try {
        repeat(batchSize) {
            currentCoroutineContext().ensureActive()
            if (!authorized()) return UploadPhase.AUTH
            val operation = queue.head() ?: return UploadPhase.FINISHED
            val change = Json.parseToJsonElement(operation.payload).jsonObject
            fun JsonObject.field(key: String) = get(key)?.jsonPrimitive?.contentOrNull
            if (change.field("action") !in setOf("upsert_expense", "delete_expense") ||
                change.field("book_id") != operation.recordId || change.field("version") != "1") return UploadPhase.INVALID
            val expense = change.field("id") ?: return UploadPhase.INVALID
            val response = remote.apply(account, operation.operationId, change)
            currentCoroutineContext().ensureActive()
            if (!authorized()) return UploadPhase.AUTH
            when (response.field("status")) {
                "conflict" -> return UploadPhase.CONFLICT
                "invalid" -> return UploadPhase.INVALID
                "applied" -> {
                    val revision = response.field("revision")?.toLongOrNull() ?: return UploadPhase.PAUSED
                    if (response.field("operation_id") != operation.operationId ||
                        response.field("book_id") != operation.recordId || response.field("id") != expense ||
                        revision <= (change.field("expected_revision")?.toLongOrNull() ?: 0L)) return UploadPhase.PAUSED
                    queue.acknowledge(operation, UploadReceipt(operation.operationId, operation.recordId, expense, revision))
                }
                else -> return UploadPhase.PAUSED
            }
        }
        return if (queue.head() == null) UploadPhase.FINISHED else UploadPhase.MORE
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: RestException) {
        return when (error.statusCode) {
            401, 403 -> UploadPhase.AUTH
            408, 429, in 500..599 -> transient()
            else -> UploadPhase.INVALID
        }
    } catch (_: IllegalArgumentException) {
        return UploadPhase.INVALID
    } catch (_: Exception) {
        return if (authorized()) transient() else UploadPhase.AUTH
    }
}
