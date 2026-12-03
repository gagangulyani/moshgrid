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

/** Close by Bluetooth (within ~6 m, inside GPS error): GPS can't place them, Bluetooth and the compass can. */
object CloseByBluetooth {
    fun from(band: SignalBand): Boolean = band == SignalBand.CLOSE || band == SignalBand.VERY_CLOSE
}

enum class Trend(val words: String?) { WARMER("Getting warmer"), COLDER("Getting colder"), STEADY(null) }

/**
 * One friend's signal: median of the readings in the last [MEDIAN_MS] (drops spikes; by time, because
 * in a crowd readings fall to about one a second), then a moving average.
 */
class SignalTrend {
    private val raw = ArrayDeque<Pair<Long, Int>>()
    private var ema: Double? = null
    private var lastAtMs = Long.MIN_VALUE
    private var band = SignalBand.NONE
    /** (time, smoothed) for the last [HISTORY_MS], for the trend. */
    private val history = ArrayDeque<Pair<Long, Double>>()

    fun add(rssi: Int, atMs: Long) {
        if (rssi !in MIN_RSSI..MAX_RSSI) return
        if (stale(atMs)) { raw.clear(); ema = null; history.clear(); band = SignalBand.NONE }
        raw.addLast(atMs to rssi)
        while (raw.size > 1 && atMs - raw.first().first > MEDIAN_MS) raw.removeFirst()
        val sorted = raw.map { it.second }.sorted()
        val median = sorted[sorted.size / 2].toDouble()
        val next = ema?.let { it + ALPHA * (median - it) } ?: median
        ema = next
        lastAtMs = atMs
        history.addLast(atMs to next)
        while (history.isNotEmpty() && atMs - history.first().first > HISTORY_MS) history.removeFirst()
        band = nextBand(band, next)
    }

    fun smoothed(nowMs: Long): Double? = if (stale(nowMs)) null else ema

    fun band(nowMs: Long): SignalBand = if (stale(nowMs)) SignalBand.NONE else band

    /**
     * Warmer or colder only on a change bigger than the noise (RSSI varies 6-10 dB in place), seen at
     * the last two readings, with enough readings in the window to trust it.
     */
    fun trend(nowMs: Long): Trend {
        if (smoothed(nowMs) == null || history.size < 2) return Trend.STEADY
        if (history.count { lastAtMs - it.first <= TREND_WINDOW_MS } < MIN_TREND_READINGS) return Trend.STEADY
        fun change(i: Int): Double? {
            val (at, v) = history[i]
            val before = history.lastOrNull { at - it.first >= TREND_WINDOW_MS }?.second ?: return null
            return v - before
        }
        val last = change(history.size - 1) ?: return Trend.STEADY
        val previous = change(history.size - 2) ?: return Trend.STEADY
        return when {
            last >= TREND_DB && previous >= TREND_DB -> Trend.WARMER
            last <= -TREND_DB && previous <= -TREND_DB -> Trend.COLDER
            else -> Trend.STEADY
        }
    }

    private fun stale(nowMs: Long) = lastAtMs == Long.MIN_VALUE || nowMs - lastAtMs > STALE_MS

