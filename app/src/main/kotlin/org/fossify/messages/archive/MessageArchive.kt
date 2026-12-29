package org.fossify.messages.archive

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.sqlite.db.SimpleSQLiteQuery
import org.fossify.messages.admin.AdminSession
import org.fossify.messages.admin.AdminToken
import org.fossify.messages.admin.DeletionPolicy
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.extensions.archiveDB
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.getMMS
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.models.Message
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * App-private SMS/MMS archive. Capturing is explicit and idempotent, runs on the
 * caller's background thread, and streams attachments without loading them whole.
 * Only the IT area can query, export or delete records.
 */
@Suppress("TooManyFunctions")
object MessageArchive {
    private const val RETENTION_DAYS = 183
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    private const val MAX_LISTED = 500
    private const val COPY_BUFFER = 64 * 1024
    private const val MAX_NAME_LENGTH = 80
    private val UNSAFE_NAME = Regex("[^A-Za-z0-9._-]")

    fun retentionMillis(): Long = RETENTION_DAYS * DAY_MILLIS

    fun cutoff(nowMillis: Long): Long = nowMillis - retentionMillis()

    fun safeFileName(name: String): String {
        val cleaned = UNSAFE_NAME.replace(name, "_").take(MAX_NAME_LENGTH)
        return if (cleaned.isBlank() || cleaned.all { it == '_' }) "attachment" else cleaned
    }

    fun key(message: Message): String = "${if (message.isMMS) "m" else "s"}:${message.id}"

    internal fun directory(context: Context, key: String): File =
        File(File(context.filesDir, "message-archive"), safeFileName(key))

    /** Capture a message once. A failed attachment copy is reported, never hidden. */
    fun capture(context: Context, message: Message) {
        if (message.isScheduled) return
        val key = key(message)
        val dao = runCatching { context.archiveDB.dao() }
            .getOrElse {
                Diagnostics.record("archive_capture_failed", mapOf("reason" to it.javaClass.simpleName))
                return
            }
        val alreadyArchived = runCatching { dao.contains(key) }
            .getOrElse {
                Diagnostics.record("archive_capture_failed", mapOf("reason" to it.javaClass.simpleName))
                return
            }
        if (alreadyArchived != 0) return

        val failed = mutableListOf<String>()
        val names = copyAttachments(context, message, directory(context, key), failed)
        val record = ArchivedMessage(
            key = key,
            body = message.body,
            participants = message.participants.mapNotNull { it.phoneNumbers.firstOrNull()?.value }
                .joinToString(","),
            dateMillis = message.millis(),
            incoming = message.isReceivedMessage(),
            status = message.status,
            threadId = message.threadId,
            isMms = message.isMMS,
            attachments = names.joinToString("\n"),
        )
        runCatching { dao.insert(record) }
            .onSuccess {
                val kind = if (record.isMms) "mms" else "sms"
                val direction = if (record.incoming) "in" else "out"
                Diagnostics.record("archive_capture", mapOf("kind" to kind, "direction" to direction))
                if (failed.isNotEmpty()) {
                    val count = failed.size.toString()
                    Diagnostics.record("archive_capture_incomplete", mapOf("failed" to count))
                }
                pruneIfDue(context)
            }
            .onFailure {
                Diagnostics.record("archive_capture_failed", mapOf("reason" to it.javaClass.simpleName))
            }
    }

    private fun copyAttachments(
        context: Context,
        message: Message,
        dir: File,
        failed: MutableList<String>,
    ): List<String> {
        val attachments = message.attachment?.attachments.orEmpty()
        if (attachments.isEmpty()) return emptyList()
        val names = mutableListOf<String>()
        attachments.forEachIndexed { index, attachment ->
            val name = "${index}-${safeFileName(attachment.filename.ifBlank { "attachment" })}"
            runCatching {
                val input = context.contentResolver.openInputStream(attachment.getUri())
                    ?: error("attachment_unavailable")
                input.use { source ->
                    FileOutputStream(File(dir.apply { mkdirs() }, name)).use { target ->
                        source.copyTo(target, COPY_BUFFER)
                    }
                }
                names.add(name)
            }.onFailure {
                failed.add(it.javaClass.simpleName)
                Diagnostics.record("archive_attachment_failed", mapOf("reason" to it.javaClass.simpleName))
            }
        }
        return names
    }

