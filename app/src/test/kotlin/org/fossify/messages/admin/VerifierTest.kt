package org.fossify.messages.admin

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifierTest {
    @Test
    fun correctPasswordMatchesDerivedVerifier() {
        val config = TestFixtures.configFor("a-test-password")
        assertTrue(Verifier.matches("a-test-password".toCharArray(), config))
    }

    @Test
    fun wrongPasswordDoesNotMatchDerivedVerifier() {
        val config = TestFixtures.configFor("a-test-password")
        assertFalse(Verifier.matches("a-different-password".toCharArray(), config))
    }

    @Test
    fun unconfiguredVerifierNeverMatches() {
        val config = VerifierConfig(false, "", "", 1000)
        assertFalse(Verifier.matches("anything".toCharArray(), config))
    }

    @Test
    fun derivedVerifierIs256Bits() {
        assertEquals(32, Verifier.derive("pw".toCharArray(), TestFixtures.salt, 1000).size)
    }

    @Test
    fun hexEncodingRoundTrips() {
        val bytes = byteArrayOf(0, 1, 15, 16, -1)
        assertArrayEquals(bytes, Verifier.unhex(Verifier.hex(bytes)))
    }
}
