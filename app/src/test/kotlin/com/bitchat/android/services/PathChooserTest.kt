package com.bitchat.android.services

import com.bitchat.android.services.RoutePath.BLUETOOTH
import com.bitchat.android.services.RoutePath.INTERNET
import com.bitchat.android.services.RoutePath.WIFI_AWARE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PathChooserTest {

    private fun snap(
        wifiReady: Boolean = false,
        wifiSeenAgoMs: Long? = null,
        bleReady: Boolean = false,
        bleSeenAgoMs: Long? = null,
        internetAllowed: Boolean = true,
        internetUp: Boolean = true,
        nostrReachable: Boolean = true
    ) = LinkSnapshot(
        wifiReady, wifiSeenAgoMs, bleReady, bleSeenAgoMs,
        internetAllowed, internetUp, nostrReachable
    )

    private val bothFresh = snap(
        wifiReady = true, wifiSeenAgoMs = 1_000,
        bleReady = true, bleSeenAgoMs = 1_000
    )

    @Test
    fun `both nearby fresh - wifi then bluetooth then internet`() {
        assertEquals(listOf(WIFI_AWARE, BLUETOOTH, INTERNET), PathChooser.order(bothFresh))
    }

    @Test
    fun `bluetooth only fresh`() {
        val s = snap(bleReady = true, bleSeenAgoMs = 1_000)
        assertEquals(listOf(BLUETOOTH, INTERNET), PathChooser.order(s))
    }

    @Test
    fun `stale wifi goes after internet`() {
        val s = snap(wifiReady = true, wifiSeenAgoMs = 75_001)
        assertEquals(listOf(INTERNET, WIFI_AWARE), PathChooser.order(s))
    }

    @Test
    fun `exactly FRESH_MS is fresh`() {
        val s = snap(wifiReady = true, wifiSeenAgoMs = 75_000)
        assertEquals(listOf(WIFI_AWARE, INTERNET), PathChooser.order(s))
    }

    @Test
    fun `negative seen-ago from clock skew counts as fresh`() {
        val s = snap(wifiReady = true, wifiSeenAgoMs = -5_000)
        assertEquals(listOf(WIFI_AWARE, INTERNET), PathChooser.order(s))
    }

    @Test
    fun `stale wifi and stale bluetooth keep wifi before bluetooth after internet`() {
        val s = snap(
            wifiReady = true, wifiSeenAgoMs = 90_000,
            bleReady = true, bleSeenAgoMs = 90_000
        )
        assertEquals(listOf(INTERNET, WIFI_AWARE, BLUETOOTH), PathChooser.order(s))
    }

    @Test
    fun `internet off by user is never listed`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(internetAllowed = false)))
    }

    @Test
    fun `not a mutual favourite - no internet`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(nostrReachable = false)))
    }

    @Test
    fun `relay down - no internet`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(internetUp = false)))
    }

    @Test
    fun `nothing usable`() {
        val s = snap(internetAllowed = false)
        assertEquals(emptyList<RoutePath>(), PathChooser.order(s))
        assertNull(PathChooser.next(s, emptySet()))
    }

    @Test
    fun `next skips tried`() {
        assertEquals(WIFI_AWARE, PathChooser.next(bothFresh, emptySet()))
        assertEquals(BLUETOOTH, PathChooser.next(bothFresh, setOf(WIFI_AWARE)))
        assertEquals(INTERNET, PathChooser.next(bothFresh, setOf(WIFI_AWARE, BLUETOOTH)))
        assertNull(PathChooser.next(bothFresh, setOf(WIFI_AWARE, BLUETOOTH, INTERNET)))
    }

    @Test
    fun `friend walked closer after an internet send`() {
        val s = snap(bleReady = true, bleSeenAgoMs = 500)
        assertEquals(BLUETOOTH, PathChooser.next(s, setOf(INTERNET)))
    }

    @Test
    fun `ready without seen time counts as stale`() {
        val s = snap(bleReady = true, bleSeenAgoMs = null)
        assertEquals(listOf(INTERNET, BLUETOOTH), PathChooser.order(s))
    }
}
