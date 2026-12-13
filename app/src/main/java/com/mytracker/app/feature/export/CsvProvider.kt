package com.mytracker.app.feature.export

import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.util.UUID

/** Only the system-selected recipient gets a read grant. No export is written to shared storage. */
internal object CsvShare {
    private data class Ticket(val bytes: ByteArray, val collection: String?, val expires: Long)
    private val tickets = linkedMapOf<Uri, Ticket>()
    private const val lifetime = 10 * 60_000L

    @Synchronized fun clear() = tickets.clear()
    @Synchronized fun invalidate(collection: String) {
        tickets.entries.removeAll { it.value.collection == collection }
    }
    @Synchronized fun read(uri: Uri): ByteArray? = tickets[uri]?.takeIf { it.expires > SystemClock.elapsedRealtime() }?.bytes
    @Synchronized fun share(context: Context, report: CsvReport, bytes: ByteArray): Intent {
        val uri = Uri.Builder().scheme("content").authority(context.packageName + ".reports")
            .appendPath(UUID.randomUUID().toString()).appendPath(report.file).build()
        while (tickets.size >= 3) tickets.remove(tickets.keys.first())
        tickets[uri] = Ticket(bytes, report.collection, SystemClock.elapsedRealtime() + lifetime)
        Handler(Looper.getMainLooper()).postDelayed({ synchronized(this) { tickets.remove(uri) } }, lifetime)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, report.file, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

class CsvProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = if (CsvShare.read(uri) != null) "text/csv" else null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): MatrixCursor {
        val columns = listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE).filter { projection == null || it in projection }
        val result = MatrixCursor(columns.toTypedArray())
        val data = CsvShare.read(uri) ?: return result
        result.addRow(columns.map { if (it == OpenableColumns.SIZE) data.size.toLong() else uri.lastPathSegment })
        return result
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val bytes = CsvShare.read(uri) ?: throw FileNotFoundException()
        return openPipeHelper(uri, "text/csv", null, bytes) { pipe, _, _, _, content ->
            try { ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { it.write(content) } }
            catch (_: java.io.IOException) { /* The reader closed the stream. */ }
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
