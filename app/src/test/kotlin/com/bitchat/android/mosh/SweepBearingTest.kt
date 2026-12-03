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

    @Test fun `readings are paired with the heading at the moment they arrived`() {
        val headings = listOf(0L to 10.0, 100L to 20.0, 200L to 30.0, 300L to 40.0)
        val samples = listOf(SignalSample(110, -60), SignalSample(290, -61), SignalSample(900, -62))
        assertEquals(listOf(20.0 to -60, 40.0 to -61), SweepBearing.pair(samples, headings))
    }

    @Test fun `empty input asks to turn more`() {
        assertEquals(SweepBearing.Result.TurnMore, SweepBearing.estimate(emptyList()))
    }

    // Field walk 6 at 2 m: a 2.5 dB swing (5 dB peak to peak) pointed 63 degrees off. Too small to trust.
    @Test fun `a 2 and a half dB swing is not a direction`() {
        val weak = (0 until 360 step 2).map { h -> h.toDouble() to Math.round(-75 + 2.5 * Math.cos(Math.toRadians(h - 90.0))).toInt() }
        assertEquals(SweepBearing.Result.NoClearDirection, SweepBearing.estimate(weak))
    }

    // Field walk 6 at 1 m: a 3.3 dB swing towards 336 degrees, plus one slice of the turn 6 dB stronger off to the
    // side (225). The single strongest slice pointed 110 degrees off; the shape of the whole turn was 5 degrees off.
    @Test fun `one stray strong slice does not steer the direction`() {
        val readings = (0 until 360 step 2).map { h ->
            val stray = if (h in 225 until 270) 6.0 else 0.0
            h.toDouble() to Math.round(-67 + 3.3 * Math.cos(Math.toRadians(h - 336.0)) + stray).toInt()
        }
        val r = SweepBearing.estimate(readings) as SweepBearing.Result.Bearing
        assertTrue("got ${r.deg}", angleGap(r.deg, 336.0) <= 30)
    }
}
