package com.bitchat.android.mosh

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Close-range Find: inside GPS error (about 20 m) the arrow can't know a direction, so we guide by
 * Bluetooth signal strength instead. Signal strength is no ruler (bodies cost 5–20 dB, phones differ
 * by ±10 dB), so it is shown as bands and as a trend ("getting warmer"), never as metres.
 * See docs/superpowers/specs/2026-12-01-close-range-find-design.md.
 */
enum class SignalBand(val words: String) {
    VERY_CLOSE("Very close"), CLOSE("Close"), NEARBY("Nearby"), WEAK("Weak signal"), NONE("No signal")
}

enum class Trend(val words: String?) { WARMER("Getting warmer"), COLDER("Getting colder"), STEADY(null) }

/** One friend's signal: median of the last 5 readings (drops spikes), then a moving average. */
class SignalTrend {
    private val raw = ArrayDeque<Int>()
    private var ema: Double? = null
    private var lastAtMs = Long.MIN_VALUE
    private var band = SignalBand.NONE
    /** (time, smoothed) for the last [HISTORY_MS], for the trend. */
    private val history = ArrayDeque<Pair<Long, Double>>()

    fun add(rssi: Int, atMs: Long) {
        if (rssi !in MIN_RSSI..MAX_RSSI) return
        if (stale(atMs)) { raw.clear(); ema = null; history.clear(); band = SignalBand.NONE }
        raw.addLast(rssi)
        if (raw.size > MEDIAN_OF) raw.removeFirst()
        val median = raw.sorted()[raw.size / 2].toDouble()
        val next = ema?.let { it + ALPHA * (median - it) } ?: median
        ema = next
        lastAtMs = atMs
        history.addLast(atMs to next)
        while (history.isNotEmpty() && atMs - history.first().first > HISTORY_MS) history.removeFirst()
        band = nextBand(band, next)
    }

    fun smoothed(nowMs: Long): Double? = if (stale(nowMs)) null else ema

    fun band(nowMs: Long): SignalBand = if (stale(nowMs)) SignalBand.NONE else band

    fun trend(nowMs: Long): Trend {
        val now = smoothed(nowMs) ?: return Trend.STEADY
        val before = history.lastOrNull { lastAtMs - it.first >= TREND_WINDOW_MS }?.second ?: return Trend.STEADY
        return when {
            now - before >= TREND_DB -> Trend.WARMER
            before - now >= TREND_DB -> Trend.COLDER
            else -> Trend.STEADY
        }
    }

    private fun stale(nowMs: Long) = lastAtMs == Long.MIN_VALUE || nowMs - lastAtMs > STALE_MS

    companion object {
        const val MIN_RSSI = -110
        const val MAX_RSSI = -20
        const val MEDIAN_OF = 5
        const val ALPHA = 0.3
        const val STALE_MS = 6_000L
        const val TREND_WINDOW_MS = 3_000L
        const val HISTORY_MS = 10_000L
        const val TREND_DB = 3.0
        const val HYSTERESIS_DB = 3.0
        /** Lower edge of each band, strongest first. Tune after the two-phone walk test. */
        private val EDGES = listOf(SignalBand.VERY_CLOSE to -62.0, SignalBand.CLOSE to -74.0, SignalBand.NEARBY to -86.0)

        /** Up a band as soon as the edge is reached; down only once 3 dB past it, so words don't flicker. */
        internal fun nextBand(current: SignalBand, smoothed: Double): SignalBand {
            val plain = EDGES.firstOrNull { smoothed >= it.second }?.first ?: SignalBand.WEAK
            if (current == SignalBand.NONE || plain.ordinal <= current.ordinal) return plain
            val edge = EDGES.firstOrNull { it.first == current }?.second ?: return plain
            return if (smoothed >= edge - HYSTERESIS_DB) current else plain
        }
    }
}

/**
 * "Turn to find": with the phone held at the chest, the body blocks the signal from behind, so the
 * signal is strongest while facing the friend. From (heading, rssi) pairs over one slow turn, pick
 * the strongest 45° sector, and only answer when it clearly beats the opposite side.
 */
object SweepBearing {
    sealed interface Result {
        data class Bearing(val deg: Double, val spreadDeg: Double = 45.0) : Result
        data object TurnMore : Result
        data object NoClearDirection : Result
    }

    const val SECTORS = 8
    const val MIN_SECTORS = 7
    const val MIN_SAMPLES_PER_SECTOR = 2
    const val MIN_CONTRAST_DB = 6.0

    fun sectorOf(headingDeg: Double): Int = ((((headingDeg % 360) + 360) % 360) / (360.0 / SECTORS)).toInt() % SECTORS

    fun estimate(samples: List<Pair<Double, Int>>): Result {
        val bySector = samples.groupBy { sectorOf(it.first) }
            .filterValues { it.size >= MIN_SAMPLES_PER_SECTOR }
        if (bySector.size < MIN_SECTORS) return Result.TurnMore
        val means = bySector.mapValues { (_, s) -> s.map { it.second }.average() }
        val best = means.maxBy { it.value }.key
        val opposite = (-1..1).mapNotNull { means[(best + SECTORS / 2 + it + SECTORS) % SECTORS] }
        if (opposite.isEmpty()) return Result.TurnMore
        if (means.getValue(best) - opposite.min() < MIN_CONTRAST_DB) return Result.NoClearDirection
        // Weighted circular mean of every reading above the average: centred on the peak, not on
        // sector edges (a peak on a sector boundary would otherwise pull the answer by half a sector).
        val level = means.values.average()
        var x = 0.0; var y = 0.0
        bySector.values.flatten().forEach { (h, rssi) ->
            val w = rssi - level
            if (w > 0) { x += w * cos(Math.toRadians(h)); y += w * sin(Math.toRadians(h)) }
        }
        if (x == 0.0 && y == 0.0) return Result.NoClearDirection
        return Result.Bearing((Math.toDegrees(atan2(y, x)) + 360) % 360)
    }
}
