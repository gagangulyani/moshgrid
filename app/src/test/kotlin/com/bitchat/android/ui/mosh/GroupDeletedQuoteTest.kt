package com.bitchat.android.ui.mosh

import com.bitchat.android.mosh.Group
import com.bitchat.android.mosh.GroupMember
import com.bitchat.android.mosh.GroupMessage
import com.bitchat.android.mosh.GroupRoster
import com.bitchat.android.mosh.StoredGroupMessage
import org.junit.Assert.assertEquals
import org.junit.Test

// Synthetic keys and names only (AGENTS.md privacy rules).
class GroupDeletedQuoteTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val me = GroupMember(key('a'), "", "Ana")
    private val jo = GroupMember(key('c'), "", "Jo")
    private val roster = GroupRoster("g-1", "Camp crew", me.noiseKeyHex, 100, listOf(me, jo))

    @Test fun `a reply to a group message deleted for everyone quotes Deleted message`() {
        val g = Group(roster, messages = listOf(
            StoredGroupMessage("m-1", jo.noiseKeyHex, GroupMessage.DELETED, "", 10, 10),
            StoredGroupMessage("m-2", me.noiseKeyHex, GroupMessage.TEXT, "↩ Jo: main stage at 4?\nyes", 20, 20)))
        val q = groupQuotes(g, me.noiseKeyHex).getValue(me.noiseKeyHex + "m-2")
        assertEquals("Deleted message", q.snippet)
        assertEquals("Jo", q.name)
        assertEquals(jo.noiseKeyHex + "m-1", q.targetId)
        assertEquals("yes", q.body)
    }
}
