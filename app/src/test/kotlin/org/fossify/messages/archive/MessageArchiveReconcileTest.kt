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
            MessageArchive.SmsBatch(emptyList(), null)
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
                )
                2 -> MessageArchive.SmsBatch(emptyList(), null)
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
                1 -> MessageArchive.SmsBatch(listOf(sms(1L, 10), sms(2L, 9)), MessageArchive.SmsCursor(9500L, 2L))
                2 -> MessageArchive.SmsBatch(listOf(sms(3L, 8), sms(4L, 7)), MessageArchive.SmsCursor(7001L, 4L))
                3 -> MessageArchive.SmsBatch(listOf(sms(5L, 6)), MessageArchive.SmsCursor(6000L, 5L))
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
                )
                2 -> MessageArchive.SmsBatch(
                    listOf(sms(8L, 100, threadId = 3)),
                    oldest = MessageArchive.SmsCursor(100_000L, 8L),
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
            mmsQuery = { _, _ -> queryCalls++; emptyList() },
            pageSize = 10,
            capture = { it.size },
        )
        assertEquals(0, captured)
        assertEquals(1, queryCalls)
    }

    @Test
    fun shortMmsBatchTerminatesAfterOnePage() {
        var queryCalls = 0
        var lastOlderThan: Int? = Int.MIN_VALUE
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThanSeconds, limit ->
                queryCalls++
                lastOlderThan = olderThanSeconds
                assertEquals(10, limit)
                listOf(mms(1L, 5000), mms(2L, 4000))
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
        val cursors = mutableListOf<Int?>()
        val ids = mutableListOf<Long>()
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThanSeconds, _ ->
                queryCalls++
                cursors += olderThanSeconds
                when (queryCalls) {
                    1 -> listOf(mms(1L, 10000, 1), mms(2L, 9000, 2))
                    2 -> listOf(mms(3L, 8000, 3), mms(4L, 7000, 4))
                    3 -> emptyList()
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { batch -> ids += batch.map { it.id }; batch.size },
        )

        assertEquals(4, captured)
        assertEquals(3, queryCalls)
        assertEquals(listOf<Int?>(null, 9000, 7000), cursors)
        assertEquals(listOf(1L, 2L, 3L, 4L), ids)
    }

    @Test
    fun exactSizeMmsPageFollowedByShortPageTerminates() {
        var queryCalls = 0
        val captured = MessageArchive.reconcileMmsPages(
            mmsQuery = { _, _ ->
                queryCalls++
                when (queryCalls) {
                    1 -> listOf(mms(1L, 30), mms(2L, 20))
                    2 -> listOf(mms(3L, 10))
                    else -> error("unexpected query call $queryCalls")
                }
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(3, captured)
        assertEquals(2, queryCalls)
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
        assertEquals("date < ? OR (date = ? AND _id < ?)", selectionNext)
        assertFalse(selectionNext.contains("THREAD_ID"))
        assertEquals(listOf("1700000000123", "1700000000123", "42"), argsNext?.toList())
    }

    @Test
    fun smsSortOrderIsDateDescIdDescWithLimit() {
        assertEquals("date DESC, _id DESC LIMIT 50", MessageArchive.smsSortOrder(50))
        assertEquals("date DESC, _id DESC LIMIT 200", MessageArchive.smsSortOrder(200))
    }

    @Test
    fun mmsProductionSelectionHasNoThreadFilter() {
        val (selectionFirst, argsFirst) = MessageArchive.mmsSelection(null)
        assertNull(selectionFirst)
        assertNull(argsFirst)

        val (selectionNext, argsNext) = MessageArchive.mmsSelection(1700000000)
        assertEquals("date < 1700000000", selectionNext)
        val next = requireNotNull(selectionNext)
        assertFalse(next.contains("THREAD_ID"))
        assertFalse(next.contains("thread_id"))
        assertNull(argsNext)
    }

    @Test
    fun reconcileMmsPagesPassesNullCursorThenOldestSeconds() {
        val seen = mutableListOf<Int?>()
        MessageArchive.reconcileMmsPages(
            mmsQuery = { olderThanSeconds, _ ->
                seen += olderThanSeconds
                if (olderThanSeconds == null) listOf(mms(10L, 500), mms(11L, 400)) else emptyList()
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(listOf<Int?>(null, 400), seen)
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
                )
                2 -> MessageArchive.SmsBatch(
                    // sms(2) repeats (same timestamp window overlap) plus a new one
                    listOf(sms(2L, 900), sms(3L, 800)),
                    oldest = MessageArchive.SmsCursor(800_000L, 3L),
                )
                3 -> MessageArchive.SmsBatch(emptyList(), null)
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
                    )
                } else {
                    MessageArchive.SmsBatch(emptyList(), null)
                }
            },
            pageSize = 2,
            capture = { it.size },
        )
        assertEquals(listOf<MessageArchive.SmsCursor?>(null, MessageArchive.SmsCursor(400_123L, 11L)), seen)
    }

}
