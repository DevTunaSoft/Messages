package org.fossify.messages.helpers

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationReminderTest {
    @Test
    fun reminderIntervalIsSixtySeconds() {
        assertEquals(60_000L, NotificationReminder.INTERVAL_MILLIS)
    }
}
