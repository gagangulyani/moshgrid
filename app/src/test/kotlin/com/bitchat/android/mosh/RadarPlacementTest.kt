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
        assertEquals(radarFraction(0.0), first.first, 1e-9)
        assertEquals(0.0, first.second, 1e-9)
        assertEquals(180.0, second.second, 1e-9)
    }

    @Test fun `a close friend with a Bluetooth direction sits inside the inner ring, that way`() {
        val (r, a) = radarPlacement(5.0, bearingDeg = 200.0, headingDeg = 30.0, closeSlot = 0, closeSlots = 2, closeDirectionDeg = 100.0)
        org.junit.Assert.assertEquals(CLOSE_WITH_DIRECTION_FRACTION, r, 1e-9)
        org.junit.Assert.assertEquals(70.0, a, 1e-9)
        org.junit.Assert.assertTrue(r < radarFraction(50.0))
    }
}
