package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Task 6.5 (boards GroupChat, MessageInfo, GroupInfo, NewGroup; R6). Synthetic names only. */
class GroupLinesTest {
    @Test fun `a new group is named from its members`() {
        assertEquals("Ben, Jo, Priya", GroupNames.fromMembers(listOf("Priya", "Ben", "Jo")))
        assertEquals("Ben", GroupNames.fromMembers(listOf("Ben")))
        assertEquals("Ben, Jo", GroupNames.fromMembers(listOf("Jo", " Ben ", "")))
    }

    @Test fun `a long one is shortened to fit the roster's name limit`() {
        val names = (1..11).map { "Friend number $it" }
        val n = GroupNames.fromMembers(names)
        assertTrue(n, n.toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES)
        assertTrue(n, n.endsWith(" more"))
        assertTrue(n, n.startsWith("Friend number 1, "))
        val one = GroupNames.fromMembers(listOf("x".repeat(100)))
        assertTrue(one.toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES)
        assertTrue(one.isNotBlank())
    }

    @Test fun `the header line puts me first`() {
        assertEquals("You, Ben, Jo, Sam", GroupLines.header(listOf("Ben", "Jo", "Sam")))
        assertEquals("You", GroupLines.header(emptyList()))
    }

    @Test fun `read by under my message once anyone read it`() {
        val read = MemberStatus(GroupDelivery.READ, 5)
        val got = MemberStatus(GroupDelivery.DELIVERED, 5)
        assertEquals("Read by 2", GroupLines.readBy(listOf(read, read, got)))
        assertEquals("Read by 1", GroupLines.readBy(listOf(read, got)))
        assertNull(GroupLines.readBy(listOf(got, got)))
    }

    @Test fun `who has it, one line per member`() {
        assertEquals("Read 21:04", GroupLines.whoHasIt(GroupDelivery.READ, "21:04", left = false))
        assertEquals("Got it 21:04", GroupLines.whoHasIt(GroupDelivery.DELIVERED, "21:04", left = false))
        assertEquals("Sent", GroupLines.whoHasIt(GroupDelivery.SENT, "21:04", left = false))
        assertEquals("Waiting for signal. We keep trying", GroupLines.whoHasIt(GroupDelivery.WAITING, "21:04", left = false))
        assertEquals("Left", GroupLines.whoHasIt(GroupDelivery.READ, "21:04", left = true))
    }

    @Test fun `group info member lines`() {
        assertEquals("Made this group", GroupLines.member(me = false, made = true, left = false, friend = true, away = "130 m away", heardMinAgo = null))
        assertEquals("Nearby", GroupLines.member(false, false, false, true, away = "Nearby", heardMinAgo = null))
        assertEquals("130 m away", GroupLines.member(false, false, false, true, away = "130 m away", heardMinAgo = 1))
        assertEquals("Last heard 12 min ago", GroupLines.member(false, false, false, true, away = null, heardMinAgo = 12))
        assertEquals("Friend", GroupLines.member(false, false, false, true, null, null))
        assertEquals("Not your friend", GroupLines.member(false, false, false, false, null, null))
        assertEquals("Left the group", GroupLines.member(false, false, true, true, "Nearby", 1))
        assertEquals("You", GroupLines.member(true, true, false, false, null, null))
    }

    @Test fun `someone in the group who isn't my friend (GroupStranger, no ask to be friends yet)`() {
        assertEquals("In Camp crew. You can't find each other yet.", GroupLines.stranger("Camp crew"))
    }

    @Test fun `one long name made of emoji is cut on a whole letter`() {
        val n = GroupNames.fromMembers(listOf("a" + "\uD83D\uDE00".repeat(20)))
        assertEquals("a" + "\uD83D\uDE00".repeat(15), n)
        assertTrue(n.toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES)
    }
}
