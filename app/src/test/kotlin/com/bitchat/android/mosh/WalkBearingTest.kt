package com.bitchat.android.mosh

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/** Plan revision 5: direction from walking. Positions in metres (x east, y north), headings in compass degrees. */
class WalkBearingTest {
    private companion object { const val FX = 4.0; const val FY = 14.0 }
    private fun gap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }
    private fun bearing(fromX: Double, fromY: Double, toX: Double, toY: Double) =
        (Math.toDegrees(atan2(toX - fromX, toY - fromY)) + 360) % 360

    /** Signal the model expects: -62 dBm at 1 m, n 2.5, body shadow 8 dB (stronger facing them). */
    private fun rssi(x: Double, y: Double, h: Double, fx: Double, fy: Double, noise: Double = 0.0): Int {
        val d = hypot(fx - x, fy - y).coerceAtLeast(0.5)
        return (-62 - 25 * log10(d) + 8 * cos(Math.toRadians(bearing(x, y, fx, fy) - h)) + noise).toInt()
    }

    /** Walk the legs (heading deg, metres) from (0,0), a reading every [stepM]. */
    private fun walk(legs: List<Pair<Double, Double>>, fx: Double, fy: Double, stepM: Double = 1.0,
                     noise: () -> Double = { 0.0 }): Pair<List<WalkPoint>, Pair<Double, Double>> {
        val out = ArrayList<WalkPoint>(); var x = 0.0; var y = 0.0
        legs.forEach { (h, len) ->
            var gone = 0.0
            while (gone < len) {
                x += stepM * sin(Math.toRadians(h)); y += stepM * cos(Math.toRadians(h)); gone += stepM
                out += WalkPoint(x, y, h, rssi(x, y, h, fx, fy, noise()))
            }
        }
        return out to (x to y)
    }

    @Test fun `a walk with two turns finds them`() {
        // Three readings a metre over ~28 m with two turns; a shorter walk may honestly give no answer yet
        // (plan revision 6: the estimator stays quiet unless it is sure).
        val (pts, here) = walk(listOf(0.0 to 10.0, 90.0 to 10.0, 200.0 to 8.0), fx = FX, fy = FY, stepM = 0.4)
        val deg = WalkBearing.estimate(pts, here.first, here.second)
        val truth = bearing(here.first, here.second, FX, FY)
        assertTrue("got $deg want $truth", deg != null && gap(deg, truth) <= 30)
    }

    @Test fun `a straight walk past them cannot tell left from right`() {
        val (pts, here) = walk(listOf(0.0 to 20.0), fx = 6.0, fy = 10.0)
        assertNull(WalkBearing.estimate(pts, here.first, here.second))
    }

    @Test fun `too little walking gives no answer`() {
        val (pts, here) = walk(listOf(0.0 to 3.0, 90.0 to 3.0), fx = 5.0, fy = 18.0)
        assertNull(WalkBearing.estimate(pts, here.first, here.second))
    }

    // W4: a confident wrong answer sends people the wrong way. Realistic noise (σ 8 dB); wandering walks.
    @Test fun `with real noise, answers it shows are rarely wrong and often given`() {
        val rnd = java.util.Random(7)
        var shown = 0; var wrong = 0; val runs = 200
        repeat(runs) {
            val a = rnd.nextDouble() * 360
            val legs = listOf(a to 6.0 + rnd.nextDouble() * 6, (a + 60 + rnd.nextDouble() * 60) % 360 to 6.0 + rnd.nextDouble() * 6,
                (a + 150 + rnd.nextDouble() * 60) % 360 to 4.0 + rnd.nextDouble() * 4)
            val r = 6 + rnd.nextDouble() * 14; val t = rnd.nextDouble() * 2 * Math.PI
            val fx = r * sin(t); val fy = r * cos(t)
            val (pts, here) = walk(legs, fx, fy, stepM = 1.2) { rnd.nextGaussian() * 8 }
            val deg = WalkBearing.estimate(pts, here.first, here.second) ?: return@repeat
            shown++
            if (gap(deg, bearing(here.first, here.second, fx, fy)) > 60) wrong++
        }
        assertTrue("wrong $wrong of $shown shown", wrong * 20 <= shown)
        assertTrue("shown only $shown of $runs", shown * 10 >= runs * 3)
    }

    // Attack: real crowds don't follow the model. Fit assumes n 2.5 and shadow ≤ 15 dB; truth here n 3.2, shadow 14,
    // σ 9 dB. Wrong answers must stay rare (≤ 5%) even when the model is off.
    @Test fun `when the room does not match the model, it still rarely points the wrong way`() {
        val rnd = java.util.Random(23)
        var shown = 0; var wrong = 0
        repeat(200) {
            val a = rnd.nextDouble() * 360
            val legs = listOf(a to 8.0, (a + 70 + rnd.nextDouble() * 60) % 360 to 8.0, (a + 160 + rnd.nextDouble() * 40) % 360 to 5.0)
            val r = 5 + rnd.nextDouble() * 15; val t = rnd.nextDouble() * 2 * Math.PI
            val fx = r * sin(t); val fy = r * cos(t)
            val out = ArrayList<WalkPoint>(); var x = 0.0; var y = 0.0
            legs.forEach { (h, len) ->
                var gone = 0.0
                while (gone < len) {
                    x += 0.6 * sin(Math.toRadians(h)); y += 0.6 * cos(Math.toRadians(h)); gone += 0.6
                    val d = hypot(fx - x, fy - y).coerceAtLeast(0.5)
                    val v = -60 - 32 * log10(d) + 14 * cos(Math.toRadians(bearing(x, y, fx, fy) - h)) + rnd.nextGaussian() * 9
                    out += WalkPoint(x, y, h, v.toInt())
                }
            }
            val deg = WalkBearing.estimate(out, x, y) ?: return@repeat
            shown++
            if (gap(deg, bearing(x, y, fx, fy)) > 60) wrong++
        }
        assertTrue("wrong $wrong of $shown shown", wrong * 20 <= shown)
    }
}
