package com.bitchat.android.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerProfileResolverTest {

    @Test
    fun `background normal without peers scans one second per minute`() {
        val profile = resolve(battery = 80, background = true, peers = false)

        assertEquals(PowerManager.BatteryBand.NORMAL, profile.batteryBand)
        assertEquals(1_000L, profile.ble.scanOnMs)
        assertEquals(59_000L, profile.ble.scanOffMs)
        assertFalse(profile.ble.continuousScan)
        assertEquals(8, profile.ble.maxConnections)
        assertEquals(60_000L, profile.meshAnnouncementIntervalMs)
    }

    @Test
    fun `any direct transport peer accelerates background BLE discovery to thirty seconds`() {
        val profile = resolve(battery = 80, background = true, peers = true)

        assertEquals(1_000L, profile.ble.scanOnMs)
        assertEquals(29_000L, profile.ble.scanOffMs)
    }

    @Test
    fun `background low profile uses selected wifi and nostr cadence`() {
        val profile = resolve(battery = 20, background = true)

        assertEquals(PowerManager.BatteryBand.LOW, profile.batteryBand)
        assertEquals(20_000L, profile.wifiAware.tcpKeepAliveMs)
        assertEquals(120_000L, profile.wifiAware.discoveryKeepAliveMs)
        assertEquals(120_000L, profile.wifiAware.connectionMaintenanceMs)
        assertEquals(600_000L, profile.wifiAware.discoveryIdleRefreshMs)
        assertEquals(900_000L, profile.wifiAware.discoveryStaleMs)
        assertEquals(600_000L, profile.nostr.presenceHeartbeatMinMs)
        assertEquals(600_000L, profile.nostr.subscriptionValidationMs)
        assertEquals(120_000L, profile.meshAnnouncementIntervalMs)
    }

    @Test
    fun `background critical profile uses slowest wifi and nostr cadence without reducing connections`() {
        val profile = resolve(battery = 10, background = true, peers = true)

        assertEquals(PowerManager.BatteryBand.CRITICAL, profile.batteryBand)
        assertEquals(30_000L, profile.wifiAware.tcpKeepAliveMs)
        assertEquals(180_000L, profile.wifiAware.discoveryKeepAliveMs)
        assertEquals(180_000L, profile.wifiAware.connectionMaintenanceMs)
        assertEquals(900_000L, profile.wifiAware.discoveryIdleRefreshMs)
        assertEquals(1_200_000L, profile.wifiAware.discoveryStaleMs)
        assertEquals(900_000L, profile.nostr.presenceHeartbeatMinMs)
        assertEquals(900_000L, profile.nostr.subscriptionValidationMs)
        assertEquals(300_000L, profile.meshAnnouncementIntervalMs)
        assertEquals(8, profile.ble.maxConnections)
    }

    @Test
    fun `foreground normal preserves balanced BLE cadence`() {
        val profile = resolve(battery = 80, background = false)

        assertEquals(PowerManager.PowerMode.BALANCED, profile.mode)
        assertEquals(8_000L, profile.ble.scanOnMs)
        assertEquals(2_000L, profile.ble.scanOffMs)
        assertEquals(5_000L, profile.wifiAware.tcpKeepAliveMs)
        assertEquals(30_000L, profile.meshAnnouncementIntervalMs)
    }

    @Test
    fun `foreground charging is performance but background charging stays power limited`() {
        val foreground = PowerProfileResolver.resolve(80, true, false, false)
        val background = PowerProfileResolver.resolve(80, true, true, false)

        assertEquals(PowerManager.PowerMode.PERFORMANCE, foreground.mode)
        assertTrue(foreground.ble.continuousScan)
        assertEquals(PowerManager.PowerMode.POWER_SAVER, background.mode)
        assertFalse(background.ble.continuousScan)
        assertEquals(59_000L, background.ble.scanOffMs)
    }

    @Test
    fun `battery thresholds are inclusive`() {
        assertEquals(PowerManager.BatteryBand.NORMAL, resolve(21, true).batteryBand)
        assertEquals(PowerManager.BatteryBand.LOW, resolve(20, true).batteryBand)
        assertEquals(PowerManager.BatteryBand.LOW, resolve(11, true).batteryBand)
        assertEquals(PowerManager.BatteryBand.CRITICAL, resolve(10, true).batteryBand)
    }

    @Test
    fun `close-range boost in the foreground scans continuously`() {
        val profile = resolve(battery = 60, background = false, boost = true)
        assertEquals(PowerManager.PowerMode.PERFORMANCE, profile.mode)
        assertTrue(profile.ble.continuousScan)
    }

    @Test
    fun `close-range boost is ignored in the background`() {
        assertEquals(PowerManager.PowerMode.POWER_SAVER, resolve(battery = 60, background = true, boost = true).mode)
    }

    @Test
    fun `close-range boost is ignored on critical battery`() {
        assertEquals(PowerManager.PowerMode.ULTRA_LOW_POWER, resolve(battery = 3, background = false, boost = true).mode)
    }

    @Test
    fun `boost stays on for the hold time after the last release`() {
        val pending = mutableListOf<Pair<Long, () -> Unit>>()
        var changes = 0
        val boost = CloseRangeBoost(holdMs = 15_000L, schedule = { ms, run -> pending += ms to run }) { changes++ }
        val release = boost.acquire()
        release()
        assertTrue(boost.active)
        assertEquals(15_000L, pending.single().first)
        pending.single().second()
        assertFalse(boost.active)
        assertEquals(2, changes)
    }

    @Test
    fun `acquiring again during the hold keeps the boost without a restart`() {
        val pending = mutableListOf<() -> Unit>()
        var changes = 0
        val boost = CloseRangeBoost(holdMs = 15_000L, schedule = { _, run -> pending += run }) { changes++ }
        boost.acquire()()
        val again = boost.acquire()
        pending.forEach { it() }
        assertTrue(boost.active)
        assertEquals(1, changes)
        again()
    }

    @Test
    fun `boost counter stays on until every holder releases, and a release twice counts once`() {
        val boost = CloseRangeBoost(holdMs = 0L, schedule = { _, run -> run() })
        val a = boost.acquire(); val b = boost.acquire()
        a(); a()
        assertTrue(boost.active)
        b()
        assertFalse(boost.active)
    }

    @Test
    fun `at a gig the background scans continuously and announces every 20 s`() {
        val profile = resolve(battery = 60, background = true, gig = true)
        assertTrue(profile.ble.continuousScan)
        assertEquals(20_000L, profile.meshAnnouncementIntervalMs)
        // Same scan mode as without the gig (screen-off clients get the low-power window anyway).
        assertEquals(PowerManager.PowerMode.POWER_SAVER, profile.mode)
    }

    @Test
    fun `at a gig the foreground scans continuously and announces every 20 s`() {
        val profile = resolve(battery = 60, background = false, gig = true)
        assertTrue(profile.ble.continuousScan)
        assertEquals(20_000L, profile.meshAnnouncementIntervalMs)
        assertEquals(PowerManager.PowerMode.BALANCED, profile.mode)
    }

    @Test
    fun `a gig changes nothing else`() {
        val gig = resolve(battery = 60, background = true, gig = true)
        val plain = resolve(battery = 60, background = true)
        assertEquals(plain.wifiAware, gig.wifiAware)
        assertEquals(plain.nostr, gig.nostr)
        assertEquals(plain.ble.maxConnections, gig.ble.maxConnections)
        assertFalse(plain.ble.continuousScan)
    }

    @Test
    fun `wake boost scans without pauses in the background and changes nothing else`() {
        val wake = resolve(battery = 60, background = true, wake = true)
        val plain = resolve(battery = 60, background = true)
        assertTrue(wake.ble.continuousScan)
        assertTrue(wake.wakeBoost)
        assertFalse(plain.wakeBoost)
        assertEquals(plain.mode, wake.mode)
        assertEquals(plain.meshAnnouncementIntervalMs, wake.meshAnnouncementIntervalMs)
        assertEquals(plain.wifiAware, wake.wifiAware)
        assertEquals(plain.nostr, wake.nostr)
    }

    @Test
    fun `wake boost in the foreground drops the 8 s on 2 s off cycle`() {
        val wake = resolve(battery = 60, background = false, wake = true)
        assertTrue(wake.ble.continuousScan)
        assertEquals(PowerManager.PowerMode.BALANCED, wake.mode)
    }

    private fun resolve(
        battery: Int,
        background: Boolean,
        peers: Boolean = false,
        boost: Boolean = false,
        gig: Boolean = false,
        wake: Boolean = false
    ) = PowerProfileResolver.resolve(
        batteryLevel = battery,
        isCharging = false,
        isBackground = background,
        hasDirectPeers = peers,
        closeRangeBoost = boost,
        atAGig = gig,
        wakeBoost = wake
    )
}
