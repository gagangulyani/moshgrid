package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepBearingTest {
    private fun angleGap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }
    private fun turn(peak: Double, from: Int = 0, to: Int = 360) =
        (from until to step 5).map { h -> h.toDouble() to (-70 + 10 * Math.cos(Math.toRadians(h - peak))).toInt() }

    @Test fun `strongest when facing 90 gives a bearing near 90`() {
        val r = SweepBearing.estimate(turn(90.0)) as SweepBearing.Result.Bearing
        assertTrue("got ${r.deg}", angleGap(r.deg, 90.0) <= 15)
        assertEquals(45.0, r.spreadDeg, 0.0)
    }

    @Test fun `wraps around north`() {
        val r = SweepBearing.estimate(turn(350.0)) as SweepBearing.Result.Bearing
        assertTrue("got ${r.deg}", angleGap(r.deg, 350.0) <= 15)
    }

    @Test fun `half a turn asks to turn more`() {
        assertEquals(SweepBearing.Result.TurnMore, SweepBearing.estimate(turn(90.0, 0, 180)))
    }

    @Test fun `flat signal has no clear direction`() {
        val flat = (0 until 360 step 5).map { it.toDouble() to -70 + (it / 5) % 2 }
        assertEquals(SweepBearing.Result.NoClearDirection, SweepBearing.estimate(flat))
    }

    @Test fun `empty input asks to turn more`() {
        assertEquals(SweepBearing.Result.TurnMore, SweepBearing.estimate(emptyList()))
    }
}
