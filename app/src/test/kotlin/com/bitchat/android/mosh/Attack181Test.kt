package com.bitchat.android.mosh

import com.bitchat.android.features.media.ImageUtils
import com.bitchat.android.model.NoisePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One test per hole found in the 1.8.1 attack (12 Dec 2026). Synthetic keys, names and places only. */
class Attack181Test {
    private fun key(c: Char) = c.toString().repeat(64)
    private var now = 10_000_000L
    private val token = ByteArray(16) { 7 }
    private fun invites() = InviteBook({ now }, { n -> ByteArray(n) { 7 } })
    private fun request(t: ByteArray = token) = FriendInvite(FriendInvite.REQUEST, t, key('b'), key('2'), "Priya", now)

    @Test fun `a shared friend cannot silence someone else's Alert`() {
        val s = FriendStateStore(clock = { now })
        s.apply("mallory", HelpCancel("h1", now))
        assertEquals(HelpChange.NEW, s.apply("jo", HelpAlert("h1", 0.5, 0.25, 8f, "", now)))
        s.apply("mallory", HelpCancel("h1", now))
        assertTrue("jo" in s.activeHelp.value)
        assertEquals(HelpChange.CANCELLED, s.apply("jo", HelpCancel("h1", now)))
    }

    @Test fun `an Alert from a phone with a fast clock still counts`() {
        val s = FriendStateStore(clock = { now })
        assertEquals(HelpChange.NEW, s.apply("jo", HelpAlert("h1", 0.5, 0.25, 8f, "", now + 5 * 3_600_000L)))
    }

    @Test fun `a friend code cannot swap a friend's internet key`() {
        assertEquals(key('2'), nostrKeyToKeep(isFavorite = true, saved = key('2'), incoming = key('9')))
        assertEquals(key('9'), nostrKeyToKeep(isFavorite = true, saved = null, incoming = key('9')))
        assertEquals(key('9'), nostrKeyToKeep(isFavorite = false, saved = key('2'), incoming = key('9')))
    }

    @Test fun `a declined request does not come back, a new link asks again`() {
        val b = invites(); b.currentToken()
        assertTrue(b.onRequest(key('2'), request(), key('a')) { false })
        b.decline(b.requests.value.single())
        now += InviteBook.RESEND_MS
        assertFalse(b.onRequest(key('2'), request(), key('a')) { false })
        assertTrue(b.requests.value.isEmpty())
        val c = InviteBook({ now }, { n -> ByteArray(n) { 8 } }); c.currentToken()
        assertTrue(c.onRequest(key('2'), request(ByteArray(16) { 8 }), key('a')) { false })
    }

    @Test fun `a late yes after I removed them counts for nothing`() {
        val b = invites()
        val link = InviteLink(key('b'), key('2'), token, now / 1000 + 86_400, "Priya")
        b.send(link, key('a')); b.cancelSent(key('b'))
        assertTrue(b.dueResends().isEmpty())
        assertNull(b.onAccept(key('2'), FriendInvite(FriendInvite.ACCEPT, token, key('b'), key('2'), "Priya", now)))
    }

    @Test fun `a blocked member's rings and texts stop, group changes don't`() {
        val friends = object : FriendRegistry {
            override fun status(peerID: String) = FriendStatus.NOT_FRIEND
            override fun friends() = emptyList<Friend>()
            override fun displayName(peerID: String): String? = null
        }
        val oldMember = MoshInbox.groupMember; val oldBlocked = MoshInbox.blocked
        try {
            MoshInbox.groupMember = { true }; MoshInbox.blocked = { it == "blocked" }
            fun got(from: String, p: NoisePayload) = MoshInbox.receive(from, p, friends) { _, _ -> }
            val ring = MoshCodec.encode(Ring("r1", Ring.RING, Ring.REASON_NONE, Ring.REPLY_NONE, "g1", now))
            val text = MoshCodec.encode(GroupMessage("g1", "m1", GroupMessage.TEXT, "hi", now))
            assertFalse(got("blocked", ring)); assertFalse(got("blocked", text))
            assertTrue(got("other", ring)); assertTrue(got("other", text))
            assertTrue(got("blocked", MoshCodec.encode(GroupReceipt("g1", "m1", true, now))))
        } finally { MoshInbox.groupMember = oldMember; MoshInbox.blocked = oldBlocked }
    }

    private class Gone : GoneStore { var kept = emptyMap<String, Long>(); override fun load() = kept; override fun save(g: Map<String, Long>) { kept = g } }