    companion object {
        const val MIN_RSSI = -110
        const val MAX_RSSI = -20
        const val MEDIAN_MS = 2_500L
        const val MIN_TREND_READINGS = 5
        const val ALPHA = 0.3
        const val STALE_MS = 6_000L
        const val TREND_WINDOW_MS = 3_000L
        const val HISTORY_MS = 10_000L
        const val TREND_DB = 5.0
        const val HYSTERESIS_DB = 3.0
        /**
         * Lower edge of each band, strongest first, in dBm corrected to a -7 dBm transmitter. From real-phone walks
         * (1.7.5 field tests, phone held in front): together -64, 1 m -68 facing / -77 back turned, 2 m -82,
         * 4 to 8 m -91 to -97, with adverts agreeing. Next to you: up to about 1 m. Close: about 1 to 2.5 m.
         * Nearby: about 3 to 10 m (4 m and 8 m read alike, so no finer bands). Weak: further, or bodies in the way.
         */
        private val EDGES = listOf(SignalBand.VERY_CLOSE to -77.0, SignalBand.CLOSE to -87.0, SignalBand.NEARBY to -97.0)
        /** Weakest reading still worth showing as Weak. */
        const val FLOOR_DBM = -100.0

        /** The band's lower edge (dBm), or null for bands without one. */
        fun edge(band: SignalBand): Double? = EDGES.firstOrNull { it.first == band }?.second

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
 * Direction from the body shadow (used by [DirectionTracker]): with the phone at the chest, the body blocks the signal from behind, so the
 * signal is strongest while facing the friend. From (heading, rssi) pairs over one slow turn, fit the swing
 * through every 45° sector and answer only when it is big enough (in practice: within about 1 m).
 */
object SweepBearing {
    sealed interface Result {
        data class Bearing(val deg: Double, val spreadDeg: Double = 45.0) : Result
        data object TurnMore : Result
        data object NoClearDirection : Result
    }

    const val SECTORS = 8
    const val MIN_SECTORS = 8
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

    /** Mean signal per sector, over sectors with enough readings. */
    fun sectorMeans(samples: List<Pair<Double, Int>>): Map<Int, Double> =
        samples.groupBy { sectorOf(it.first) }.filterValues { it.size >= MIN_SAMPLES_PER_SECTOR }
            .mapValues { (_, s) -> s.map { it.second }.average() }
    /**
     * Field walk 6: at 1 m the body's shadow swung the signal 3.3 dB (6.6 dB peak to peak) and the turn's overall
     * shape pointed 5 degrees from the truth; at 2 m it swung 2.5 dB and pointed 63 degrees off. Below this, no answer.
     */
    const val MIN_AMPLITUDE_DB = 3.0

    fun sectorOf(headingDeg: Double): Int = ((((headingDeg % 360) + 360) % 360) / (360.0 / SECTORS)).toInt() % SECTORS

    /**
     * Fits one smooth swing (signal = level + amplitude x cos(heading - bearing)) through each sector's median, so the
     * whole turn decides, not its single strongest slice (walk 6: one stray slice pointed 110 degrees off).
     */
    fun estimate(samples: List<Pair<Double, Int>>): Result {
        val bySector = samples.groupBy { sectorOf(it.first) }
            .filterValues { it.size >= MIN_SAMPLES_PER_SECTOR }
        if (bySector.size < MIN_SECTORS) return Result.TurnMore
        val medians = bySector.mapValues { (_, s) -> s.map { it.second }.sorted().let { v -> (v[(v.size - 1) / 2] + v[v.size / 2]) / 2.0 } }
        val level = medians.values.average()
        val width = 360.0 / SECTORS
        var x = 0.0; var y = 0.0
        medians.forEach { (sector, m) ->
            val centre = Math.toRadians(sector * width + width / 2)
            x += (m - level) * cos(centre); y += (m - level) * sin(centre)
        }
        val amplitude = 2 * kotlin.math.hypot(x, y) / medians.size
        if (amplitude < MIN_AMPLITUDE_DB) return Result.NoClearDirection
        return Result.Bearing((Math.toDegrees(atan2(y, x)) + 360) % 360)
    }
}

/** [directionDeg]: compass bearing they probably are at (see [DirectionTracker]), null when unknown. */
data class CloseRangeReading(val band: SignalBand, val trend: Trend, val smoothed: Double?, val directionDeg: Double? = null)

/**
 * Which way a friend probably is, from the compass and the body's shadow: while the page is open,
 * every reading is paired with the heading when it arrived (last [WINDOW_MS]). Once a slow turn has
 * covered most directions and one side clearly wins, that direction is kept for [KEEP_MS], or until
 * the signal band changes (they moved). An unsure compass simply sends no headings.
 */
class DirectionTracker {
    private val headings = ArrayDeque<Pair<Long, Double>>()
    private val samples = ArrayDeque<SignalSample>()
    /** [means]: mean signal per sector during the turn that found it (what each heading should read if nobody moved). */
    private data class Found(val deg: Double, val atMs: Long, val means: Map<Int, Double>)
    private var found: Found? = null

    fun onHeading(atMs: Long, deg: Double) { headings.addLast(atMs to deg); trim(headings, atMs) { it.first } }

    /**
     * Each new reading re-checks the last [WINDOW_MS]; a clear answer replaces the old one. If the recent readings no
     * longer match what the turn measured at the headings they came from, someone moved: the turn no longer holds.
     */
    fun onSample(s: SignalSample) {
        samples.addLast(s); trim(samples, s.atMs) { it.atMs }
        if (moved(s.atMs)) { found = null; samples.retainAll { s.atMs - it.atMs <= MOVED_WINDOW_MS } }
        val pairs = SweepBearing.pair(samples.toList(), headings.toList())
        val r = SweepBearing.estimate(pairs)
        if (r is SweepBearing.Result.Bearing) found = Found(r.deg, s.atMs, SweepBearing.sectorMeans(pairs))
    }

    /**
     * Body shadow changes the signal with the way you face (about ±10 dB), so compare like with like: the median
     * difference between recent readings and the turn's mean for the same heading. Noise is 6-10 dB a reading.
     */
    private fun moved(nowMs: Long): Boolean {
        val f = found ?: return false
        val recent = SweepBearing.pair(samples.filter { nowMs - it.atMs <= MOVED_WINDOW_MS }, headings.toList())
        val diffs = recent.mapNotNull { (h, rssi) -> f.means[SweepBearing.sectorOf(h)]?.let { rssi - it } }.sorted()
        if (diffs.size < MOVED_MIN_READINGS) return false
        return kotlin.math.abs(diffs[diffs.size / 2]) > MOVED_DB
    }

    /**
     * I'm walking: readings from the spot I left must not count toward a turn here. Walk 5 paired back-turned readings
     * at 1 m with facing readings at 2 m; distance outweighed the body's shadow and the answer pointed backwards.
     * A direction already found stays (the walked-distance check in [CloseRangeSignal.reading] retires it).
     */
    fun onWalking() { samples.clear() }

    fun headingCount(): Int = headings.size

    /** Debug only (emulator tests): the latest compass heading the page sent. */
    internal fun lastHeading(): Double? = headings.lastOrNull()?.second

    /** Debug only (field tests): what the estimator sees right now. */
    internal fun trace(): Map<String, Any?> {
        val pairs = SweepBearing.pair(samples.toList(), headings.toList())
        val bySector = pairs.groupBy { SweepBearing.sectorOf(it.first) }
        return mapOf(
            "headings" to headings.size, "samples" to samples.size, "paired" to pairs.size,
            "sectors_ok" to bySector.count { it.value.size >= SweepBearing.MIN_SAMPLES_PER_SECTOR },
            "sector_means" to (0 until SweepBearing.SECTORS).map { i -> bySector[i]?.map { it.second }?.average()?.let { "%.1f".format(it) } ?: "-" },
            "result" to SweepBearing.estimate(pairs).toString(), "found" to found?.deg,
        )
    }

    /** Debug only (screenshots; an emulator can't turn): as if a turn found [deg] at [atMs]. */
    internal fun foundForDemo(deg: Double, atMs: Long) { found = Found(deg, atMs, emptyMap()) }

    /** The direction, or null (none found, or the last clear answer is older than [KEEP_MS]). */
    fun direction(nowMs: Long): Double? {
        val f = found ?: return null
        if (nowMs - f.atMs > KEEP_MS) { found = null; return null }
        return f.deg
    }

    private fun <T> trim(q: ArrayDeque<T>, nowMs: Long, at: (T) -> Long) {
        while (q.isNotEmpty() && nowMs - at(q.first()) > WINDOW_MS) q.removeFirst()
    }

    companion object {
        // A slow full turn takes 30-40 s; the window holds all of it (walk 6: a 40 s turn in a 30 s window skewed the fit).
        const val WINDOW_MS = 45_000L
        const val KEEP_MS = 30_000L
        /** Readings in the last 5 s, at least 3, differing by more than 12 dB from the turn: they moved. */
        const val MOVED_WINDOW_MS = 5_000L
        const val MOVED_MIN_READINGS = 3
        const val MOVED_DB = 12.0
    }
}

/** One reading, already corrected for the sender's transmit level. */
data class SignalSample(val atMs: Long, val rssi: Int)

/**
 * Bluetooth signal for the friends whose Find view is open. The Bluetooth scanner reports every
 * MoshGrid advert here; anything not watched is dropped at once, and nothing is ever stored or sent.
 */
object CloseRangeSignal {
    /** Readings are corrected to this transmit level (Android's medium level is about −7 dBm). */
    const val REFERENCE_TX_DBM = -7
    /**
     * Assumed transmit level of a connection, to put link readings on the advert scale. Android links usually
     * send near 0 dBm; to be checked against field traces that hold both (raw and link_raw at the same step).
     */
    const val LINK_TX_DBM = 0
    /** Link readings this recent take over from adverts. */
    const val LINK_FRESH_MS = 2_000L

    private class Watched(var holders: Int) {
        var trend = SignalTrend()
        var direction = DirectionTracker()
        var walk = WalkTracker(path)
        /** Metres I had walked when the turn answer was last confirmed; walking 2 m on makes it stale. */
        var turnAtWalked = 0.0
        var txDbm: Int? = null
        var lastRaw: Int? = null
        var lastLinkRaw: Int? = null
        /** Readings come from the link's own signal, not adverts. */
        var viaLink = false
        var linkAtMs = Long.MIN_VALUE / 2
        val arrivals = ArrayDeque<Long>()
    }

    private val watched = HashMap<String, Watched>()
    /** My walk since a Find view opened (plan revision 6 A); shared by every watched friend, cleared when none is. */
    private var path = WalkPath()
    private var walking = WalkDetector()

    /** Start keeping readings for [peerID]; call the result to stop. Calling it twice is harmless. */
    @Synchronized fun watch(peerID: String): () -> Unit {
        watched.getOrPut(peerID) { Watched(0) }.holders++
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        return { if (done.compareAndSet(false, true)) unwatch(peerID) }
    }

    @Synchronized private fun unwatch(peerID: String) {
        val w = watched[peerID] ?: return
        if (--w.holders <= 0) watched.remove(peerID)
        if (watched.isEmpty()) { path = WalkPath(); walking = WalkDetector() }
    }

    @Synchronized fun isWatched(peerID: String): Boolean = peerID in watched

    /** From the Bluetooth scanner. [txDbm] is the advertised transmit level, null from older phones. */
    @Synchronized fun onScan(peerID: String, rssi: Int, txDbm: Int?, atMs: Long) {
        val w = watched[peerID] ?: return
        tap?.invoke(peerID, "advert", rssi, txDbm, atMs)
        w.lastRaw = rssi
        // While the link's own signal is being read (several a second), adverts are a different measure
        // (their power mode, other channels): recorded for the field trace only, not mixed in.
        if (atMs - w.linkAtMs <= LINK_FRESH_MS) return
        val tx = txDbm?.takeIf { it in -40..20 }
        // Their transmit level follows their power mode; a change is not them moving, so start the trend afresh.
        if (w.viaLink || tx != w.txDbm) {
            if (w.viaLink || w.txDbm != null || w.trend.smoothed(atMs) != null) restart(w)
            w.txDbm = tx; w.viaLink = false
        }
        val corrected = if (tx != null) rssi - tx + REFERENCE_TX_DBM else rssi
        add(w, corrected, atMs)
    }

    /**
     * The signal of my Bluetooth link to [peerID], read from the connection (1.7.5): several readings a second
     * whatever their phone's advertising does. Corrected as if their link transmits at [LINK_TX_DBM].
     */
    @Synchronized fun onLinkRssi(peerID: String, rssi: Int, atMs: Long) {
        val w = watched[peerID] ?: return
        tap?.invoke(peerID, "link", rssi, null, atMs)
        if (!w.viaLink) { if (w.trend.smoothed(atMs) != null) restart(w); w.viaLink = true }
        w.linkAtMs = atMs
        w.lastLinkRaw = rssi
        add(w, rssi - LINK_TX_DBM + REFERENCE_TX_DBM, atMs)
    }

    private var readings = 0L

    /** Debug only (field tests): every reading of a watched peer as it arrives (peer, link or advert, rssi, tx, ms). */
    @Volatile internal var tap: ((String, String, Int, Int?, Long) -> Unit)? = null

    /** Debug only (field tests): readings used so far, to tick as they arrive. */
    @Synchronized internal fun readingCount(): Long = readings

    /** Peers with an open Find view, for the link reader. */
    @Synchronized fun watchedPeers(): Set<String> = watched.keys.toSet()

    private fun restart(w: Watched) { w.trend = SignalTrend(); w.direction = DirectionTracker(); w.walk = WalkTracker(path) }

    private fun add(w: Watched, corrected: Int, atMs: Long) {
        readings++
        w.arrivals.addLast(atMs); while (atMs - w.arrivals.first() > 10_000) w.arrivals.removeFirst()
        if (corrected !in SignalTrend.MIN_RSSI..SignalTrend.MAX_RSSI) return
        w.trend.add(corrected, atMs)
        // While walking, distance changes would look like body shadow to the turn estimator: feed it only standing.
        if (!walking.walking(atMs)) {
            w.direction.onSample(SignalSample(atMs, corrected))
            if (w.direction.direction(atMs) != null) w.turnAtWalked = path.travelled()
        }
        w.walk.onSample(SignalSample(atMs, corrected))
    }

    @Synchronized fun reading(peerID: String, nowMs: Long): CloseRangeReading? {
        val w = watched[peerID] ?: return null
        val band = w.trend.band(nowMs)
        return CloseRangeReading(band, w.trend.trend(nowMs), w.trend.smoothed(nowMs),
            w.walk.direction(nowMs) ?: w.direction.direction(nowMs)?.takeIf { path.travelled() - w.turnAtWalked <= TURN_STALE_M })
    }

    /** Debug only (field tests): raw and corrected signal, reading rate and the direction estimator's state. */
    @Synchronized internal fun trace(nowMs: Long): Map<String, Map<String, Any?>> = watched.mapValues { (_, w) ->
        mapOf("raw" to w.lastRaw, "tx" to w.txDbm, "link_raw" to w.lastLinkRaw, "src" to if (w.viaLink) "link" else "advert", "per_s" to w.arrivals.count { nowMs - it <= 10_000 } / 10.0,
            "smoothed" to w.trend.smoothed(nowMs), "band" to w.trend.band(nowMs).name,
            // Never the path itself (movement data): only whether I'm walking, metres rounded, and if there's an answer.
            "walking" to walking.walking(nowMs), "walked_m" to Math.round(path.travelled()), "walk_answer" to w.walk.hasAnswer(nowMs)) +
            w.direction.trace()
    }

    /** Debug only (emulator tests): the latest compass heading any open Find view sent. */
    @Synchronized internal fun lastHeadingForDemo(): Double? = watched.values.firstNotNullOfOrNull { it.direction.lastHeading() }

    /** Debug only (screenshots): a direction for [peerID] as if a turn had found it. */
    @Synchronized internal fun directionForDemo(peerID: String, deg: Double, atMs: Long) { watched[peerID]?.direction?.foundForDemo(deg, atMs) }

    /** The phone's compass heading, from whichever Find view is on screen; only while the compass is sure. */
    @Synchronized fun onHeading(atMs: Long, deg: Double) {
        if (watched.isEmpty()) return
        path.onHeading(atMs, deg, walking.walking(atMs))
        watched.values.forEach { it.direction.onHeading(atMs, deg) }
    }

    /** Accelerometer magnitude (m/s²) from whichever Find view is on screen: tells walking from standing. */
    @Synchronized fun onAccel(atMs: Long, magnitude: Double) {
        if (watched.isEmpty()) return
        walking.onAccel(atMs, magnitude)
        if (walking.walking(atMs)) watched.values.forEach { it.direction.onWalking() }
    }

    @Synchronized internal fun pathForTesting(): Pair<Double, Double> = path.position()

    /**
     * Works out every watched friend's walk direction. Heavy (tens of ms): call it off the main thread, about once a
     * second while a Find view is open. Copies under the lock, computes outside it.
     */
    fun estimateWalks(nowMs: Long) {
        val jobs = synchronized(this) { watched.values.mapNotNull { w -> w.walk.snapshot(nowMs)?.let { w.walk to it } } }
        val results = jobs.map { (t, snap) -> Triple(t, snap.atMs, snap.compute()) }
        synchronized(this) { results.forEach { (t, at, r) -> t.publish(at, r) } }
    }

    /** Walking more than this since the turn answer: it was measured from somewhere else. */
    const val TURN_STALE_M = 2.0


    @Synchronized fun resetForTesting() { watched.clear(); tap = null; path = WalkPath(); walking = WalkDetector() }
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
        if ((gpsClose && !gpsStale) || CloseByBluetooth.from(band) || flashOn) lastReasonMs = nowMs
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

/** What the compass's reported accuracy allows (Android's SENSOR_STATUS_* levels: 0 unreliable .. 3 high). */
object HeadingAccuracy {
    /** The ±45° direction wedge tolerates a low-accuracy compass (10-30° off); only an unreliable one is ignored. */
    fun usableForDirection(accuracy: Int): Boolean = accuracy > android.hardware.SensorManager.SENSOR_STATUS_UNRELIABLE

    /** Low or worse: worth asking for a figure of 8. */
    fun needsCalibration(accuracy: Int): Boolean = accuracy <= android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_LOW
}

/** Debug only (emulator tests): a heading set by the test hook stands in for the compass. Always null in use. */
object CompassDemo {
    internal val heading = kotlinx.coroutines.flow.MutableStateFlow<Double?>(null)
}
