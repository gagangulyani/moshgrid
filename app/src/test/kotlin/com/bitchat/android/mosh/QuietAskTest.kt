package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.6 (board QuietAsk): ask the friends who were near Jo's last place, with a normal chat message. Synthetic places. */
class QuietAskTest {
    private val min = 60_000L
    private val now = 1_000_000_000L
    private fun north(m: Double, at: Long = now - 2 * min) = LocationUpdate(0.5 + m / 111_195.0, 0.25, 5f, at, 50)
    private val me = north(0.0, now)
    private val joLast = north(210.0, now - 40 * min)
    private fun f(id: String, name: String) = Friend(id, "k$id", name, FriendStatus.FRIEND)
    private val friends = listOf(f("pPriya", "Priya"), f("pBen", "Ben"), f("pSam", "Sam"), f("pKai", "Kai"), f("pJo", "Jo"),
        Friend("pTess", "kTess", "Tess", FriendStatus.WAITING_FOR_THEM))
    private val places = mapOf(
        "pPriya" to north(240.5),          // 30 m from Jo
        "pBen" to north(5.0),              // next to me
        "pSam" to north(300.5),            // 90 m from Jo
        "pKai" to north(900.5),            // far
        "pJo" to joLast,
        "pTess" to north(210.0),
    )

    private fun rows() = QuietAsk.rows("pJo", joLast, friends, places, me, now)

    @Test fun `who's listed: mutual friends with a recent place, not Jo, nearest to Jo first`() {
        assertEquals(listOf("Priya", "Sam", "Ben", "Kai"), rows().map { it.name })
        val old = places + ("pSam" to north(300.0, now - 3 * 3_600_000L))
        assertFalse("an old place isn't listed", QuietAsk.rows("pJo", joLast, friends, old, me, now).any { it.name == "Sam" })
    }

    @Test fun `who's ticked: within 200 m of Jo, not someone with me`() {
        val r = rows().associateBy { it.name }
        assertTrue(r.getValue("Priya").ticked); assertTrue(r.getValue("Sam").ticked)
        assertFalse(r.getValue("Ben").ticked); assertFalse(r.getValue("Kai").ticked)
        assertEquals("Was 30 m from Jo", r.getValue("Priya").line)
        assertEquals("Was 90 m from Jo", r.getValue("Sam").line)
        assertEquals("With you", r.getValue("Ben").line)
        assertEquals("Was 690 m from Jo", r.getValue("Kai").line)
    }

    @Test fun `the words they get, and the button`() {
        assertEquals("Have you seen Jo? Last place was by the bar, 40 min ago.", QuietAsk.text("Jo", "by the bar", 40))
        assertEquals("Have you seen Jo? Their phone went quiet 40 min ago.", QuietAsk.text("Jo", null, 40))
        assertEquals("Have you seen Jo? Their phone went quiet 2 h ago.", QuietAsk.text("Jo", null, 125))
        assertEquals("Have you seen Jo? Their phone has gone quiet.", QuietAsk.text("Jo", null, null))
        assertEquals("Ask Priya and Sam", QuietAsk.button(listOf("Priya", "Sam")))
        assertEquals("Ask Priya, Sam and Ben", QuietAsk.button(listOf("Priya", "Sam", "Ben")))
        assertEquals("Ask", QuietAsk.button(emptyList()))
    }

    @Test fun `nobody near`() {
        val far = places.mapValues { (k, v) -> if (k == "pJo") v else north(5_000.0) }
        val r = QuietAsk.rows("pJo", joLast, friends, far, me, now)
        assertTrue(r.none { it.ticked })
        assertTrue(QuietAsk.rows("pJo", joLast, listOf(f("pJo", "Jo")), places, me, now).isEmpty())
    }

    @Test fun `without Jo's last place nobody is ticked and no distance is said`() {
        val r = QuietAsk.rows("pJo", null, friends, places, me, now)
        assertTrue(r.none { it.ticked })
        assertEquals("With you", r.first { it.name == "Ben" }.line)
        assertEquals(null, r.first { it.name == "Priya" }.line)
    }
}
