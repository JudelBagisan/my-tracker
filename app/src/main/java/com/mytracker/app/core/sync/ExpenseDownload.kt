package com.mytracker.app.core.sync

import com.mytracker.app.core.database.AccountStorage
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray

fun interface DownloadRemote {
    suspend fun pull(account: String, book: String, after: Long, limit: Int): JsonArray
}

/** Retry any unacknowledged write first, so its own history never appears as a competing edit. */
internal suspend fun synchronize(
    account: String, local: AccountStorage.AccountRepository, writer: UploadRemote, reader: DownloadRemote,
    attempt: Int, authorized: () -> Boolean, pageSize: Int = 25, maxPages: Int = 8,
): UploadPhase {
    val sent = drainUploads(account, local, writer, attempt, authorized)
    if (sent !in setOf(UploadPhase.FINISHED, UploadPhase.CONFLICT, UploadPhase.INVALID)) return sent
    try {
        val rejected = if (sent == UploadPhase.CONFLICT) local.head()?.operationId else null
        val books = local.collections().filter { it.ownerId == account && it.kind == "expense_book" }
        check(books.size == 1) // Personal book only until sharing.
        val book = books.single().id
        var position = local.position(book)
        repeat(maxPages) {
            currentCoroutineContext().ensureActive()
            if (!authorized()) return UploadPhase.AUTH
            val page = reader.pull(account, book, position, pageSize)
            currentCoroutineContext().ensureActive()
            if (!authorized()) return UploadPhase.AUTH
            require(page.size <= pageSize)
            if (page.isNotEmpty()) position = local.applyPage(book, position, page)
            if (page.size < pageSize) {
                if (sent == UploadPhase.INVALID) return sent
                // A missing snapshot must not cause an endless chain of immediate retries.
                val next = local.head()
                if (next != null && next.operationId == rejected) return UploadPhase.PAUSED
                if (next != null) return UploadPhase.MORE
                return if (local.hasConflicts()) UploadPhase.CONFLICT else UploadPhase.FINISHED
            }
        }
        return UploadPhase.MORE
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: RestException) {
        if (error.statusCode in setOf(401, 403)) return UploadPhase.AUTH
        if (error.statusCode !in setOf(408, 429) && error.statusCode < 500) return UploadPhase.PAUSED
    } catch (_: IllegalArgumentException) {
        return UploadPhase.PAUSED
    } catch (_: Exception) {
        if (!authorized()) return UploadPhase.AUTH
    }
    return if (attempt + 1 < MAX_ATTEMPTS) UploadPhase.RETRYING else UploadPhase.PAUSED
}
