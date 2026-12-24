package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

class RadarPlacementTest {
    @Test fun `a friend outside GPS error sits by bearing relative to the phone`() {
        val (r, a) = radarPlacement(distanceM = 200.0, bearingDeg = 90.0, headingDeg = 30.0, closeSlot = null, closeSlots = 0)
        assertEquals(radarFraction(200.0), r, 1e-9)
        assertEquals(60.0, a, 1e-9)
    }

    @Test fun `friends inside GPS error share the inner ring and ignore the compass`() {
        val first = radarPlacement(5.0, bearingDeg = 200.0, headingDeg = 30.0, closeSlot = 0, closeSlots = 2)
        val second = radarPlacement(5.0, bearingDeg = 10.0, headingDeg = 120.0, closeSlot = 1, closeSlots = 2)
        assertEquals(MIN_FACE_FRACTION, first.first, 1e-9)
        assertEquals(0.0, first.second, 1e-9)
        assertEquals(180.0, second.second, 1e-9)
    }

    @Test fun `a close friend with a Bluetooth direction sits inside the inner ring, that way`() {
        val (r, a) = radarPlacement(5.0, bearingDeg = 200.0, headingDeg = 30.0, closeSlot = 0, closeSlots = 2, closeDirectionDeg = 100.0)
        org.junit.Assert.assertEquals(MIN_FACE_FRACTION, r, 1e-9)
        org.junit.Assert.assertEquals(70.0, a, 1e-9)
        org.junit.Assert.assertTrue(r < radarFraction(50.0))
    }

    @Test fun `a friend a metre away never covers my own dot`() {
        // My dot and its halo reach 18 dp out of 150; a face is 40 dp across, with its name under it.
        val (r, _) = radarPlacement(1.0, bearingDeg = 0.0, headingDeg = 0.0, closeSlot = null, closeSlots = 0)
        org.junit.Assert.assertTrue(r * 150 >= 18 + 20 + 16)
        org.junit.Assert.assertEquals(MIN_FACE_FRACTION, r, 1e-9)
        org.junit.Assert.assertTrue(MIN_FACE_FRACTION < radarFraction(50.0))
        // Further out nothing moves.
        org.junit.Assert.assertEquals(radarFraction(200.0), radarPlacement(200.0, 0.0, 0.0, null, 0).first, 1e-9)
    }
}
