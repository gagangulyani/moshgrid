package com.bitchat.android.ui.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9 Chats (boards Main, ChatsMany): search and chips only for long lists, and short plain row lines. */
class ChatsListRulesTest {
    @Test fun `search and chips show from 11 rows, not at 10`() {
        assertFalse(ChatsListRules.searchShown(0))
        assertFalse(ChatsListRules.searchShown(10))
        assertTrue(ChatsListRules.searchShown(11))
    }

    @Test fun `the chips are All, Unread and Groups, with no Close by`() {
        assertEquals(listOf("All", "Unread", "Groups"), ChatsListRules.Chip.entries.map { it.label })
    }

    @Test fun `each chip keeps its rows`() {
        assertTrue(ChatsListRules.keeps(ChatsListRules.Chip.ALL, unread = 0, isGroup = false))
        assertTrue(ChatsListRules.keeps(ChatsListRules.Chip.UNREAD, unread = 2, isGroup = false))
        assertFalse(ChatsListRules.keeps(ChatsListRules.Chip.UNREAD, unread = 0, isGroup = true))
        assertTrue(ChatsListRules.keeps(ChatsListRules.Chip.GROUPS, unread = 0, isGroup = true))
        assertFalse(ChatsListRules.keeps(ChatsListRules.Chip.GROUPS, unread = 3, isGroup = false))
    }

    @Test fun `a friend with no messages yet says tap to say hi`() {
        assertEquals("Tap to say hi", ChatsListRules.emptyLine("Sam", isGroup = false, mutual = true))
    }

    @Test fun `a friend who hasn't added me back names them`() {
        assertEquals("Waiting for Kai to accept", ChatsListRules.emptyLine("Kai", isGroup = false, mutual = false))
    }

    // Board Added (task 6.3): the row of someone I just scanned or asked.
    @Test fun `just added says so in the row`() {
        assertEquals("Added. Waiting for Maya to accept", ChatsListRules.emptyLine("Maya", isGroup = false, mutual = false, justAdded = true))
        assertEquals("Added. Say hi!", ChatsListRules.emptyLine("Maya", isGroup = false, mutual = true, justAdded = true))
    }

    @Test fun `a group with no messages`() {
        assertEquals("Group made. Say hi.", ChatsListRules.emptyLine("Camp crew", isGroup = true, mutual = true))
        assertEquals("You're no longer in this group", ChatsListRules.emptyLine("Camp crew", isGroup = true, mutual = false))
    }

    @Test fun `below 11 rows a query or chip left over from a long list filters nothing (R1 keeps hidden chats too)`() {
        assertTrue(ChatsListRules.shown(rows = 4, query = "zz", chip = ChatsListRules.Chip.GROUPS, name = "Jo", unread = 0, isGroup = false))
    }

    @Test fun `from 11 rows the query and chip filter`() {
        assertTrue(ChatsListRules.shown(rows = 11, query = "jo", chip = ChatsListRules.Chip.ALL, name = "Jo", unread = 0, isGroup = false))
        assertFalse(ChatsListRules.shown(rows = 11, query = "pri", chip = ChatsListRules.Chip.ALL, name = "Jo", unread = 0, isGroup = false))
        assertFalse(ChatsListRules.shown(rows = 11, query = "", chip = ChatsListRules.Chip.UNREAD, name = "Jo", unread = 0, isGroup = false))
    }

    @Test fun `the list index of a row counts the header, banners, and search with its chips when shown`() {
        assertEquals(2, ChatsListRules.listIndex(rowIndex = 0, searching = false))
        assertEquals(9, ChatsListRules.listIndex(rowIndex = 5, searching = true))
        assertEquals(-1, ChatsListRules.listIndex(rowIndex = -1, searching = true))
    }
}
