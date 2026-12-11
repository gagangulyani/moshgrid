package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic keys and names only (AGENTS.md privacy rules).
class GroupDeleteTest {
    private fun key(c: Char) = c.toString().repeat(64)
    private val me = GroupMember(key('a'), key('1'), "Ana")
    private val priya = GroupMember(key('b'), key('2'), "Priya")
    private val jo = GroupMember(key('c'), "", "Jo")
    private val roster = GroupRoster("g-1", "Camp crew", priya.noiseKeyHex, 100, listOf(priya, me, jo))
    private fun text(id: String, body: String = "main stage at 4?") = GroupMessage("g-1", id, GroupMessage.TEXT, body, 10)
    private fun del(id: String, target: String) = GroupMessage("g-1", id, GroupMessage.DELETE, target, 20)

    private fun store(meKey: GroupMember = me) = GroupStore({ meKey.noiseKeyHex }).also { it.applyRoster(priya.noiseKeyHex, true, roster) }
    private fun GroupStore.msgs() = group("g-1")!!.messages

    @Test fun `Jo deletes her message, it stays in place with no text`() {
        val s = store()
        s.applyMessage(jo.noiseKeyHex, text("m-1"), 11)
        s.applyMessage(priya.noiseKeyHex, text("m-2", "ok"), 12)
        assertTrue(s.applyMessage(jo.noiseKeyHex, del("d-1", "m-1"), 30))
        val m1 = s.msgs().first { it.id == "m-1" }
        assertEquals(GroupMessage.DELETED, m1.kind)
        assertEquals("", m1.text)
        // The visible order is unchanged; the delete itself is kept (hidden) next to it.
        assertEquals(listOf("m-1", "m-2"), s.msgs().filter { it.kind != GroupMessage.DELETE }.map { it.id })
        assertEquals(1, s.group("g-1")!!.unread) // only Priya's message is unread now
    }

    @Test fun `nobody can delete someone else's message`() {
        val s = store()
        s.applyMessage(jo.noiseKeyHex, text("m-1"), 11)
        assertFalse(s.applyMessage(priya.noiseKeyHex, del("d-1", "m-1"), 30))
        assertEquals(GroupMessage.TEXT, s.msgs().first { it.id == "m-1" }.kind)
    }

    @Test fun `a repeat of the delete is acked again`() {
        val s = store()
        s.applyMessage(jo.noiseKeyHex, text("m-1"), 11)
        s.applyMessage(jo.noiseKeyHex, del("d-1", "m-1"), 30)
        assertTrue(s.applyMessage(jo.noiseKeyHex, del("d-1", "m-1"), 31))
        assertEquals(2, s.msgs().size)
    }

    @Test fun `a delete that comes first drops the message, and the message is still acked`() {
        val s = store()
        assertTrue(s.applyMessage(jo.noiseKeyHex, del("d-1", "m-1"), 30))
        assertTrue(s.applyMessage(jo.noiseKeyHex, text("m-1"), 31))
        assertTrue(s.msgs().none { it.kind == GroupMessage.TEXT })
        assertEquals(0, s.group("g-1")!!.unread)
    }

    @Test fun `an early delete from Priya doesn't drop Jo's message`() {
        val s = store()
        s.applyMessage(priya.noiseKeyHex, del("d-1", "m-1"), 30)
        s.applyMessage(jo.noiseKeyHex, text("m-1"), 31)
        assertEquals(GroupMessage.TEXT, s.msgs().first { it.id == "m-1" && it.fromKeyHex == jo.noiseKeyHex }.kind)
    }

    @Test fun `my delete marks my message deleted and waits on everyone`() {
        val s = store()
        val mine = s.addOutgoing("g-1", "m-1", GroupMessage.TEXT, "on my way", 10)!!
        val d = s.deleteForEveryone("g-1", mine.messageId, "d-1", 20)!!
        assertEquals(GroupMessage.DELETE, d.kind)
        assertEquals("m-1", d.text)
        assertEquals(GroupMessage.DELETED, s.msgs().first { it.id == "m-1" }.kind)
        assertEquals("", s.msgs().first { it.id == "m-1" }.text)
        // The deleted message is not resent; the delete is, to both members.
        val waiting = s.undelivered(0)
        assertEquals(setOf("d-1"), waiting.map { it.second.id }.toSet())
        assertEquals(2, waiting.size)
        assertEquals(0 to 2, s.deleteProgress("g-1", "m-1"))
        s.applyReceipt(jo.noiseKeyHex, GroupReceipt("g-1", "d-1", read = false, atMs = 30))
        assertEquals(1 to 2, s.deleteProgress("g-1", "m-1"))
    }

    @Test fun `only my own text messages can be deleted for everyone`() {
        val s = store()
        s.applyMessage(jo.noiseKeyHex, text("m-1"), 11)
        assertNull(s.deleteForEveryone("g-1", "m-1", "d-1", 20))
        s.addOutgoing("g-1", "m-2", GroupMessage.TEXT, "hi", 10)
        s.deleteForEveryone("g-1", "m-2", "d-2", 20)
        assertNull("already deleted", s.deleteForEveryone("g-1", "m-2", "d-3", 21))
    }

    @Test fun `a flood of early deletes doesn't push messages out of the chat`() {
        val s = store()
        repeat(10) { s.applyMessage(priya.noiseKeyHex, text("m-$it", "msg $it"), 11L + it) }
        repeat(GroupStore.MAX_MESSAGES + 100) { s.applyMessage(jo.noiseKeyHex, del("d-$it", "nothing-$it"), 100L + it) }
        assertEquals(10, s.msgs().count { it.kind == GroupMessage.TEXT })
        val early = s.msgs().filter { it.kind == GroupMessage.DELETE }
        assertTrue("early=${early.size}", early.size <= GroupStore.MAX_EARLY_DELETES_PER_MEMBER)
        // The newest early deletes are the ones kept.
        assertTrue(early.any { it.id == "d-${GroupStore.MAX_MESSAGES + 99}" })
    }

    @Test fun `one member's early deletes can't push out another's`() {
        val s = store()
        s.applyMessage(priya.noiseKeyHex, del("p-1", "later"), 50)
        repeat(GroupStore.MAX_EARLY_DELETES_PER_MEMBER + 10) { s.applyMessage(jo.noiseKeyHex, del("d-$it", "x-$it"), 100L + it) }
        assertTrue(s.msgs().any { it.id == "p-1" })
        // Priya's message that came later is still dropped.
        assertTrue(s.applyMessage(priya.noiseKeyHex, text("later"), 900))
        assertTrue(s.msgs().none { it.kind == GroupMessage.TEXT })
    }

    @Test fun `someone not in the group can't store a delete`() {
        val s = store()
        val stranger = key('d')
        assertFalse(s.applyMessage(stranger, del("d-1", "m-1"), 30))
        assertTrue(s.msgs().isEmpty())
    }

    @Test fun `early deletes don't move the group up the list`() {
        val s = store()
        s.applyMessage(priya.noiseKeyHex, text("m-1"), 11)
        s.applyMessage(jo.noiseKeyHex, del("d-1", "x"), 500)
        assertEquals(11L, s.group("g-1")!!.lastAtMs)
    }
}
