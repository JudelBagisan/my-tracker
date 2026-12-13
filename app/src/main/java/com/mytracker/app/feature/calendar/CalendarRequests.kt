package com.mytracker.app.feature.calendar

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mytracker.app.core.database.AccountStorage
import com.mytracker.app.core.notifications.ReminderTarget
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun CalendarRequests(accountId: String, controller: CalendarController, open: () -> Unit) {
    val request by controller.requested.collectAsStateWithLifecycle()
    val state by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(accountId, controller) { controller.open() }
    val target = request ?: return
    val account = remember(accountId) { AccountStorage.accountFileKey(accountId) }
    if (target.accountKey != account) {
        LaunchedEffect(target) { controller.requestOpen(null) }
        return
    }
    if (state.busy || state.calendar == null && state.error == null) return
    fun finish() {
        controller.openActivity(target.activityId)
        controller.requestOpen(null)
        open()
    }
    when {
        state.events.none { it.id == target.activityId } -> AlertDialog(
            onDismissRequest = { controller.requestOpen(null) },
            title = { Text("Activity unavailable") },
            text = { Text("This activity is no longer available on this phone.") },
            confirmButton = { TextButton(onClick = { controller.requestOpen(null) }) { Text("Close") } })
        state.draft != null -> AlertDialog(onDismissRequest = { controller.requestOpen(null) },
            title = { Text("Unfinished activity") },
            text = { Text("Discard your draft to open this activity?") },
            confirmButton = { TextButton(onClick = ::finish) { Text("Discard and open") } },
            dismissButton = { TextButton(onClick = { controller.requestOpen(null); open() }) { Text("Resume draft") } })
        else -> LaunchedEffect(target) { finish() }
    }
}

@Composable
internal fun UpcomingActivities(accountId: String, controller: CalendarController, open: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    if (state.calendar == null) return
    val owner = LocalLifecycleOwner.current
    val now by produceState(Instant.now(), owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = Instant.now()
                delay(60_000L - value.toEpochMilli() % 60_000L)
            }
        }
    }
    UpcomingCard(state.events, now, state.zone) { event ->
        if (event == null) open()
        else controller.requestOpen(ReminderTarget(AccountStorage.accountFileKey(accountId), event.id))
    }
}
