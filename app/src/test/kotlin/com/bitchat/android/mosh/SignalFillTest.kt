package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalFillTest {
    @Test fun `no signal is an empty circle`() {
        assertEquals(0.0, SignalFill.of(SignalBand.NONE, null), 0.0)
    }

    @Test fun `next to you fills it`() {
        assertEquals(1.0, SignalFill.of(SignalBand.VERY_CLOSE, -70.0), 0.0)
    }

    @Test fun `each band stays inside its own step, so circle and word never disagree`() {
        // A reading far below the band's edge (hysteresis keeps the band) still sits in the band's step.
        listOf(-120.0, -90.0, -80.0, -70.0, -40.0).forEach { dbm ->
            assertTrue(SignalFill.of(SignalBand.WEAK, dbm) in 0.08..0.25)
            assertTrue(SignalFill.of(SignalBand.NEARBY, dbm) in 0.25..0.5)
            assertTrue(SignalFill.of(SignalBand.CLOSE, dbm) in 0.5..0.8)
        }
    }

    @Test fun `stronger inside a band fills a little more`() {
        assertTrue(SignalFill.of(SignalBand.CLOSE, -70.0) > SignalFill.of(SignalBand.CLOSE, -79.0))
        assertTrue(SignalFill.of(SignalBand.NEARBY, -81.0) > SignalFill.of(SignalBand.NEARBY, -89.0))
    }

    @Test fun `the fill uses the same edges as the words`() {
        // Just under the Close edge fills almost to the top of Close; just above the Nearby edge, the bottom of Nearby.
        assertEquals(0.8, SignalFill.of(SignalBand.CLOSE, -77.0), 0.01)
        assertEquals(0.25, SignalFill.of(SignalBand.NEARBY, -97.0), 0.01)
    }
}
