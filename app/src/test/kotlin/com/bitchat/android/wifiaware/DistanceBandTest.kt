package com.bitchat.android.wifiaware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plan revision 6 B: Wi-Fi distance is shown as a band from the median of the last readings, never false precision. */
class DistanceBandTest {
    private fun s(m: Double, at: Long, sd: Double = 0.5) = RangeSample((m * 1000).toInt(), (sd * 1000).toInt(), at)

    @Test fun `bands by the median of the last five`() {
        val samples = listOf(s(3.1, 0), s(2.9, 500), s(14.0, 1000), s(3.3, 1500), s(3.0, 2000))
        assertEquals("about 2 to 5 m", DistanceBand.words(samples, nowMs = 2_100))
    }

    @Test fun `very close says within 2 m`() =
        assertEquals("within 2 m", DistanceBand.words(listOf(s(0.0, 0), s(0.8, 500), s(1.2, 1000)), nowMs = 1_200))

    @Test fun `far says more than 20 m`() =
        assertEquals("more than 20 m", DistanceBand.words(listOf(s(26.0, 0), s(31.0, 500), s(24.0, 1000)), nowMs = 1_200))

    @Test fun `old readings show nothing`() = assertNull(DistanceBand.words(listOf(s(3.0, 0), s(3.0, 500)), nowMs = 4_000))

    @Test fun `no readings show nothing`() = assertNull(DistanceBand.words(emptyList(), nowMs = 0))

    @Test fun `a reading the radio itself is unsure of is not shown`() =
        assertNull(DistanceBand.words(listOf(s(4.0, 0, sd = 6.0), s(4.2, 500, sd = 7.0), s(3.8, 1000, sd = 6.5)), nowMs = 1_200))
}
