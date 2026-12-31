package org.fossify.messages.archive

import android.content.Context
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.extensions.archiveDB

/** Keeps archived delivery status in sync with the telephony provider. */
object ArchiveStatus {
    fun update(context: Context, isMms: Boolean, id: Long, status: Int) {
        val key = "${if (isMms) "m" else "s"}:$id"
        runCatching { context.archiveDB.dao().updateStatus(key, status) }
            .onFailure {
                Diagnostics.record("archive_status_failed", mapOf("reason" to it.javaClass.simpleName))
            }
    }
}
