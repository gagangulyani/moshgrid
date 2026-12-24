package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** The You page's five rows say one short thing each (1.9, board You). */
class YouLinesTest {
    @Test fun `who can see me`() {
        assertEquals("3 of 4 friends", YouLines.whoSees(share = true, friends = 4, paused = 1))
        assertEquals("All 4 friends", YouLines.whoSees(share = true, friends = 4, paused = 0))
        assertEquals("1 friend", YouLines.whoSees(share = true, friends = 1, paused = 0))
        assertEquals("Friends, once you add some", YouLines.whoSees(share = true, friends = 0, paused = 0))
        assertEquals("Nobody", YouLines.whoSees(share = false, friends = 4, paused = 0))
        assertEquals("3 of 4 friends · until 06:00", YouLines.whoSees(share = true, friends = 4, paused = 1, until = "Until 06:00"))
    }

    @Test fun `phone check`() {
        assertEquals("All good", YouLines.phoneCheck(0))
        assertEquals("1 thing to fix", YouLines.phoneCheck(1))
        assertEquals("2 things to fix", YouLines.phoneCheck(2))
    }

    @Test fun `offline maps`() {
        assertEquals("For when there's no signal", YouLines.maps(emptyList()))
        assertEquals("Amsterdam, 84 MB", YouLines.maps(listOf("Amsterdam" to 84_000_000L)))
        assertEquals("Amsterdam and 1 more, 124 MB", YouLines.maps(listOf("Amsterdam" to 84_000_000L, "Utrecht" to 40_000_000L)))
    }

    @Test fun `blocked`() {
        assertEquals("Nobody", YouLines.blocked(0))
        assertEquals("1 person", YouLines.blocked(1))
        assertEquals("3 people", YouLines.blocked(3))
    }
}
