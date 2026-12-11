package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JumpToLatestTest {
    @Test fun `at the end while the last or second to last item shows`() {
        assertTrue(JumpToLatest.atEnd(lastVisibleIndex = 9, totalItems = 10))
        // A new message was just added below a reader who was at the end: still following.
        assertTrue(JumpToLatest.atEnd(lastVisibleIndex = 8, totalItems = 10))
        assertFalse(JumpToLatest.atEnd(lastVisibleIndex = 7, totalItems = 10))
    }

    @Test fun `an empty or not yet laid out list counts as at the end`() {
        assertTrue(JumpToLatest.atEnd(lastVisibleIndex = -1, totalItems = 0))
    }

    @Test fun `counts others' messages after the one that was newest when I scrolled up`() {
        val msgs = listOf("a" to false, "b" to true, "c" to false, "d" to true, "e" to false)
        assertEquals(2, JumpToLatest.newBelow(msgs, anchorId = "b"))
        assertEquals(0, JumpToLatest.newBelow(msgs, anchorId = "e"))
    }

    @Test fun `no anchor or a vanished anchor counts nothing`() {
        val msgs = listOf("a" to false, "b" to false)
        assertEquals(0, JumpToLatest.newBelow(msgs, anchorId = null))
        assertEquals(0, JumpToLatest.newBelow(msgs, anchorId = "gone"))
    }

    @Test fun `badge text caps at 99`() {
        assertEquals("3", JumpToLatest.badge(3))
        assertEquals("99+", JumpToLatest.badge(140))
        assertEquals(null, JumpToLatest.badge(0))
    }

    @Test fun `button label for screen readers`() {
        assertEquals("Jump to latest", JumpToLatest.label(0))
        assertEquals("1 new message. Jump to latest", JumpToLatest.label(1))
        assertEquals("4 new messages. Jump to latest", JumpToLatest.label(4))
    }
}
