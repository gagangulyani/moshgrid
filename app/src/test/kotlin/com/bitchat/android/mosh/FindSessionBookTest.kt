package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Both sides of a search (1.7.5): who asked me to stay put, until when, and what my own asks got back. */
class FindSessionBookTest {
    private var now = 1_700_000_000_000L
    private val book = FindSessionBook { now }
    private val jo = "0011223344556677"
    private fun s(kind: Int, id: String = "s1", at: Long = now) = FindSession(id, kind, at)

    @Test fun `a fresh ask prompts once, an old or repeated one does nothing`() {
        assertTrue(book.onAsk(jo, s(FindSession.START)))
        assertFalse(book.onAsk(jo, s(FindSession.START)))
        assertFalse(book.onAsk(jo, s(FindSession.START, id = "old", at = now - RingBook.FRESH_MS - 1)))
    }

    @Test fun `staying put sends fast for 15 minutes, then stops by itself`() {
        book.onAsk(jo, s(FindSession.START))
        assertEquals("s1", book.accept(jo)?.sessionId)
        assertEquals(listOf(jo), book.seekers())
        assertEquals(now + FindSessionBook.MAX_MS, book.beingFoundUntil())
        now += FindSessionBook.MAX_MS
        assertTrue(book.seekers().isEmpty())
        assertEquals(0L, book.beingFoundUntil())
    }

    @Test fun `found or stop from the seeker ends it`() {
        book.onAsk(jo, s(FindSession.START)); book.accept(jo)
        assertTrue(book.onEnd(jo, "s1"))
        assertTrue(book.seekers().isEmpty())
        assertFalse(book.onEnd(jo, "s1"))
    }

    @Test fun `an end for an older search does not end a newer one`() {
        book.onAsk(jo, s(FindSession.START, id = "s2")); book.accept(jo)
        assertFalse(book.onEnd(jo, "s1"))
        assertEquals(listOf(jo), book.seekers())
    }

    @Test fun `not now forgets the ask, and a stop that came first blocks a late ask`() {
        book.onAsk(jo, s(FindSession.START)); assertEquals("s1", book.decline(jo)?.sessionId)
        assertNull(book.accept(jo))
        book.onEnd(jo, "s9")
        assertFalse(book.onAsk(jo, s(FindSession.START, id = "s9")))
    }

    @Test fun `an ask unanswered for two minutes can no longer be accepted`() {
        book.onAsk(jo, s(FindSession.START))
        now += RingBook.FRESH_MS + 1
        assertNull(book.accept(jo))
    }

    @Test fun `my own ask - waiting, then their answer`() {
        val id = book.startMine(jo)
        assertEquals(FindSessionBook.Mine.ASKING, book.mine(jo)?.state)
        book.onAnswer(jo, s(FindSession.ACCEPTED, id = id))
        assertEquals(FindSessionBook.Mine.STAYING, book.mine(jo)?.state)
        book.onAnswer(jo, s(FindSession.NOT_NOW, id = "other"))
        assertEquals(FindSessionBook.Mine.STAYING, book.mine(jo)?.state)
        assertEquals(id, book.endMine(jo)?.sessionId)
        assertNull(book.mine(jo))
    }

    @Test fun `opening Find again on the same friend reuses the search`() {
        val id = book.startMine(jo)
        assertEquals(id, book.startMine(jo))
    }

    // 1.7.7: the ringing "Jo is looking for you" screen stays only while the ask waits for an answer.
    @Test fun `an ask is pending until answered, ended or old`() {
        book.onAsk(jo, s(FindSession.START))
        assertEquals("s1", book.pendingAsk(jo))
        book.decline(jo)
        assertNull(book.pendingAsk(jo))
        book.onAsk(jo, s(FindSession.START, id = "s2"))
        now += RingBook.FRESH_MS + 1
        assertNull(book.pendingAsk(jo))
    }

    @Test fun `a seeker I'm staying put for is not someone I need to ask back`() {
        book.onAsk(jo, s(FindSession.START))
        assertFalse(book.isFindingMe(jo))
        book.accept(jo)
        assertTrue(book.isFindingMe(jo))
    }

    // 1.7.7: while I'm finding Jo, my fixes go to Jo too, so their lit-up screen shows where I am.
    @Test fun `the friends I'm finding are listed until I leave`() {
        book.startMine(jo)
        assertEquals(listOf(jo), book.finding())
        book.endMine(jo)
        assertEquals(emptyList<String>(), book.finding())
    }
}
