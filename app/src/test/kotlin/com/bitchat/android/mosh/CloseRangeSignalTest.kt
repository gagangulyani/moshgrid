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

    @Test fun `a louder transmit level is not mistaken for getting closer`() {
        CloseRangeSignal.watch(priya)
        // Friend's phone at -15 dBm TX (power saver), then switches to +1 dBm (performance): +16 dB raw, same place.
        var end = feed(-86, -15, 0, n = 30)
        end = feed(-70, 1, end + 200, n = 30)
        val r = CloseRangeSignal.reading(priya, end)!!
        assertEquals(Trend.STEADY, r.trend)
        assertEquals(SignalBand.NEARBY, r.band)
    }

    @Test fun `stale reading becomes no signal`() {
        CloseRangeSignal.watch(priya)
        val end = feed(-55, null, 0)
        assertEquals(SignalBand.NONE, CloseRangeSignal.reading(priya, end + 6_001)!!.band)
    }

    @Test fun `samples since a time are fresh readings only`() {
        CloseRangeSignal.watch(priya)
        feed(-60, null, 0, n = 5)
        assertEquals(listOf(600L, 800L), CloseRangeSignal.samplesSince(priya, 500).map { it.atMs })
    }
}
