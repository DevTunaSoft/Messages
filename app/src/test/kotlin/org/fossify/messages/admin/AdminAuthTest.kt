package org.fossify.messages.admin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminAuthTest {
    private var nowMillis = 1_000_000L
    private val auth = AdminAuth(
        config = TestFixtures.configFor("a-test-password"),
        clock = { nowMillis },
        sessionTimeoutMillis = 10_000,
    )

    @Test
    fun correctPasswordIssuesValidToken() {
        val token = auth.authenticate("a-test-password".toCharArray())
        assertNotNull(token)
        assertTrue(auth.isValid(token))
    }

    @Test
    fun wrongPasswordIssuesNoToken() {
        assertNull(auth.authenticate("wrong".toCharArray()))
    }

    @Test
    fun tokenExpiresAfterTimeout() {
        val token = auth.authenticate("a-test-password".toCharArray())
        assertNotNull(token)
        nowMillis += 10_001
        assertFalse(auth.isValid(token))
    }

    @Test
    fun absentTokenIsNeverAuthorized() {
        assertFalse(auth.isValid(null))
    }
}
