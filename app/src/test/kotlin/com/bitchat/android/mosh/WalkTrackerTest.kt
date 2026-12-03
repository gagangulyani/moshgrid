package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/** Plan revision 6, part A: walking detection, my path, and the per-friend walk direction. */
class WalkTrackerTest {
    private fun gap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }

    @Test fun `steps at two a second count as walking, a still hand does not`() {
        val d = WalkDetector()
        for (i in 0..40) d.onAccel(i * 40L, 9.81 + 0.15 * sin(i * 0.9))          // hand tremor
        assertFalse(d.walking(1600))
        for (i in 41..120) d.onAccel(i * 40L, 9.81 + 2.5 * sin(2 * Math.PI * 2.0 * i * 0.04))  // 2 Hz steps
        assertTrue(d.walking(4800))
    }

    @Test fun `walking stops counting soon after you stop`() {
        val d = WalkDetector()
        for (i in 0..80) d.onAccel(i * 40L, 9.81 + 2.5 * sin(2 * Math.PI * 2.0 * i * 0.04))
        for (i in 81..140) d.onAccel(i * 40L, 9.81)
        assertFalse(d.walking(5600))
    }

    @Test fun `readings from a later time don't count now`() {
        val d = WalkDetector()
        for (i in 0..80) d.onAccel(10_000 + i * 40L, 9.81 + 2.5 * sin(2 * Math.PI * 2.0 * i * 0.04))
        assertFalse(d.walking(1_000))
    }

    @Test fun `the path moves along the heading only while walking`() {
        val p = WalkPath()
        p.onHeading(0, 90.0, walking = true)
        p.onHeading(1000, 90.0, walking = true)       // 1 s east at walking pace
        p.onHeading(2000, 90.0, walking = false)
        p.onHeading(3000, 0.0, walking = false)       // standing still, turning: no movement
        val (x, y) = p.position()
        assertEquals(WalkPath.SPEED_MPS, x, 0.01); assertEquals(0.0, y, 0.01)
    }

    @Test fun `a gap in headings is not counted as a long walk`() {
        val p = WalkPath()
        p.onHeading(0, 0.0, walking = true)
        p.onHeading(20_000, 0.0, walking = true)      // page was off screen
        assertTrue(p.position().second <= WalkPath.SPEED_MPS * WalkPath.MAX_STEP_MS / 1000.0 + 1e-9)
    }

    /** Readings follow the model while I walk an L: the friend's direction comes out. */
    @Test fun `a walk with two turns finds the friend`() {
        val path = WalkPath(); val t = WalkTracker(path)
        val fx = 4.0; val fy = 14.0
        var now = 0L
        fun leg(h: Double, seconds: Int) {
            repeat(seconds * 4) {
                now += 250; path.onHeading(now, h, walking = true)
                val (x, y) = path.position()
                val b = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
                val r = -62 - 25 * log10(hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * cos(Math.toRadians(b - h))
                t.onSample(SignalSample(now, r.toInt()))
            }
        }
        leg(0.0, 8); leg(90.0, 8); leg(200.0, 7)
        t.estimate(now)
        val (x, y) = path.position()
        val truth = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
        val d = t.direction(now)
        assertNotNull(d); assertTrue("got $d want $truth", gap(d!!, truth) <= 30)
    }

    @Test fun `standing still gives no walk direction`() {
        val path = WalkPath(); val t = WalkTracker(path)
        for (i in 1..80) { path.onHeading(i * 250L, (i * 9.0) % 360, walking = false); t.onSample(SignalSample(i * 250L, -70)) }
        t.estimate(20_000)
        assertNull(t.direction(20_000))
    }

    // Attack finding 1: readings arrive on the Bluetooth callback (main) thread; recording one must not do the maths.
    @Test fun `a reading only records, and the maths runs at most once a second`() {
        val path = WalkPath(); val t = WalkTracker(path)
        for (i in 1..200) { path.onHeading(i * 50L, 0.0, walking = true); t.onSample(SignalSample(i * 50L, -70)) }
        assertEquals(0, t.estimates)
        for (i in 1..200) t.estimate(i * 50L)
        assertTrue("estimated ${t.estimates} times in 10 s", t.estimates <= 11)
    }

    @Test fun `turning on the spot while bouncing does not count as walking`() {
        val p = WalkPath()
        for (i in 0..40) p.onHeading(i * 50L, (i * 9.0) % 360, walking = true)   // 180°/s
        assertTrue(p.travelled() < 0.1)
    }

    @Test fun `the wedge re-aims at them as I keep walking past`() {
        val path = WalkPath(); val t = WalkTracker(path)
        val fx = 4.0; val fy = 14.0
        var now = 0L
        fun leg(h: Double, seconds: Int, record: Boolean = true) = repeat(seconds * 4) {
            now += 250; path.onHeading(now, h, walking = true)
            if (!record) return@repeat
            val (x, y) = path.position()
            val b = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
            t.onSample(SignalSample(now, (-62 - 25 * log10(hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * cos(Math.toRadians(b - h))).toInt()))
        }
        leg(0.0, 8); leg(90.0, 8); leg(200.0, 7)
        t.estimate(now)
        leg(90.0, 2, record = false)   // walk on 2.4 m east without a new estimate
        val (x, y) = path.position()
        val truth = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
        val d = t.direction(now)
        assertNotNull(d); assertTrue("got $d want $truth", gap(d!!, truth) <= 30)
    }

    // Emulator test 2026-12-03: the wedge stayed while the page said it was still looking for their Bluetooth.
    @Test fun `no fresh reading, no walk direction`() {
        val path = WalkPath(); val t = WalkTracker(path)
        val fx = 4.0; val fy = 14.0
        var now = 0L
        fun leg(h: Double, seconds: Int) = repeat(seconds * 4) {
            now += 250; path.onHeading(now, h, walking = true)
            val (x, y) = path.position()
            val b = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
            t.onSample(SignalSample(now, (-62 - 25 * log10(hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * cos(Math.toRadians(b - h))).toInt()))
        }
        leg(0.0, 8); leg(90.0, 8); leg(200.0, 7)
        t.estimate(now)
        assertNotNull(t.direction(now))
        t.estimate(now + 6_000)   // still answers from the stored readings, but none arrived for 6 s
        assertNull(t.direction(now + 6_000))
    }

    // Emulator test 2026-12-03: after walking, standing still with their signal coming lost the direction after
    // ~10 s, because readings aged out by time while I hadn't moved.
    @Test fun `standing after the walk keeps the direction while their signal keeps coming`() {
        val path = WalkPath(); val t = WalkTracker(path)
        val fx = 4.0; val fy = 14.0
        var now = 0L
        fun step(h: Double, walking: Boolean) {
            now += 250; path.onHeading(now, h, walking)
            val (x, y) = path.position()
            val b = (Math.toDegrees(atan2(fx - x, fy - y)) + 360) % 360
            t.onSample(SignalSample(now, (-62 - 25 * log10(hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * cos(Math.toRadians(b - h))).toInt()))
        }
        repeat(32) { step(0.0, true) }; repeat(32) { step(90.0, true) }; repeat(28) { step(200.0, true) }
        repeat(80) { step(200.0, false); if (it % 4 == 0) t.estimate(now) }   // stand 20 s
        assertNotNull(t.direction(now))
    }
}
