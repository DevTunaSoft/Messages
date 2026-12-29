package org.fossify.messages.helpers

import org.junit.Assert.assertEquals
import org.junit.Test

class CrewMessageRetentionTest {
    @Test
    fun retentionIsThirtyDays() {
        assertEquals(90, CrewMessageRetention.RETENTION_DAYS)
    }

    @Test
    fun cutoffIsThirtyDaysBeforeNow() {
        val now = 1_800_000_000_000L
        val ninetyDays = 90L * 24 * 60 * 60 * 1000
        assertEquals(now - ninetyDays, CrewMessageRetention.cutoffMillis(now))
    }
}
