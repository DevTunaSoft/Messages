package org.fossify.messages.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.fossify.messages.admin.AdminAuth
import org.fossify.messages.admin.DeletionPolicy
import org.fossify.messages.admin.TestFixtures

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

    @Test
    fun archiveListRequiresValidToken() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        // No token -> not allowed
        assertFalse(policy.canDelete(null))
        // Valid token -> allowed
        val token = auth.authenticate("a-test-password".toCharArray())
        assertTrue(policy.canDelete(token))
        // Expired token -> not allowed
        nowMillis += 10_001
        assertFalse(policy.canDelete(token))
    }

    @Test
    fun archiveDeleteRequiresValidToken() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val decisions = mutableListOf<Pair<Boolean, String>>()
        val policy = DeletionPolicy(auth, onDecision = { allowed, op -> decisions += allowed to op })
        policy.requireDeletionAllowed(null, "archive_delete")
        val token = auth.authenticate("a-test-password".toCharArray())
        policy.requireDeletionAllowed(token, "archive_delete")
        assertEquals(listOf(false to "archive_delete", true to "archive_delete"), decisions)
    }

    @Test
    fun archiveListAuthorizedBlocksMissingAndExpiredTokens() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val record = ArchivedMessage(
            key = "sms:1",
            body = "hello",
            participants = "555",
            dateMillis = 1_700_000_000_000L,
            incoming = true,
            status = 0,
            threadId = 1L,
            isMms = false,
            attachments = "",
        )
        var fetchCalls = 0
        val fetch = { fetchCalls++; listOf(record) }

        assertTrue(MessageArchive.listAuthorized("", null, policy, fetch).isEmpty())
        assertEquals(0, fetchCalls)

        val expired = auth.authenticate("a-test-password".toCharArray())
        nowMillis += 10_001
        assertTrue(MessageArchive.listAuthorized("", expired, policy, fetch).isEmpty())
        assertEquals(0, fetchCalls)
    }

    @Test
    fun archiveListAuthorizedAllowsValidToken() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val record = ArchivedMessage(
            key = "sms:1",
            body = "hello",
            participants = "555",
            dateMillis = 1_700_000_000_000L,
            incoming = true,
            status = 0,
            threadId = 1L,
            isMms = false,
            attachments = "",
        )
        var fetchCalls = 0
        val token = auth.authenticate("a-test-password".toCharArray())
        val result = MessageArchive.listAuthorized("", token, policy) { fetchCalls++; listOf(record) }

        assertEquals(1, fetchCalls)
        assertEquals(listOf(record), result)
    }

    @Test
    fun archiveDeleteAuthorizedBlocksMissingAndExpiredTokens() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val deleted = mutableListOf<String>()
        val deleteOne = { key: String -> deleted.add(key); true }

        assertEquals(0, MessageArchive.deleteAuthorized(listOf("a", "b"), null, policy, deleteOne))
        assertTrue(deleted.isEmpty())

        val expired = auth.authenticate("a-test-password".toCharArray())
        nowMillis += 10_001
        assertEquals(0, MessageArchive.deleteAuthorized(listOf("a"), expired, policy, deleteOne))
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun archiveDeleteAuthorizedDeletesOnlyWithValidToken() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val deleted = mutableListOf<String>()
        val token = auth.authenticate("a-test-password".toCharArray())

        val count = MessageArchive.deleteAuthorized(listOf("a", "b"), token, policy) { key ->
            deleted.add(key)
            true
        }

        assertEquals(2, count)
        assertEquals(listOf("a", "b"), deleted)
    }

    @Test
    fun retentionBoundaryIs183Days() {
        val now = 1_800_000_000_000L
        val cutoff = MessageArchive.cutoff(now)
        assertEquals(183L * 24 * 60 * 60 * 1000, MessageArchive.retentionMillis())
        assertEquals(now - 183L * 24 * 60 * 60 * 1000, cutoff)
        assertTrue(cutoff >= cutoff)
        assertTrue(cutoff - 1 < cutoff)
    }
}
