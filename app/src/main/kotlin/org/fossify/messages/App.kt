package org.fossify.messages

import android.database.ContentObserver
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import org.fossify.commons.FossifyApp
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.archive.MessageArchive
import org.fossify.messages.extensions.rescheduleAllScheduledMessages
import org.fossify.messages.helpers.CrewMessageRetention
import org.fossify.messages.helpers.MessagingCache
import java.io.File

const val EXPORT_FILE_MAX_AGE_MILLIS = 60L * 60 * 1000

class App : FossifyApp() {
    override val isAppLockFeatureAvailable = true

    override fun onCreate() {
        super.onCreate()
        Diagnostics.initialize(this)
        if (hasPermission(PERMISSION_READ_CONTACTS)) {
            listOf(
                ContactsContract.Contacts.CONTENT_URI,
                ContactsContract.Data.CONTENT_URI,
                ContactsContract.DisplayPhoto.CONTENT_URI
            ).forEach {
                try {
                    contentResolver.registerContentObserver(it, true, contactsObserver)
                } catch (_: Exception) {
                }
            }
        }

        ensureBackgroundThread {
            rescheduleAllScheduledMessages()
            MessageArchive.pruneIfDue(this)
            MessageArchive.reconcile(this)
            CrewMessageRetention.cleanup(this)
            cleanupOldExportFiles(this)
        }
    }

    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            MessagingCache.namePhoto.evictAll()
            MessagingCache.participantsCache.evictAll()
        }
    }
}

/** Removes export files older than one hour so temporary exports do not accumulate. */
private fun cleanupOldExportFiles(context: Context) {
    val exportDir = File(context.cacheDir, "archive")
    if (!exportDir.exists()) return
    val cutoff = System.currentTimeMillis() - EXPORT_FILE_MAX_AGE_MILLIS
    exportDir.listFiles()?.forEach { file ->
        if (file.extension == "zip" && file.lastModified() < cutoff) {
            file.delete()
        }
    }
}
