package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 1.6: someone scanned my friend code with no Bluetooth link and added me over the internet.
// The note carries the one-time number from the QR my screen showed; only that proves they scanned it.
// Synthetic keys and names only (AGENTS.md privacy rules).
class AddedQrTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val me = key('a')
    private val jo = key('b'); private val joNostr = key('2')
    private var now = 1_000_000L
    private val shown = ByteArray(16) { (it + 1).toByte() }
    private fun book() = InviteBook({ now }, { n -> ByteArray(n) { 7 } })
    private fun nonces() = QrNonceBook({ now }, HashMap())
    private val noFriends: (String) -> Boolean = { false }
    private fun addedQr(token: ByteArray = shown, nostr: String = joNostr) =
        FriendInvite(FriendInvite.ADDED_QR, token, jo, nostr, "Jo", now)

    @Test fun addedQrGoldenVector() {
        val p = FriendInvite(FriendInvite.ADDED_QR, shown, jo, joNostr, "Jo", 0x0102030405060708)
        val hex = MoshCodec.encode(p).data.joinToString("") { "%02x".format(it) }
        assertEquals("01" + "03" + "0102030405060708090a0b0c0d0e0f10" + jo + joNostr + "02" + "4a6f" + "0102030405060708", hex)
        assertEquals(p, MoshCodec.decode(MoshCodec.encode(p)))
        assertNull(MoshCodec.decode(MoshCodec.encodeUnchecked(FriendInvite(FriendInvite.ADDED_QR, FriendInvite.NO_TOKEN, jo, joNostr, "Jo", now))))
    }

    @Test fun addedQrWithIssuedTokenCreatesRequest() {
        val n = nonces(); n.remember(shown)
        val b = book()
        assertTrue(b.onAddedQr(joNostr, addedQr(), n::wasIssued, me, noFriends))
        // Proven by my QR's one-time number: Add back needs no extra check.
        assertFalse(b.requests.value.single().needsConfirm)
        val r = b.requests.value.single()
        assertEquals("Jo", r.name); assertEquals(jo, r.noiseKeyHex); assertEquals(joNostr, r.nostrPubHex); assertTrue(r.inPerson)
        assertFalse(b.onAddedQr(joNostr, addedQr(), n::wasIssued, me, noFriends))   // once
    }

    @Test fun addedQrWithWrongTokenIsDropped() {
        val n = nonces(); n.remember(shown)
        assertFalse(book().onAddedQr(joNostr, addedQr(token = ByteArray(16) { 9 }), n::wasIssued, me, noFriends))
    }

    @Test fun addedQrSignedByAnotherNostrKeyIsDropped() {
        val n = nonces(); n.remember(shown)
        assertFalse(book().onAddedQr(key('9'), addedQr(), n::wasIssued, me, noFriends))
    }

    @Test fun addedQrFromKnownFriendIsIgnored() {
        val n = nonces(); n.remember(shown)
        assertFalse(book().onAddedQr(joNostr, addedQr(), n::wasIssued, me) { it == jo })
    }

    @Test fun issuedNumbersExpireAfterADay() {
        val n = nonces(); n.remember(shown)
        now += QrNonceBook.KEEP_MS - 1
        assertTrue(n.wasIssued(shown))
        now += 1
        assertFalse(n.wasIssued(shown))
    }
}
