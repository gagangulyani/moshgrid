package com.bitchat.android.services

import com.bitchat.android.services.RoutePath.BLUETOOTH
import com.bitchat.android.services.RoutePath.INTERNET
import com.bitchat.android.services.RoutePath.WIFI_AWARE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic ids and names only (AGENTS.md privacy rules).
class OutboxTest {
    private var now = 1_000_000L
    private val box = Outbox { now }

    private fun add(id: String = "m1", conv: String = "c1") = box.add(id, conv, "hi", "Jo")
    private fun dueIds() = box.due().map { it.id }

    @Test fun `waiting since is when it was written, and Send again starts it over`() {
        add()
        assertEquals(1_000_000L, box.waitingSince("m1"))
        box.sent("m1", BLUETOOTH)
        now += 120_000
        assertEquals(1_000_000L, box.waitingSince("m1"))
        box.resend("m1", "c1", "hi", "Jo")
        assertEquals(1_120_000L, box.waitingSince("m1"))
        box.confirmed("m1")
        assertNull(box.waitingSince("m1"))
    }

    @Test fun `a message that never left the phone is always due`() {
        add()
        assertEquals(listOf("m1"), dueIds())
        now += 2_000
        assertEquals(listOf("m1"), dueIds())
    }

    @Test fun `first wait is 4 s after a nearby send and 12 s after an internet send`() {
        add("m1"); add("m2")
        box.sent("m1", BLUETOOTH); box.sent("m2", INTERNET)
        now += 3_999
        assertTrue(dueIds().isEmpty())
        now += 1
        assertEquals(listOf("m1"), dueIds())
        now += 8_000
        assertEquals(listOf("m1", "m2"), dueIds())
    }

    @Test fun `one try on two paths counts once, waits like an internet send, and marks both tried`() {
        add()
        box.sent("m1", BLUETOOTH, INTERNET)
        val order = listOf(BLUETOOTH, INTERNET, WIFI_AWARE)
        // Both carried this try: only Wi-Fi Aware is left in this round.
        assertEquals(listOf(WIFI_AWARE), box.candidates("m1", order))
        now += Outbox.INTERNET_CONFIRM_MS - 1
        assertTrue(dueIds().isEmpty())
        now += 1
        assertEquals(listOf("m1"), dueIds())
        assertEquals(1, box.due().single().sends)
    }

