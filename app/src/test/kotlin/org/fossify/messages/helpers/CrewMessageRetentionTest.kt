package org.fossify.messages.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.fossify.messages.admin.AdminAuth
import org.fossify.messages.admin.AdminSession
import org.fossify.messages.admin.DeletionPolicy
import org.fossify.messages.admin.TestFixtures
import org.fossify.messages.admin.VerifierConfig

class CrewMessageRetentionTest {

    @Test
    fun retentionIsNinetyDays() {
        assertEquals(90, CrewMessageRetention.RETENTION_DAYS)
    }

    @Test
    fun cutoffIsNinetyDaysBeforeNow() {
        val now = 1_800_000_000_000L
        val ninetyDays = 90L * 24 * 60 * 60 * 1000
        assertEquals(now - ninetyDays, CrewMessageRetention.cutoffMillis(now))
    }

    @Test
    fun crewWithoutTokenCannotDelete() {
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { 1_000_000L },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        assertFalse(policy.canDelete(null))
    }

    @Test
    fun authenticatedItTokenCanDelete() {
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { 1_000_000L },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val token = auth.authenticate("a-test-password".toCharArray())
        assertTrue(policy.canDelete(token))
    }

    @Test
    fun expiredItTokenCannotDelete() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val policy = DeletionPolicy(auth)
        val token = auth.authenticate("a-test-password".toCharArray())
        nowMillis += 10_001
        assertFalse(policy.canDelete(token))
    }

    @Test
    fun everyDeletionDecisionIsReportedForAudit() {
        var nowMillis = 1_000_000L
        val auth = AdminAuth(
            config = TestFixtures.configFor("a-test-password"),
            clock = { nowMillis },
            sessionTimeoutMillis = 10_000,
        )
        val decisions = mutableListOf<Pair<Boolean, String>>()
        val policy = DeletionPolicy(auth, onDecision = { allowed, op -> decisions += allowed to op })
        policy.requireDeletionAllowed(null, "conversation")
        val token = auth.authenticate("a-test-password".toCharArray())
        policy.requireDeletionAllowed(token, "message")
        assertEquals(listOf(false to "conversation", true to "message"), decisions)
    }

    @Test
    fun unconfiguredVerifierNeverMatches() {
        val config = VerifierConfig(false, "", "", 1000)
        val auth = AdminAuth(config)
        assertNull(auth.authenticate("anything".toCharArray()))
    }

    @Test
    fun sessionTimeoutIsThreeMinutes() {
        assertEquals(180_000L, AdminAuth.DEFAULT_SESSION_TIMEOUT_MILLIS)
    }
}
