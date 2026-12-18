package org.fossify.messages.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogTest {
    @Test
    fun longDigitSequencesAreRedacted() {
        assertTrue(DiagnosticLog.redact("contact +1 (415) 555-0199").contains("[number]"))
        assertFalse(DiagnosticLog.redact("contact +1 (415) 555-0199").contains("555"))
    }

    @Test
    fun shortNumericTokensArePreserved() {
        assertEquals("attempts=7", DiagnosticLog.redact("attempts=7"))
    }

    @Test
    fun recordReturnsTheExactSerializedLine() {
        val log = DiagnosticLog(capacity = 3)
        val line = log.record("event", mapOf("k" to "v"), nowMillis = 1L)
        assertEquals("1|event|k=v", line)
    }

    @Test
    fun logIsBoundedToCapacity() {
        val log = DiagnosticLog(capacity = 3)
        repeat(10) { log.record("event", mapOf("n" to it.toString()), nowMillis = it.toLong()) }
        assertEquals(3, log.snapshot().size)
        assertEquals(7L, log.snapshot().first().timestampMillis)
        assertEquals(9L, log.snapshot().last().timestampMillis)
    }

    @Test
    fun serializedLogContainsNoMessageBody() {
        val log = DiagnosticLog(capacity = 2)
        log.record("send_failed", mapOf("result" to "carrier_rejected", "detail" to "secret SMS body"), 1L)
        val text = log.serialize()
        assertTrue(text.contains("carrier_rejected"))
        assertFalse(text.contains("secret SMS body"))
    }
}
