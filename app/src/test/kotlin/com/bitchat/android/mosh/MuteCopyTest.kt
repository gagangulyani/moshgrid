package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuteCopyTest {
    @Test fun `not muted has no line`() {
        assertNull(MuteCopy.line(null) { "22:00" })
    }

    @Test fun `muted always`() {
        assertEquals("Notifications are muted. Rings and alerts still come.", MuteCopy.line(Long.MAX_VALUE) { "x" })
    }

    @Test fun `muted for a while names the end time`() {
        assertEquals("Muted until 22:00. Rings and alerts still come.", MuteCopy.line(5L) { "22:00" })
    }

    @Test fun `the choices are 8 hours and always`() {
        assertEquals(listOf("For 8 hours", "Always"), MuteCopy.CHOICES.map { it.first })
        assertEquals(8 * 3_600_000L, MuteCopy.CHOICES[0].second)
        assertNull(MuteCopy.CHOICES[1].second)
    }
}
