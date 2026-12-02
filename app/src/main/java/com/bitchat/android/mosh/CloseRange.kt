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
    VERY_CLOSE("Next to you"), CLOSE("Close"), NEARBY("Nearby"), WEAK("Weak signal"), NONE("No signal")
}

/** A friend's Bluetooth signal is at its strongest: they are next to you, whatever GPS says. */
object NextToYou {
    fun from(band: SignalBand): Boolean = band == SignalBand.VERY_CLOSE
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
    const val MIN_SECTORS = 6
    /** A reading pairs with a heading taken at most this far from when it arrived. */
    const val PAIR_WITHIN_MS = 150L
    /** How long the user is asked to turn: about 20 s gives enough real readings per sector. */
    const val TURN_MS = 20_000L

    /**
     * Each real reading with the heading at the moment it arrived (compass samples are
     * (elapsedMs, heading)). Readings with no heading close in time are dropped, never reused.
     */
    fun pair(samples: List<SignalSample>, headings: List<Pair<Long, Double>>): List<Pair<Double, Int>> =
        samples.mapNotNull { s ->
            val h = headings.minByOrNull { kotlin.math.abs(it.first - s.atMs) } ?: return@mapNotNull null
            if (kotlin.math.abs(h.first - s.atMs) > PAIR_WITHIN_MS) null else h.second to s.rssi
        }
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

data class CloseRangeReading(val band: SignalBand, val trend: Trend, val smoothed: Double?)

/** One reading, already corrected for the sender's transmit level. */
data class SignalSample(val atMs: Long, val rssi: Int)

/**
 * Bluetooth signal for the friends whose Find view is open. The Bluetooth scanner reports every
 * MoshGrid advert here; anything not watched is dropped at once, and nothing is ever stored or sent.
 */
object CloseRangeSignal {
    /** Readings are corrected to this transmit level (Android's medium level is about −7 dBm). */
    const val REFERENCE_TX_DBM = -7
    private const val KEEP_SAMPLES_MS = 30_000L

    private class Watched(var holders: Int) {
        var trend = SignalTrend()
        var txDbm: Int? = null
        val samples = ArrayDeque<SignalSample>()
    }

    private val watched = HashMap<String, Watched>()

    /** Start keeping readings for [peerID]; call the result to stop. Calling it twice is harmless. */
    @Synchronized fun watch(peerID: String): () -> Unit {
        watched.getOrPut(peerID) { Watched(0) }.holders++
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        return { if (done.compareAndSet(false, true)) unwatch(peerID) }
    }

    @Synchronized private fun unwatch(peerID: String) {
        val w = watched[peerID] ?: return
        if (--w.holders <= 0) watched.remove(peerID)
    }

    @Synchronized fun isWatched(peerID: String): Boolean = peerID in watched

    /** From the Bluetooth scanner. [txDbm] is the advertised transmit level, null from older phones. */
    @Synchronized fun onScan(peerID: String, rssi: Int, txDbm: Int?, atMs: Long) {
        val w = watched[peerID] ?: return
        val tx = txDbm?.takeIf { it in -40..20 }
        // Their transmit level follows their power mode; a change is not them moving, so start the trend afresh.
        if (tx != w.txDbm) { if (w.txDbm != null || w.samples.isNotEmpty()) { w.trend = SignalTrend(); w.samples.clear() }; w.txDbm = tx }
        val corrected = if (tx != null) rssi - tx + REFERENCE_TX_DBM else rssi
        if (corrected !in SignalTrend.MIN_RSSI..SignalTrend.MAX_RSSI) return
        w.trend.add(corrected, atMs)
        w.samples.addLast(SignalSample(atMs, corrected))
        while (w.samples.isNotEmpty() && atMs - w.samples.first().atMs > KEEP_SAMPLES_MS) w.samples.removeFirst()
    }

    @Synchronized fun reading(peerID: String, nowMs: Long): CloseRangeReading? {
        val w = watched[peerID] ?: return null
        return CloseRangeReading(w.trend.band(nowMs), w.trend.trend(nowMs), w.trend.smoothed(nowMs))
    }

    /** Readings that arrived after [sinceMs], oldest first (for "turn to find"). */
    @Synchronized fun samplesSince(peerID: String, sinceMs: Long): List<SignalSample> =
        watched[peerID]?.samples?.filter { it.atMs > sinceMs }.orEmpty()

    @Synchronized fun resetForTesting() = watched.clear()
}

/**
 * When the Find page switches to close-range guidance: a fresh GPS fix says they're within GPS
 * error, or the Bluetooth signal is Close or stronger. It stays on [HOLD_MS] after the reason goes,
 * so the page (and the scan boost) doesn't flick back and forth at the edge.
 */
class CloseMode {
    private var lastReasonMs: Long? = null

    /** [flashOn]: a flash I asked for is on its way or on; the friend is being looked for right now. */
    fun update(gpsClose: Boolean, gpsStale: Boolean, band: SignalBand, nowMs: Long, flashOn: Boolean = false): Boolean {
        if ((gpsClose && !gpsStale) || band == SignalBand.CLOSE || band == SignalBand.VERY_CLOSE || flashOn) lastReasonMs = nowMs
        val last = lastReasonMs ?: return false
        return nowMs - last <= HOLD_MS
    }

    companion object { const val HOLD_MS = 20_000L }
}

/** True when the heading moved faster than [degPerSec] over the last second: body shadow, not distance, is changing. */
fun turningFast(headings: List<Pair<Long, Double>>, nowMs: Long, degPerSec: Double = 30.0): Boolean {
    val recent = headings.filter { nowMs - it.first <= 1_000 }
    if (recent.size < 2) return false
    var turned = 0.0
    recent.zipWithNext { a, b -> turned += kotlin.math.abs(((b.second - a.second + 540) % 360) - 180) }
    val seconds = (recent.last().first - recent.first().first).coerceAtLeast(1) / 1000.0
    return turned / seconds > degPerSec
}
