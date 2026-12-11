package com.bitchat.android.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic ids only (AGENTS.md privacy rules).
class DeleteOutboxTest {
    private var now = 1_000_000L
    private val box = DeleteOutbox { now }

    @Test fun `a new delete is due at once and waiting`() {
        assertTrue(box.add("d1", "t1", "c1"))
        assertEquals(listOf("d1"), box.due().map { it.deleteId })
        assertEquals(DeleteOutbox.State.WAITING, box.stateOf("t1"))
    }

    @Test fun `a second delete for the same message is refused`() {
        box.add("d1", "t1", "c1")
        assertFalse(box.add("d2", "t1", "c1"))
    }

    @Test fun `after a send the next try backs off`() {
        box.add("d1", "t1", "c1")
        box.sent("d1")
        assertTrue(box.due().isEmpty())
        now += DeleteOutbox.BACKOFF_MS[0]
        assertEquals(listOf("d1"), box.due().map { it.deleteId })
        box.sent("d1")
        now += DeleteOutbox.BACKOFF_MS[0]
        assertTrue(box.due().isEmpty())
        now += DeleteOutbox.BACKOFF_MS[1] - DeleteOutbox.BACKOFF_MS[0]
        assertEquals(1, box.due().size)
    }

    @Test fun `the friend's ack ends it as done`() {
        box.add("d1", "t1", "c1")
        box.sent("d1")
        assertTrue(box.confirmed("d1"))
        assertEquals(DeleteOutbox.State.DONE, box.stateOf("t1"))
        now += 10 * 60_000L
        assertTrue(box.due().isEmpty())
        assertFalse(box.confirmed("unknown"))
    }

    @Test fun `retries are capped by count`() {
        box.add("d1", "t1", "c1")
        repeat(DeleteOutbox.MAX_SENDS) {
            assertEquals(1, box.due().size)
            box.sent("d1")
            now += DeleteOutbox.BACKOFF_MS.last()
        }
        assertTrue(box.due().isEmpty())
        assertEquals(listOf("d1"), box.takeGivenUp().map { it.deleteId })
        assertEquals(DeleteOutbox.State.GAVE_UP, box.stateOf("t1"))
        assertTrue(box.takeGivenUp().isEmpty())
    }

    @Test fun `the cap spans most of a day`() {
        // Sum of the waits between MAX_SENDS sends: retries keep going for hours, never forever.
        val total = (0 until DeleteOutbox.MAX_SENDS - 1).sumOf { DeleteOutbox.BACKOFF_MS[minOf(it, DeleteOutbox.BACKOFF_MS.size - 1)] }
        assertTrue(total in 6 * 3_600_000L..DeleteOutbox.TTL_MS)
    }

    @Test fun `gives up after 24 hours even with tries left`() {
        box.add("d1", "t1", "c1")
        box.sent("d1")
        now += DeleteOutbox.TTL_MS
        assertTrue(box.due().isEmpty())
        assertEquals(listOf("d1"), box.takeGivenUp().map { it.deleteId })
    }

    @Test fun `a never-sent delete is not given up by count`() {
        box.add("d1", "t1", "c1")
        now += 60 * 60_000L
        assertTrue(box.takeGivenUp().isEmpty())
        assertEquals(1, box.due().size)
    }

    @Test fun `trigger pulls the next try forward, not sooner than the gap`() {
        box.add("d1", "t1", "c1")
        box.sent("d1"); now += DeleteOutbox.BACKOFF_MS[0]; box.sent("d1"); now += DeleteOutbox.BACKOFF_MS[1]; box.sent("d1")
        box.trigger("c1")
        assertTrue(box.due().isEmpty())
        now += DeleteOutbox.TRIGGER_GAP_MS
        assertEquals(1, box.due().size)
    }

    @Test fun `trigger for another chat changes nothing`() {
        box.add("d1", "t1", "c1")
        box.sent("d1")
        box.trigger("c2")
        now += DeleteOutbox.TRIGGER_GAP_MS
        assertTrue(box.due().isEmpty())
    }

    @Test fun `records round-trip and restored waiting entries are due at once`() {
        box.add("d1", "t1", "c1"); box.sent("d1")
        box.add("d2", "t2", "c1"); box.confirmed("d2")
        val other = DeleteOutbox { now }
        other.restore(box.records())
        assertEquals(listOf("d1"), other.due().map { it.deleteId })
        assertEquals(DeleteOutbox.State.DONE, other.stateOf("t2"))
        assertEquals(1, other.due().single().sends)
    }

    @Test fun `damaged records are dropped on restore`() {
        val other = DeleteOutbox { now }
        other.restore(listOf(
            DeleteRecord(deleteId = null, targetId = "t1", conversationId = "c1", createdAt = 1L, expiresAt = 2L, sends = 0, state = "waiting"),
            DeleteRecord(deleteId = "d2", targetId = "t2", conversationId = "c1", createdAt = 1L, expiresAt = 2L, sends = 0, state = "nonsense"),
        ))
        assertNull(other.stateOf("t1"))
        assertNull(other.stateOf("t2"))
    }

    @Test fun `room is made by dropping finished entries first`() {
        box.add("d0", "t0", "c1"); box.confirmed("d0")
        repeat(DeleteOutbox.MAX_ENTRIES) { box.add("d${it + 1}", "t${it + 1}", "c1") }
        assertNull(box.stateOf("t0"))
        assertEquals(DeleteOutbox.State.WAITING, box.stateOf("t1"))
        assertEquals(DeleteOutbox.MAX_ENTRIES, box.records().size)
    }

    @Test fun `clear forgets everything`() {
        box.add("d1", "t1", "c1")
        box.clear()
        assertNull(box.stateOf("t1"))
        assertTrue(box.due().isEmpty())
    }
}
