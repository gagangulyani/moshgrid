package com.bitchat.android.mosh

import com.bitchat.android.mosh.FindActions.Do
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/** The arrow page's one big button and the row under it (boards FindJo … FindCompass, FindHelp, FindMapJo). */
class FindActionsTest {
    private val now = 1_800_000_000_000L
    private fun mine(state: Int) = FindSessionBook.Mine("s1", state, now - 5_000)
    private fun st(name: String = "Jo", ageMs: Long? = 60_000L) = FindActions.State(name, locationAgeMs = ageMs)
    private fun main(s: FindActions.State) = FindActions.of(s).main?.label
    private fun row(s: FindActions.State) = FindActions.of(s).row.map { it.label }

    @Test fun `idle, tell them I'm coming, then ring, message, map`() {
        assertEquals("Tell Jo I'm coming", main(st()))
        assertEquals(listOf("Ring", "Message", "Map"), row(st()))
    }

    @Test fun `telling and accepted, Stop`() {
        assertEquals("Stop", main(st().copy(ask = mine(FindSessionBook.Mine.ASKING))))
        assertEquals(Do.STOP, FindActions.of(st().copy(ask = mine(FindSessionBook.Mine.STAYING))).main?.action)
        assertEquals(listOf("Ring", "Message", "Map"), row(st().copy(ask = mine(FindSessionBook.Mine.STAYING))))
    }

    @Test fun `not now, message them, and offer to meet`() {
        val s = st().copy(ask = mine(FindSessionBook.Mine.NOT_NOW))
        assertEquals("Message Jo", main(s))
        assertEquals(listOf("Ring", "Meet me here", "Map"), row(s))
    }

    @Test fun `under 20 m, light up their phone, and turn it off once lit`() {
        assertEquals("Light up Jo's phone", main(st().copy(close = true)))
        assertEquals("Light up Jo's phone", main(st().copy(close = true, ask = mine(FindSessionBook.Mine.STAYING))))
        assertEquals("Turn off the light", main(st().copy(close = true, lightOn = true)))
    }

    @Test fun `an old place, ask for a new one`() {
        assertEquals("Ask Sam for a new place", main(st("Sam", ageMs = 12 * 60_000L)))
        assertEquals("Tell Sam I'm coming", main(st("Sam", ageMs = 10 * 60_000L)))
        assertEquals("12 min ago, so Sam may have moved", FindActions.staleLine("Sam", 12 * 60_000L))
    }

    @Test fun `no place yet, ask them, or ring them`() {
        val a = FindActions.of(st("Sam", ageMs = null))
        assertEquals("Ask Sam", a.main?.label)
        assertEquals(listOf("Ring Sam"), a.row.map { it.label })
    }

    @Test fun `their Help is on, I'm on my way, then nothing to tap once said`() {
        val s = st("Priya").copy(theirHelp = true)
        assertEquals("I'm on my way", main(s))
        assertEquals(listOf("Call 112", "Message", "Map"), row(s))
        assertNull(FindActions.of(s.copy(coming = true)).main)
        // Help outranks an old place and being close: their phone must stay silent.
        assertEquals("I'm on my way", main(s.copy(close = true, locationAgeMs = 30 * 60_000L)))
    }

    @Test fun `compass unsure, use the map`() {
        val s = st().copy(compassUnsure = true)
        assertEquals("Use the map", main(s))
        assertEquals(listOf("Ring", "Message"), row(s))
        // On the map the compass doesn't matter.
        assertEquals("Tell Jo I'm coming", main(s.copy(onMap = true)))
    }

    @Test fun `on the map the row's last button goes back to the compass`() {
        assertEquals(listOf("Ring", "Message", "Compass"), row(st().copy(onMap = true)))
    }

