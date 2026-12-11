package com.bitchat.android.services

import com.bitchat.android.services.RoutePath.BLUETOOTH
import com.bitchat.android.services.RoutePath.INTERNET
import com.bitchat.android.services.RoutePath.WIFI_AWARE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PathChooserTest {

    private fun snap(
        wifiReady: Boolean = false,
        wifiSeenAgoMs: Long? = null,
        wifiDirect: Boolean = true,
        bleReady: Boolean = false,
        bleSeenAgoMs: Long? = null,
        bleDirect: Boolean = true,
        internetAllowed: Boolean = true,
        internetUp: Boolean = true,
        nostrReachable: Boolean = true,
        internetAnswering: Boolean = true
    ) = LinkSnapshot(
        wifiReady, wifiSeenAgoMs, bleReady, bleSeenAgoMs,
        internetAllowed, internetUp, nostrReachable,
        wifiDirect = wifiDirect, bleDirect = bleDirect, internetAnswering = internetAnswering
    )

    private val bothFresh = snap(
        wifiReady = true, wifiSeenAgoMs = 1_000,
        bleReady = true, bleSeenAgoMs = 1_000
    )

    // --- Direct and fresh: nearby first, internet only as the later fallback ---

    @Test
    fun `both nearby direct and fresh - wifi then bluetooth then internet, one at a time`() {
        val p = PathChooser.plan(bothFresh)
        assertEquals(listOf(WIFI_AWARE, BLUETOOTH, INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `direct fresh bluetooth goes first, internet later`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 1_000))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `exactly FRESH_MS is fresh`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 75_000))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `direct fresh bluetooth with internet not answering still goes first, internet last`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 1_000, internetAnswering = false))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertFalse(p.together)
    }

    // --- Not direct, or not fresh: mesh and internet at once ---

    @Test
    fun `bluetooth through other phones - mesh and internet together`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 1_000, bleDirect = false))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertTrue(p.together)
    }

    @Test
    fun `direct but quiet past FRESH_MS (pocketed friend) - mesh and internet together`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 75_001))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertTrue(p.together)
    }

    @Test
    fun `negative seen-ago from clock skew is not fresh`() {
        val p = PathChooser.plan(snap(wifiReady = true, wifiSeenAgoMs = -5_000))
        assertEquals(listOf(WIFI_AWARE, INTERNET), p.order)
        assertTrue(p.together)
    }

    @Test
    fun `ready without seen time is not fresh`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = null))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertTrue(p.together)
    }

    @Test
    fun `stale wifi and stale bluetooth - wifi before bluetooth, both before internet, together`() {
        val p = PathChooser.plan(snap(wifiReady = true, wifiSeenAgoMs = 90_000, bleReady = true, bleSeenAgoMs = 90_000))
        assertEquals(listOf(WIFI_AWARE, BLUETOOTH, INTERNET), p.order)
        assertTrue(p.together)
    }

    @Test
    fun `direct fresh bluetooth with stale wifi - bluetooth first, internet, then wifi`() {
        val p = PathChooser.plan(snap(wifiReady = true, wifiSeenAgoMs = 90_000, bleReady = true, bleSeenAgoMs = 1_000))
        assertEquals(listOf(BLUETOOTH, INTERNET, WIFI_AWARE), p.order)
        assertFalse(p.together)
    }

    // --- Internet not answering: tried last, never dropped ---

    @Test
    fun `not answering and only a relayed mesh route - mesh first, internet last, not together`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 1_000, bleDirect = false, internetAnswering = false))
        assertEquals(listOf(BLUETOOTH, INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `not answering and no mesh route - the internet still gets a try`() {
        val p = PathChooser.plan(snap(internetAnswering = false))
        assertEquals(listOf(INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `internet only - one path, nothing to pair`() {
        val p = PathChooser.plan(snap())
        assertEquals(listOf(INTERNET), p.order)
        assertFalse(p.together)
    }

    @Test
    fun `relayed mesh with no internet - mesh alone`() {
        val p = PathChooser.plan(snap(bleReady = true, bleSeenAgoMs = 1_000, bleDirect = false, internetUp = false))
        assertEquals(listOf(BLUETOOTH), p.order)
        assertFalse(p.together)
    }

    // --- Internet never listed ---

    @Test
    fun `internet off by user is never listed`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(internetAllowed = false)))
    }

    @Test
    fun `not a mutual favourite - no internet`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(nostrReachable = false)))
    }

    @Test
    fun `relay socket down or network not validated - no internet`() {
        assertFalse(INTERNET in PathChooser.order(bothFresh.copy(internetUp = false)))
    }

    @Test
    fun `nothing usable`() {
        val s = snap(internetAllowed = false)
        assertEquals(emptyList<RoutePath>(), PathChooser.order(s))
        assertFalse(PathChooser.plan(s).together)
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
}
