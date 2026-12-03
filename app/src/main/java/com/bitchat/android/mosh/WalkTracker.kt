package com.bitchat.android.mosh

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Walking or not, from the accelerometer's magnitude (m/s²): steps shake the phone by a few m/s² about twice a
 * second, a still hand by a few tenths. No permission needed (the step counter would need activity recognition).
 */
class WalkDetector {
    private val samples = ArrayDeque<Pair<Long, Double>>()

    fun onAccel(atMs: Long, magnitude: Double) {
        samples.addLast(atMs to magnitude)
        while (samples.isNotEmpty() && atMs - samples.first().first > WINDOW_MS) samples.removeFirst()
    }

    fun walking(nowMs: Long): Boolean {
        val recent = samples.filter { nowMs - it.first in 0..WINDOW_MS }
        if (recent.size < MIN_SAMPLES) return false
        val mean = recent.sumOf { it.second } / recent.size
        val sd = sqrt(recent.sumOf { (it.second - mean) * (it.second - mean) } / recent.size)
        return sd >= MIN_SD
    }

    companion object {
        const val WINDOW_MS = 1_500L
        const val MIN_SAMPLES = 10
        /** Standard deviation of the magnitude that means steps (a hand's tremor is ~0.1-0.3). */
        const val MIN_SD = 0.8
    }
}

/**
 * Where I've walked, in metres from wherever the Find page opened (x east, y north): while walking, I move at a
 * steady pace along the compass heading. Relative only, never tied to a map, kept in memory while a Find view is
 * open, and cleared when none is.
 */
class WalkPath {
    private var x = 0.0
    private var y = 0.0
    private var lastAt: Long? = null
    private var lastHeading: Double? = null
    private var walked = 0.0

    fun onHeading(atMs: Long, deg: Double, walking: Boolean) {
        val at = lastAt; val h = lastHeading
        if (at != null && h != null && walking && atMs > at) {
            val dt = minOf(atMs - at, MAX_STEP_MS)
            // Turning faster than a walk turns: dancing or turning on the spot, not walking somewhere.
            val turn = kotlin.math.abs(((deg - h + 540) % 360) - 180)
            if (turn * 1000.0 / dt <= MAX_TURN_DEG_PER_S) {
                val metres = SPEED_MPS * dt / 1000.0
                x += metres * sin(Math.toRadians(h)); y += metres * cos(Math.toRadians(h)); walked += metres
            }
        }
        lastAt = atMs; lastHeading = deg
    }

    fun position(): Pair<Double, Double> = x to y
    fun heading(): Double? = lastHeading
    /** Metres walked since the path started. */
    fun travelled(): Double = walked

    companion object {
        /** Ordinary walking pace in a crowd. Wrong pace scales the path, which the direction tolerates. */
        const val SPEED_MPS = 1.2
        /** Longer gaps (page off screen, sensor paused) don't count as walking. */
        const val MAX_STEP_MS = 1_000L
        const val MAX_TURN_DEG_PER_S = 60.0
    }
}

/**
 * One friend's walk direction: each reading is placed where I was on [path] when it came. [onSample] only records
 * (it runs on the Bluetooth callback thread); [estimate] does the maths and must run off the main thread.
 * Readings are pooled per metre of path (median), so readings taken a moment apart — which share the same fade —
 * count once, not as independent evidence.
 */
class WalkTracker(private val path: WalkPath) {
    private val points = ArrayDeque<Triple<Long, Double, WalkPoint>>()   // at, metres walked so far, point
    private var lastEstimateAt: Long? = null
    @Volatile private var found: Pair<Long, WalkBearing.Located>? = null
    /** How many times it has worked out the direction (tests: CPU stays bounded). */
    var estimates = 0
        private set

    fun onSample(s: SignalSample) {
        val h = path.heading() ?: return
        val (x, y) = path.position()
        val walked = path.travelled()
        points.addLast(Triple(s.atMs, walked, WalkPoint(x, y, h, s.rssi)))
        // Forget by distance walked, not just time: standing still after a walk keeps the walk that found them.
        // The time cap still drops it if they may have moved off since.
        while (points.isNotEmpty() && (s.atMs - points.first().first > MAX_AGE_MS || walked - points.first().second > KEEP_PATH_M))
            points.removeFirst()
    }

    /** What [estimate] needs, copied (take it under the caller's lock, compute outside it). */
    fun snapshot(nowMs: Long): Snapshot? {
        val last = lastEstimateAt
        if (last != null && nowMs - last < EVERY_MS) return null
        lastEstimateAt = nowMs
        val (x, y) = path.position()
        return Snapshot(nowMs, pooled(points.toList()), x, y)
    }

    class Snapshot(val atMs: Long, val points: List<WalkPoint>, val hereX: Double, val hereY: Double) {
        fun compute(): WalkBearing.Located? = WalkBearing.locate(points, hereX, hereY)
    }

    fun publish(atMs: Long, result: WalkBearing.Located?) { estimates++; found = result?.let { atMs to it } }

    /** Snapshot, compute and publish in one go (tests and single-threaded callers). */
    fun estimate(nowMs: Long) { val s = snapshot(nowMs) ?: return; publish(s.atMs, s.compute()) }

    /** The direction to where the latest estimate puts them, from where I am now; null without a recent answer. */
    fun direction(nowMs: Long): Double? {
        val f = found?.takeIf { nowMs - it.first <= FRESH_MS }?.second ?: return null
        // Their signal has gone quiet: don't point anywhere (the page says it's looking for them).
        val last = points.lastOrNull()?.first ?: return null
        if (nowMs - last > SIGNAL_GONE_MS) return null
        val (x, y) = path.position()
        if (kotlin.math.hypot(f.x - x, f.y - y) < WalkBearing.NEAR_M) return f.deg
        return WalkBearing.bearingDeg(x, y, f.x, f.y)
    }

    fun hasAnswer(nowMs: Long): Boolean = direction(nowMs) != null

    private fun pooled(raw: List<Triple<Long, Double, WalkPoint>>): List<WalkPoint> =
        raw.groupBy { kotlin.math.floor(it.second / POOL_M) }.values.map { bin ->
            val ps = bin.map { it.third }
            val rssi = ps.map { it.rssi }.sorted()[ps.size / 2]
            val hs = ps.sumOf { sin(Math.toRadians(it.headingDeg)) } to ps.sumOf { cos(Math.toRadians(it.headingDeg)) }
            WalkPoint(ps.sumOf { it.x } / ps.size, ps.sumOf { it.y } / ps.size,
                (Math.toDegrees(kotlin.math.atan2(hs.first, hs.second)) + 360) % 360, rssi)
        }

    companion object {
        /** Readings older than this go whatever: a friend may have walked off since. */
        const val MAX_AGE_MS = 60_000L
        /** Readings from further back along my path than this go: the last stretch of walking is what counts. */
        const val KEEP_PATH_M = 40.0
        const val EVERY_MS = 1_000L
        const val FRESH_MS = 3_000L
        const val POOL_M = 1.0
        const val SIGNAL_GONE_MS = 5_000L
    }
}
