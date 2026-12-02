package com.bitchat.android.mosh

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastSeenTest {
    private val tz = TimeZone.getTimeZone("UTC")
    private fun at(day: Int, h: Int, m: Int): Long = Calendar.getInstance(tz).apply {
        clear(); set(2026, Calendar.DECEMBER, day, h, m)
    }.timeInMillis
    private val now = at(2, 14, 30)

    @Test fun `heard in the last two minutes is online`() {
        assertEquals("online", LastSeen.label(now - 119_000, now, tz))
    }

    @Test fun `earlier today shows the time`() {
        assertEquals("last seen today at 14:05", LastSeen.label(at(2, 14, 5), now, tz))
    }

    @Test fun `yesterday says yesterday`() {
        assertEquals("last seen yesterday at 21:10", LastSeen.label(at(1, 21, 10), now, tz))
    }

    @Test fun `older shows the date`() {
        val nov28 = Calendar.getInstance(tz).apply { clear(); set(2026, Calendar.NOVEMBER, 28, 9, 0) }.timeInMillis
        assertEquals("last seen 28 Nov", LastSeen.label(nov28, now, tz))
    }

    @Test fun `never heard has no line`() {
        assertNull(LastSeen.label(null, now, tz))
    }

    @Test fun `a time slightly ahead of this phone's clock is still online`() {
        assertEquals("online", LastSeen.label(now + 5_000, now, tz))
    }
}
