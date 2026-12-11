package com.bitchat.android.services

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetHealthTest {

    @After
    fun reset() = InternetHealth.setForTest(relayUp = false, validated = true)

    @Test
    fun `healthy needs both relay and validated network`() {
        InternetHealth.setForTest(relayUp = true, validated = true)
        assertTrue(InternetHealth.healthy())
        InternetHealth.setForTest(relayUp = true, validated = false)
        assertFalse(InternetHealth.healthy())
        InternetHealth.setForTest(relayUp = false, validated = true)
        assertFalse(InternetHealth.healthy())
        InternetHealth.setForTest(relayUp = false, validated = false)
        assertFalse(InternetHealth.healthy())
    }

    @Test
    fun `network lost clears validated until capabilities say otherwise`() {
        InternetHealth.setForTest(relayUp = true, validated = true)
        InternetHealth.onNetworkLost()
        assertFalse(InternetHealth.networkValidated())
        InternetHealth.onNetworkValidated(true)
        assertTrue(InternetHealth.networkValidated())
    }

    @Test
    fun `keeps only the last eight relay round trips`() {
        (1L..10L).forEach { InternetHealth.onRelayOk(it) }
        assertEquals((3L..10L).toList(), InternetHealth.recentRelayRttMs())
    }

    @Test
    fun `not healthy while our own relay has stopped answering`() {
        InternetHealth.setForTest(relayUp = true, validated = true)
        var now = 0L
        InternetHealth.relayAnswers = RelayAnswerWatch({ now })
        InternetHealth.relayAnswers.sent("x"); InternetHealth.relayAnswers.sent("y")
        assertTrue(InternetHealth.healthy())
        now += RelayAnswerWatch.OK_WAIT_MS + 1
        assertFalse(InternetHealth.healthy())
        assertFalse(InternetHealth.relayAnswering())
    }
}
