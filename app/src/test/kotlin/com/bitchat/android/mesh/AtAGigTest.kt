package com.bitchat.android.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AtAGigTest {
    private val hour = 60 * 60_000L

    @Test
    fun `a gig lasts four hours from when it is turned on`() {
        assertEquals(1_000L + 4 * hour, AtAGig.untilFor(1_000L))
    }

    @Test
    fun `it runs until its end time`() {
        val until = AtAGig.untilFor(0L)
        assertNull(AtAGig.ended(until, nowMs = until - 1, batteryPercent = 80))
        assertEquals(AtAGig.End.TIME, AtAGig.ended(until, nowMs = until, batteryPercent = 80))
    }

    @Test
    fun `it ends at 15 percent battery`() {
        val until = AtAGig.untilFor(0L)
        assertNull(AtAGig.ended(until, nowMs = 1L, batteryPercent = 16))
        assertEquals(AtAGig.End.BATTERY, AtAGig.ended(until, nowMs = 1L, batteryPercent = 15))
    }

    @Test
    fun `it can only be turned on above 15 percent`() {
        assertTrue(AtAGig.canStart(16))
        assertFalse(AtAGig.canStart(15))
    }

    @Test
    fun `no gig never ends`() {
        assertNull(AtAGig.ended(null, nowMs = 0L, batteryPercent = 1))
    }

    @Test
    fun `a clock set back can't stretch it past four hours`() {
        val until = AtAGig.untilFor(10 * hour)
        assertEquals(AtAGig.End.TIME, AtAGig.ended(until, nowMs = 5 * hour, batteryPercent = 80))
    }
}
