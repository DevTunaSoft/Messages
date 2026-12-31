package org.fossify.messages.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionPolicyTest {
    private var nowMillis = 1_000_000L
    private val auth = AdminAuth(
        config = TestFixtures.configFor("a-test-password"),
        clock = { nowMillis },
        sessionTimeoutMillis = 10_000,
    )
    private val decisions = mutableListOf<Pair<Boolean, String>>()
    private val policy = DeletionPolicy(auth, onDecision = { allowed, op -> decisions += allowed to op })

    @Test
    fun crewWithoutTokenCannotDelete() {
        assertFalse(policy.canDelete(null))
    }

    @Test
    fun authenticatedItTokenCanDelete() {
        val token = auth.authenticate("a-test-password".toCharArray())
        assertTrue(policy.canDelete(token))
    }

    @Test
    fun expiredItTokenCannotDelete() {
        val token = auth.authenticate("a-test-password".toCharArray())
        nowMillis += 10_001
        assertFalse(policy.canDelete(token))
    }

    @Test
    fun everyDecisionIsReportedForAudit() {
        policy.requireDeletionAllowed(null, "conversation")
        val token = auth.authenticate("a-test-password".toCharArray())
        policy.requireDeletionAllowed(token, "message")
        assertEquals(listOf(false to "conversation", true to "message"), decisions)
    }
}
