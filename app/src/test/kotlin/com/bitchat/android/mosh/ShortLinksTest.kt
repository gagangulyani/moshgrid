package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

// Short invite links (1.6): https://moshgrid.vercel.app/add#K7QX2M9P. The full invite waits on MoshGrid's
// own relay under that code for 4 days. Synthetic keys and names only.
class ShortLinksTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val link = InviteLink(key('a'), key('b'), ByteArray(16) { 3 }, 2_000_000_000L, "Ana")

    @Test fun codeAlphabetAndLength() {
        val r = Random(7)
        repeat(200) {
            val c = ShortLinks.newCode(r)
            assertEquals(8, c.length)
            assertTrue(c, c.all { it in ShortLinks.ALPHABET })
        }
    }

    @Test fun parsesShortUrl() {
        assertEquals("K7QX2M9P", ShortLinks.parse("https://moshgrid.vercel.app/add#K7QX2M9P"))
        assertEquals("K7QX2M9P", ShortLinks.parse("moshgrid://add#k7qx2m9p"))   // case-insensitive
        assertEquals("K7QX2M9P", ShortLinks.parse(" K7QX2M9P "))
        assertNull(ShortLinks.parse("https://moshgrid.vercel.app/add#K7QX2M9"))   // too short
        assertNull(ShortLinks.parse("https://moshgrid.vercel.app/add#K7QX2M10"))  // 1 and 0 are not in the alphabet
        assertNull(ShortLinks.parse(link.url()))                                  // a long link is not a short one
    }

    @Test fun shortUrlIsShort() {
        val u = ShortLinks.url("K7QX2M9P")
        assertEquals("https://moshgrid.vercel.app/add#K7QX2M9P", u)
        assertTrue(u.length <= 41)
    }

    @Test fun eventRoundTrip() {
        val ev = ShortLinks.unsignedEvent("K7QX2M9P", link, nowSec = 1_000_000L, pubkeyHex = key('c'))
        assertEquals(ShortLinks.KIND, ev.kind)
        assertTrue(ev.tags.contains(listOf("d", "moshgrid-invite:K7QX2M9P")))
        assertTrue(ev.tags.contains(listOf("expiration", (1_000_000L + ShortLinks.LIFE_SEC).toString())))
        assertEquals(link, ShortLinks.fromEvent(ev, "K7QX2M9P", nowSec = 1_000_100L))
    }

    @Test fun missingShortCodeSaysExpired() {
        val ev = ShortLinks.unsignedEvent("K7QX2M9P", link, nowSec = 1_000_000L, pubkeyHex = key('c'))
        assertNull(ShortLinks.fromEvent(ev, "ZZZZZZZZ", nowSec = 1_000_100L))                          // another code
        assertNull(ShortLinks.fromEvent(ev, "K7QX2M9P", nowSec = 1_000_000L + ShortLinks.LIFE_SEC + 1))  // expired
        assertNull(ShortLinks.fromEvent(ev.copy(content = "not an invite"), "K7QX2M9P", nowSec = 1_000_100L))
    }

    @Test fun pickNeedsTheInvitersOwnKeyAndOneAnswer() {
        val mine = ShortLinks.unsignedEvent("K7QX2M9P", link, 1_000_000L, pubkeyHex = link.nostrPubHex)
        assertEquals(link, ShortLinks.pick(listOf(mine), "K7QX2M9P", 1_000_100L))
        val squatter = ShortLinks.unsignedEvent("K7QX2M9P", link, 1_000_000L, pubkeyHex = key('9'))   // someone else's key
        assertNull(ShortLinks.pick(listOf(squatter), "K7QX2M9P", 1_000_100L))
        val other = InviteLink(key('d'), key('e'), ByteArray(16) { 4 }, 2_000_000_000L, "Ana")
        val rival = ShortLinks.unsignedEvent("K7QX2M9P", other, 1_000_000L, pubkeyHex = other.nostrPubHex)
        assertNull(ShortLinks.pick(listOf(mine, rival), "K7QX2M9P", 1_000_100L))                     // two answers: refuse
        assertEquals(link, ShortLinks.pick(listOf(mine, mine.copy()), "K7QX2M9P", 1_000_100L))       // same answer twice is fine
    }
}
