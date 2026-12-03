package com.bitchat.android.mosh

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** One reading while walking: my position (metres, x east, y north, from dead reckoning), heading, signal. */
data class WalkPoint(val x: Double, val y: Double, val headingDeg: Double, val rssi: Int)

/**
 * Which way a friend probably is, from readings taken while walking (plan revision 5). Model, for a friend at F:
 *   rssi = A − 10·n·log10(|p − F|) + B·cos(bearing(p→F) − heading) + noise
 * (distance loss, and the body's shadow: stronger while facing them). For each candidate F on a grid around me,
 * A and B come from least squares, giving how likely each spot is. Only when most of that likelihood (MIN_MASS) lies
 * within ±45° of one bearing from here is there an answer — a straight walk past them (left/right mirror) or too
 * little data gives none. Never a distance: only "probably this way".
 */
object WalkBearing {
    const val PATH_LOSS_N = 2.5
    const val GRID_RADIUS_M = 30.0
    const val GRID_STEP_M = 1.0
    const val MIN_READINGS = 10
    const val MIN_PATH_M = 8.0
    /** Floor for the noise estimate (dB). Readings in a crowd fade together over metres and seconds, so the fit is
     *  never trusted more than this. Chosen by the stress sweep (WalkStressTest): 9 dB with [MIN_MASS] 0.9 kept wrong-side
     *  answers (> 90° off) ≤ 5% in every scenario; 6 dB let 10-17% through. */
    const val MIN_SIGMA_DB = 9.0
    /** Share of the probability (where they could be, given the readings) that must lie within ±45° of the answer. */
    const val MIN_MASS = 0.9
    const val MAX_HALF_SPREAD_DEG = 45.0
    /** Candidates this close to me say nothing about direction. */
    const val NEAR_M = 1.5
    const val MAX_SHADOW_DB = 15.0
    const val MAX_CORRELATION = 0.7

    fun estimate(points: List<WalkPoint>, hereX: Double, hereY: Double): Double? = locate(points, hereX, hereY)?.deg

    /** The answer, and the probability-weighted spot inside its ±45° cone (to re-aim the wedge as I keep walking). */
    data class Located(val deg: Double, val x: Double, val y: Double)

    fun locate(points: List<WalkPoint>, hereX: Double, hereY: Double): Located? {
        if (points.size < MIN_READINGS) return null
        if (points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum() < MIN_PATH_M) return null
        val n = points.size
        val ys = DoubleArray(n) { points[it].rssi.toDouble() }
        val steps = (GRID_RADIUS_M / GRID_STEP_M).toInt()
        val cand = ArrayList<DoubleArray>()   // x, y, ssr
        for (i in -steps..steps) for (j in -steps..steps) {
            val fx = hereX + i * GRID_STEP_M; val fy = hereY + j * GRID_STEP_M
            if (hypot(fx - hereX, fy - hereY) > GRID_RADIUS_M) continue
            cand += doubleArrayOf(fx, fy, fit(points, ys, fx, fy))
        }
        val bestCell = cand.minBy { it[2] }
        val best = bestCell[2]
        // Fades last metres: when neighbouring readings miss the fit the same way, they are less evidence than their
        // count says. Widen the noise by (1 + r) / (1 − r), r = lag-1 correlation of the best fit's misses in path order.
        val noise = best / max(n - 3, 1)
        val r = if (noise < 4.0) 0.0 else lag1(residuals(points, ys, bestCell[0], bestCell[1])).coerceIn(0.0, MAX_CORRELATION)
        val sigma2 = max(noise, MIN_SIGMA_DB * MIN_SIGMA_DB) * (1 + r) / (1 - r)
        // Posterior over where they are (flat prior on the grid): weight = likelihood relative to the best fit.
        var sx = 0.0; var sy = 0.0; var total = 0.0
        val near = ArrayList<DoubleArray>()   // bearing, weight, x, y
        cand.forEach { c ->
            if (hypot(c[0] - hereX, c[1] - hereY) <= NEAR_M) return@forEach
            val w = exp(-(c[2] - best) / (2 * sigma2))
            if (w < 1e-6) return@forEach
            val b = bearingDeg(hereX, hereY, c[0], c[1])
            sx += w * sin(Math.toRadians(b)); sy += w * cos(Math.toRadians(b)); total += w
            near += doubleArrayOf(b, w, c[0], c[1])
        }
        if (total <= 0.0 || sqrt(sx * sx + sy * sy) < 1e-9) return null
        val mean = (Math.toDegrees(atan2(sx, sy)) + 360) % 360
        val cone = near.filter { gap(it[0], mean) <= MAX_HALF_SPREAD_DEG }
        val inside = cone.sumOf { it[1] }
        if (inside / total < MIN_MASS) return null
        return Located(mean, cone.sumOf { it[1] * it[2] } / inside, cone.sumOf { it[1] * it[3] } / inside)
    }

    private fun fit(points: List<WalkPoint>, ys: DoubleArray, fx: Double, fy: Double): Double =
        residuals(points, ys, fx, fy).sumOf { it * it }

    private fun lag1(e: DoubleArray): Double {
        if (e.size < 3) return 0.0
        val m = e.average()
        var num = 0.0; var den = 0.0
        for (k in e.indices) { den += (e[k] - m) * (e[k] - m); if (k > 0) num += (e[k] - m) * (e[k - 1] - m) }
        return if (den > 1e-9) num / den else 0.0
    }

    /** Misses of the best fit for a friend at ([fx], [fy]), with A free and the body shadow B in 0..[MAX_SHADOW_DB]. */
    private fun residuals(points: List<WalkPoint>, ys: DoubleArray, fx: Double, fy: Double): DoubleArray {
        val n = points.size
        val r = DoubleArray(n); val c = DoubleArray(n)
        for (k in 0 until n) {
            val p = points[k]
            val d = max(hypot(fx - p.x, fy - p.y), 0.5)
            r[k] = ys[k] + 10 * PATH_LOSS_N * log10(d)          // = A + B·c
            c[k] = cos(Math.toRadians(bearingDeg(p.x, p.y, fx, fy) - p.headingDeg))
        }
        val mr = r.average(); val mc = c.average()
        var scc = 0.0; var src = 0.0
        for (k in 0 until n) { scc += (c[k] - mc) * (c[k] - mc); src += (c[k] - mc) * (r[k] - mr) }
        val b = (if (scc > 1e-9) src / scc else 0.0).coerceIn(0.0, MAX_SHADOW_DB)
        val a = mr - b * mc
        return DoubleArray(n) { k -> r[k] - a - b * c[k] }
    }

    fun bearingDeg(fromX: Double, fromY: Double, toX: Double, toY: Double): Double =
        (Math.toDegrees(atan2(toX - fromX, toY - fromY)) + 360) % 360

    private fun gap(a: Double, b: Double): Double { val d = Math.abs(((a - b) % 360 + 360) % 360); return minOf(d, 360 - d) }
}
