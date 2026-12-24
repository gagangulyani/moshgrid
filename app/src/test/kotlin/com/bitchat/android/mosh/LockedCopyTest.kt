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
        assertEquals(HelpCopy.InHelp("Priya needs help", "64 m away", "Look for red cap"),
            HelpCopy.inHelp("Priya", false, "64 m", false, 1, "Red cap"))
        assertEquals("64 m away · heard 7 min ago", HelpCopy.inHelp("Priya", false, "64 m", false, 7, "").sub)
        assertEquals("No place came with it", HelpCopy.inHelp("Priya", false, null, true, 0, "").sub)
        assertNull(HelpCopy.inHelp("Priya", false, null, false, 0, " ").note)
        assertEquals("Look for DJ booth", HelpCopy.inHelp("Priya", false, null, false, 0, "DJ booth").note)
        // Board InHelp: "64 m away, ahead of you" once a direction is known; "Look for a red cap" has no colon.
        assertEquals("64 m away, ahead of you", HelpCopy.inHelp("Priya", false, "64 m", false, 0, "", from = "ahead of you").sub)
        assertEquals("64 m away, ahead of you · heard 7 min ago", HelpCopy.inHelp("Priya", false, "64 m", false, 7, "", from = "ahead of you").sub)
        assertEquals("Unlock to see where", HelpCopy.inHelp("Priya", true, "64 m", false, 0, "", from = "ahead of you").sub)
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

    @Test fun `every phone notification's lock screen version names nobody and says no place (4_1)`() {
        val n = "Priya"
        listOf(NoteCopy.help(n, "Red cap by the left bar", false), NoteCopy.helpStopped(n), NoteCopy.helpEnded(n), NoteCopy.coming(n),
            NoteCopy.finding(n), NoteCopy.staying(n), NoteCopy.flash(n), NoteCopy.meet(n, "Big tree", "90 m"),
            NoteCopy.group("Camp crew", n, "by the bar", 2), NoteCopy.request(n, true), NoteCopy.accepted(n),
            NoteCopy.ring(listOf(n), "Camp crew: Meet up now"), NoteCopy.service(3, true, listOf(n)), NoteCopy.news("Gates open"),
            NoteCopy.back(n, "210 m")).forEach { c ->
            listOfNotNull(c.publicTitle, c.publicText).forEach {
                assertFalse("locked shows a name: $it", it.contains(n))
                assertFalse("locked shows a place: $it", places.containsMatchIn(it))
                assertFalse("locked shows a note or group: $it", it.contains("Red cap") || it.contains("Big tree") || it.contains("Camp crew"))
            }
        }
    }

    @Test fun `the found ring, locked, says only who (8_4)`() {
        for (r in LookingFor.Route.entries) {
            val p = FoundCopy.page("Jo", r, "30 m", locked = true)
            listOf(p.title, p.sub).forEach { assertFalse("locked shows a place: $it", places.containsMatchIn(it)) }
            val n = FoundCopy.note("Jo", r, "30 m")
            listOfNotNull(n.publicTitle, n.publicText).forEach { assertFalse(it.contains("Jo") || places.containsMatchIn(it)) }
        }
    }
}