    @Test fun `later waits back off 15 s, 30 s, 60 s, 120 s, then at most 5 min`() {
        add()
        box.sent("m1", BLUETOOTH)
        val waits = mutableListOf<Long>()
        repeat(7) {
            val sentAt = now
            box.sent("m1", BLUETOOTH)
            while (dueIds().isEmpty()) now += 1_000
            waits += now - sentAt
        }
        assertEquals(listOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L, 300_000L, 300_000L), waits)
    }

    @Test fun `paths not yet tried come first, then the round starts again`() {
        add()
        val order = listOf(BLUETOOTH, INTERNET)
        assertEquals(order, box.candidates("m1", order))
        box.sent("m1", BLUETOOTH)
        assertEquals(listOf(INTERNET), box.candidates("m1", order))
        box.sent("m1", INTERNET)
        // Every usable path tried: a later retry may use any of them again, best first.
        assertEquals(order, box.candidates("m1", order))
    }

    @Test fun `a path that disappears does not block a new round`() {
        add()
        box.sent("m1", WIFI_AWARE)
        assertEquals(listOf(INTERNET), box.candidates("m1", listOf(WIFI_AWARE, INTERNET)))
        // Only the tried path is usable now: it is tried again rather than waiting for ever.
        assertEquals(listOf(WIFI_AWARE), box.candidates("m1", listOf(WIFI_AWARE)))
    }

    @Test fun `no path now means no candidates`() {
        add()
        assertTrue(box.candidates("m1", emptyList()).isEmpty())
    }

    @Test fun `kept 24 h, then expired once`() {
        add()
        box.sent("m1", BLUETOOTH)
        now += Outbox.TTL_MS - 1
        assertTrue(box.takeExpired().isEmpty())
        now += 1
        assertEquals(listOf("m1"), box.takeExpired().map { it.id })
        assertTrue(box.takeExpired().isEmpty())
        assertEquals(0, box.size)
    }

    @Test fun `extending deadlines pauses the 24 h clock`() {
        add()
        now += Outbox.TTL_MS - 10
        box.extendDeadlines(60_000)
        now += 30_000
        assertTrue(box.takeExpired().isEmpty())
        now += 30_010
        assertEquals(1, box.takeExpired().size)
    }

    @Test fun `confirmed messages leave and report time since the first send`() {
        add()
        box.sent("m1", BLUETOOTH)
        now += 4_000
        box.sent("m1", INTERNET)
        now += 1_000
        assertEquals(5_000L, box.confirmed("m1"))
        assertEquals(0, box.size)
        assertNull(box.confirmed("m1"))
    }

    @Test fun `a confirmed id is never queued again`() {
        add()
        box.confirmed("m1")
        assertTrue(add().isEmpty())
        assertFalse(box.resend("m1", "c1", "hi", "Jo"))
        assertEquals(0, box.size)
    }

    @Test fun `adding the same id twice keeps one entry`() {
        add(); add()
        assertEquals(1, box.size)
    }

    @Test fun `a conversation holds at most 100, oldest dropped`() {
        val evicted = (0..100).flatMap { add("m$it") }
        assertEquals(listOf("m0"), evicted)
        assertEquals(100, box.size)
    }

    @Test fun `trigger pulls a waiting message forward, not sooner than 5 s after its last send`() {
        add()
        box.sent("m1", BLUETOOTH)
        box.sent("m1", INTERNET)
        now += 1_000
        box.trigger("c1")
        assertTrue(dueIds().isEmpty())
        now += 4_000
        assertEquals(listOf("m1"), dueIds())
    }

    @Test fun `trigger starts a fresh round so the best path goes first`() {
        add()
        box.sent("m1", BLUETOOTH)
        box.trigger(null)
        assertEquals(listOf(BLUETOOTH, INTERNET), box.candidates("m1", listOf(BLUETOOTH, INTERNET)))
    }

    @Test fun `trigger for one conversation leaves others waiting`() {
        add("m1", "c1"); add("m2", "c2")
        box.sent("m1", INTERNET); box.sent("m2", INTERNET)
        now += 5_000
        box.trigger("c2")
        assertEquals(listOf("m2"), dueIds())
    }

    @Test fun `send again makes it due now with a fresh 24 h`() {
        add()
        box.sent("m1", BLUETOOTH)
        now += Outbox.TTL_MS - 1_000
        assertTrue(box.resend("m1", "c1", "hi", "Jo"))
        assertEquals(listOf("m1"), dueIds())
        now += 60_000
        assertTrue(box.takeExpired().isEmpty())
        assertEquals(1, box.size)
    }

    @Test fun `send again after expiry queues the same id again`() {
        add()
        now += Outbox.TTL_MS
        box.takeExpired()
        assertTrue(box.resend("m1", "c1", "hi", "Jo"))
        assertEquals(listOf("m1"), dueIds())
    }

    @Test fun `forget removes messages and whole conversations`() {
        add("m1", "c1"); add("m2", "c1"); add("m3", "c2")
        box.forget(setOf("m1"))
        assertEquals(listOf("m2", "m3"), dueIds())
        box.forgetConversation("C1")
        assertEquals(listOf("m3"), dueIds())
    }

    @Test fun `records round-trip and restored messages are due at once`() {
        add()
        box.sent("m1", BLUETOOTH)
        val records = box.records()
        val other = Outbox { now }
        other.restore(records)
        val due = other.due().single()
        assertEquals("m1", due.id); assertEquals("c1", due.conversationId)
        assertEquals("hi", due.content); assertEquals("Jo", due.nickname)
        now += 3_000
        assertEquals(3_000L, other.confirmed("m1"))
    }

    @Test fun `restore drops broken records`() {
        val good = OutboxRecord("m1", "c1", "hi", "Jo", now, now + Outbox.TTL_MS, null, 0)
        box.restore(listOf(
            good,
            good.copy(id = null),
            good.copy(id = "m2", conversationId = ""),
            good.copy(id = "m3", content = null),
            good.copy(id = "m4", expiresAt = null),
            good.copy(id = "m5", sends = -1),
        ))
        assertEquals(listOf("m1"), dueIds())
    }

    @Test fun `clear empties everything`() {
        add(); box.clear()
        assertEquals(0, box.size)
    }

    @Test fun `delivery time buckets`() {
        assertEquals("dm_delivered_10s", Outbox.bucket(9_999))
        assertEquals("dm_delivered_30s", Outbox.bucket(10_000))
        assertEquals("dm_delivered_2m", Outbox.bucket(30_000))
        assertEquals("dm_delivered_late", Outbox.bucket(120_000))
    }
}
