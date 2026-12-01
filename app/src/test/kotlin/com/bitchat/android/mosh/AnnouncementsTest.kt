package com.bitchat.android.mosh

import com.bitchat.android.nostr.NostrIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// Announcements from MoshGrid's maker (1.6): only events signed by the built-in maker key count.
class AnnouncementsTest {
    private val maker = NostrIdentity.generate()
    private val other = NostrIdentity.generate()
    private val now = 1_800_000_000L

    private fun signed(by: NostrIdentity = maker, text: String = "Gates open at 6", link: String? = null, at: Long = now - 60, exp: Long = now + 3600) =
        by.signEvent(Announcements.unsignedEvent("a1", text, link, at, exp, by.publicKeyHex))

    @Test fun acceptsMakerSigned() {
        val a = Announcements.parse(signed(), maker.publicKeyHex, now)
        assertNotNull(a); assertEquals("Gates open at 6", a!!.text); assertEquals("a1", a.id)
    }

    @Test fun rejectsOtherSigner() {
        assertNull(Announcements.parse(signed(by = other), maker.publicKeyHex, now))
        // Someone's key in the pubkey field but a signature that doesn't match: rejected too.
        assertNull(Announcements.parse(signed(by = other).copy(pubkey = maker.publicKeyHex), maker.publicKeyHex, now))
    }

    @Test fun rejectsTamperedText() {
        val ev = signed()
        assertNull(Announcements.parse(ev.copy(content = ev.content.replace("6", "9")), maker.publicKeyHex, now))
    }

    @Test fun dropsExpiredOrTooOld() {
        assertNull(Announcements.parse(signed(exp = now - 1), maker.publicKeyHex, now))
        assertNull(Announcements.parse(signed(at = now - Announcements.MAX_AGE_SEC - 1, exp = now + 3600), maker.publicKeyHex, now))
    }

    @Test fun linkOnlyToOwnSite() {
        assertNotNull(Announcements.parse(signed(link = "https://moshgrid.vercel.app/#install"), maker.publicKeyHex, now))
        assertNull(Announcements.parse(signed(link = "https://example.com/x"), maker.publicKeyHex, now))
        assertNull(Announcements.parse(signed(link = "javascript:alert(1)"), maker.publicKeyHex, now))
    }

    @Test fun textLimit() = assertNull(Announcements.parse(signed(text = "x".repeat(281)), maker.publicKeyHex, now))

    @Test fun noMakerKeyMeansOff() = assertNull(Announcements.parse(signed(), "", now))

    @Test fun meshHopsCapped() {
        assertEquals(true, Announcements.shouldPassOn(hops = 0))
        assertEquals(true, Announcements.shouldPassOn(hops = 2))
        assertEquals(false, Announcements.shouldPassOn(hops = Announcements.MAX_HOPS))
    }

    /** Passing an announcement on over Bluetooth goes through sendMoshPayload, which only sends Mosh types. */
    @Test fun announceIsSentOverBluetooth() =
        assertEquals(true, MoshCodec.isMoshType(com.bitchat.android.model.NoisePayloadType.ANNOUNCE))
}
