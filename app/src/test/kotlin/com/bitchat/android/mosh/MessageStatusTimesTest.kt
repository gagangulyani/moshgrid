package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

// Synthetic names and ids only (AGENTS.md privacy rules).
class MessageStatusTimesTest {
    @Before fun clear() = MessageStatusTimes.clear()

    @Test fun delivered_time_survives_read() {
        MessageStatusTimes.record("m1", DeliveryStatus.Delivered("p", Date(100)), nowMs = 100, via = Via.MESH)
        MessageStatusTimes.record("m1", DeliveryStatus.Read("p", Date(200)), nowMs = 200)
        val steps = MessageStatusTimes.steps("m1", sentAtMs = 50)
        assertEquals(listOf("Seen", "Reached their phone", "Sent"), steps.map { it.label })
        assertEquals(listOf(200L, 100L, 50L), steps.map { it.atMs })
        assertEquals(Via.MESH, MessageStatusTimes.via("m1"))
    }

    @Test fun only_sent_when_nothing_came_back() {
        val steps = MessageStatusTimes.steps("m2", sentAtMs = 50)
        assertEquals(listOf("Sent"), steps.map { it.label })
        assertNull(MessageStatusTimes.via("m2"))
    }

    @Test fun not_confirmed_text_names_friend_and_old_apps() {
        val t = statusPanelText(Tick.NOT_CONFIRMED, "Priya", sentAtMs = 0, failed = false, time = { "21:08" })
        assertTrue(t, t.contains("Sent at 21:08"))
        assertTrue(t, t.contains("Priya's phone hasn't said it got it"))
        assertTrue(t, t.contains("older than 1.5"))
    }

    @Test fun failed_says_not_sent() {
        val t = statusPanelText(Tick.NOT_CONFIRMED, "Priya", sentAtMs = 0, failed = true, time = { "21:08" })
        assertTrue(t, t.startsWith("Not sent"))
        assertFalse(t, t.contains("hasn't said"))
    }

    @Test fun onConfirmed_fires_once_on_first_delivered() {
        val got = mutableListOf<String>()
        MessageStatusTimes.onConfirmed = { got += it }
        try {
            MessageStatusTimes.record("m1", DeliveryStatus.Delivered("p", Date(1)), 1)
            MessageStatusTimes.record("m1", DeliveryStatus.Read("p", Date(2)), 2)
            assertEquals(listOf("m1"), got)
        } finally {
            MessageStatusTimes.onConfirmed = null
        }
    }

    @Test fun onConfirmed_does_not_fire_for_sent() {
        val got = mutableListOf<String>()
        MessageStatusTimes.onConfirmed = { got += it }
        try {
            MessageStatusTimes.record("m1", DeliveryStatus.Sent, 1)
            assertTrue(got.isEmpty())
        } finally {
            MessageStatusTimes.onConfirmed = null
        }
    }
}
