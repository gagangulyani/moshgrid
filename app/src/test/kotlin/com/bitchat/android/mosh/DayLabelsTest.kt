package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DayLabelsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val kolkata = TimeZone.getTimeZone("Asia/Kolkata")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0, tz: TimeZone = utc): Long =
        Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    private fun label(atMs: Long, nowMs: Long, tz: TimeZone = utc) = DayLabels.label(atMs, nowMs, tz, Locale.UK)

    // Wednesday 10 June 2026, 12:00
    private val now = at(2026, 6, 10, 12)

    @Test fun `same day is Today`() = assertEquals("Today", label(at(2026, 6, 10, 0, 1), now))

    @Test fun `one minute before midnight is Yesterday`() = assertEquals("Yesterday", label(at(2026, 6, 9, 23, 59), now))

    @Test fun `within the last week is the weekday`() {
        assertEquals("Monday", label(at(2026, 6, 8, 9), now))
        assertEquals("Thursday", label(at(2026, 6, 4, 9), now))
    }

    @Test fun `a week or more ago is the date`() = assertEquals("3 June", label(at(2026, 6, 3, 9), now))

    @Test fun `another year shows the year`() {
        val newYear = at(2027, 1, 1, 0, 30)
        assertEquals("Yesterday", label(at(2026, 12, 31, 23, 0), newYear))
        assertEquals("25 December 2026", label(at(2026, 12, 25, 10), newYear))
    }

    @Test fun `days split at the phone's local midnight`() {
        // 20:00 UTC on 9 June is 01:30 on 10 June in Kolkata.
        val msg = at(2026, 6, 9, 20)
        assertEquals("Yesterday", label(msg, now, utc))
        assertEquals("Today", label(msg, now, kolkata))
    }

    @Test fun `sameDay follows the time zone`() {
        val a = at(2026, 6, 9, 17)  // 22:30 Kolkata
        val b = at(2026, 6, 9, 19)  // 00:30 next day Kolkata
        assertTrue(DayLabels.sameDay(a, b, utc))
        assertFalse(DayLabels.sameDay(a, b, kolkata))
    }

    @Test fun `a message from the future is still Today`() = assertEquals("Today", label(now + 60_000, now))
}
