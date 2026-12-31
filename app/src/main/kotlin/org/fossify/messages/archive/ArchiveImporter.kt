package org.fossify.messages.archive

import android.content.Context
import android.content.ContentUris
import android.provider.Telephony.Mms
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.extensions.getMMS
import org.fossify.messages.extensions.getSmsMessage

/** Captures a message that was just restored into the telephony provider by an import. */
object ArchiveImporter {
    fun captureFromProvider(context: Context, isMms: Boolean, id: Long) {
        runCatching {
            val message = if (isMms) {
                context.getMMS(ContentUris.withAppendedId(Mms.CONTENT_URI, id))
            } else {
                context.getSmsMessage(id)
            }
            if (message == null) {
                Diagnostics.record("archive_import_capture_failed", mapOf("reason" to "message_not_found"))
            } else {
                MessageArchive.capture(context, message)
            }
        }.onFailure {
            Diagnostics.record(
                "archive_import_capture_failed",
                mapOf("reason" to it.javaClass.simpleName),
            )
        }
    }
}
