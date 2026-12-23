package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchdogTest {
    @Test fun `tries to start a stopped service once set up and on`() =
        assertTrue(Watchdog.shouldStart(setUp = true, turnedOff = false, running = false))

    @Test fun `never starts it after the person turned MoshGrid off, before set-up, or while it runs`() {
        assertFalse(Watchdog.shouldStart(setUp = true, turnedOff = true, running = false))
        assertFalse(Watchdog.shouldStart(setUp = false, turnedOff = false, running = false))
        assertFalse(Watchdog.shouldStart(setUp = true, turnedOff = false, running = true))
    }

    @Test fun `keeps checking while it can restart, or until the stop is long enough to tell`() {
        assertTrue("restarted", Watchdog.keepChecking(started = true, stopMinutes = 120))
        assertTrue("no stop saved yet", Watchdog.keepChecking(started = false, stopMinutes = null))
        assertTrue("too short to tell yet", Watchdog.keepChecking(started = false, stopMinutes = 5))
    }

    @Test fun `stops waking the phone once Android refused and the stop was told`() =
        assertFalse(Watchdog.keepChecking(started = false, stopMinutes = 15))
}
