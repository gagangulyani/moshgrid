package com.bitchat.android.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryAckGateTest {
    @Test
    fun `acks a copy, holds copies inside a minute, acks again after`() {
        var now = 0L
        val gate = DeliveryAckGate({ now })
        assertTrue(gate.tryAck("a"))
        now = 59_999
        assertFalse(gate.tryAck("a"))
        assertTrue(gate.tryAck("b"))
        now = 60_000
        assertTrue(gate.tryAck("a"))
    }

    @Test
    fun `old ids fall out past the cap`() {
        var now = 0L
        val gate = DeliveryAckGate({ now }, maxIds = 2)
        gate.tryAck("a"); gate.tryAck("b"); gate.tryAck("c")
        assertTrue(gate.tryAck("a"))
        assertFalse(gate.tryAck("c"))
    }
}
