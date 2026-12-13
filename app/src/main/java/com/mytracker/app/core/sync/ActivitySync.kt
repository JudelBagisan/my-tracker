package com.mytracker.app.core.sync

import com.mytracker.app.core.database.AccountStorage
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Retry a lost receipt before downloading history, so our own write cannot become a conflict. */
internal suspend fun syncActivities(
    account: String, local: AccountStorage.AccountRepository, writer: UploadRemote, reader: DownloadRemote,
    attempt: Int, authorized: () -> Boolean, pageSize: Int = 25, maxPages: Int = 8,
): UploadPhase {
    suspend fun active(): Boolean {
        currentCoroutineContext().ensureActive()
        return authorized()
    }
    try {
        if (!active()) return UploadPhase.AUTH
        val calendar = local.collections().single { it.kind == "calendar" && it.ownerId == account }.id
        var rejected: String? = null
        for (i in 0 until pageSize) {
            val op = local.activityHead() ?: break
            val body = Json.parseToJsonElement(op.payload).jsonObject
            if (body["id"]?.jsonPrimitive?.content != op.activityId ||
                body["calendar_id"]?.jsonPrimitive?.content != calendar) return UploadPhase.INVALID
            if (!active()) return UploadPhase.AUTH
            val ack = writer.apply(account, op.operationId, body)
            if (!active()) return UploadPhase.AUTH
            when (ack["status"]?.jsonPrimitive?.content) {
                "applied" -> local.acknowledgeActivity(op, ack)
                "conflict" -> { rejected = op.operationId; break }
                "invalid" -> return UploadPhase.INVALID
                else -> return UploadPhase.PAUSED
            }
        }
        var cursor = local.activityPosition(calendar)
        repeat(maxPages) {
            if (!active()) return UploadPhase.AUTH
            val page = reader.pull(account, calendar, cursor, pageSize)
            if (!active()) return UploadPhase.AUTH
            require(page.size <= pageSize)
            if (page.isNotEmpty()) cursor = local.applyActivities(calendar, cursor, page)
            if (page.size < pageSize) {
                val next = local.activityHead()
                if (next != null) return if (next.operationId == rejected) UploadPhase.PAUSED else UploadPhase.MORE
                return if (local.activityConflicts()) UploadPhase.CONFLICT else UploadPhase.FINISHED
            }
        }
        return UploadPhase.MORE
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: RestException) {
        if (error.statusCode in setOf(401,403)) return UploadPhase.AUTH
        if (error.statusCode !in setOf(408,429) && error.statusCode < 500) return UploadPhase.INVALID
    } catch (_: IllegalArgumentException) {
        return UploadPhase.PAUSED
    } catch (_: Exception) {
        if (!authorized()) return UploadPhase.AUTH
    }
    return if (attempt + 1 < MAX_ATTEMPTS) UploadPhase.RETRYING else UploadPhase.PAUSED
}

internal fun workerResult(expenses: UploadPhase, activities: UploadPhase): UploadPhase =
    listOf(UploadPhase.AUTH, UploadPhase.RETRYING, UploadPhase.MORE, UploadPhase.PAUSED, UploadPhase.INVALID,
        UploadPhase.CONFLICT, UploadPhase.FINISHED).first { it == expenses || it == activities }
