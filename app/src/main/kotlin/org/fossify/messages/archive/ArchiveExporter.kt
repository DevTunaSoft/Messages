package org.fossify.messages.archive

import android.content.Context
import org.fossify.messages.admin.AdminSession
import org.fossify.messages.admin.AdminToken
import org.fossify.messages.admin.DeletionPolicy
import org.fossify.messages.admin.Diagnostics
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Content-bearing archive export, only ever called from the authenticated IT area. */
object ArchiveExporter {
    private const val BUFFER = 64 * 1024
    private const val ENTRIES = "attachments"

    /** Requires a live IT admin token before producing any export file.
     * Uses an unpredictable filename to prevent guessing attacks. */
    fun exportZip(context: Context, records: List<ArchivedMessage>, token: AdminToken? = null): File? {
        if (!DeletionPolicy.instance.canDelete(token)) return null
        return runCatching {
            val dir = File(context.cacheDir, "archive").apply { mkdirs() }
            val out = File(dir, "archive-export-${UUID.randomUUID().toString()}.zip")
            ZipOutputStream(FileOutputStream(out)).use { zip ->
                writeText(zip, records)
                writeAttachments(zip, context, records)
            }
            Diagnostics.record("it_archive_export", mapOf("records" to records.size.toString()))
            out
        }.getOrElse {
            Diagnostics.record("archive_export_failed", mapOf("reason" to it.javaClass.simpleName))
            null
        }
    }

    private fun writeText(zip: ZipOutputStream, records: List<ArchivedMessage>) {
        zip.putNextEntry(ZipEntry("messages.txt"))
        records.forEach { record ->
            val fields = listOf(
                record.key, record.dateMillis.toString(), record.incoming.toString(),
                record.isMms.toString(), record.threadId.toString(), record.status.toString(),
                record.participants, record.body.replace("\n", "\\n"),
                record.attachments.replace("\n", ","),
            )
            zip.write((fields.joinToString("\t") + "\n").toByteArray(Charsets.UTF_8))
        }
        zip.closeEntry()
    }

    private fun writeAttachments(zip: ZipOutputStream, context: Context, records: List<ArchivedMessage>) {
        records.forEach { record ->
            record.attachments.split('\n').filter { it.isNotBlank() }.forEach { name ->
                writeAttachment(zip, context, record.key, name)
            }
        }
    }

    private fun writeAttachment(zip: ZipOutputStream, context: Context, key: String, name: String) {
        val file = File(MessageArchive.directory(context, key), name)
        if (file.exists()) {
            zip.putNextEntry(ZipEntry("$ENTRIES/${MessageArchive.safeFileName(key)}/$name"))
            FileInputStream(file).use { it.copyTo(zip, BUFFER) }
            zip.closeEntry()
        }
    }
}
