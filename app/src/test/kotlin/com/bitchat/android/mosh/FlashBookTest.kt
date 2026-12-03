package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashBookTest {
    private var now = 1_700_000_000_000L
    private val book = FlashBook { now }
    private val jo = "0011223344556677"
    private fun ask(id: String = "f1", at: Long = now) = FindFlash(id, FindFlash.ASK, FindFlash.PINK, at)

    @Test fun `a fresh ask from a friend prompts`() {
        assertTrue(book.onAsk(jo, ask()))
        assertEquals("f1", book.pending(jo)?.flashId)
    }

    @Test fun `late ask ignored`() {
        assertFalse(book.onAsk(jo, ask(at = now - 121_000)))
    }

    @Test fun `an ask a little ahead of my clock still counts`() {
        assertTrue(book.onAsk(jo, ask(at = now + 30_000)))
    }

    @Test fun `duplicate ask ignored`() {
        assertTrue(book.onAsk(jo, ask()))
        book.decline(jo)
        assertFalse(book.onAsk(jo, ask()))
    }

    @Test fun `stop before ask blocks it`() {
        book.onStop(jo, "f1")
        assertFalse(book.onAsk(jo, ask()))
    }

    @Test fun `accept starts and expires after 10 minutes`() {
        book.onAsk(jo, ask())
        assertEquals("f1", book.accept(jo)?.flashId)
        assertNull(book.pending(jo))
        assertEquals(jo, book.active()?.first)
        now += 600_001
        assertNull(book.active())
    }

    @Test fun `their stop ends the flash`() {
        book.onAsk(jo, ask()); book.accept(jo)
        assertTrue(book.onStop(jo, "f1"))
        assertNull(book.active())
    }

    @Test fun `a stop for another flash leaves this one on`() {
        book.onAsk(jo, ask()); book.accept(jo)
        assertFalse(book.onStop(jo, "other"))
        assertEquals("f1", book.active()?.second?.flashId)
    }

    @Test fun `decline clears the prompt`() {
        book.onAsk(jo, ask())
        book.decline(jo)
        assertNull(book.pending(jo))
        assertNull(book.accept(jo))
    }

    @Test fun `ending returns the flash that was on`() {
        book.onAsk(jo, ask()); book.accept(jo)
        assertEquals("f1", book.end()?.second?.flashId)
        assertNull(book.active())
    }

    @Test fun `ending after the 10 minutes still returns the flash so the seeker is told`() {
        book.onAsk(jo, ask()); book.accept(jo)
        now += 600_001
        assertEquals("f1", book.end()?.second?.flashId)
    }

    @Test fun `accepting a second friend returns the flash it replaces`() {
        val sam = "8899aabbccddeeff"
        book.onAsk(jo, ask("f1")); book.accept(jo)
        book.onAsk(sam, ask("f2"))
        val (accepted, replaced) = book.acceptReplacing(sam, "f2")!!
        assertEquals("f2", accepted.flashId)
        assertEquals(jo to "f1", replaced?.let { it.first to it.second.flashId })
    }

    @Test fun `accept needs the flash id of the pending ask`() {
        book.onAsk(jo, ask("f1"))
        assertNull(book.acceptReplacing(jo, "other"))
        assertEquals("f1", book.pending(jo)?.flashId)
    }

    @Test fun `a stop for an older ask leaves the newer prompt`() {
        book.onAsk(jo, ask("f2"))
        assertFalse(book.onStop(jo, "f1"))
        assertEquals("f2", book.pending(jo)?.flashId)
        assertFalse(book.stopClearsPrompt(jo, "f1"))
    }

    // 1.7.5: the ask rings like a call; after 2 minutes it is no longer waiting, so the call screen goes.
    @Test fun `an unanswered ask stops waiting after two minutes`() {
        book.onAsk(jo, ask())
        now += RingBook.FRESH_MS - 1
        org.junit.Assert.assertNotNull(book.pending(jo))
        now += 2
        org.junit.Assert.assertNull(book.pending(jo))
        org.junit.Assert.assertNull(book.accept(jo))
    }
}
