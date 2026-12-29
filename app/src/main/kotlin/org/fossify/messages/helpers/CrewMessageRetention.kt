package org.fossify.messages.helpers

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.messagesDB

/** Removes crew-visible messages after 90 days. The IT archive is a separate store. */
object CrewMessageRetention {
    const val RETENTION_DAYS = 90
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    fun cutoffMillis(nowMillis: Long): Long = nowMillis - RETENTION_DAYS * DAY_MILLIS

    fun cleanup(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val config = context.config
        if (config.lastCrewRetentionCheckMillis != 0L &&
            nowMillis - config.lastCrewRetentionCheckMillis < DAY_MILLIS
        ) {
            return
        }

        val crewCutoffMillis = cutoffMillis(nowMillis)
        val crewCutoffSeconds = (crewCutoffMillis / 1000L).toInt()
        runCatching {
            val smsDeleted = context.contentResolver.delete(
                Sms.CONTENT_URI, "${Sms.DATE} < ?", arrayOf(crewCutoffMillis.toString())
            )
            val mmsDeleted = context.contentResolver.delete(
                Mms.CONTENT_URI, "${Mms.DATE} < ?", arrayOf(crewCutoffSeconds.toString())
            )
            val dbDeleted = context.messagesDB.deleteOlderThan(crewCutoffSeconds)
            val emptyConversations = context.conversationsDB.deleteEmptyConversations()
            config.lastCrewRetentionCheckMillis = nowMillis
            Diagnostics.record(
                "crew_retention_deleted",
                mapOf(
                    "sms" to smsDeleted.toString(),
                    "mms" to mmsDeleted.toString(),
                    "db" to dbDeleted.toString(),
                    "conversations" to emptyConversations.toString(),
                ),
            )
            refreshConversations()
        }.onFailure {
            Diagnostics.record("crew_retention_failed", mapOf("reason" to it.javaClass.simpleName))
        }
    }
}
