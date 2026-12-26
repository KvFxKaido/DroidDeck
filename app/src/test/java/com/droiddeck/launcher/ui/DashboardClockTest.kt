package com.droiddeck.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardClockTest {
    @Test fun theTimeIsWrittenOut() {
        assertEquals(ClockWords("PM", "NINE", "TWENTY SEVEN"), clockWords(21, 27))
        assertEquals(ClockWords("AM", "TWELVE", "OH FIVE"), clockWords(0, 5))
        assertEquals(ClockWords("PM", "TWELVE", "O\u2019CLOCK"), clockWords(12, 0))
        assertEquals(ClockWords("PM", "ELEVEN", "FORTY"), clockWords(23, 40))
    }

    @Test fun everyMinuteHasWords() {
        for (h in 0..23) for (m in 0..59) clockWords(h, m).run {
            assertTrue(hour.isNotBlank() && minute.isNotBlank() && minute == minute.trim())
        }
    }
}
