package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuteCopyTest {
    @Test fun `the mute sheet names the friend and says what still comes`() {
        assertEquals("Mute Jo", MuteCopy.title("Jo"))
        assertEquals("Rings and calls for help still come through.", MuteCopy.NOTE)
    }

    @Test fun `the chat menu says Mute or Unmute`() {
        assertEquals("Mute", MuteCopy.menuLabel(muted = false))
        assertEquals("Unmute", MuteCopy.menuLabel(muted = true))
    }

    @Test fun `not muted has no line`() {
        assertNull(MuteCopy.line(null) { "22:00" })
    }

    @Test fun `muted always`() {
        assertEquals("Notifications are muted. Rings and calls for help still come.", MuteCopy.line(Long.MAX_VALUE) { "x" })
    }

    @Test fun `muted for a while names the end time`() {
        assertEquals("Muted until 22:00. Rings and calls for help still come.", MuteCopy.line(5L) { "22:00" })
    }

    @Test fun `the choices are 8 hours and until I turn it back on`() {
        assertEquals(listOf("For 8 hours", "Until I turn it back on"), MuteCopy.CHOICES.map { it.first })
        assertEquals(8 * 3_600_000L, MuteCopy.CHOICES[0].second)
        assertNull(MuteCopy.CHOICES[1].second)
    }
}
