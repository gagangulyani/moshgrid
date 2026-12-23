package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchdogTest {
    @Test fun `starts a stopped service once set up, on, and allowed to run in the background`() =
        assertTrue(Watchdog.shouldStart(setUp = true, turnedOff = false, unrestricted = true, running = false))

    @Test fun `never starts it after the person turned MoshGrid off or before set-up`() {
        assertFalse(Watchdog.shouldStart(setUp = true, turnedOff = true, unrestricted = true, running = false))
        assertFalse(Watchdog.shouldStart(setUp = false, turnedOff = false, unrestricted = true, running = false))
    }

    @Test fun `leaves it alone when running, or when Android would refuse the start`() {
        assertFalse(Watchdog.shouldStart(setUp = true, turnedOff = false, unrestricted = true, running = true))
        assertFalse(Watchdog.shouldStart(setUp = true, turnedOff = false, unrestricted = false, running = false))
    }
}
