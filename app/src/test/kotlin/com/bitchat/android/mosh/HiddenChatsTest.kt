package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.8 (W5.2) keys of chats deleted from Chats. 1.9 (R1) shows them all again; the keys stay readable. */
class HiddenChatsTest {
    private val jo = HiddenChats.personKey("AB12CD")
    private val band = HiddenChats.groupKey("Group-1")

    @Test fun `keys tell people and groups apart and ignore case`() {
        assertEquals("p:ab12cd", jo)
        assertEquals("g:group-1", band)
    }
}
