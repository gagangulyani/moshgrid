package com.bitchat.android.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic ids only (AGENTS.md privacy rules).
class DeliveryWatchTest {
    @Test fun `not overdue before the nearby deadline`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); now = 5_999
        assertTrue(w.overdue().isEmpty())
    }

    @Test fun `overdue after the nearby deadline with tried paths`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); now = 6_000
        assertEquals(listOf(DeliveryWatch.Overdue("m1", "p1", setOf(RoutePath.BLUETOOTH), "hi", "peer")), w.overdue())
    }

    @Test fun `internet deadline is longer`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.INTERNET, "hi", "peer"); now = 11_999
        assertTrue(w.overdue().isEmpty()); now = 12_000
        assertEquals(1, w.overdue().size)
    }

    @Test fun `a second send restarts the deadline and adds the path`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); now = 6_000
        w.sent("m1", "p1", RoutePath.INTERNET, "hi", "peer"); now = 17_999
        assertTrue(w.overdue().isEmpty()); now = 18_000
        assertEquals(setOf(RoutePath.BLUETOOTH, RoutePath.INTERNET), w.overdue().single().tried)
    }

    @Test fun `confirmed messages are forgotten`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); w.confirmed("m1"); now = 60_000
        assertTrue(w.overdue().isEmpty()); assertEquals(0, w.size)
    }

    @Test fun `overdue returns the content and nickname to re-send`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "see you at the bar", "Sam"); now = 6_000
        val due = w.overdue().single()
        assertEquals("see you at the bar", due.content)
        assertEquals("Sam", due.recipientNickname)
    }

    @Test fun `a send after confirmation is not watched`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); w.confirmed("m1")
        w.sent("m1", "p1", RoutePath.INTERNET, "hi", "peer"); now = 60_000
        assertTrue(w.overdue().isEmpty()); assertEquals(0, w.size)
    }

    @Test fun `confirmation before send is ignored safely`() {
        val w = DeliveryWatch { 0L }; w.confirmed("nope"); assertEquals(0, w.size)
    }

    @Test fun `giveUp forgets the message`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); w.giveUp("m1"); now = 60_000
        assertTrue(w.overdue().isEmpty()); assertEquals(0, w.size)
    }

    @Test fun `oldest is dropped past WATCH_MAX`() {
        var now = 0L; val w = DeliveryWatch { now }
        repeat(DeliveryWatch.WATCH_MAX + 1) { w.sent("m$it", "p", RoutePath.BLUETOOTH, "hi", "peer"); now++ }
        assertEquals(DeliveryWatch.WATCH_MAX, w.size)
        now += 10_000_000; assertFalse(w.overdue().any { it.messageId == "m0" })
    }

    @Test fun `entries past WATCH_TTL_MS are dropped, not reported`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); now = DeliveryWatch.WATCH_TTL_MS + 1
        assertTrue(w.overdue().isEmpty()); assertEquals(0, w.size)
    }

    @Test fun `confirmed reports time since the first send, across resends`() {
        var now = 0L; val w = DeliveryWatch { now }
        w.sent("m1", "p1", RoutePath.INTERNET, "hi", "peer"); now = 12_000
        w.sent("m1", "p1", RoutePath.BLUETOOTH, "hi", "peer"); now = 15_000
        assertEquals(15_000L, w.confirmed("m1"))
        assertEquals(null, w.confirmed("m1"))
    }

    @Test fun `delivery time buckets`() {
        assertEquals("dm_delivered_10s", DeliveryWatch.bucket(9_999))
        assertEquals("dm_delivered_30s", DeliveryWatch.bucket(10_000))
        assertEquals("dm_delivered_2m", DeliveryWatch.bucket(30_000))
        assertEquals("dm_delivered_late", DeliveryWatch.bucket(120_000))
    }
}
