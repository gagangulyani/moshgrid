package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who the Find page draws, with which words (boards Find, FindMissing, FindNeedsHelp). Synthetic point 0.5,0.25. */
class FindFacesTest {
    private val now = 1_800_000_000_000L
    private val me = LocationUpdate(0.5, 0.25, 5f, now, 80)
    private fun friend(name: String, status: FriendStatus = FriendStatus.FRIEND) = Friend("p$name", "k$name", name, status)
    /** [north] and [east] in metres from me, [ageMs] old. */
    private fun at(north: Double, east: Double, ageMs: Long = 60_000L) =
        LocationUpdate(0.5 + north / 111_320.0, 0.25 + east / (111_320.0 * Math.cos(Math.toRadians(0.5))), 6f, now - ageMs, 70)

    private val priya = friend("Priya"); private val jo = friend("Jo"); private val sam = friend("Sam")
    private val kai = friend("Kai", FriendStatus.WAITING_FOR_THEM); private val ben = friend("Ben")
    private val locations = mapOf(
        "pPriya" to at(59.0, 25.0), "pJo" to at(-110.0, 70.0, 180_000L), "pSam" to at(219.0, -219.0, 12 * 60_000L), "pBen" to at(2.0, 0.0),
    )

    @Test fun `labels are name and distance, as on the board`() {
        val f = FindFaces.of(listOf(priya, jo, sam, kai, ben), locations, emptySet(), now, me)
        assertEquals(listOf("Priya · 64 m", "Jo · 130 m", "Sam · 309 m"), f.faces.map { it.label })
    }

    @Test fun `an old place stays on the compass, faded`() {
        val f = FindFaces.of(listOf(sam), locations, emptySet(), now, me)
        assertTrue(f.faces.single().stale)
        assertEquals(false, FindFaces.of(listOf(priya), locations, emptySet(), now, me).faces.single().stale)
    }

    @Test fun `a friend in the same spot is with you, not a dot`() {
        val f = FindFaces.of(listOf(priya, ben), locations, emptySet(), now, me)
        assertEquals(listOf("Ben is with you"), f.withYou.map { it.label })
        assertEquals(listOf("pPriya"), f.faces.map { it.peerID })
    }

    @Test fun `Bluetooth next to you is with you, even with an old place or none`() {
        val f = FindFaces.of(listOf(jo, friend("Lo")), locations, setOf("pJo", "pLo"), now, me)
        assertEquals(listOf("Jo is with you", "Lo is with you"), f.withYou.map { it.label })
        assertTrue(f.faces.isEmpty() && f.missing.isEmpty())
    }

    @Test fun `someone who hasn't accepted isn't showing`() {
        val f = FindFaces.of(listOf(priya, kai), locations, emptySet(), now, me)
        assertEquals("Kai isn't showing", f.missingLine)
        assertEquals(listOf("pKai"), f.missing.map { it.peerID })
    }

    @Test fun `the line counts when several aren't showing`() {
        val two = FindFaces.of(listOf(kai, friend("Lo")), emptyMap(), emptySet(), now, me)
        assertEquals("Kai and Lo aren't showing", two.missingLine)
        val three = FindFaces.of(listOf(kai, friend("Lo"), friend("Mo")), emptyMap(), emptySet(), now, me)
        assertEquals("3 friends aren't showing", three.missingLine)
        assertNull(FindFaces.of(listOf(priya), locations, emptySet(), now, me).missingLine)
    }

    @Test fun `a friend who needs help says so instead of a distance, and is never just with you`() {
        val f = FindFaces.of(listOf(priya, ben), locations, emptySet(), now, me, help = setOf("pPriya", "pBen"))
        assertEquals(listOf("Priya needs help", "Ben needs help"), f.faces.map { it.label })
        assertTrue(f.faces.all { it.help } && f.withYou.isEmpty())
    }

    @Test fun `people who aren't friends are left out`() {
        val f = FindFaces.of(listOf(friend("Zed", FriendStatus.NOT_FRIEND)), emptyMap(), emptySet(), now, me)
        assertTrue(f.faces.isEmpty() && f.missing.isEmpty() && f.withYou.isEmpty())
    }

    @Test fun `without my own place nobody is drawn, but Bluetooth still says who is with you`() {
        val f = FindFaces.of(listOf(priya, ben), locations, setOf("pBen"), now, null)
        assertTrue(f.faces.isEmpty())
        assertEquals(listOf("Ben is with you"), f.withYou.map { it.label })
    }

    // 2.3 (board FindMissing): why each one isn't showing, and the sheet's button.
    private fun why(f: Friend, l: LocationUpdate?, heardAgoMs: Long?) = FindFaces.of(listOf(f), listOfNotNull(l?.let { f.peerID to it }).toMap(),
        emptySet(), now, me, lastHeard = heardAgoMs?.let { mapOf(f.peerID to now - it) } ?: emptyMap()).missing.single()

    @Test fun `waiting for them to accept, send the link again`() {
        val m = why(kai, null, null)
        assertEquals(FindFaces.Why.WAITING, m.why)
        assertEquals("Hasn't accepted yet", m.line(now))
        assertEquals("Send your link again", m.action)
    }

    @Test fun `heard lately but their place is over an hour old, they stopped sharing, nothing to tap`() {
        val m = why(friend("Kai"), at(10.0, 10.0, 2 * 3_600_000L), 2 * 60_000L)
        assertEquals(FindFaces.Why.PAUSED, m.why)
        assertEquals("Kai stopped sharing where they are", m.line(now))
        assertNull(m.action)
    }

    @Test fun `nothing heard for 15 minutes, quiet, look for them (Phase 8)`() {
        val m = why(friend("Kai"), at(10.0, 10.0, 2 * 3_600_000L), 25 * 60_000L)
        assertEquals(FindFaces.Why.QUIET, m.why)
        assertEquals("Nothing heard for 25 min", m.line(now))
        assertEquals("Look for Kai", m.action)
        assertEquals("Nothing heard for 2 h", why(friend("Kai"), null, 2 * 3_600_000L + 60_000L).line(now))
    }

    @Test fun `never a place, ask them`() {
        val heard = why(friend("Kai"), null, 60_000L)
        assertEquals(FindFaces.Why.NO_PLACE, heard.why)
        assertEquals("No place from Kai yet", heard.line(now))
        assertEquals("Ask Kai", heard.action)
        assertEquals(FindFaces.Why.NO_PLACE, why(friend("Kai"), null, null).why)
    }

    @Test fun `a place under an hour old keeps them on the compass, quiet or not`() {
        val f = FindFaces.of(listOf(friend("Kai")), mapOf("pKai" to at(10.0, 40.0, 50 * 60_000L)), emptySet(), now, me,
            lastHeard = mapOf("pKai" to now - 50 * 60_000L))
        assertEquals(1, f.faces.size)
        assertTrue(f.missing.isEmpty())
    }
}
