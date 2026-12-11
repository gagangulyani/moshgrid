package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendBatteryTest {
    @Test fun `a readable level is shown`() {
        assertEquals("battery 64%", FriendBattery.label(64))
        assertEquals("battery 100%", FriendBattery.label(100))
    }

    @Test fun `zero means their phone could not read it, so nothing is shown`() {
        // LocationSharer sends 0 when Android gives no battery level.
        assertNull(FriendBattery.label(0))
        assertFalse(FriendBattery.isLow(0))
    }

    @Test fun `out of range is never shown`() {
        assertNull(FriendBattery.label(-3))
        assertNull(FriendBattery.label(101))
    }

    @Test fun `15 percent and under reads as low`() {
        assertEquals("battery low, 15%", FriendBattery.label(15))
        assertEquals("battery low, 4%", FriendBattery.label(4))
        assertTrue(FriendBattery.isLow(15))
        assertFalse(FriendBattery.isLow(16))
        assertEquals("battery 16%", FriendBattery.label(16))
    }

    @Test fun `appended to a line with a dot, or nothing`() {
        assertEquals("120 m · 2 min ago · battery 64%", "120 m · 2 min ago" + FriendBattery.suffix(64))
        assertEquals("", FriendBattery.suffix(0))
    }

    @Test fun `own line starts with a capital`() {
        assertEquals("Battery low, 9%", FriendBattery.line(9))
        assertNull(FriendBattery.line(0))
    }
}
