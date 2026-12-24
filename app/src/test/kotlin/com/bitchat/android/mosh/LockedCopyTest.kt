package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Lock screen rule (1.9): a page drawn over the lock screen names the friend and nothing else. */
class LockedCopyTest {
    private val places = Regex("\\d+\\s?(m|km)\\b|ahead|behind|left|right|north|south|east|west|min ago", RegexOption.IGNORE_CASE)

    @Test fun `a friend's Help, locked, says only who (board InHelpLocked)`() {
        val c = HelpCopy.inHelp("Priya", locked = true, away = "64 m", noPlace = false, minsAgo = 7, note = "Red cap by the left bar")
        assertEquals(HelpCopy.InHelp("Priya needs help", "Unlock to see where", null), c)
        listOfNotNull(c.title, c.sub).forEach { assertFalse("locked shows a place: $it", places.containsMatchIn(it)) }
        assertNull(c.note)
        assertEquals(c, HelpCopy.inHelp("Priya", true, null, noPlace = true, minsAgo = 0, note = ""))
    }

    @Test fun `unlocked, how far and what to look for (board InHelp)`() {
        assertEquals(HelpCopy.InHelp("Priya needs help", "64 m away", "Look for: red cap"),
            HelpCopy.inHelp("Priya", false, "64 m", false, 1, "Red cap"))
        assertEquals("64 m away · heard 7 min ago", HelpCopy.inHelp("Priya", false, "64 m", false, 7, "").sub)
        assertEquals("No place came with it", HelpCopy.inHelp("Priya", false, null, true, 0, "").sub)
        assertNull(HelpCopy.inHelp("Priya", false, null, false, 0, " ").note)
        assertEquals("Look for: DJ booth", HelpCopy.inHelp("Priya", false, null, false, 0, "DJ booth").note)
    }
}
