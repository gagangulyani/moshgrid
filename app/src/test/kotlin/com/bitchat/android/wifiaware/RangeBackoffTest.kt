package com.bitchat.android.wifiaware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The per-friend Wi-Fi RTT retry schedule (research 2026-12-03 §5 item 4). */
class RangeBackoffTest {
    @Test fun `the first three failures keep the normal pace`() {
        for (failures in 0 until RangeBackoff.FREE_FAILURES) {
            assertEquals(RangeBackoff.INTERVAL_MS, RangeBackoff.gapMs(failures))
        }
    }

    @Test fun `from the third failure in a row the gaps grow`() {
        val gaps = (RangeBackoff.FREE_FAILURES until RangeBackoff.GIVE_UP_FAILURES).map { RangeBackoff.gapMs(it)!! }
        assertTrue("first backed-off gap is longer than the normal pace", gaps.first() > RangeBackoff.INTERVAL_MS)
        gaps.zipWithNext().forEach { (a, b) -> assertTrue("gaps never shrink: $gaps", b >= a) }
    }

    @Test fun `no gap is longer than 15 seconds`() {
        for (failures in 0 until RangeBackoff.GIVE_UP_FAILURES) {
            assertTrue(RangeBackoff.gapMs(failures)!! <= 15_000L)
        }
        assertEquals(15_000L, RangeBackoff.gapMs(RangeBackoff.GIVE_UP_FAILURES - 1))
    }

    @Test fun `after eight failures in a row it gives up`() {
        assertEquals(8, RangeBackoff.GIVE_UP_FAILURES)
        assertNull(RangeBackoff.gapMs(8))
        assertNull(RangeBackoff.gapMs(50))
    }
}
