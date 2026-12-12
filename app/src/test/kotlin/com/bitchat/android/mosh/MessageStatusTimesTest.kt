package com.bitchat.android.mosh

import com.bitchat.android.model.DeliveryStatus
import org.junit.Assert.assertEquals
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
        assertEquals(listOf("Read", "Reached their phone", "Sent"), steps.map { it.label })
        assertEquals(listOf(200L, 100L, 50L), steps.map { it.atMs })
        assertEquals(Via.MESH, MessageStatusTimes.via("m1"))
    }

    @Test fun only_sent_when_nothing_came_back() {
        val steps = MessageStatusTimes.steps("m2", sentAtMs = 50)
        assertEquals(listOf("Sent"), steps.map { it.label })
        assertNull(MessageStatusTimes.via("m2"))
    }

    @Test fun after_a_restart_the_saved_status_still_shows() {
        val seen = MessageStatusTimes.steps("m3", sentAtMs = 50, stored = DeliveryStatus.Read("p", Date(200)))
        assertEquals(listOf(StatusStep("Read", 200), StatusStep("Sent", 50)), seen)
        val reached = MessageStatusTimes.steps("m4", sentAtMs = 50, stored = DeliveryStatus.Delivered("p", Date(100)))
        assertEquals(listOf(StatusStep("Reached their phone", 100), StatusStep("Sent", 50)), reached)
    }

    @Test fun read_receipts_off_never_says_seen() {
        val saved = MessageStatusTimes.steps("m5", sentAtMs = 50, stored = DeliveryStatus.Read("p", Date(200)), receiptsOn = false)
        assertEquals(listOf(StatusStep("Reached their phone", 200), StatusStep("Sent", 50)), saved)
        MessageStatusTimes.record("m6", DeliveryStatus.Delivered("p", Date(100)), nowMs = 100)
        MessageStatusTimes.record("m6", DeliveryStatus.Read("p", Date(200)), nowMs = 200)
        val live = MessageStatusTimes.steps("m6", sentAtMs = 50, receiptsOn = false)
        assertEquals(listOf(StatusStep("Reached their phone", 100), StatusStep("Sent", 50)), live)
    }

    @Test fun a_photo_sent_over_bluetooth_is_not_called_reached() {
        val sent = DeliveryStatus.Delivered("mesh", Date(100))
        assertEquals(listOf("Sent"), MessageStatusTimes.steps("m7", 50, stored = sent).map { it.label })
        MessageStatusTimes.record("m7", sent, nowMs = 100)
        assertEquals(listOf("Sent"), MessageStatusTimes.steps("m7", 50).map { it.label })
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
