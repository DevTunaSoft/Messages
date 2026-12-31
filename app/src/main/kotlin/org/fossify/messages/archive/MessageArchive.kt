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
import org.fossify.messages.messaging.MessagingUtils.Companion.ADDRESS_SEPARATOR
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
        return listAuthorized(term, token, DeletionPolicy.instance) {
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
        }
    }

    internal fun listAuthorized(
        @Suppress("UNUSED_PARAMETER") term: String,
        token: AdminToken?,
        policy: DeletionPolicy,
        fetch: () -> List<ArchivedMessage>,
    ): List<ArchivedMessage> {
        if (!policy.canDelete(token)) return emptyList()
        return runCatching { fetch() }.getOrElse {
            Diagnostics.record("archive_query_failed", mapOf("reason" to it.javaClass.simpleName))
            emptyList()
        }
    }

    /** Requires a live IT token; logs only the number of records, never their content. */
    fun delete(context: Context, keys: Collection<String>): Int {
        return deleteAuthorized(keys, AdminSession.currentToken(), DeletionPolicy.instance) { key ->
            val dao = context.archiveDB.dao()
            val record = dao.get(key) ?: return@deleteAuthorized false
            directory(context, key).deleteRecursively()
            dao.delete(key)
            true
        }
    }

    internal fun deleteAuthorized(
        keys: Collection<String>,
        token: AdminToken?,
        policy: DeletionPolicy,
        deleteOne: (String) -> Boolean,
    ): Int {
        if (!policy.requireDeletionAllowed(token, "archive_delete")) {
            return 0
        }
        val deleted = runCatching {
            var count = 0
            keys.forEach { key -> if (deleteOne(key)) count++ }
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

    /** Query a batch of SMS messages across all threads, older than the given cursor.
     * Production implementation queries the SMS content provider directly (no thread filter).
     * Cursor uses raw provider millis + _id to avoid skipping same-timestamp rows.
     */
    data class SmsCursor(val dateMillis: Long, val id: Long)
    data class SmsBatch(val messages: List<Message>, val oldest: SmsCursor?, val providerCount: Int)

    typealias SmsBatchQuery = (olderThan: SmsCursor?, limit: Int) -> SmsBatch

    /** Query a batch of MMS messages across all threads, older than the given cursor.
     * Production implementation queries the MMS content provider directly (no thread filter).
     * MMS.DATE is in seconds; cursor uses date+_id to avoid skipping same-second rows.
     */
    data class MmsCursor(val dateSeconds: Int, val id: Long)
    data class MmsBatch(val messages: List<Message>, val oldest: MmsCursor?, val providerCount: Int)

    typealias MmsBatchQuery = (olderThan: MmsCursor?, limit: Int) -> MmsBatch

    /** Bounded reconciliation pass: captures provider messages missing from the archive.
     * Safe to call multiple times; only one reconciliation runs at a time.
     * Uses production provider queries for SMS and MMS. Limited to archive retention window.
     */
    fun reconcile(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val cutoffMillis = cutoff(nowMillis)
        val cutoffSeconds = (cutoffMillis / 1000).toInt()
        reconcile(
            context = context,
            smsQuery = { olderThan, limit -> querySmsBatch(context, olderThan, limit, cutoffMillis) },
            mmsQuery = { olderThan, limit -> queryMmsBatch(context, olderThan, limit, cutoffSeconds) },
            pageSize = RECONCILE_BATCH_SIZE,
        )
    }

    /** Bounded reconciliation pass with injectable batch queries (for testing).
     * @param smsQuery injectable SMS batch query
     * @param mmsQuery injectable MMS batch query
     * @param pageSize number of messages per page
     * @param capture injectable capture callback; receives each batch, returns newly captured count
     */
    @Suppress("TooGenericExceptionCaught")
    fun reconcile(
        context: Context,
        smsQuery: SmsBatchQuery,
        mmsQuery: MmsBatchQuery,
        pageSize: Int = RECONCILE_BATCH_SIZE,
        capture: (List<Message>) -> Int = { batch ->
            batchForEachCapture(context, context.archiveDB.dao(), batch)
        },
    ) {
        if (!reconciling.compareAndSet(false, true)) return
        try {
            var totalCaptured = 0
            totalCaptured += reconcileSmsPages(smsQuery, pageSize, capture)
            totalCaptured += reconcileMmsPages(mmsQuery, pageSize, capture)
            Diagnostics.record("archive_reconcile", mapOf("captured" to totalCaptured.toString()))
        } catch (e: Exception) {
            Diagnostics.record("archive_reconcile_failed", mapOf("reason" to e.javaClass.simpleName))
        } finally {
            reconciling.set(false)
        }
    }

    /** Pages SMS messages across all threads using a date+id cursor.
     * SMS.DATE is in milliseconds. Cursor uses raw provider millis and _id from
     * the batch so rows sharing a timestamp are not skipped or repeated.
     * Continuation is based on provider rows read, not converted/captured count.
     */
    internal fun reconcileSmsPages(
        smsQuery: SmsBatchQuery,
        pageSize: Int,
        capture: (List<Message>) -> Int,
    ): Int {
        var reconciled = 0
        var olderThan: SmsCursor? = null  // null = no filter, start from newest
        var shouldContinue = true
        while (shouldContinue) {
            val batch = smsQuery(olderThan, pageSize)
            if (batch.messages.isNotEmpty()) {
                reconciled += capture(batch.messages)
            }
            val oldest = batch.oldest
            shouldContinue = batch.providerCount >= pageSize && oldest != null
            if (shouldContinue) {
                olderThan = oldest
            }
        }
        return reconciled
    }

    /** Pages MMS messages across all threads using a date+id cursor.
     * MMS.DATE and Message.date are both seconds. Cursor uses raw provider
     * seconds and _id so rows sharing a timestamp are not skipped or repeated.
     * Continuation is based on provider rows read, not successful conversions.
     */
    internal fun reconcileMmsPages(
        mmsQuery: MmsBatchQuery,
        pageSize: Int,
        capture: (List<Message>) -> Int,
    ): Int {
        var reconciled = 0
        var olderThan: MmsCursor? = null  // null = no filter, start from newest
        var shouldContinue = true
        while (shouldContinue) {
            val batch = mmsQuery(olderThan, pageSize)
            if (batch.messages.isNotEmpty()) {
                reconciled += capture(batch.messages)
            }
            val oldest = batch.oldest
            shouldContinue = batch.providerCount >= pageSize && oldest != null
            if (shouldContinue) {
                olderThan = oldest
            }
        }
        return reconciled
    }

    /** Production SMS batch query: queries all threads, ordered by date DESC, _id DESC.
     * date units: milliseconds (Sms.DATE is in millis). Limited to the archive window.
     */
    internal fun querySmsBatch(
        context: Context,
        olderThan: SmsCursor?,
        limit: Int,
        cutoffMillis: Long = 0L,
    ): SmsBatch {
        val (selection, selectionArgs) = smsSelection(olderThan, cutoffMillis)
        val sortOrder = smsSortOrder(limit)
        return querySmsCursor(context, selection, selectionArgs, sortOrder)
    }

    /** Production MMS batch query: queries all threads, ordered by date DESC, _id DESC.
     * date units: seconds (Mms.DATE is in seconds). Limited to the archive window.
     */
    internal fun queryMmsBatch(
        context: Context,
        olderThan: MmsCursor?,
        limit: Int,
        cutoffSeconds: Int = 0,
    ): MmsBatch {
        val (selection, selectionArgs) = mmsSelection(olderThan, cutoffSeconds)
        val sortOrder = mmsSortOrder(limit)
        return queryMmsCursor(context, selection, selectionArgs, sortOrder)
    }

    // =========================================================================
    // Internal query construction (testable without Android Context)
    // =========================================================================

    /** Builds SMS selection and args for a date+id cursor across all threads.
     * No THREAD_ID filter: queries every thread. Applies archive retention cutoff.
     */
    internal fun smsSelection(olderThan: SmsCursor?, cutoffMillis: Long = 0L): Pair<String, Array<String>?> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (olderThan != null) {
            parts.add("(${Sms.DATE} < ? OR (${Sms.DATE} = ? AND ${Sms._ID} < ?))")
            val millis = olderThan.dateMillis.toString()
            args.add(millis)
            args.add(millis)
            args.add(olderThan.id.toString())
        }
        if (cutoffMillis > 0L) {
            parts.add("${Sms.DATE} >= ?")
            args.add(cutoffMillis.toString())
        }
        val selection = parts.joinToString(" AND ")
        return selection to if (args.isEmpty()) null else args.toTypedArray()
    }

    /** SMS sort order: newest first, deterministic tie-break, bounded by limit. */
    internal fun smsSortOrder(limit: Int): String {
        return "${Sms.DATE} DESC, ${Sms._ID} DESC LIMIT $limit"
    }

    /** Builds MMS selection and args for a date+id cursor across all threads.
     * MMS date is in seconds; no THREAD_ID filter. Applies archive retention cutoff.
     */
    internal fun mmsSelection(olderThan: MmsCursor?, cutoffSeconds: Int = 0): Pair<String, Array<String>?> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (olderThan != null) {
            parts.add("(${Mms.DATE} < ? OR (${Mms.DATE} = ? AND ${Mms._ID} < ?))")
            val seconds = olderThan.dateSeconds.toString()
            args.add(seconds)
            args.add(seconds)
            args.add(olderThan.id.toString())
        }
        if (cutoffSeconds > 0) {
            parts.add("${Mms.DATE} >= ?")
            args.add(cutoffSeconds.toString())
        }
        val selection = parts.joinToString(" AND ")
        return selection to if (args.isEmpty()) null else args.toTypedArray()
    }

    /** MMS sort order: newest first, deterministic tie-break, bounded by limit. */
    internal fun mmsSortOrder(limit: Int): String {
        return "${Mms.DATE} DESC, ${Mms._ID} DESC LIMIT $limit"
    }

    /** Queries MMS cursor across all threads and maps rows to [Message].
     * Returns raw provider seconds+id of the oldest row so paging can advance
     * without skipping/repeating rows that share a timestamp.
     */
    private fun queryMmsCursor(
        context: Context,
        selection: String,
        selectionArgs: Array<String>?,
        sortOrder: String,
    ): MmsBatch {
        val projection = arrayOf(Mms._ID, Mms.DATE)
        return context.contentResolver.query(
            Mms.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        ).use { cursor ->
            if (cursor == null) return MmsBatch(emptyList(), null, 0)
            val messages = mutableListOf<Message>()
            var oldest: MmsCursor? = null
            var providerCount = 0
            while (cursor.moveToNext()) {
                providerCount++
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(Mms._ID))
                val dateSeconds = cursor.getInt(cursor.getColumnIndexOrThrow(Mms.DATE))
                oldest = when {
                    oldest == null -> MmsCursor(dateSeconds, id)
                    dateSeconds < oldest.dateSeconds -> MmsCursor(dateSeconds, id)
                    dateSeconds == oldest.dateSeconds && id < oldest.id -> MmsCursor(dateSeconds, id)
                    else -> oldest
                }
                val uri = android.net.Uri.withAppendedPath(Mms.CONTENT_URI, id.toString())
                context.getMMS(messageUri = uri)?.let { messages.add(it) }
            }
            MmsBatch(messages, oldest, providerCount)
        }
    }

    /** Queries SMS cursor across all threads and maps rows to [Message].
     * Returns raw provider millis+id of the oldest row so paging can advance
     * without skipping/repeating rows that share a timestamp.
     */
    private fun querySmsCursor(
        context: Context,
        selection: String,
        selectionArgs: Array<String>?,
        sortOrder: String,
    ): SmsBatch {
        val projection = arrayOf(
            Sms._ID,
            Sms.BODY,
            Sms.TYPE,
            Sms.ADDRESS,
            Sms.DATE,
            Sms.READ,
            Sms.THREAD_ID,
            Sms.SUBSCRIPTION_ID,
            Sms.STATUS,
        )
        return context.contentResolver.query(
            Sms.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        ).use { cursor ->
            if (cursor == null) return SmsBatch(emptyList(), null, 0)
            val messages = mutableListOf<Message>()
            var oldest: SmsCursor? = null
            var providerCount = 0
            while (cursor.moveToNext()) {
                providerCount++
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(Sms._ID))
                val body = cursor.getString(cursor.getColumnIndexOrThrow(Sms.BODY)) ?: ""
                val type = cursor.getInt(cursor.getColumnIndexOrThrow(Sms.TYPE))
                val address = cursor.getString(cursor.getColumnIndexOrThrow(Sms.ADDRESS)) ?: ""
                val dateMillis = cursor.getLong(cursor.getColumnIndexOrThrow(Sms.DATE))
                val date = (dateMillis / 1000).toInt()
                val read = cursor.getInt(cursor.getColumnIndexOrThrow(Sms.READ)) == 1
                val threadId = cursor.getLong(cursor.getColumnIndexOrThrow(Sms.THREAD_ID))
                val subscriptionId = cursor.getInt(cursor.getColumnIndexOrThrow(Sms.SUBSCRIPTION_ID))
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(Sms.STATUS))
                val participants = address.split(ADDRESS_SEPARATOR).map { number ->
                    val phoneNumber = org.fossify.commons.models.PhoneNumber(number, 0, "", number)
                    org.fossify.commons.models.SimpleContact(
                        rawId = 0,
                        contactId = 0,
                        name = "",
                        photoUri = "",
                        phoneNumbers = arrayListOf(phoneNumber),
                        birthdays = ArrayList(),
                        anniversaries = ArrayList(),
                    )
                }
                oldest = when {
                    oldest == null -> SmsCursor(dateMillis, id)
                    dateMillis < oldest.dateMillis -> SmsCursor(dateMillis, id)
                    dateMillis == oldest.dateMillis && id < oldest.id -> SmsCursor(dateMillis, id)
                    else -> oldest
                }
                messages.add(
                    Message(
                        id = id,
                        body = body,
                        type = type,
                        status = status,
                        participants = ArrayList(participants),
                        date = date,
                        read = read,
                        threadId = threadId,
                        isMMS = false,
                        attachment = null,
                        senderPhoneNumber = address,
                        senderName = "",
                        senderPhotoUri = "",
                        subscriptionId = subscriptionId,
                    )
                )
            }
            SmsBatch(messages, oldest, providerCount)
        }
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
