package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.9: a group mutes like a one-to-one chat (board MuteFor): "For 8 hours" or "Until I turn it back on". */
class GroupMuteTest {
    private val now = 1_000_000L

    @Test fun `until I turn it back on is the saved flag and never ends`() =
        assertEquals(Long.MAX_VALUE, GroupMute.until(flag = true, timedUntil = null, nowMs = now))

    @Test fun `for 8 hours ends at its time`() =
        assertEquals(now + 5, GroupMute.until(flag = false, timedUntil = now + 5, nowMs = now))

    @Test fun `an ended timed mute is not muted`() =
        assertNull(GroupMute.until(flag = false, timedUntil = now, nowMs = now))

    @Test fun `not muted`() = assertNull(GroupMute.until(flag = false, timedUntil = null, nowMs = now))

    @Test fun `the flag wins over an ended timed mute`() =
        assertEquals(Long.MAX_VALUE, GroupMute.until(flag = true, timedUntil = now - 1, nowMs = now))

    @Test fun `timed mutes are kept under their own key, apart from people's chats`() =
        assertEquals("mosh_group_demo-group", GroupMute.key("demo-group"))
}
