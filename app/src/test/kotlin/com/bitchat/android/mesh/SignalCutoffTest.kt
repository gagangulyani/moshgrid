package com.bitchat.android.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SignalCutoffTest {

    @Test
    fun `a stranger at or above the cutoff is connected`() {
        assertEquals(SignalCutoff.Verdict.CONNECT, SignalCutoff.judge(rssi = -75, cutoff = -75) { false })
        assertEquals(SignalCutoff.Verdict.CONNECT, SignalCutoff.judge(rssi = -60, cutoff = -75) { false })
    }

    @Test
    fun `a stranger below the cutoff is ignored`() {
        assertEquals(SignalCutoff.Verdict.IGNORE, SignalCutoff.judge(rssi = -76, cutoff = -75) { false })
        assertEquals(SignalCutoff.Verdict.IGNORE, SignalCutoff.judge(rssi = -70, cutoff = -65) { false })
    }

    @Test
    fun `a friend below the cutoff is connected at any signal`() {
        assertEquals(SignalCutoff.Verdict.CONNECT_FRIEND_BELOW_CUTOFF, SignalCutoff.judge(rssi = -76, cutoff = -75) { true })
        assertEquals(SignalCutoff.Verdict.CONNECT_FRIEND_BELOW_CUTOFF, SignalCutoff.judge(rssi = -100, cutoff = -65) { true })
    }

    @Test
    fun `the friend list is only read below the cutoff`() {
        var asked = false
        SignalCutoff.judge(rssi = -50, cutoff = -75) { asked = true; true }
        assertFalse(asked)
    }

    @Test
    fun `friend ids are cached for the refresh time`() {
        var now = 0L
        var reads = 0
        var ids = setOf("aa11")
        val cache = FriendIdCache(refreshMs = 10_000L, clock = { now }) { reads++; ids }
        assertEquals(true, cache.isFriend("aa11"))
        ids = setOf("bb22")
        now = 9_999L
        assertEquals(false, cache.isFriend("bb22"))
        now = 10_000L
        assertEquals(true, cache.isFriend("bb22"))
        assertEquals(2, reads)
        assertEquals(false, cache.isFriend(null))
    }

    @Test
    fun `a failing friend list reads as no friends`() {
        val cache = FriendIdCache(refreshMs = 10_000L, clock = { 0L }) { error("keystore") }
        assertFalse(cache.isFriend("aa11"))
    }
}
