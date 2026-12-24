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
        val got = Ring("r1", Ring.RECEIVED, Ring.REASON_NONE, Ring.RECEIVED_LOUD, "", 0x0102030405060708)
        assertEquals("01" + "027231" + "03" + "00" + "00" + "00" + "0102030405060708", MoshCodec.encode(got).data.joinToString("") { "%02x".format(it) })
        assertEquals(got, MoshCodec.decode(MoshCodec.encode(got)))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("r1", 4, 0, 0, "", 5))))   // unknown kind
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("", Ring.RING, 0, 0, "", 5)))) // no id
    }

    @Test fun ring_again_once_the_last_ring_ends() {
        val b = book()
        assertTrue(b.canRing("jo")); b.noteSent("jo")
        now += 10_000
        assertFalse(b.canRing("jo"))                                   // still ringing
        assertEquals(10_000_000L + RingBook.RING_MS, b.nextAllowedAt("jo"))
        assertTrue(b.canRing("sam"))                                   // per friend
        now = 10_000_000L + RingBook.RING_MS
        assertTrue(b.canRing("jo")); b.noteSent("jo")
        now += RingBook.RING_MS
        repeat(5) { assertTrue(b.canRing("jo")); b.noteSent("jo"); now += RingBook.RING_MS }   // no hourly cap
    }

    @Test fun silenced_friend_rings_quietly_for_an_hour() {
        val b = book()
        assertFalse(b.isSilenced("jo"))
        b.silence("jo")
        assertTrue(b.isSilenced("jo"))
        assertFalse(b.isSilenced("sam"))
        now += RingBook.SILENCE_MS - 1
        assertTrue(b.isSilenced("jo"))
        now += 1
        assertFalse(b.isSilenced("jo"))
    }

    @Test fun status_line_says_whether_it_reached_the_phone() {
        val t0 = now
        fun line(at: Long, received: Long? = null, quiet: Boolean = false, answered: Int? = null, stopped: Boolean = false, confirms: Boolean = true) =
            RingBook.statusLine("Ben", t0, at, received, quiet, answered, stopped, confirms)
        assertEquals("Sending ring to Ben… 0:05", line(t0 + 5_000))
        assertEquals("Ringing on Ben's phone", line(t0 + 12_000, received = t0 + 2_000))   // board Ringing
        assertEquals("Reached Ben's phone, but rings from you are silenced there.", line(t0 + 12_000, received = t0 + 2_000, quiet = true))
        assertEquals("Not reached yet. Ben may have no signal and no Bluetooth.", line(t0 + 21_000))
        assertEquals("Ring sent. Ben's MoshGrid may be older and can't confirm.", line(t0 + 21_000, confirms = false))
        assertEquals("No answer from Ben.", line(t0 + 31_000, received = t0 + 2_000))
        assertEquals("Ben: On my way", line(t0 + 8_000, received = t0 + 2_000, answered = Ring.REPLY_ON_MY_WAY))
        assertEquals("Ben: I'm OK", line(t0 + 8_000, answered = Ring.REPLY_OK))
        assertEquals("Ben picked up", line(t0 + 8_000, answered = Ring.REPLY_NONE))
        assertEquals("You stopped ringing Ben.", line(t0 + 8_000, stopped = true))
        // A late RECEIVED (relay delivered after 20 s) flips "Not reached" to ringing.
        assertEquals("Ringing on Ben's phone", line(t0 + 25_000, received = t0 + 24_000))
    }

    @Test fun ringing_state_ends_with_the_ring() {
        assertTrue(RingBook.isRinging(startedMs = now, nowMs = now + 29_000, answered = false, stopped = false))
        assertFalse(RingBook.isRinging(startedMs = now, nowMs = now + 30_000, answered = false, stopped = false))
        assertFalse(RingBook.isRinging(startedMs = now, nowMs = now + 5_000, answered = true, stopped = false))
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

    @Test fun group_ring_accepted_from_fellow_member() {
        assertTrue(RingBook.accepts(isFriend = false, groupId = "g1", senderInThatGroup = true))
        assertTrue(RingBook.accepts(isFriend = true, groupId = "", senderInThatGroup = false))
    }

    @Test fun group_ring_from_non_member_dropped() {
        assertFalse(RingBook.accepts(isFriend = false, groupId = "g1", senderInThatGroup = false))
        assertFalse(RingBook.accepts(isFriend = false, groupId = "", senderInThatGroup = true))   // no group named: friends only
    }

    @Test fun inbox_lets_a_group_ring_from_a_member_through_but_not_a_stranger() {
        val ring = MoshCodec.encode(Ring("r9", Ring.RING, Ring.REASON_REGROUP, Ring.REPLY_NONE, "g1", 5))
        val noFriends = object : FriendRegistry {
            override fun friends() = emptyList<Friend>()
            override fun isFriend(peerID: String) = false
            override fun status(peerID: String) = FriendStatus.NOT_FRIEND
            override fun displayName(peerID: String): String? = null
        }
        var got = 0
        MoshInbox.groupMember = { it == "member" }
        try {
            assertTrue(MoshInbox.receive("member", ring, noFriends) { _, _ -> got++ })
            assertFalse(MoshInbox.receive("stranger", ring, noFriends) { _, _ -> got++ })
            assertEquals(1, got)
        } finally { MoshInbox.groupMember = null }
    }

    @Test fun group_ring_reasons_have_words() {
        assertEquals("Come to me", RingBook.reasonText(Ring.REASON_REGROUP))
        assertEquals("Check the chat", RingBook.reasonText(Ring.REASON_CHECK_CHAT))
        assertEquals("Go to the meeting spot", RingBook.reasonText(Ring.REASON_MEETING_POINT))
        assertEquals("Where are you?", RingBook.reasonText(Ring.REASON_WHERE_ARE_YOU))
        assertEquals("We're leaving", RingBook.reasonText(Ring.REASON_LEAVING))
        assertNull(RingBook.reasonText(Ring.REASON_NONE))
        assertNull(RingBook.reasonText(6))
    }

    // 1.9.0 (R7, docs/MOSH_RING.md "Planned"): decodes reasons 4 and 5, and a reason on a one-to-one ring.
    @Test fun reasons_4_and_5_golden_and_round_trip() {
        val where = Ring("r1", Ring.RING, Ring.REASON_WHERE_ARE_YOU, Ring.REPLY_NONE, "g1", 0x0102030405060708)
        assertEquals("01" + "027231" + "00" + "04" + "00" + "026731" + "0102030405060708",
            MoshCodec.encode(where).data.joinToString("") { "%02x".format(it) })
        assertEquals(where, MoshCodec.decode(MoshCodec.encode(where)))
        val leaving = Ring("r1", Ring.RING, Ring.REASON_LEAVING, Ring.REPLY_NONE, "g1", 0x0102030405060708)
        assertEquals("01" + "027231" + "00" + "05" + "00" + "026731" + "0102030405060708",
            MoshCodec.encode(leaving).data.joinToString("") { "%02x".format(it) })
        assertEquals(leaving, MoshCodec.decode(MoshCodec.encode(leaving)))
    }

    @Test fun one_to_one_ring_with_a_reason_round_trips() {
        val r = Ring("r2", Ring.RING, Ring.REASON_WHERE_ARE_YOU, Ring.REPLY_NONE, "", 0x0102030405060708)
        assertEquals("01" + "027232" + "00" + "04" + "00" + "00" + "0102030405060708",
            MoshCodec.encode(r).data.joinToString("") { "%02x".format(it) })
        assertEquals(r, MoshCodec.decode(MoshCodec.encode(r)))
    }

    @Test fun reason_6_and_up_is_rejected() {
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("r1", Ring.RING, 6, 0, "g1", 5))))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("r1", Ring.RING, 6, 0, "", 5))))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(Ring("r1", Ring.RING, 255, 0, "", 5))))
    }

    @Test fun the_group_sheet_offers_the_boards_three_words() {
        assertEquals(listOf("Where are you?", "Come to me", "We're leaving"), RingBook.GROUP_CHOICES.map { RingBook.reasonText(it) })
    }

    @Test fun in_1_9_0_the_sender_never_puts_4_or_5_on_the_wire() {
        (0..5).forEach { choice ->
            val s = RingBook.groupSend(choice)
            assertTrue("choice $choice sends ${s.reason}", s.reason in 0..3)
        }
        assertEquals(RingBook.GroupSend(Ring.REASON_REGROUP, null), RingBook.groupSend(Ring.REASON_REGROUP))
        assertEquals(RingBook.GroupSend(Ring.REASON_NONE, "Where are you?"), RingBook.groupSend(Ring.REASON_WHERE_ARE_YOU))
        assertEquals(RingBook.GroupSend(Ring.REASON_NONE, "We're leaving"), RingBook.groupSend(Ring.REASON_LEAVING))
        assertEquals(Ring.REASON_NONE, RingBook.ONE_TO_ONE_REASON)
    }

    @Test fun the_ring_page_says_who_and_why() {
        assertEquals("Ben is ringing", RingBook.ringTitle(listOf("Ben")))
        assertEquals("Jo and Sam are ringing", RingBook.ringTitle(listOf("Jo", "Sam")))
        assertEquals("Jo and 2 others are ringing", RingBook.ringTitle(listOf("Jo", "Sam", "Kai")))
        assertEquals("\u201cWhere are you?\u201d", RingBook.ringLine(null, Ring.REASON_WHERE_ARE_YOU))   // one-to-one, decoded from 1.9.0
        assertEquals("Camp crew · \u201cCome to me\u201d", RingBook.ringLine("Camp crew", Ring.REASON_REGROUP))
        assertEquals("Camp crew", RingBook.ringLine("Camp crew", Ring.REASON_NONE))
        assertNull(RingBook.ringLine(null, Ring.REASON_NONE))
    }

    @Test fun `a group ring goes on the wire with groupSend's reason, never 4 or 5 (R7)`() {
        for (choice in RingBook.GROUP_CHOICES) {
            val r = RingBook.groupRing("r1", choice, "g1", 5L)
            assertEquals(RingBook.groupSend(choice).reason, r.reason)
            assertTrue("choice $choice sent ${r.reason}", r.reason <= Ring.REASON_MEETING_POINT)
            assertEquals(Ring("r1", Ring.RING, r.reason, Ring.REPLY_NONE, "g1", 5L), r)
        }
        assertEquals(Ring.REASON_NONE, RingBook.groupRing("r1", Ring.REASON_WHERE_ARE_YOU, "g1", 5L).reason)
    }
}
