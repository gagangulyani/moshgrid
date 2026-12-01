package com.bitchat.android.wifiaware

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Battery: Wi-Fi Aware discovery is costly, so it pauses while Bluetooth is on and has seen no
 * MoshGrid phone for a while. With Bluetooth off it never pauses: Wi-Fi Aware is then the only
 * nearby radio.
 */
@RunWith(RobolectricTestRunner::class)
class WifiAwareIdlePauseTest {
    private val now = 10_000_000L
    private fun run(bluetoothOn: Boolean = true, bleNearby: Int = 0, awareLinks: Int = 0, lastSeenMs: Long? = null) =
        WifiAwareIdlePolicy.shouldRun(bluetoothOn, bleNearby, awareLinks, lastSeenMs, now)

    @Test fun `runs while Bluetooth sees a MoshGrid phone`() = assertTrue(run(bleNearby = 1, lastSeenMs = now))

    @Test fun `keeps running for two minutes after the last one`() {
        assertTrue(run(lastSeenMs = now - WifiAwareIdlePolicy.GRACE_MS + 1))
        assertFalse(run(lastSeenMs = now - WifiAwareIdlePolicy.GRACE_MS))
    }

    @Test fun `pauses when Bluetooth has never seen anyone`() = assertFalse(run(lastSeenMs = null))

    @Test fun `never pauses with Bluetooth off`() = assertTrue(run(bluetoothOn = false, lastSeenMs = null))

    @Test fun `never drops a live Wi-Fi Aware link`() = assertTrue(run(awareLinks = 1, lastSeenMs = null))

    @After fun clear() { WifiAwareController.setIdlePaused(false); WifiAwareController.resetHotspotLeasesForTest() }

    @Test fun `the pause is separate from the hotspot hold`() {
        WifiAwareController.setIdlePaused(true)
        assertTrue(WifiAwareController.isIdlePaused())
        val lease = WifiAwareController.acquireHotspotLease()
        lease.close()
        assertTrue("a hotspot ending must not undo the battery pause", WifiAwareController.isIdlePaused())
        WifiAwareController.setIdlePaused(false)
        assertFalse(WifiAwareController.isIdlePaused())
    }
}
