package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Someone scanned my code in person and added me: I must see a request I can answer.
// Synthetic keys and names only (AGENTS.md privacy rules).
class AddedInPersonTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val me = key('a')
    private val priya = key('b'); private val priyaNostr = key('2')
    private val mallory = key('c')
    private var now = 1_000_000L
    private fun book() = InviteBook({ now }, { n -> ByteArray(n) { 7 } })
    private val noFriends: (String) -> Boolean = { false }
    private fun added(name: String = "Priya", noise: String = priya) =
        FriendInvite(FriendInvite.ADDED, FriendInvite.NO_TOKEN, noise, priyaNostr, name, now)

    @Test fun added_payload_round_trips_and_needs_an_empty_token() {
        val p = added()
        assertEquals(p, MoshCodec.decode(MoshCodec.encode(p)))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(FriendInvite(FriendInvite.ADDED, ByteArray(16) { 1 }, priya, priyaNostr, "Priya", now))))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(FriendInvite(4, FriendInvite.NO_TOKEN, priya, priyaNostr, "Priya", now))))
    }

    @Test fun added_payload_golden() {
        val p = FriendInvite(FriendInvite.ADDED, FriendInvite.NO_TOKEN, priya, priyaNostr, "Priya", 0x0102030405060708)
        val hex = MoshCodec.encode(p).data.joinToString("") { "%02x".format(it) }
        assertEquals("01" + "02" + "00".repeat(16) + priya + priyaNostr + "05" + "5072697961" + "0102030405060708", hex)
    }

    @Test fun added_over_bluetooth_becomes_a_request_once() {
        val b = book()
        assertTrue(b.onAdded(added(), sessionNoiseKeyHex = priya, myNoiseKeyHex = me, isFriend = noFriends))
        // Over Bluetooth nothing proves they saw my code, so Add back asks first.
        assertTrue(b.requests.value.single().needsConfirm)
        assertFalse(b.onAdded(added(), sessionNoiseKeyHex = priya, myNoiseKeyHex = me, isFriend = noFriends))
        val r = b.requests.value.single()
        assertEquals("Priya", r.name); assertEquals(priya, r.noiseKeyHex); assertTrue(r.inPerson)
    }

    @Test fun added_must_come_from_the_key_it_names() {
        val b = book()
        assertFalse(b.onAdded(added(noise = priya), sessionNoiseKeyHex = mallory, myNoiseKeyHex = me, isFriend = noFriends))
        assertTrue(b.requests.value.isEmpty())
    }

    @Test fun no_request_from_myself_or_a_friend() {
        val b = book()
        assertFalse(b.onAdded(added(noise = me), sessionNoiseKeyHex = me, myNoiseKeyHex = me, isFriend = noFriends))
        assertFalse(b.onAdded(added(), sessionNoiseKeyHex = priya, myNoiseKeyHex = me, isFriend = { it == priya }))
        assertTrue(b.requests.value.isEmpty())
    }

    @Test fun favourite_note_from_an_older_app_makes_a_nameless_request_that_a_name_later_fills() {
        val b = book()
        assertTrue(b.onFavoritedNearby(priya, "", me, noFriends))
        assertEquals(InviteBook.UNKNOWN_NAME, b.requests.value.single().name)
        assertFalse(b.onFavoritedNearby(priya, "", me, noFriends))
        b.onAdded(added(), sessionNoiseKeyHex = priya, myNoiseKeyHex = me, isFriend = noFriends)
        assertEquals("Priya", b.requests.value.single().name)
        assertEquals(priyaNostr, b.requests.value.single().nostrPubHex)
    }

    @Test fun a_request_from_someone_i_since_added_goes_away() {
        val b = book()
        b.onFavoritedNearby(priya, "", me, noFriends)   // their note came first...
        b.onAdded(added(name = "Mal", noise = mallory).let { FriendInvite(it.kind, it.token, mallory, priyaNostr, "Mal", now) },
            sessionNoiseKeyHex = mallory, myNoiseKeyHex = me, isFriend = noFriends)
        b.removeAnswered { it == priya }                // ...then I scanned them back
        assertEquals(listOf(mallory), b.requests.value.map { it.noiseKeyHex })
    }

    @Test fun a_link_request_is_not_in_person() {
        assertFalse(InviteRequest(priya, priyaNostr, "Priya", 1, ByteArray(16) { 1 }).inPerson)
    }

    @Test fun added_is_resent_every_ten_minutes_for_a_day() {
        val b = book()
        assertTrue(b.addedDue(priya)); b.addedSent(priya)
        now += 9 * 60_000L; assertFalse(b.addedDue(priya))
        now += 60_000L; assertTrue(b.addedDue(priya)); b.addedSent(priya)
        now += 24 * 60 * 60_000L; assertFalse(b.addedDue(priya))
    }
}