    @Test fun `cleared messages and a deleted group stay away after a restart`() {
        val gone = Gone()
        val jo = GroupMember(key('b'), key('2'), "Jo"); val me = GroupMember(key('a'), key('1'), "Sam")
        val roster = GroupRoster("g1", "Camp crew", jo.noiseKeyHex, now, listOf(jo, me))
        val text = GroupMessage("g1", "m1", GroupMessage.TEXT, "hi", now)
        val s = GroupStore({ me.noiseKeyHex }, null, gone)
        s.applyRoster(jo.noiseKeyHex, true, roster); s.applyMessage(jo.noiseKeyHex, text, now); s.clearMessages("g1")
        assertTrue("still acked", s.applyMessage(jo.noiseKeyHex, text, now))
        assertTrue(s.group("g1")!!.messages.isEmpty())
        s.delete("g1")
        val again = GroupStore({ me.noiseKeyHex }, null, gone)
        assertFalse(again.applyRoster(jo.noiseKeyHex, true, roster))
        again.applyMessage(jo.noiseKeyHex, text, now)
        assertNull(again.group("g1"))
        assertTrue("added again later", again.applyRoster(jo.noiseKeyHex, true, roster.copy(updatedAtMs = now + 1)))
        assertTrue(again.group("g1")!!.messages.isEmpty())
    }

    @Test fun `a huge picture is sampled down`() {
        assertEquals(1, ImageUtils.sampleFor(2048, 2048)); assertEquals(8, ImageUtils.sampleFor(12_000, 2048))
    }

    @Test fun `an unanswered ring ends, and a clock set back blocks nothing`() {
        assertFalse(RingBook.isOver(now, now + RingBook.RING_MS)); assertTrue(RingBook.isOver(now, now + RingBook.RING_MS + 5_001))
        val b = RingBook { now }; b.noteSent("jo"); assertFalse(b.canRing("jo"))
        now -= 2 * 3_600_000L; assertTrue(b.canRing("jo"))
    }

    @Test fun `after not now, a new search asks quietly for 15 minutes`() {
        val b = FindSessionBook { now }
        b.onAsk("jo", FindSession("s1", FindSession.START, now)); assertFalse(b.askQuietly("jo"))
        b.decline("jo"); assertTrue(b.askQuietly("jo"))
        now += FindSessionBook.QUIET_AFTER_NO_MS; assertFalse(b.askQuietly("jo"))
    }

    @Test fun `a long Hindi name still makes a link that works`() {
        val name = fitLabel("\u0905".repeat(32))
        assertTrue(name.isNotEmpty() && name.toByteArray().size <= MoshCodec.MAX_LABEL_BYTES)
        assertEquals(name, InviteLink.parse(InviteLink(key('b'), key('2'), token, 99, name).encode())?.name)
    }

    @Test fun `writing to a full or broken folder never throws`() {
        val file = java.io.File.createTempFile("mosh", "x").apply { deleteOnExit() }
        com.bitchat.android.mosh.monitor.Heartbeat(java.io.File(file, "heartbeat")).beat()
    }

    @Test fun `an Alert's position shows in Find when it is the newest or only one`() {
        val alert = HelpAlert("h1", 0.5, 0.25, 8f, "", now); val old = LocationUpdate(0.1, 0.1, 5f, now - 60_000, 70)
        assertEquals(0.5, withAlertPositions(emptyMap(), mapOf("jo" to alert)).getValue("jo").lat, 0.0)
        assertEquals(0.5, withAlertPositions(mapOf("jo" to old), mapOf("jo" to alert)).getValue("jo").lat, 0.0)
        assertEquals(0.1, withAlertPositions(mapOf("jo" to old.copy(takenAtMs = now + 1)), mapOf("jo" to alert)).getValue("jo").lat, 0.0)
        val lost = alert.copy(accuracyM = HelpRepeater.UNKNOWN_ACCURACY_M)
        assertTrue(withAlertPositions(emptyMap(), mapOf("jo" to lost)).isEmpty())
    }

    @Test fun `a new Alert counts after their clock was set back`() {
        val s = FriendStateStore(clock = { now })
        s.apply("jo", HelpAlert("h1", 0.5, 0.25, 8f, "", now))
        // A little, while the first is still on.
        assertEquals(HelpChange.NEW, s.apply("jo", HelpAlert("h2", 0.5, 0.25, 8f, "", now - 5 * 60_000)))
        // A lot, once the one before has ended.
        s.apply("jo", HelpCancel("h2", now))
        assertEquals(HelpChange.NEW, s.apply("jo", HelpAlert("h3", 0.5, 0.25, 8f, "", now - 3_600_000)))
    }

    @Test fun `a late old copy never hides the Alert that is on`() {
        val s = FriendStateStore(clock = { now })
        s.apply("jo", HelpAlert("h2", 0.5, 0.25, 8f, "", now))
        assertEquals(HelpChange.NONE, s.apply("jo", HelpAlert("h1", 0.5, 0.25, 8f, "", now - 3_600_000)))
        assertEquals("h2", s.activeHelp.value.getValue("jo").alertId)
    }
}
