package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionTrackerTest {
    private fun gap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }

    /** One slow turn over [ms], readings every 100 ms, strongest when facing [peak]. */
    private fun turn(d: DirectionTracker, peak: Double, startMs: Long = 0, ms: Long = 16_000): Long {
        var t = startMs
        while (t <= startMs + ms) {
            val h = 360.0 * (t - startMs) / ms
            d.onHeading(t, h)
            d.onSample(SignalSample(t + 20, (-70 + 10 * Math.cos(Math.toRadians(h - peak))).toInt()))
            t += 100
        }
        return t
    }

    @Test fun `a turn on the spot gives a direction`() {
        val d = DirectionTracker()
        val end = turn(d, 90.0)
        val deg = d.direction(end, SignalBand.CLOSE)
        assertTrue("got $deg", deg != null && gap(deg, 90.0) <= 20)
    }

    @Test fun `standing still gives none`() {
        val d = DirectionTracker()
        (0L..16_000L step 100).forEach { d.onHeading(it, 30.0); d.onSample(SignalSample(it + 20, -65)) }
        assertNull(d.direction(16_000, SignalBand.CLOSE))
    }

    @Test fun `the direction fades after 30 s`() {
        val d = DirectionTracker()
        val end = turn(d, 200.0)
        assertTrue(d.direction(end + 29_000, SignalBand.CLOSE) != null)
        assertNull(d.direction(end + 31_000, SignalBand.CLOSE))
    }

    @Test fun `a new band clears it, because they moved`() {
        val d = DirectionTracker()
        val end = turn(d, 200.0)
        assertTrue(d.direction(end, SignalBand.CLOSE) != null)
        assertNull(d.direction(end + 1_000, SignalBand.NEARBY))
    }

    @Test fun `an unsure compass stops new headings, so no direction`() {
        val d = DirectionTracker()
        var t = 0L
        while (t <= 16_000) { d.onSample(SignalSample(t, -60)); t += 100 }
        assertNull(d.direction(t, SignalBand.CLOSE))
        assertEquals(0, d.headingCount())
    }
}
