package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic ids only (AGENTS.md privacy rules).
class RingTest {
    private var now = 10_000_000L
    private fun book() = RingBook { now }

    @Test fun ring_payload_golden_and_round_trip() {
        val r = Ring("r1", Ring.RING, Ring.REASON_REGROUP, Ring.REPLY_NONE, "", 0x0102030405060708)
        val hex = MoshCodec.encode(r).data.joinToString("") { "%02x".format(it) }
        assertEquals("01" + "027231" + "00" + "01" + "00" + "00" + "0102030405060708", hex)
        assertEquals(r, MoshCodec.decode(MoshCodec.encode(r)))
        val a = Ring("r1", Ring.ANSWERED, Ring.REASON_NONE, Ring.REPLY_ON_MY_WAY, "g1", 5)
        assertEquals(a, MoshCodec.decode(MoshCodec.encode(a)))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("r1", 3, 0, 0, "", 5))))   // unknown kind
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("", Ring.RING, 0, 0, "", 5)))) // no id
    }

    @Test fun three_rings_per_friend_per_hour_then_wait() {
        val b = book()
        repeat(3) { assertTrue(b.canRing("jo")); b.noteSent("jo"); now += 60_000 }
        assertFalse(b.canRing("jo"))
        assertTrue(b.canRing("sam"))                                  // per friend
        assertEquals(10_000_000L + 60 * 60_000L, b.nextAllowedAt("jo"))
        now = 10_000_000L + 60 * 60_000L
        assertTrue(b.canRing("jo"))
        assertNull(b.nextAllowedAt("jo"))
    }

    @Test fun incoming_fourth_ring_in_an_hour_is_quiet() {
        val b = book()
        repeat(3) { assertTrue(b.acceptIncoming("jo")); now += 60_000 }
        assertFalse(b.acceptIncoming("jo"))
        assertTrue(b.acceptIncoming("sam"))
    }

    @Test fun stale_rings_do_not_alarm() {
        assertTrue(RingBook.isFresh(sentAtMs = now - 60_000, nowMs = now))
        assertFalse(RingBook.isFresh(sentAtMs = now - 3 * 60_000, nowMs = now))
        assertFalse(RingBook.isFresh(sentAtMs = now + 5 * 60_000, nowMs = now))   // clock far ahead
    }

    @Test fun ringing_lasts_30s_from_the_newest_ring() {
        assertEquals(30_000L, RingBook.ringUntil(listOf(now - 10_000, now), now) - now)
        assertEquals(20_000L, RingBook.ringUntil(listOf(now - 10_000), now) - now)
    }
}
