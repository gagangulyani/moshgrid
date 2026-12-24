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
