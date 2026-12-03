package com.bitchat.android.mosh

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CloseRangeSignalTest {
    private val priya = "0011223344556677"

    @Before fun reset() = CloseRangeSignal.resetForTesting()
    @After fun cleanup() = CloseRangeSignal.resetForTesting()

    private fun feed(rssi: Int, tx: Int?, from: Long, n: Int = 10): Long {
        var at = from
        repeat(n) { CloseRangeSignal.onScan(priya, rssi, tx, at); at += 200 }
        return at - 200
    }

    @Test fun `unwatched peers are ignored`() {
        val end = feed(-55, null, 0)
        assertNull(CloseRangeSignal.reading(priya, end))
    }

    @Test fun `watched peer has a band`() {
        CloseRangeSignal.watch(priya)
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, end)!!.band)
    }

    @Test fun `unwatch after two watches keeps watching`() {
        val a = CloseRangeSignal.watch(priya); CloseRangeSignal.watch(priya)
        a(); a()
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, end)!!.band)
    }

    @Test fun `the last unwatch forgets the peer`() {
        val a = CloseRangeSignal.watch(priya)
        feed(-55, null, 0)
        a()
        assertNull(CloseRangeSignal.reading(priya, 2_000))
    }

    @Test fun `a louder transmit level is not mistaken for getting closer`() {
        CloseRangeSignal.watch(priya)
        // Friend's phone at -15 dBm TX (power saver), then switches to +1 dBm (performance): +16 dB raw, same place.
        var end = feed(-92, -15, 0, n = 30)
        end = feed(-76, 1, end + 200, n = 30)
        val r = CloseRangeSignal.reading(priya, end)!!
        assertEquals(Trend.STEADY, r.trend)
        assertEquals(SignalBand.NEARBY, r.band)
    }

    @Test fun `stale reading becomes no signal`() {
        CloseRangeSignal.watch(priya)
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.NONE, CloseRangeSignal.reading(priya, end + 6_001)!!.band)
    }


    // Body shadow swings the signal about ±10 dB as you turn (facing them vs back to them), more than one band is
    // wide. Turning must not wipe the direction it is finding.
    @Test fun `a slow turn near a band edge keeps the direction it finds`() {
        CloseRangeSignal.watch(priya)
        var t = 0L
        var lastSeen: Double? = null
        val turnMs = 30_000L
        while (t <= turnMs + 10_000) {
            val h = 360.0 * (t % turnMs) / turnMs
            CloseRangeSignal.onHeading(t, h)
            if (t % 250 == 0L) CloseRangeSignal.onScan(priya, (-74 + 10 * Math.cos(Math.toRadians(h - 150.0))).toInt(), -7, t + 20)
            if (t % 500 == 0L) CloseRangeSignal.reading(priya, t)?.directionDeg?.let { lastSeen = it }
            t += 50
        }
        val r = CloseRangeSignal.reading(priya, t)!!
        org.junit.Assert.assertNotNull("seen during the turn: $lastSeen, band ${r.band}", r.directionDeg)
    }

    /** One slow 40 s turn with Priya at 150°, a reading every [everyMs] at [base] ± 10 dB (body shadow); then stand
     *  facing [faceDeg] for [afterMs], with the signal shifted by [shiftDb]. Returns how often the page saw a direction
     *  while standing (reading() polled every 500 ms, like the page). */
    private fun turnThenStand(everyMs: Long, base: Double, faceDeg: Double, afterMs: Long, shiftDb: Double = 0.0): Pair<Int, Int> {
        CloseRangeSignal.watch(priya)
        val turnMs = 40_000L
        var t = 0L; var seen = 0; var asked = 0
        while (t <= turnMs + afterMs) {
            val standing = t > turnMs
            val h = if (standing) faceDeg else 360.0 * t / turnMs
            CloseRangeSignal.onHeading(t, h)
            val level = base + (if (standing) shiftDb else 0.0) + 10 * Math.cos(Math.toRadians(h - 150.0))
            if (t % everyMs == 0L) CloseRangeSignal.onScan(priya, level.toInt(), -7, t + 20)
            if (standing && t % 500 == 0L) { asked++; if (CloseRangeSignal.reading(priya, t)?.directionDeg != null) seen++ }
            t += 50
        }
        return seen to asked
    }

    // Emulator test 2026-12-03: with sparse readings (friend in power saver) the body shadow moved the band as you
    // turned, and a band change wiped the direction, so the page never showed it.
    @Test fun `body shadow moving the band does not wipe the direction`() {
        val (seen, asked) = turnThenStand(everyMs = 1_400, base = -80.0, faceDeg = 330.0, afterMs = 20_000)
        org.junit.Assert.assertTrue("direction on $seen of $asked polls", seen >= asked * 9 / 10)
    }

    @Test fun `a big change at the same heading means they moved, so the direction goes`() {
        val (seen, asked) = turnThenStand(everyMs = 1_400, base = -80.0, faceDeg = 150.0, afterMs = 20_000, shiftDb = -20.0)
        org.junit.Assert.assertTrue("direction on $seen of $asked polls", seen <= asked / 4)
    }
}
