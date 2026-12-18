package org.fossify.messages.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveLogicTest {
    @Test
    fun retentionCoversAtLeastSixMonths() {
        assertTrue(MessageArchive.retentionMillis() >= 180L * 24 * 60 * 60 * 1000)
    }

    @Test
    fun cutoffIsSixMonthsBeforeNow() {
        val now = 1_800_000_000_000L
        assertEquals(now - MessageArchive.retentionMillis(), MessageArchive.cutoff(now))
    }

    @Test
    fun unsafeAttachmentNamesAreFlattened() {
        assertEquals("a_b_c.jpg", MessageArchive.safeFileName("a/b:c.jpg"))
        assertEquals("attachment", MessageArchive.safeFileName("///"))
    }

    @Test
    fun unsafeNamesAreLengthBounded() {
        assertEquals(80, MessageArchive.safeFileName("x".repeat(200)).length)
    }
}
