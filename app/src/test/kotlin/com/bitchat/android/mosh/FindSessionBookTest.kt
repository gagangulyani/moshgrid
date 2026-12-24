package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals(FindSessionBook.Ask.ALERT, book.onAsk(jo, s(FindSession.START)))
        assertEquals(FindSessionBook.Ask.REPEAT, book.onAsk(jo, s(FindSession.START)))
        assertEquals(FindSessionBook.Ask.IGNORE, book.onAsk(jo, s(FindSession.START, id = "old", at = now - RingBook.FRESH_MS - 1)))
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
        assertEquals(FindSessionBook.Ask.IGNORE, book.onAsk(jo, s(FindSession.START, id = "s9")))
    }

    // 1.8: the ask lives as long as their search can (15 min), not 2 min, with no repeat needed.
    @Test fun `an ask can be accepted for the length of a search, not after`() {
        book.onAsk(jo, s(FindSession.START))
        now += RingBook.FRESH_MS + 1
        assertEquals("s1", book.pendingAsk(jo))
        assertEquals(now - RingBook.FRESH_MS - 1 + FindSessionBook.MAX_MS, book.askUntil(jo))
        now += FindSessionBook.MAX_MS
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
        now += FindSessionBook.MAX_MS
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

    // 1.8 (W3): the friend's side.

    @Test fun `a late copy does not use up the search, a fresh copy of it still alerts`() {
        assertEquals(FindSessionBook.Ask.IGNORE, book.onAsk(jo, s(FindSession.START, at = now - RingBook.FRESH_MS - 1)))
        assertEquals(FindSessionBook.Ask.ALERT, book.onAsk(jo, s(FindSession.START)))
    }

    @Test fun `a repeated start keeps the ask answerable without alerting again`() {
        assertEquals(FindSessionBook.Ask.ALERT, book.onAsk(jo, s(FindSession.START)))
        val until = book.askUntil(jo)
        now += RingBook.FRESH_MS + 1
        assertEquals(FindSessionBook.Ask.REPEAT, book.onAsk(jo, s(FindSession.START)))
        assertEquals(until, book.askUntil(jo))
        assertEquals("s1", book.accept(jo)?.sessionId)
    }

    @Test fun `a repeat of an older search does not replace the newer ask`() {
        book.onAsk(jo, s(FindSession.START, id = "s1"))
        book.onAsk(jo, s(FindSession.START, id = "s2"))
        assertEquals(FindSessionBook.Ask.REPEAT, book.onAsk(jo, s(FindSession.START, id = "s1")))
        assertEquals("s2", book.pendingAsk(jo))
    }

    @Test fun `the ask belongs to one search, so a late stop for another leaves it`() {
        book.onAsk(jo, s(FindSession.START, id = "s2"))
        assertFalse(book.isAsk(jo, "s1"))
        assertTrue(book.isAsk(jo, "s2"))
        book.onEnd(jo, "s1")
        assertEquals("s2", book.pendingAsk(jo))
    }

    // 1.8 (W3): the seeker's side. Sends at 0, 5, 15, 30 ... 120 s, then every minute; internet at most once a minute.

    private fun dueAt(atS: Long): FindSessionBook.Send? { now = t0 + atS * 1000; return book.due().singleOrNull() }
    private var t0 = 0L

    @Test fun `my ask goes again and again until their phone says it got it`() {
        t0 = now
        val id = book.startMine(jo)
        val first = dueAt(0)!!
        assertEquals(FindSession(id, FindSession.START, t0), first.session)
        assertTrue(first.withInternet)
        assertNull(dueAt(4))
        val second = dueAt(5)!!
        assertFalse(second.withInternet)
        assertEquals(t0 + 5_000, second.session.atMs)
        assertEquals(id, second.session.sessionId)
        assertNull(dueAt(14))
        assertFalse(dueAt(15)!!.withInternet)
        assertFalse(dueAt(30)!!.withInternet)
        assertFalse(dueAt(45)!!.withInternet)
        assertTrue(dueAt(60)!!.withInternet)
        book.onAnswer(jo, s(FindSession.RECEIVED, id = id))
        assertNull(dueAt(75))
        assertEquals(FindSessionBook.Mine.ASKING, book.mine(jo)?.state)
        assertTrue(book.mine(jo)!!.reachedAtMs > 0)
    }

    @Test fun `after two minutes once a minute, and a missed slot sends once, not a burst`() {
        t0 = now
        book.startMine(jo)
        listOf(0L, 5, 15, 30, 45, 60, 75, 90, 105, 120).forEach { assertTrue("at $it", dueAt(it) != null) }
        assertNull(dueAt(179))
        assertTrue(dueAt(180)!!.withInternet)
        assertNotNull(dueAt(400))
        assertNull(dueAt(401))
        assertNull(dueAt(419))
        assertNotNull(dueAt(420))
    }

    @Test fun `an answer stops the resends`() {
        t0 = now
        val id = book.startMine(jo)
        dueAt(0)
        book.onAnswer(jo, s(FindSession.ACCEPTED, id = id))
        assertNull(dueAt(5))
    }

    @Test fun `the search ends by itself after 15 minutes`() {
        t0 = now
        val id = book.startMine(jo)
        dueAt(0)
        now = t0 + FindSessionBook.MAX_MS - 1
        assertTrue(book.expired().isEmpty())
        now = t0 + FindSessionBook.MAX_MS
        assertNull(book.due().singleOrNull())
        assertEquals(listOf(jo to id), book.expired().map { it.first to it.second.sessionId })
        assertNull(book.mine(jo))
    }

    @Test fun `not now ends my search for them, and opening Find again asks again`() {
        val id = book.startMine(jo)
        book.onAnswer(jo, s(FindSession.NOT_NOW, id = id))
        assertEquals(emptyList<String>(), book.finding())
        val again = book.startMine(jo)
        assertTrue(again != id)
        assertEquals(FindSessionBook.Mine.ASKING, book.mine(jo)?.state)
    }

    @Test fun `what the Finding page says`() {
        val m = FindSessionBook.Mine("s1", FindSessionBook.Mine.ASKING, now)
        // 1.9 boards FindTelling, FindTold, FindNo.
        assertEquals("Telling Jo you're coming", FindSessionBook.statusLine("Jo", m, now + 19_000))
        assertEquals("Sent to Jo", FindSessionBook.statusLine("Jo", m, now + 20_000))
        assertEquals("Jo's phone got it", FindSessionBook.statusLine("Jo", m.copy(reachedAtMs = now + 1), now + 2))
        assertEquals("Jo is waiting for you", FindSessionBook.statusLine("Jo", m.copy(state = FindSessionBook.Mine.STAYING), now))
        assertEquals("Jo can't wait there now", FindSessionBook.statusLine("Jo", m.copy(state = FindSessionBook.Mine.NOT_NOW), now))
    }

    @Test fun `ring again is offered after a minute, as a new search that rings them again`() {
        val first = book.startMine("jo")
        book.due()
        assertNull("not in the first minute", book.ringAgain("jo"))
        assertFalse(FindSessionBook.canRingAgain(book.mine("jo")!!, now + FindSessionBook.RING_AGAIN_AFTER_MS - 1))
        now += FindSessionBook.RING_AGAIN_AFTER_MS
        assertTrue(FindSessionBook.canRingAgain(book.mine("jo")!!, now))
        val again = book.ringAgain("jo")!!
        assertTrue(again != first)
        assertEquals(again, book.mine("jo")!!.sessionId)
        // Its start goes at once, under the new id.
        assertEquals(listOf(again), book.due().map { it.session.sessionId })
        // Rate-limited: not again inside the next minute.
        now += FindSessionBook.RING_AGAIN_AFTER_MS - 1
        assertNull(book.ringAgain("jo"))
    }

    @Test fun `the friend's phone alerts again for the new search`() {
        val friend = FindSessionBook { now }
        assertEquals(FindSessionBook.Ask.ALERT, friend.onAsk("me", FindSession("s1", FindSession.START, now)))
        assertEquals(FindSessionBook.Ask.REPEAT, friend.onAsk("me", FindSession("s1", FindSession.START, now)))
        assertEquals(FindSessionBook.Ask.ALERT, friend.onAsk("me", FindSession("s2", FindSession.START, now)))
        assertEquals("s2", friend.pendingAsk("me"))
    }

    @Test fun `no ring again while they stay put, or with no search`() {
        book.startMine("jo")
        book.onAnswer("jo", FindSession(book.mine("jo")!!.sessionId, FindSession.ACCEPTED, now))
        now += FindSessionBook.RING_AGAIN_AFTER_MS
        assertNull(book.ringAgain("jo"))
        assertNull(book.ringAgain("priya"))
    }
}
