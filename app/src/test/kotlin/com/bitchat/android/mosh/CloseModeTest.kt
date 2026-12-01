package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseModeTest {
    @Test fun `close GPS with a fresh fix turns it on`() {
        assertTrue(CloseMode().update(gpsClose = true, gpsStale = false, band = SignalBand.NONE, nowMs = 0))
    }

    @Test fun `an old GPS fix alone does not`() {
        assertFalse(CloseMode().update(gpsClose = true, gpsStale = true, band = SignalBand.NONE, nowMs = 0))
    }

    @Test fun `a strong Bluetooth signal turns it on without GPS`() {
        assertTrue(CloseMode().update(gpsClose = false, gpsStale = true, band = SignalBand.CLOSE, nowMs = 0))
        assertFalse(CloseMode().update(gpsClose = false, gpsStale = true, band = SignalBand.NEARBY, nowMs = 0))
    }

    @Test fun `a flash I asked for keeps it on`() {
        val m = CloseMode()
        m.update(true, false, SignalBand.NONE, 0)
        assertTrue(m.update(false, false, SignalBand.NEARBY, 60_000, flashOn = true))
    }

    @Test fun `it stays on for 20 s after the reason goes`() {
        val m = CloseMode()
        m.update(true, false, SignalBand.NONE, 0)
        assertTrue(m.update(false, false, SignalBand.NONE, 19_000))
        assertFalse(m.update(false, false, SignalBand.NONE, 20_001))
    }

    @Test fun `turning faster than 30 degrees a second is detected across north`() {
        assertTrue(turningFast(listOf(0L to 350.0, 500L to 10.0, 1000L to 40.0), nowMs = 1000))
        assertFalse(turningFast(listOf(0L to 350.0, 500L to 355.0, 1000L to 0.0), nowMs = 1000))
        assertFalse(turningFast(emptyList(), nowMs = 1000))
    }
}
