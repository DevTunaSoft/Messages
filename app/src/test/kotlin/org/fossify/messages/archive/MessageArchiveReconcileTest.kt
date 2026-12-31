package org.fossify.messages.archive

import org.fossify.messages.models.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Valid test Message instances (no Android types required). */
private fun sms(id: Long, dateSeconds: Int, threadId: Long = 100L): Message =
    Message(
        id = id,
        body = "sms body $id",
        type = 1,
        status = -1,
        participants = arrayListOf(),
        date = dateSeconds,
        read = false,
        threadId = threadId,
        isMMS = false,
        attachment = null,
        senderPhoneNumber = "1555000$id",
        senderName = "",
        senderPhotoUri = "",
        subscriptionId = 0,
    )

private fun mms(id: Long, dateSeconds: Int, threadId: Long = 200L): Message =
    Message(
        id = id,
        body = "mms body $id",
        type = 4,
        status = -1,
        participants = arrayListOf(),
        date = dateSeconds,
        read = false,
        threadId = threadId,
        isMMS = true,
        attachment = null,
        senderPhoneNumber = "1555001$id",
        senderName = "",
        senderPhotoUri = "",
        subscriptionId = 0,
    )

class MessageArchiveReconcileTest {

    @Test
    fun emptySmsBatchTerminatesImmediately() {
        var queryCalls = 0
        val smsQuery: MessageArchive.SmsBatchQuery = { _, _ ->
            queryCalls++
            MessageArchive.SmsBatch(emptyList(), null, providerCount = 0)
        }
        val captureCalls = AtomicInteger(0)

        val captured = MessageArchive.reconcileSmsPages(
            smsQuery = smsQuery,
            pageSize = 10,
            capture = { captureCalls.incrementAndGet(); it.size },
        )

        assertEquals(0, captured)
        assertEquals(1, queryCalls)
        assertEquals(0, captureCalls.get())
    }

    @Test
    fun shortSmsBatchTerminatesAfterOnePage() {
        var queryCalls = 0
        var lastOlderThan: MessageArchive.SmsCursor? = MessageArchive.SmsCursor(-1, -1)
        val smsQuery: MessageArchive.SmsBatchQuery = { olderThan, limit ->
            queryCalls++
            lastOlderThan = olderThan
            assertEquals(10, limit)
            MessageArchive.SmsBatch(
                messages = listOf(sms(1L, 1000), sms(2L, 900), sms(3L, 800)),
                oldest = MessageArchive.SmsCursor(800_000L, 3L),
                providerCount = 3,
            )
        }
        val capturedIds = mutableListOf<Long>()

        val captured = MessageArchive.reconcileSmsPages(
            smsQuery = smsQuery,
            pageSize = 10,
            capture = { batch -> capturedIds += batch.map { it.id }; batch.size },
        )

        assertEquals(3, captured)
        assertEquals(1, queryCalls)
        assertNull(lastOlderThan)
        assertEquals(listOf(1L, 2L, 3L), capturedIds)
    }

    @Test
    fun exactSizePageFollowedByEmptyTerminates() {
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.SmsCursor?>()
        val smsQuery: MessageArchive.SmsBatchQuery = { olderThan, limit ->
            queryCalls++
            cursors += olderThan
            assertEquals(3, limit)
            when (queryCalls) {
                1 -> MessageArchive.SmsBatch(
                    listOf(sms(1L, 5), sms(2L, 4), sms(3L, 3)),
                    oldest = MessageArchive.SmsCursor(3000L, 3L),
                    providerCount = 3,
                )
                2 -> MessageArchive.SmsBatch(emptyList(), null, providerCount = 0)
                else -> error("unexpected query call $queryCalls")
            }
        }

        val captured = MessageArchive.reconcileSmsPages(
            smsQuery = smsQuery,
            pageSize = 3,
            capture = { it.size },
        )

        assertEquals(3, captured)
        assertEquals(2, queryCalls)
        assertEquals(listOf<MessageArchive.SmsCursor?>(null, MessageArchive.SmsCursor(3000L, 3L)), cursors)
    }

