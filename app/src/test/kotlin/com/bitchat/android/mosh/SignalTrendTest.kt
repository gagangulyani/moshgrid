package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignalTrendTest {
    private fun feed(t: SignalTrend, values: List<Int>, startMs: Long = 0, stepMs: Long = 200): Long {
        var at = startMs
        values.forEach { t.add(it, at); at += stepMs }
        return at - stepMs
    }

    @Test fun `steady strong signal is very close`() {
        val t = SignalTrend()
        val end = feed(t, List(10) { -55 })
        assertEquals(SignalBand.VERY_CLOSE, t.band(end))
    }

    @Test fun `one spike does not change the band`() {
        val t = SignalTrend()
        val end = feed(t, List(10) { -92 } + listOf(-45) + List(2) { -92 })
        assertEquals(SignalBand.NEARBY, t.band(end))
    }

    @Test fun `band does not flicker at the edge`() {
        val t = SignalTrend()
        var end = feed(t, List(15) { -75 })
        assertEquals(SignalBand.VERY_CLOSE, t.band(end))
        end = feed(t, List(30) { i -> if (i % 2 == 0) -78 else -79 }, startMs = end + 200)
        assertEquals(SignalBand.VERY_CLOSE, t.band(end))
    }

    // Physics (plan revision 4): -7 dBm transmitter, ~40 dB free-space loss at 1 m, 5-10 dB antenna/hand loss each
    // end: about -57 to -67 dBm at 1 m. A phone pair at the weak end, 30-50 cm apart, reads about -64 to -66.
    @Test fun `right next to a weak phone pair is next to you`() {
        val t = SignalTrend()
        assertEquals(SignalBand.VERY_CLOSE, t.band(feed(t, List(15) { -66 })))
    }

    @Test fun `bands follow distance`() {
        mapOf(-82 to SignalBand.CLOSE, -92 to SignalBand.NEARBY, -100 to SignalBand.WEAK).forEach { (dbm, band) ->
            val t = SignalTrend()
            assertEquals("$dbm", band, t.band(feed(t, List(15) { dbm })))
        }
    }

    @Test fun `walking towards is warmer`() {
        val t = SignalTrend()
        val end = feed(t, (0 until 40).map { -85 + it / 2 })
        assertEquals(Trend.WARMER, t.trend(end))
    }

    @Test fun `walking away is colder`() {
        val t = SignalTrend()
        val end = feed(t, (0 until 40).map { -60 - it / 2 })
        assertEquals(Trend.COLDER, t.trend(end))
    }

    @Test fun `standing still is steady`() {
        val t = SignalTrend()
        val end = feed(t, List(40) { i -> -70 + (i % 3) - 1 })
        assertEquals(Trend.STEADY, t.trend(end))
    }

    @Test fun `out of range values are ignored`() {
        val t = SignalTrend()
        t.add(127, 0); t.add(-5, 100); t.add(-120, 200)
        assertNull(t.smoothed(200))
        assertEquals(SignalBand.NONE, t.band(200))
    }

    @Test fun `silence for 6 s is no signal`() {
        val t = SignalTrend()
        val end = feed(t, List(10) { -60 })
        assertEquals(SignalBand.NONE, t.band(end + 6_001))
        assertEquals(Trend.STEADY, t.trend(end + 6_001))
    }

    @Test fun `the strongest band says the friend is next to you`() {
        org.junit.Assert.assertEquals("Next to you", SignalBand.VERY_CLOSE.words)
    }

    @Test fun `next to you only for the strongest band`() {
        org.junit.Assert.assertTrue(NextToYou.from(SignalBand.VERY_CLOSE))
        listOf(SignalBand.CLOSE, SignalBand.NEARBY, SignalBand.WEAK, SignalBand.NONE).forEach {
            org.junit.Assert.assertFalse(it.name, NextToYou.from(it))
        }
    }

    // Research 2026-12-02: RSSI noise is 6-10 dB, and in crowds readings fall to about 1 a second.
    @Test fun `a 4 dB change is noise, not warmer`() {
        val t = SignalTrend()
        var end = feed(t, List(20) { -80 })
        end = feed(t, List(8) { -76 }, startMs = end + 200)
        assertEquals(Trend.STEADY, t.trend(end))
    }

    @Test fun `with too few readings there is no trend`() {
        val t = SignalTrend()
        val end = feed(t, listOf(-90, -84, -78, -72, -66), stepMs = 1_000)
        assertEquals(Trend.STEADY, t.trend(end))
    }

    @Test fun `smoothing goes by time, so sparse crowd readings still move it`() {
        val t = SignalTrend()
        var end = feed(t, List(6) { -80 }, stepMs = 1_000)
        end = feed(t, List(2) { -60 }, startMs = end + 1_000, stepMs = 1_000)
        org.junit.Assert.assertTrue("smoothed ${t.smoothed(end)}", t.smoothed(end)!! > -78.0)
    }

    // Emulator test 2026-12-03: a friend Close by Bluetooth (within ~6 m, inside GPS error) with an old GPS fix got
    // no direction wedge on the Find compass, which only counted Next to you. Same rule as the Finding page now.
    @Test fun `close by bluetooth means close or next to you`() {
        org.junit.Assert.assertTrue(CloseByBluetooth.from(SignalBand.VERY_CLOSE))
        org.junit.Assert.assertTrue(CloseByBluetooth.from(SignalBand.CLOSE))
        listOf(SignalBand.NEARBY, SignalBand.WEAK, SignalBand.NONE).forEach {
            org.junit.Assert.assertFalse(it.name, CloseByBluetooth.from(it))
        }
    }
}
