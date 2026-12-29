package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.helpers.NotificationHelper
import org.fossify.messages.helpers.THREAD_ID

/** Re-poses the unread conversation notification on the repeating 60-second alarm. */
class NotificationReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, -1L)
        if (threadId == -1L) return
        ensureBackgroundThread {
            val latest = context.getMessages(threadId, limit = 1).lastOrNull()
            if (latest == null) {
                Diagnostics.record("notification_reminder_skipped")
                return@ensureBackgroundThread
            }
            NotificationHelper(context).showMessageNotification(
                messageId = latest.id,
                isMms = latest.isMMS,
                address = latest.senderPhoneNumber,
                body = latest.body,
                threadId = threadId,
                bitmap = null,
                sender = latest.senderName,
                alertOnlyOnce = false,
            )
            Diagnostics.record("notification_reminder_fired")
        }
    }
}
