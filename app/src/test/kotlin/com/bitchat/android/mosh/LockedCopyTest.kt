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

    private fun clean(vararg lines: String?) =
        lines.filterNotNull().forEach { assertFalse("locked shows a place: $it", places.containsMatchIn(it)) }

    @Test fun `a ring, locked, says who and why only (board InRing)`() {
        val c = CallCopy.inRing("Ben is ringing", "\u201cWhere are you?\u201d", locked = true)
        assertEquals(CallCopy.Page("Ben is ringing", "\u201cWhere are you?\u201d", null), c)
        clean(c.title, c.sub, c.note)
    }

    @Test fun `a friend coming to me, locked and unlocked (board InComing)`() {
        val locked = CallCopy.inComing("Jo", locked = true)
        assertEquals(CallCopy.Page("Jo is coming to you", "Can you stay where you are?", null), locked)
        clean(locked.title, locked.sub, locked.note)
        assertEquals(CallCopy.Page("Jo is coming to you", "Can you stay where you are?", "Jo sees where you are for up to 15 minutes."),
            CallCopy.inComing("Jo", locked = false))
    }

    @Test fun `waiting for a friend, locked shows the name only (board Waiting)`() {
        val locked = CallCopy.waiting("Jo", away = "45 m", from = "ahead, left", locked = true)
        assertEquals(CallCopy.Page("Jo", "On the way to you", null), locked)
        clean(locked.title, locked.sub, locked.note)
        assertEquals(CallCopy.Page("Jo", "On the way to you", "45 m · Coming from ahead, left"),
            CallCopy.waiting("Jo", "45 m", "ahead, left", locked = false))
        assertEquals(CallCopy.Page("Jo", "On the way to you", "45 m"), CallCopy.waiting("Jo", "45 m", null, locked = false))
    }
}
