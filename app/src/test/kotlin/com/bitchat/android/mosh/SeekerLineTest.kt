package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The card on the lit-up screen: where the friend finding me is (synthetic coordinates only). */
class SeekerLineTest {
    private val now = 1_700_000_000_000L
    private fun at(lat: Double, lon: Double, acc: Float = 3f, age: Long = 0) = LocationUpdate(lat, lon, acc, now - age, 50)
    private val me = at(0.0, 0.0)

    @Test fun `with a compass it gives distance, direction and an arrow`() {
        val l = SeekerLine.of("Priya", me, at(0.0, -0.000315), headingDeg = 0.0, band = SignalBand.NONE, nowMs = now)
        assertEquals("Priya · 35 m", l.main)
        assertEquals("to your left", l.sub)
        assertEquals(270.0, l.arrowDeg!!, 1.0)
    }

    @Test fun `without a compass words only, no arrow that could point wrong`() {
        val l = SeekerLine.of("Priya", me, at(0.0009, 0.0), headingDeg = null, band = SignalBand.NONE, nowMs = now)
        assertEquals("Priya · 100 m", l.main)
        assertEquals("to the north", l.sub)
        assertNull(l.arrowDeg)
    }

    @Test fun `rough GPS says about`() {
        val l = SeekerLine.of("Priya", at(0.0, 0.0, 30f), at(0.00045, 0.0, 30f), 0.0, SignalBand.NONE, now)
        assertEquals("Priya · about 50 m", l.main)
    }

    @Test fun `Bluetooth close beats GPS`() {
        assertEquals("Priya is close", SeekerLine.of("Priya", me, at(0.0009, 0.0), 0.0, SignalBand.CLOSE, now).main)
        assertEquals("Priya is next to you", SeekerLine.of("Priya", null, null, null, SignalBand.VERY_CLOSE, now).main)
    }

    @Test fun `within 20 m inside GPS error`() {
        val l = SeekerLine.of("Priya", at(0.0, 0.0, 15f), at(0.000135, 0.0, 10f), 0.0, SignalBand.NONE, now)
        assertEquals("Priya is within 20 m", l.main); assertNull(l.arrowDeg)
    }

    @Test fun `no fresh location yet`() {
        assertEquals("Priya is on the way", SeekerLine.of("Priya", me, null, 0.0, SignalBand.NONE, now).main)
        assertEquals("Priya is on the way", SeekerLine.of("Priya", me, at(0.0009, 0.0, age = 11 * 60_000), 0.0, SignalBand.NONE, now).main)
        assertEquals("Priya is on the way", SeekerLine.of("Priya", null, at(0.0009, 0.0), 0.0, SignalBand.NONE, now).main)
    }

    @Test fun `same place and within 20 m never get a jumpy arrow`() {
        assertEquals("Priya is right here", SeekerLine.of("Priya", me, at(0.0, 0.0), 0.0, SignalBand.NONE, now).main)
        val near = SeekerLine.of("Priya", me, at(0.00012, 0.0), 0.0, SignalBand.NONE, now)   // about 13 m, sharp fixes
        assertEquals("Priya is within 20 m", near.main); assertNull(near.arrowDeg)
    }
}