    /** Daily, opportunistic pruning only; no alarm, service or always-on worker. */
    fun pruneIfDue(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val config = context.config
        if (config.lastArchivePruneMillis != 0L &&
            nowMillis - config.lastArchivePruneMillis < DAY_MILLIS
        ) {
            return
        }
        val cutoff = cutoff(nowMillis)
        runCatching {
            val dao = context.archiveDB.dao()
            dao.olderThan(cutoff).forEach { directory(context, it.key).deleteRecursively() }
            val removed = dao.prune(cutoff)
            config.lastArchivePruneMillis = nowMillis
            Diagnostics.record("archive_prune", mapOf("removed" to removed.toString()))
        }.onFailure {
            Diagnostics.record("archive_prune_failed", mapOf("reason" to it.javaClass.simpleName))
        }
    }

    /** Requires a live IT token; returns no records without one. */
    fun list(context: Context, term: String = "", token: AdminToken? = null): List<ArchivedMessage> {
        if (!DeletionPolicy.instance.canDelete(token)) return emptyList()
        return runCatching {
            val dao = context.archiveDB.dao()
            if (term.isBlank()) {
                dao.latest(MAX_LISTED)
            } else {
                val pattern = "%$term%"
                dao.search(
                    SimpleSQLiteQuery(
                        "SELECT * FROM archived_messages WHERE body LIKE ? OR participants LIKE ? " +
                            "ORDER BY dateMillis DESC LIMIT ?",
                        arrayOf<Any>(pattern, pattern, MAX_LISTED),
                    ),
                )
            }
        }.getOrElse {
            Diagnostics.record("archive_query_failed", mapOf("reason" to it.javaClass.simpleName))
            emptyList()
        }
    }

    /** Requires a live IT token; logs only the number of records, never their content. */
    fun delete(context: Context, keys: Collection<String>): Int {
        if (!DeletionPolicy.instance.requireDeletionAllowed(
                AdminSession.currentToken(), "archive_delete"
            )
        ) {
            return 0
        }
        val deleted = runCatching {
            val dao = context.archiveDB.dao()
            var count = 0
            keys.forEach { key ->
                dao.get(key)?.let {
                    directory(context, key).deleteRecursively()
                    dao.delete(key)
                    count++
                }
            }
            count
        }.getOrElse {
            Diagnostics.record("archive_delete_failed", mapOf("reason" to it.javaClass.simpleName))
            0
        }
        Diagnostics.record("it_archive_delete", mapOf("records" to deleted.toString()))
        return deleted
    }

    private val reconciling = AtomicBoolean(false)
    private const val RECONCILE_BATCH_SIZE = 200

    /** Bounded reconciliation pass: captures provider messages missing from the archive.
     * Safe to call multiple times; only one reconciliation runs at a time. */
    @Suppress("TooGenericExceptionCaught")
    fun reconcile(context: Context) {
        if (!reconciling.compareAndSet(false, true)) return
        try {
            val dao = context.archiveDB.dao()
            processReconcileBatches(context, dao)
        } catch (e: Exception) {
            Diagnostics.record("archive_reconcile_failed", mapOf("reason" to e.javaClass.simpleName))
        } finally {
            reconciling.set(false)
        }
    }

    private fun processReconcileBatches(context: Context, dao: ArchiveDao) {
        var offset = 0L
        var reconciled = 0
        var moreBatches = true
        while (moreBatches) {
            val smsBatch = context.getMessages(
                0L, includeScheduledMessages = false, limit = RECONCILE_BATCH_SIZE.toInt()
            )
            val mmsBatch = context.getMMS(
                sortOrder = "${Sms.DATE} DESC LIMIT $RECONCILE_BATCH_SIZE OFFSET $offset"
            )
            val batch = (smsBatch + mmsBatch).distinctBy { key(it) }
            if (batch.isEmpty()) {
                moreBatches = false
            } else {
                val newlyCaptured = batchForEachCapture(context, dao, batch)
                reconciled += newlyCaptured
                if (batch.size < RECONCILE_BATCH_SIZE) {
                    moreBatches = false
                } else {
                    offset += RECONCILE_BATCH_SIZE
                }
            }
        }
        Diagnostics.record("archive_reconcile", mapOf("captured" to reconciled.toString()))
    }

    private fun batchForEachCapture(context: Context, dao: ArchiveDao, batch: List<Message>): Int {
        var captured = 0
        batch.forEach { message ->
            val k = key(message)
            if (dao.contains(k) == 0) {
                capture(context, message)
                captured++
            }
        }
        return captured
    }
}
