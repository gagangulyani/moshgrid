package com.bitchat.android.mosh

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/**
 * Plan revision 6, attack finding 2/3: the world doesn't follow the model. Each scenario breaks one assumption and
 * runs on seeds never used for tuning. Rule: of the directions shown, at most 5% may point to the wrong side (more
 * than 90° off) and at most 10% more than 60° off.
 * Readings 4 a second, noise σ 8 dB unless stated; the walk is three legs over ~30 s.
 */
class WalkStressTest {
    private fun gap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }
    private fun bearing(x0: Double, y0: Double, x1: Double, y1: Double) = (Math.toDegrees(atan2(x1 - x0, y1 - y0)) + 360) % 360

    private class World(
        val headingOffset: Double = 0.0,          // phone points this far from where I walk
        val driftDegPerS: Double = 0.0,           // compass slowly wrong
        val speedPerLeg: (Int) -> Double = { WalkPath.SPEED_MPS },
        val friendSpeed: Double = 0.0,
        val friendFar: Boolean = false,
        val rho: Double = 0.0,                    // reading-to-reading noise correlation
        val burst: Boolean = false,               // multipath: 10% of readings ±15 dB
        val notch: Boolean = false,               // shadow only when facing away
        val stillButShaking: Boolean = false,     // dancing in place: the detector thinks I walk
    )

    private var wrongSide = 0
    /** Returns (shown, wrong) over [runs] runs. */
    private fun run(w: World, seed: Long, runs: Int = 150): Pair<Int, Int> {
        val rnd = java.util.Random(seed)
        var shown = 0; var wrong = 0
        repeat(runs) {
            val path = WalkPath(); val t = WalkTracker(path)
            val a = rnd.nextDouble() * 360
            val legs = listOf(a to 10.0, (a + 60 + rnd.nextDouble() * 90) % 360 to 10.0, (a + 150 + rnd.nextDouble() * 60) % 360 to 8.0)
            val r = if (w.friendFar) 30 + rnd.nextDouble() * 30 else 5 + rnd.nextDouble() * 15
            val th = rnd.nextDouble() * 2 * Math.PI
            var fx = r * sin(th); var fy = r * cos(th)
            val fdir = rnd.nextDouble() * 2 * Math.PI
            var x = 0.0; var y = 0.0; var now = 0L; var noise = 0.0; var drift = 0.0
            val stage = rnd.nextDouble() * 360
            legs.forEachIndexed { i, (travel, seconds) ->
                repeat((seconds * 4).toInt()) {
                    now += 250; drift += w.driftDegPerS * 0.25
                    val speed = if (w.stillButShaking) 0.0 else w.speedPerLeg(i)
                    val travelDeg = if (w.stillButShaking) stage else travel
                    x += speed * 0.25 * sin(Math.toRadians(travelDeg)); y += speed * 0.25 * cos(Math.toRadians(travelDeg))
                    fx += w.friendSpeed * 0.25 * sin(fdir); fy += w.friendSpeed * 0.25 * cos(fdir)
                    val face = (travelDeg + w.headingOffset + (if (w.stillButShaking) rnd.nextGaussian() * 10 else 0.0) + 360) % 360
                    path.onHeading(now, (face + drift) % 360, walking = true)
                    noise = w.rho * noise + Math.sqrt(1 - w.rho * w.rho) * rnd.nextGaussian() * 8
                    val off = gap(bearing(x, y, fx, fy), face)
                    val shadow = if (w.notch) (if (off > 140) -15.0 else 0.0) else 8 * cos(Math.toRadians(off))
                    val b = if (w.burst && rnd.nextDouble() < 0.1) (if (rnd.nextBoolean()) 15.0 else -15.0) else 0.0
                    val v = -62 - 25 * log10(hypot(fx - x, fy - y).coerceAtLeast(0.5)) + shadow + noise + b
                    t.onSample(SignalSample(now, v.toInt()))
                }
            }
            t.estimate(now)
            val deg = t.direction(now) ?: return@repeat
            shown++
            val g = gap(deg, bearing(x, y, fx, fy))
            if (g > 60) wrong++
            if (g > 90) wrongSide++
        }
        return shown to wrong
    }

    private fun check(name: String, w: World, seed: Long) {
        wrongSide = 0
        val (shown, wrong) = run(w, seed)
        println("$name: shown $shown/150 wrong $wrong wrong side $wrongSide")
        assertTrue("$name: wrong side $wrongSide of $shown shown", wrongSide * 20 <= shown)
        assertTrue("$name: wrong $wrong of $shown shown", wrong * 10 <= shown)
    }

    @Test fun `correlated noise`() = check("correlated", World(rho = 0.9), 101)
    @Test fun `multipath bursts`() = check("bursts", World(burst = true), 102)
    @Test fun `pace differs leg to leg`() = check("pace", World(speedPerLeg = { listOf(0.7, 1.7, 1.0)[it] }), 103)
    @Test fun `phone points 30 degrees off where I walk`() = check("offset", World(headingOffset = 30.0), 104)
    @Test fun `compass drifts a degree a second`() = check("drift", World(driftDegPerS = 1.0), 105)
    @Test fun `friend walks too`() = check("friend walks", World(friendSpeed = 0.8), 106)
    @Test fun `friend far outside the search area`() = check("far", World(friendFar = true), 107)
    @Test fun `shadow only when facing away`() = check("notch", World(notch = true), 108)
    @Test fun `dancing in place facing the stage`() = check("dancing", World(stillButShaking = true), 109)

    /** Not a safety rule, a usefulness floor: in the plain case it should answer often. */
    @Test fun `plain walking answers often`() {
        val (shown, wrong) = run(World(), 110)
        println("plain: shown $shown/150 wrong $wrong")
        assertTrue("shown only $shown", shown >= 45)
        assertTrue(wrong * 20 <= shown)
    }
}