    @Test
    fun multipleSmsPagesAdvanceCursorUsingProviderMillisAndId() {
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.SmsCursor?>()
        val seenIds = mutableListOf<Long>()
        val smsQuery: MessageArchive.SmsBatchQuery = { olderThan, _ ->
            queryCalls++
            cursors += olderThan
            when (queryCalls) {
                1 -> MessageArchive.SmsBatch(listOf(sms(1L, 10), sms(2L, 9)), MessageArchive.SmsCursor(9500L, 2L), 2)
                2 -> MessageArchive.SmsBatch(listOf(sms(3L, 8), sms(4L, 7)), MessageArchive.SmsCursor(7001L, 4L), 2)
                3 -> MessageArchive.SmsBatch(listOf(sms(5L, 6)), MessageArchive.SmsCursor(6000L, 5L), 1)
                else -> error("unexpected query call $queryCalls")
            }
        }

        val captured = MessageArchive.reconcileSmsPages(
            smsQuery = smsQuery,
            pageSize = 2,
            capture = { batch -> seenIds += batch.map { it.id }; batch.size },
        )

        assertEquals(5, captured)
        assertEquals(3, queryCalls)
        assertEquals(
            listOf<MessageArchive.SmsCursor?>(
                null,
                MessageArchive.SmsCursor(9500L, 2L),
                MessageArchive.SmsCursor(7001L, 4L),
            ),
            cursors,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), seenIds)
    }

    @Test
    fun smsCursorDoesNotSkipSameTimestampMessages() {
        // Same provider millis but different IDs; cursor must include _id tie-break.
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.SmsCursor?>()
        val smsQuery: MessageArchive.SmsBatchQuery = { olderThan, _ ->
            queryCalls++
            cursors += olderThan
            when (queryCalls) {
                1 -> MessageArchive.SmsBatch(
                    listOf(sms(10L, 100, threadId = 1), sms(9L, 100, threadId = 2)),
                    oldest = MessageArchive.SmsCursor(100_000L, 9L),
                    providerCount = 2,
                )
                2 -> MessageArchive.SmsBatch(
                    listOf(sms(8L, 100, threadId = 3)),
                    oldest = MessageArchive.SmsCursor(100_000L, 8L),
                    providerCount = 1,
                )
                else -> error("unexpected query call $queryCalls")
            }
        }

        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileSmsPages(smsQuery, 2) { batch -> ids += batch.map { it.id }; batch.size }

        assertEquals(3, captured)
        // Second page is short (< pageSize), so no third query.
        assertEquals(
            listOf<MessageArchive.SmsCursor?>(null, MessageArchive.SmsCursor(100_000L, 9L)),
            cursors,
        )
        assertEquals(listOf(10L, 9L, 8L), ids)
    }

    @Test
    fun emptyMmsBatchTerminatesImmediately() {
        var queryCalls = 0
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { _, _ -> queryCalls++; MessageArchive.MmsBatch(emptyList(), null, 0) },
            pageSize = 10,
            capture = { it.size },
        )
        assertEquals(0, captured)
        assertEquals(1, queryCalls)
    }

    @Test
    fun shortMmsBatchTerminatesAfterOnePage() {
        var queryCalls = 0
        var lastOlderThan: MessageArchive.MmsCursor? = MessageArchive.MmsCursor(-1, -1)
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, limit ->
                queryCalls++
                lastOlderThan = olderThan
                assertEquals(10, limit)
                MessageArchive.MmsBatch(
                    messages = listOf(mms(1L, 5000), mms(2L, 4000)),
                    oldest = MessageArchive.MmsCursor(4000, 2L),
                    providerCount = 2,
                )
            },
            pageSize = 10,
            capture = { it.size },
        )
        assertEquals(2, captured)
        assertEquals(1, queryCalls)
        assertNull(lastOlderThan)
    }

    @Test
    fun mmsCursorUsesSecondsAndAdvancesAcrossPages() {
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.MmsCursor?>()
        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, _ ->
                queryCalls++
                cursors += olderThan
                when (queryCalls) {
                    1 -> MessageArchive.MmsBatch(
                        listOf(mms(1L, 10000, 1), mms(2L, 9000, 2)),
                        MessageArchive.MmsCursor(9000, 2L),
                        providerCount = 2,
                    )
                    2 -> MessageArchive.MmsBatch(
                        listOf(mms(3L, 8000, 3), mms(4L, 7000, 4)),
                        MessageArchive.MmsCursor(7000, 4L),
                        providerCount = 2,
                    )
                    3 -> MessageArchive.MmsBatch(emptyList(), null, providerCount = 0)
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { batch -> ids += batch.map { it.id }; batch.size },
        )

        assertEquals(4, captured)
        assertEquals(3, queryCalls)
        assertEquals(
            listOf<MessageArchive.MmsCursor?>(
                null,
                MessageArchive.MmsCursor(9000, 2L),
                MessageArchive.MmsCursor(7000, 4L),
            ),
            cursors,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), ids)
    }

    @Test
    fun exactSizeMmsPageFollowedByShortPageTerminates() {
        var queryCalls = 0
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { _, _ ->
                queryCalls++
                when (queryCalls) {
                    1 -> MessageArchive.MmsBatch(
                        listOf(mms(1L, 30), mms(2L, 20)),
                        MessageArchive.MmsCursor(20, 2L),
                        providerCount = 2,
                    )
                    2 -> MessageArchive.MmsBatch(
                        listOf(mms(3L, 10)),
                        MessageArchive.MmsCursor(10, 3L),
                        providerCount = 1,
                    )
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(3, captured)
        assertEquals(2, queryCalls)
    }

    @Test
    fun mmsCursorDoesNotSkipSameSecondMessagesAcrossPages() {
        // More same-second messages than fit on one page; cursor must use date+_id.
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.MmsCursor?>()
        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, _ ->
                queryCalls++
                cursors += olderThan
                when (queryCalls) {
                    1 -> MessageArchive.MmsBatch(
                        listOf(mms(10L, 100, 1), mms(9L, 100, 2)),
                        MessageArchive.MmsCursor(100, 9L),
                        providerCount = 2,
                    )
                    2 -> MessageArchive.MmsBatch(
                        listOf(mms(8L, 100, 3), mms(7L, 100, 4)),
                        MessageArchive.MmsCursor(100, 7L),
                        providerCount = 2,
                    )
                    3 -> MessageArchive.MmsBatch(
                        listOf(mms(6L, 99, 5)),
                        MessageArchive.MmsCursor(99, 6L),
                        providerCount = 1,
                    )
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { batch -> ids += batch.map { it.id }; batch.size },
        )

        assertEquals(5, captured)
        assertEquals(3, queryCalls)
        assertEquals(
            listOf<MessageArchive.MmsCursor?>(
                null,
                MessageArchive.MmsCursor(100, 9L),
                MessageArchive.MmsCursor(100, 7L),
            ),
            cursors,
        )
        assertEquals(listOf(10L, 9L, 8L, 7L, 6L), ids)
    }

    // -----------------------------------------------------------------------
    // Production query behavior (no Android Context / no fake DAO)
    // -----------------------------------------------------------------------

    @Test
    fun smsProductionSelectionHasNoThreadFilterAndUsesDateIdCursor() {
        val (selectionFirst, argsFirst) = MessageArchive.smsSelection(null)
        assertEquals("", selectionFirst)
        assertNull(argsFirst)
        assertFalse(selectionFirst.contains("THREAD_ID"))
        assertFalse(selectionFirst.contains("thread_id"))

        val cursor = MessageArchive.SmsCursor(dateMillis = 1_700_000_000_123L, id = 42L)
        val (selectionNext, argsNext) = MessageArchive.smsSelection(cursor)
        assertEquals("(date < ? OR (date = ? AND _id < ?))", selectionNext)
        assertFalse(selectionNext.contains("THREAD_ID"))
        assertEquals(listOf("1700000000123", "1700000000123", "42"), argsNext?.toList())
    }

    @Test
    fun smsSortOrderIsDateDescIdDescWithLimit() {
        assertEquals("date DESC, _id DESC LIMIT 50", MessageArchive.smsSortOrder(50))
        assertEquals("date DESC, _id DESC LIMIT 200", MessageArchive.smsSortOrder(200))
    }

    @Test
    fun mmsProductionSelectionHasNoThreadFilterAndUsesDateIdCursor() {
        val (selectionFirst, argsFirst) = MessageArchive.mmsSelection(null)
        assertEquals("", selectionFirst)
        assertNull(argsFirst)

        val cursor = MessageArchive.MmsCursor(dateSeconds = 1_700_000_000, id = 42L)
        val (selectionNext, argsNext) = MessageArchive.mmsSelection(cursor)
        assertEquals("(date < ? OR (date = ? AND _id < ?))", selectionNext)
        assertFalse(selectionNext.contains("THREAD_ID"))
        assertFalse(selectionNext.contains("thread_id"))
        assertEquals(listOf("1700000000", "1700000000", "42"), argsNext?.toList())
    }

    @Test
    fun mmsSortOrderIsDateDescIdDescWithLimit() {
        assertEquals("date DESC, _id DESC LIMIT 50", MessageArchive.mmsSortOrder(50))
        assertEquals("date DESC, _id DESC LIMIT 200", MessageArchive.mmsSortOrder(200))
    }

    @Test
    fun smsSelectionAppliesRetentionCutoffBoundary() {
        val now = 1_800_000_000_000L
        val cutoffMillis = MessageArchive.cutoff(now) // 183 days before now, millis
        val (selection, args) = MessageArchive.smsSelection(null, cutoffMillis)
        assertEquals("date >= ?", selection)
        assertEquals(listOf(cutoffMillis.toString()), args?.toList())

        val cursor = MessageArchive.SmsCursor(dateMillis = cutoffMillis + 1000L, id = 7L)
        val (sel2, args2) = MessageArchive.smsSelection(cursor, cutoffMillis)
        assertEquals("(date < ? OR (date = ? AND _id < ?)) AND date >= ?", sel2)
        assertEquals(
            listOf(
                (cutoffMillis + 1000L).toString(),
                (cutoffMillis + 1000L).toString(),
                "7",
                cutoffMillis.toString(),
            ),
            args2?.toList(),
        )
    }

    @Test
    fun mmsSelectionAppliesRetentionCutoffBoundary() {
        val now = 1_800_000_000_000L
        val cutoffSeconds = (MessageArchive.cutoff(now) / 1000).toInt()
        val (selection, args) = MessageArchive.mmsSelection(null, cutoffSeconds)
        assertEquals("date >= ?", selection)
        assertEquals(listOf(cutoffSeconds.toString()), args?.toList())

        val cursor = MessageArchive.MmsCursor(dateSeconds = cutoffSeconds + 1, id = 9L)
        val (sel2, args2) = MessageArchive.mmsSelection(cursor, cutoffSeconds)
        assertEquals("(date < ? OR (date = ? AND _id < ?)) AND date >= ?", sel2)
        assertEquals(
            listOf(
                (cutoffSeconds + 1).toString(),
                (cutoffSeconds + 1).toString(),
                "9",
                cutoffSeconds.toString(),
            ),
            args2?.toList(),
        )
    }

    @Test
    fun fullMmsProviderPageWithUnconvertibleRowStillPages() {
        // Regression: continuation must be based on provider rows read, not converted messages.
        // First provider page is full (2 rows) but one MMS fails conversion (missing from messages);
        // oldest cursor must still advance so older valid rows on the next page are reconciled.
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.MmsCursor?>()
        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, limit ->
                queryCalls++
                cursors += olderThan
                assertEquals(2, limit)
                when (queryCalls) {
                    1 -> MessageArchive.MmsBatch(
                        messages = listOf(mms(10L, 100, 1)), // provider read 2 rows; id=9 unconvertible
                        oldest = MessageArchive.MmsCursor(100, 9L), // oldest provider row (unconvertible)
                        providerCount = 2,
                    )
                    2 -> MessageArchive.MmsBatch(
                        messages = listOf(mms(8L, 99, 3)),
                        oldest = MessageArchive.MmsCursor(99, 8L),
                        providerCount = 1,
                    )
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { batch -> ids += batch.map { it.id }; batch.size },
        )

        assertEquals(2, captured)
        assertEquals(2, queryCalls)
        assertEquals(
            listOf<MessageArchive.MmsCursor?>(null, MessageArchive.MmsCursor(100, 9L)),
            cursors,
        )
        assertEquals(listOf(10L, 8L), ids)
    }

    @Test
    fun fullMmsProviderPageWithAllUnconvertibleRowsStillPages() {
        // Full provider page where conversion yields no messages at all must still advance.
        var queryCalls = 0
        val cursors = mutableListOf<MessageArchive.MmsCursor?>()
        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, limit ->
                queryCalls++
                cursors += olderThan
                assertEquals(2, limit)
                when (queryCalls) {
                    1 -> MessageArchive.MmsBatch(
                        messages = emptyList(), // both provider rows failed conversion
                        oldest = MessageArchive.MmsCursor(100, 1L),
                        providerCount = 2,
                    )
                    2 -> MessageArchive.MmsBatch(
                        messages = listOf(mms(7L, 90, 3)),
                        oldest = MessageArchive.MmsCursor(90, 7L),
                        providerCount = 1,
                    )
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { batch -> ids += batch.map { it.id }; batch.size },
        )

        assertEquals(1, captured)
        assertEquals(2, queryCalls)
        assertEquals(
            listOf<MessageArchive.MmsCursor?>(null, MessageArchive.MmsCursor(100, 1L)),
            cursors,
        )
        assertEquals(listOf(7L), ids)
    }

    @Test
    fun reconcileMmsPagesPassesNullCursorThenOldestDateId() {
        val seen = mutableListOf<MessageArchive.MmsCursor?>()
        MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThan, _ ->
                seen += olderThan
                if (olderThan == null) {
                    MessageArchive.MmsBatch(
                        listOf(mms(10L, 500), mms(11L, 400)),
                        MessageArchive.MmsCursor(400, 11L),
                        providerCount = 2,
                    )
                } else {
                    MessageArchive.MmsBatch(emptyList(), null, providerCount = 0)
                }
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(listOf<MessageArchive.MmsCursor?>(null, MessageArchive.MmsCursor(400, 11L)), seen)
    }

    @Test
    fun reconcileSmsPagesWithStatefulCaptureSkipsDuplicates() {
        // Simulates real reconcile: capture updates archive state and returns only newly-captured count.
        val archivedKeys = mutableSetOf<String>()
        var queryCalls = 0
        val smsQuery: MessageArchive.SmsBatchQuery = { _, _ ->
            queryCalls++
            when (queryCalls) {
                1 -> MessageArchive.SmsBatch(
                    listOf(sms(1L, 1000), sms(2L, 900)),
                    oldest = MessageArchive.SmsCursor(900_000L, 2L),
                    providerCount = 2,
                )
                2 -> MessageArchive.SmsBatch(
                    // sms(2) repeats (same timestamp window overlap) plus a new one
                    listOf(sms(2L, 900), sms(3L, 800)),
                    oldest = MessageArchive.SmsCursor(800_000L, 3L),
                    providerCount = 2,
                )
                3 -> MessageArchive.SmsBatch(emptyList(), null, providerCount = 0)
                else -> error("unexpected query call $queryCalls")
            }
        }

        val captured = MessageArchive.reconcileSmsPages(
            smsQuery = smsQuery,
            pageSize = 2,
            capture = { batch ->
                var newly = 0
                batch.forEach { msg ->
                    val key = "sms:${msg.id}"
                    if (archivedKeys.add(key)) newly++
                }
                newly
            },
        )

        assertEquals(3, captured)
        assertEquals(setOf("sms:1", "sms:2", "sms:3"), archivedKeys)
    }

    @Test
    fun reconcileSmsPagesPassesNullCursorThenOldestDateId() {
        val seen = mutableListOf<MessageArchive.SmsCursor?>()
        MessageArchive.reconcileSmsPages(
            smsQuery = { olderThan, _ ->
                seen += olderThan
                if (olderThan == null) {
                    MessageArchive.SmsBatch(
                        listOf(sms(10L, 500), sms(11L, 400)),
                        oldest = MessageArchive.SmsCursor(dateMillis = 400_123L, id = 11L),
                        providerCount = 2,
                    )
                } else {
                    MessageArchive.SmsBatch(emptyList(), null, providerCount = 0)
                }
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(listOf<MessageArchive.SmsCursor?>(null, MessageArchive.SmsCursor(400_123L, 11L)), seen)
    }

}
