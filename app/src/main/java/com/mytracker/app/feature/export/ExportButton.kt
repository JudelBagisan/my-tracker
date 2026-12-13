package com.mytracker.app.feature.export

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import kotlinx.coroutines.*

@Composable
internal fun ExportButton(enabled: Boolean, build: () -> CsvReport) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<CsvReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    IconButton({
        busy = true
        scope.launch {
            try { report = withContext(Dispatchers.Default) { build() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = "Couldn’t prepare this report. Check the filters." }
            finally { busy = false }
        }
    }, enabled = enabled && !busy) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp)) else TrackerIcon(R.drawable.ic_export, "Export CSV")
    }
    fun close() { report = null; error = null }
    val data = report
    if (data != null || error != null) AlertDialog(onDismissRequest = { if (!busy) close() },
        title = { Text("CSV preview") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (data != null) {
                    Text(data.scope, style = MaterialTheme.typography.bodyMedium)
                    Text(data.summary, style = MaterialTheme.typography.titleLarge)
                    if (data.rows.isEmpty()) Text("No matching records") else {
                        Text("Preview · " + minOf(data.rows.size, 3) + " of " + data.rows.size + " rows")
                        Column(Modifier.horizontalScroll(rememberScrollState())) {
                            (listOf(data.header) + data.rows.take(3)).forEachIndexed { index, row ->
                                Row {
                                    row.forEach { cell ->
                                        Text(cell.take(100), Modifier.width(132.dp).padding(4.dp), maxLines = 3,
                                            style = if (index == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                        Text("Includes notes. Share only with people you trust.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = {
            if (data != null && data.rows.isNotEmpty()) TextButton({
                busy = true
                scope.launch {
                    try {
                        val bytes = withContext(Dispatchers.Default) { data.bytes() }
                        context.startActivity(Intent.createChooser(CsvShare.share(context, data, bytes), null))
                        close()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { error = "No app could open this CSV." }
                    finally { busy = false }
                }
            }, enabled = !busy && enabled) { Text("Share CSV") }
        }, dismissButton = { TextButton(::close, enabled = !busy) { Text("Cancel") } })
}