    @Test fun `a minute into telling, Ring rings again as a new search`() {
        val s = st().copy(ask = mine(FindSessionBook.Mine.ASKING), canRingAgain = true)
        assertEquals(Do.RING_AGAIN, FindActions.of(s).row.first().action)
        assertEquals("Ring", FindActions.of(s).row.first().label)
        assertEquals(Do.RING, FindActions.of(s.copy(canRingAgain = false)).row.first().action)
    }

    @Test fun `when I can't tell them (I'm staying put for them), message them`() {
        assertEquals("Message Jo", main(st().copy(canTell = false)))
    }

    @Test fun `the line under the name`() {
        assertEquals("Direction isn't sure yet", FindActions.headLine(st().copy(compassUnsure = true), null, now))
        assertEquals("Needs help · look for red cap", FindActions.headLine(st().copy(theirHelp = true), "Red cap", now))
        assertEquals("Needs help", FindActions.headLine(st().copy(theirHelp = true), null, now))
        // Board HelpGoing, without "Can't make it" (1.9.1): once I said I'm on my way, the line says so.
        assertEquals("You told Jo you're coming", FindActions.headLine(st().copy(theirHelp = true, coming = true), "Red cap", now))
        assertEquals("Jo is waiting for you", FindActions.headLine(st().copy(ask = mine(FindSessionBook.Mine.STAYING)), null, now))
        assertNull(FindActions.headLine(st(), null, now))
    }

    @Test fun `close by Bluetooth with no place yet, light up their phone, then ring or message, no map`() {
        val s = st("Sam", ageMs = null).copy(close = true)
        assertEquals("Light up Sam's phone", main(s))
        assertEquals(listOf("Ring", "Message"), row(s))
    }

    @Test fun `close by Bluetooth wins over an old place`() {
        assertTrue(FindActions.closeFor(closeRange = true, gpsClose = false, stale = true))
        assertTrue(FindActions.closeFor(closeRange = false, gpsClose = true, stale = false))
        assertFalse(FindActions.closeFor(closeRange = false, gpsClose = true, stale = true))
        assertEquals("Light up Sam's phone", main(st("Sam", ageMs = 30 * 60_000L).copy(close = true)))
    }

    @Test fun `their Help with no place yet has no map button`() {
        assertEquals(listOf("Call 112", "Message"), row(st("Priya", ageMs = null).copy(theirHelp = true)))
    }

    // Board Waiting: Jo is coming to me and I'm staying put.
    @Test fun `staying put for them, I had to move, then ring, message, light up`() {
        val s = st().copy(findingMe = true)
        assertEquals(Do.MOVED, FindActions.of(s).main?.action)
        assertEquals("I had to move", main(s))
        assertEquals(listOf("Ring", "Message", "Light up"), row(s))
        assertEquals("On the way to you", FindActions.headLine(s, null, now))
        assertEquals("I had to move", FindActions.MOVED_TEXT)
    }

    @Test fun `while Jo comes to me the arrow page says where Jo comes from (board Waiting)`() {
        assertEquals("Coming from ahead, slightly left", FindActions.wayLine("ahead, slightly left", findingMe = true))
        assertEquals("Ahead, slightly left", FindActions.wayLine("ahead, slightly left", findingMe = false))
    }

    @Test fun `a quiet friend's arrow page offers Look for, which opens the quiet page (8_1)`() {
        val quiet = FindActions.State("Jo", locationAgeMs = 40 * 60_000L, quiet = true)
        assertEquals(FindActions.Button(FindActions.Do.LOOK_FOR, "Look for Jo"), FindActions.of(quiet).main)
        assertEquals("their Help comes first", FindActions.Do.ON_MY_WAY, FindActions.of(quiet.copy(theirHelp = true)).main?.action)
        assertEquals("close by Bluetooth: they're right here", FindActions.Do.LIGHT, FindActions.of(quiet.copy(close = true)).main?.action)
        assertEquals("not quiet: as before", FindActions.Do.ASK_PLACE, FindActions.of(quiet.copy(quiet = false)).main?.action)
    }
}
