package com.bitchat.android.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic ids only (AGENTS.md privacy rules).
class EarlyDeletesTest {
    private var now = 1_000_000L
    private val early = EarlyDeletes { now }

    @Test fun `a delete that came first drops the message from the same chat`() {
        early.remember("t1", "contact_aa")
        assertTrue(early.drops("t1", "contact_aa"))
        // Still there: a later copy of the same message is dropped too.
        assertTrue(early.drops("t1", "CONTACT_AA"))
    }

    @Test fun `the same id from another chat is not dropped`() {
        early.remember("t1", "contact_aa")
        assertFalse(early.drops("t1", "contact_bb"))
        assertFalse(early.drops("t2", "contact_aa"))
    }

    @Test fun `kept five days`() {
        early.remember("t1", "contact_aa")
        now += EarlyDeletes.KEEP_MS - 1
        assertTrue(early.drops("t1", "contact_aa"))
        now += 1
        assertFalse(early.drops("t1", "contact_aa"))
    }

    @Test fun `bounded, oldest first`() {
        repeat(EarlyDeletes.MAX + 1) { early.remember("t$it", "c") }
        assertFalse(early.drops("t0", "c"))
        assertTrue(early.drops("t1", "c"))
        assertEquals(EarlyDeletes.MAX, early.records().size)
    }

    @Test fun `records round-trip, damaged ones dropped`() {
        early.remember("t1", "c")
        val other = EarlyDeletes { now }
        other.restore(early.records() + EarlyDeleteRecord(targetId = null, conversationId = "c", atMs = now))
        assertTrue(other.drops("t1", "c"))
        assertEquals(1, other.records().size)
    }
}
