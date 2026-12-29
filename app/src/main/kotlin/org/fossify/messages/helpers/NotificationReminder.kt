package org.fossify.messages.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.AlarmManagerCompat
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.receivers.NotificationReminderReceiver

/** Re-alerts an unread conversation every 60 seconds until it is opened or marked read. */
object NotificationReminder {
    const val INTERVAL_MILLIS = 60_000L
    private const val REQUEST_CODE_BASE = 2_000_000

    private fun pendingIntent(context: Context, threadId: Long): PendingIntent {
        val intent = Intent(context, NotificationReminderReceiver::class.java).apply {
            putExtra(THREAD_ID, threadId)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_BASE + threadId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun schedule(context: Context, threadId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + INTERVAL_MILLIS
        val operation = pendingIntent(context, threadId)
        runCatching {
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
            if (exactAllowed) {
                AlarmManagerCompat.setExactAndAllowWhileIdle(
                    alarmManager, AlarmManager.RTC_WAKEUP, triggerAt, operation
                )
            } else {
                alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP, triggerAt, INTERVAL_MILLIS, operation
                )
            }
            Diagnostics.record(
                "notification_reminder_scheduled", mapOf("exact" to exactAllowed.toString())
            )
        }.onFailure {
            Diagnostics.record(
                "notification_reminder_failed", mapOf("reason" to it.javaClass.simpleName)
            )
        }
    }

    fun cancel(context: Context, threadId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context, threadId))
        Diagnostics.record("notification_reminder_cancelled")
    }
}
