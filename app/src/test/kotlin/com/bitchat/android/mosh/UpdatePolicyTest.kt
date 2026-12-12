package com.bitchat.android.mosh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private val now = 10_000_000_000L
    private val hour = UpdatePolicy.IDLE_MS

    // 1.8.1: it used to install on Wi-Fi with the app on screen, which closed it in front of people.
    @Test fun `never installs by itself while the app is open`() =
        assertFalse(UpdatePolicy.autoInstall(needed = false, inUse = true, lastUsedMs = now - 5 * hour, nowMs = now))

    @Test fun `installs after an hour without use`() {
        assertFalse(UpdatePolicy.autoInstall(needed = false, inUse = false, lastUsedMs = now - hour + 1, nowMs = now))
        assertTrue(UpdatePolicy.autoInstall(needed = false, inUse = false, lastUsedMs = now - hour, nowMs = now))
    }

    @Test fun `never while an alert, search, ring or gig needs the app`() =
        assertFalse(UpdatePolicy.autoInstall(needed = true, inUse = false, lastUsedMs = 0, nowMs = now))

    @Test fun `wifi downloads straight away, mobile data waits for an hour without use`() {
        assertTrue(UpdatePolicy.autoDownload(onWifi = true, inUse = true, lastUsedMs = now, nowMs = now))
        assertFalse(UpdatePolicy.autoDownload(onWifi = false, inUse = true, lastUsedMs = 0, nowMs = now))
        assertFalse(UpdatePolicy.autoDownload(onWifi = false, inUse = false, lastUsedMs = now - hour + 1, nowMs = now))
        assertTrue(UpdatePolicy.autoDownload(onWifi = false, inUse = false, lastUsedMs = now - hour, nowMs = now))
    }
}
