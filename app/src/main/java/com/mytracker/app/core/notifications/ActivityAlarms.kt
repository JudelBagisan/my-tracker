package com.mytracker.app.core.notifications

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri
import android.os.Build
import com.mytracker.app.MainActivity
import com.mytracker.app.R
import com.mytracker.app.core.database.*
import com.mytracker.app.core.sync.UploadRuntime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

internal const val REMINDER_CHANNEL = "activity_reminders"
private const val OPEN = "com.mytracker.app.OPEN_REMINDER"
private const val DUE = "due"

data class ReminderTarget(val accountKey: String, val activityId: String)

internal fun Intent.reminderTarget(): ReminderTarget? {
    val uri = data ?: return null
    if (action != OPEN || uri.scheme != "tracker-reminder" || uri.host != "open") return null
    return uri.target()
}

private fun Uri.target(): ReminderTarget? {
    val parts = pathSegments
    if (parts.size != 2 || !parts[0].matches(Regex("[0-9a-f]{64}")) ||
        !parts[1].matches(Regex("[0-9a-f-]{36}"))) return null
    return ReminderTarget(parts[0], parts[1])
}

internal class ActivityAlarms(private val context: Context) {
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        notifications.createNotificationChannel(NotificationChannel(REMINDER_CHANNEL, "Activity reminders",
            NotificationManager.IMPORTANCE_HIGH))
    }

    fun notificationsAllowed(): Boolean =
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) && notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(REMINDER_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun exactAllowed() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun alarmIntent(target: ReminderTarget, due: Long): Intent =
        Intent(context, ReminderReceiver::class.java)
            .setData("tracker-reminder://alarm/${target.accountKey}/${target.activityId}".toUri())
            .putExtra(DUE, due)

    private fun tag(target: ReminderTarget) = "${target.accountKey}/${target.activityId}"

    private fun existing(target: ReminderTarget): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, alarmIntent(target, 0),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)

    fun awaiting(target: ReminderTarget) = existing(target) != null

    fun cancel(target: ReminderTarget) {
        val pending = existing(target)
        if (pending != null) {
            alarms.cancel(pending)
            pending.cancel()
        }
        notifications.cancel(tag(target), 1)
    }

    fun schedule(target: ReminderTarget, due: Long): Timing {
        if (due <= System.currentTimeMillis()) return Timing.BLOCKED
        return try {
            ensureChannel()
            if (!notificationsAllowed()) return Timing.BLOCKED
            val pending = PendingIntent.getBroadcast(context, 0, alarmIntent(target, due),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (exactAllowed()) {
                try {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending)
                    return Timing.EXACT
                } catch (_: SecurityException) {
                    // Access may have changed between the check and this call.
                }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending)
            Timing.APPROXIMATE
        } catch (_: RuntimeException) {
            Timing.BLOCKED
        }
    }

    fun post(target: ReminderTarget, event: ActivityRow): Boolean {
        if (!notificationsAllowed()) return false
        val intent = Intent(context, MainActivity::class.java).setAction(OPEN)
            .setData("tracker-reminder://open/${target.accountKey}/${target.activityId}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val time = event.start()?.format(DateTimeFormatter.ofPattern("MMM d · h:mm a z", Locale.ENGLISH))
            ?: "${event.date()} · All day"
        val alert = Notification.Builder(context, REMINDER_CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder).setContentTitle(event.title).setContentText(time)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(tap).setOnlyAlertOnce(true).setAutoCancel(true).build()
        return try {
            notifications.notify(tag(target), 1, alert)
            true
        } catch (_: SecurityException) { false }
    }
}

/** No network or token refresh is required to deliver an alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.data?.target() ?: return
        val due = intent.getLongExtra(DUE, 0L)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                UploadRuntime.get(context).storage.deliverReminder(target, due)
            } catch (_: Exception) {
                // A missing or unreadable account must never produce an unverified alert.
            } finally {
                pending.finish()
            }
        }
    }
}
