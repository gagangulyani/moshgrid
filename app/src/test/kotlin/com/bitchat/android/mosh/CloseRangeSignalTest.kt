package com.bitchat.android.mosh

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CloseRangeSignalTest {
    private val priya = "0011223344556677"

    @Before fun reset() = CloseRangeSignal.resetForTesting()
    @After fun cleanup() = CloseRangeSignal.resetForTesting()

    private fun feed(rssi: Int, tx: Int?, from: Long, n: Int = 10): Long {
        var at = from
        repeat(n) { CloseRangeSignal.onScan(priya, rssi, tx, at); at += 200 }
        return at - 200
    }

    @Test fun `unwatched peers are ignored`() {
        val end = feed(-55, null, 0)
        assertNull(CloseRangeSignal.reading(priya, end))
    }

    @Test fun `watched peer has a band`() {
        CloseRangeSignal.watch(priya)
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, end)!!.band)
    }

    @Test fun `unwatch after two watches keeps watching`() {
        val a = CloseRangeSignal.watch(priya); CloseRangeSignal.watch(priya)
        a(); a()
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, end)!!.band)
    }

    @Test fun `the last unwatch forgets the peer`() {
        val a = CloseRangeSignal.watch(priya)
        feed(-55, null, 0)
        a()
        assertNull(CloseRangeSignal.reading(priya, 2_000))
    }

    // 1.7.5 field test: adverts arrived once every 6 s, far too few. Over a link, the connection's own signal can
    // be read several times a second.
    @Test fun `link readings count, several a second`() {
        CloseRangeSignal.watch(priya)
        var at = 0L
        repeat(20) { CloseRangeSignal.onLinkRssi(priya, -50, at); at += 250 }
        val trace = CloseRangeSignal.trace(at)[priya]!!
        assertEquals("link", trace["src"])
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, at)!!.band)
    }

    @Test fun `while the link is read, adverts don't mix in`() {
        CloseRangeSignal.watch(priya)
        var at = 0L
        repeat(10) { CloseRangeSignal.onLinkRssi(priya, -50, at); at += 250 }
        // A far weaker advert in between: a different measure (power mode, channel), not them moving away.
        CloseRangeSignal.onScan(priya, -95, -15, at)
        assertEquals(SignalBand.VERY_CLOSE, CloseRangeSignal.reading(priya, at)!!.band)
        assertEquals(-95, CloseRangeSignal.trace(at)[priya]!!["raw"])   // still recorded for calibration
    }

    @Test fun `adverts take over again once the link goes quiet`() {
        CloseRangeSignal.watch(priya)
        var at = 0L
        repeat(10) { CloseRangeSignal.onLinkRssi(priya, -50, at); at += 250 }
        at += CloseRangeSignal.LINK_FRESH_MS + 1
        repeat(10) { CloseRangeSignal.onScan(priya, -100, -7, at); at += 200 }
        assertEquals("advert", CloseRangeSignal.trace(at)[priya]!!["src"])
        assertEquals(SignalBand.WEAK, CloseRangeSignal.reading(priya, at - 200)!!.band)
    }

    @Test fun `a louder transmit level is not mistaken for getting closer`() {
        CloseRangeSignal.watch(priya)
        // Friend's phone at -15 dBm TX (power saver), then switches to +1 dBm (performance): +16 dB raw, same place.
        var end = feed(-99, -15, 0, n = 30)
        end = feed(-83, 1, end + 200, n = 30)
        val r = CloseRangeSignal.reading(priya, end)!!
        assertEquals(Trend.STEADY, r.trend)
        assertEquals(SignalBand.NEARBY, r.band)
    }

    @Test fun `stale reading becomes no signal`() {
        CloseRangeSignal.watch(priya)
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.NONE, CloseRangeSignal.reading(priya, end + 6_001)!!.band)
    }


    // Body shadow swings the signal about ±10 dB as you turn (facing them vs back to them), more than one band is
    // wide. Turning must not wipe the direction it is finding.
    @Test fun `a slow turn near a band edge keeps the direction it finds`() {
        CloseRangeSignal.watch(priya)
        var t = 0L
        var lastSeen: Double? = null
        val turnMs = 30_000L
        while (t <= turnMs + 10_000) {
            val h = 360.0 * (t % turnMs) / turnMs
            CloseRangeSignal.onHeading(t, h)
            if (t % 250 == 0L) CloseRangeSignal.onScan(priya, (-74 + 10 * Math.cos(Math.toRadians(h - 150.0))).toInt(), -7, t + 20)
            if (t % 500 == 0L) CloseRangeSignal.reading(priya, t)?.directionDeg?.let { lastSeen = it }
            t += 50
        }
        val r = CloseRangeSignal.reading(priya, t)!!
        org.junit.Assert.assertNotNull("seen during the turn: $lastSeen, band ${r.band}", r.directionDeg)
    }

    /** One slow 40 s turn with Priya at 150°, a reading every [everyMs] at [base] ± 10 dB (body shadow); then stand
     *  facing [faceDeg] for [afterMs], with the signal shifted by [shiftDb]. Returns how often the page saw a direction
     *  while standing (reading() polled every 500 ms, like the page). */
    private fun turnThenStand(everyMs: Long, base: Double, faceDeg: Double, afterMs: Long, shiftDb: Double = 0.0): Pair<Int, Int> {
        CloseRangeSignal.watch(priya)
        val turnMs = 40_000L
        var t = 0L; var seen = 0; var asked = 0
        while (t <= turnMs + afterMs) {
            val standing = t > turnMs
            val h = if (standing) faceDeg else 360.0 * t / turnMs
            CloseRangeSignal.onHeading(t, h)
            val level = base + (if (standing) shiftDb else 0.0) + 10 * Math.cos(Math.toRadians(h - 150.0))
            if (t % everyMs == 0L) CloseRangeSignal.onScan(priya, level.toInt(), -7, t + 20)
            if (standing && t % 500 == 0L) { asked++; if (CloseRangeSignal.reading(priya, t)?.directionDeg != null) seen++ }
            t += 50
        }
        return seen to asked
    }

    // Emulator test 2026-12-03: with sparse readings (friend in power saver) the body shadow moved the band as you
    // turned, and a band change wiped the direction, so the page never showed it.
    @Test fun `body shadow moving the band does not wipe the direction`() {
        val (seen, asked) = turnThenStand(everyMs = 1_400, base = -80.0, faceDeg = 330.0, afterMs = 20_000)
        org.junit.Assert.assertTrue("direction on $seen of $asked polls", seen >= asked * 9 / 10)
    }

    @Test fun `a big change at the same heading means they moved, so the direction goes`() {
        val (seen, asked) = turnThenStand(everyMs = 1_400, base = -80.0, faceDeg = 150.0, afterMs = 20_000, shiftDb = -20.0)
        org.junit.Assert.assertTrue("direction on $seen of $asked polls", seen <= asked / 4)
    }

    // Plan revision 6, part A: walking (no deliberate turn) gives a direction through the same reading the page uses.
    @Test fun `walking with the page open gives a direction without turning on the spot`() {
        CloseRangeSignal.watch(priya)
        val fx = 4.0; val fy = 14.0
        var x = 0.0; var y = 0.0; var now = 0L
        fun leg(h: Double, seconds: Int) = repeat(seconds * 4) {
            repeat(10) { k -> CloseRangeSignal.onAccel(now + k * 25, 9.81 + 2.5 * kotlin.math.sin(2 * Math.PI * 2.0 * (now + k * 25) / 1000.0)) }
            now += 250
            CloseRangeSignal.onHeading(now, h)
            x += WalkPath.SPEED_MPS * 0.25 * kotlin.math.sin(Math.toRadians(h)); y += WalkPath.SPEED_MPS * 0.25 * kotlin.math.cos(Math.toRadians(h))
            val b = (Math.toDegrees(kotlin.math.atan2(fx - x, fy - y)) + 360) % 360
            val r = -62 - 25 * kotlin.math.log10(kotlin.math.hypot(fx - x, fy - y).coerceAtLeast(0.5)) + 8 * kotlin.math.cos(Math.toRadians(b - h))
            CloseRangeSignal.onScan(priya, r.toInt(), null, now)
        }
        leg(0.0, 8); leg(90.0, 8); leg(200.0, 7)
        CloseRangeSignal.estimateWalks(now)
        val truth = (Math.toDegrees(kotlin.math.atan2(fx - x, fy - y)) + 360) % 360
        val d = CloseRangeSignal.reading(priya, now)!!.directionDeg
        org.junit.Assert.assertTrue("got $d want $truth", d != null && kotlin.math.abs(((d - truth + 540) % 360) - 180) <= 30)
    }

    @Test fun `closing every Find view forgets my path`() {
        val stop = CloseRangeSignal.watch(priya)
        repeat(40) { CloseRangeSignal.onAccel(it * 25L, 9.81 + 2.5 * kotlin.math.sin(it * 0.3)) }
        CloseRangeSignal.onHeading(0, 0.0); CloseRangeSignal.onHeading(1000, 0.0)
        org.junit.Assert.assertTrue(CloseRangeSignal.pathForTesting().second > 0.5)
        stop()
        org.junit.Assert.assertEquals(0.0 to 0.0, CloseRangeSignal.pathForTesting())
    }

    // Field tests record every reading as it arrives, not one summary a second, so walks can be replayed offline.
    @Test fun `every reading of a watched peer reaches the field tap`() {
        val got = mutableListOf<String>()
        CloseRangeSignal.tap = { peer, src, rssi, tx, at -> got += "$peer $src $rssi $tx $at" }
        CloseRangeSignal.watch(priya)
        CloseRangeSignal.onScan(priya, -70, -7, 100)
        CloseRangeSignal.onLinkRssi(priya, -60, 200)
        CloseRangeSignal.onScan("ffff", -70, -7, 300)   // not watched: nothing
        assertEquals(listOf("$priya advert -70 -7 100", "$priya link -60 null 200"), got)
    }

    // Field walks 4 and 5 (link signal, phone held in front): together -57, 1 m -61 facing / -70 back turned,
    // 2 m -75, 4 m and 8 m -84 to -90. A user at 1 m saw "Close"; 1 m must read Next to you.
    @Test fun `measured link levels land in the band a person would expect`() {
        fun bandAt(link: Int): SignalBand {
            CloseRangeSignal.resetForTesting(); CloseRangeSignal.watch(priya)
            var at = 0L
            repeat(20) { CloseRangeSignal.onLinkRssi(priya, link, at); at += 250 }
            return CloseRangeSignal.reading(priya, at - 250)!!.band
        }
        assertEquals(SignalBand.VERY_CLOSE, bandAt(-57))   // together
        assertEquals(SignalBand.VERY_CLOSE, bandAt(-69))   // 1 m, back turned
        assertEquals(SignalBand.CLOSE, bandAt(-75))        // 2 m
        assertEquals(SignalBand.NEARBY, bandAt(-88))       // 4 to 8 m
    }

    // Walk 5: back turned at 1 m (stronger, closer), a few steps away, then facing at 2 m (weaker, further). The turn
    // mixed both spots and pointed almost backwards. Readings from before I walked must not count toward a turn.
    @Test fun `a turn never mixes readings from before I walked`() {
        CloseRangeSignal.watch(priya)
        var t = 0L
        fun sweep(from: Double, to: Double, ms: Long, dbm: Int) {
            val end = t + ms
            while (t < end) {
                val h = from + (to - from) * (ms - (end - t)) / ms
                CloseRangeSignal.onHeading(t, h); CloseRangeSignal.onAccel(t, 9.81)
                if (t % 250 == 0L) CloseRangeSignal.onLinkRssi(priya, dbm, t + 20)
                t += 50
            }
        }
        sweep(60.0, 240.0, 10_000, -63)          // half a turn at 1 m
        repeat(60) { CloseRangeSignal.onAccel(t, 9.81 + 3 * kotlin.math.sin(it * 0.8)); t += 25 }   // a few steps
        sweep(240.0, 420.0, 10_000, -73)         // the other half at 2 m
        assertNull(CloseRangeSignal.reading(priya, t)!!.directionDeg)
    }
}
