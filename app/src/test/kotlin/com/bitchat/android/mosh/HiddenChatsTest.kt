package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.8 (W5.2): "Delete chat" takes a chat off Chats until a new message; "Clear chat" keeps it there. */
class HiddenChatsTest {
    private val jo = HiddenChats.personKey("AB12CD")
    private val band = HiddenChats.groupKey("Group-1")

    @Test fun `keys tell people and groups apart and ignore case`() {
        assertEquals("p:ab12cd", jo)
        assertEquals("g:group-1", band)
    }

    @Test fun `a deleted chat with no messages is off the list`() {
        assertFalse(HiddenChats.shown(jo, hasMessages = false, hidden = setOf(jo), searching = false))
    }

    @Test fun `a chat that was only cleared stays on the list`() {
        assertTrue(HiddenChats.shown(jo, hasMessages = false, hidden = emptySet(), searching = false))
    }

    @Test fun `a new message brings a deleted chat back`() {
        assertTrue(HiddenChats.shown(jo, hasMessages = true, hidden = setOf(jo), searching = false))
    }

    @Test fun `search still finds a deleted chat, so you can write to them again`() {
        assertTrue(HiddenChats.shown(jo, hasMessages = false, hidden = setOf(jo), searching = true))
    }
}
