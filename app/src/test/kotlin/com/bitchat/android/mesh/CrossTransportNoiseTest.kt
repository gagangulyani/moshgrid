package com.bitchat.android.mesh

import com.bitchat.android.noise.AuthenticatedNoiseSession
import com.bitchat.android.noise.NoiseDecryptionResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CrossTransportNoiseTest {
    private val peer = "aaaabbbbccccdddd"
    private val payload = byteArrayOf(1, 2, 3)
    private val result = NoiseDecryptionResult(byteArrayOf(9), AuthenticatedNoiseSession(ByteArray(32) { 1 }, ByteArray(32) { 2 }))
    private val fails = CrossTransportNoise.Opener { _, _ -> null }

    @Before fun reset() = CrossTransportNoise.resetForTesting()
    @After fun cleanup() = CrossTransportNoise.resetForTesting()

    @Test
    fun `own session opens the packet`() {
        val outcome = CrossTransportNoise.open("BLE", "k1", payload, peer) { _, _ -> result }
        assertSame(result, (outcome as CrossTransportNoise.Outcome.Opened).result)
        assertEquals("BLE", outcome.byTransportId)
    }

    @Test
    fun `a copy sealed under another transport's session is opened by that transport`() {
        CrossTransportNoise.register("WIFI") { _, _ -> result }
        val outcome = CrossTransportNoise.open("BLE", "k1", payload, peer, fails)
        assertSame(result, (outcome as CrossTransportNoise.Outcome.Opened).result)
        // The transport whose session opened it must handle it: acks and session-bound checks use that session.
        assertEquals("WIFI", outcome.byTransportId)
    }

    @Test
    fun `a second copy of an opened packet is a duplicate, not a failure`() {
        CrossTransportNoise.open("WIFI", "k1", payload, peer) { _, _ -> result }
        // The second copy fails every session (replay window), but it was already handled.
        val outcome = CrossTransportNoise.open("BLE", "k1", payload, peer, fails)
        assertSame(CrossTransportNoise.Outcome.Duplicate, outcome)
    }

    @Test
    fun `a packet no transport can open fails`() {
        CrossTransportNoise.register("WIFI", fails)
        assertSame(CrossTransportNoise.Outcome.Failed, CrossTransportNoise.open("BLE", "k1", payload, peer, fails))
    }

    @Test
    fun `the own transport's registered opener is not tried twice`() {
        var calls = 0
        val counting = CrossTransportNoise.Opener { _, _ -> calls++; null }
        CrossTransportNoise.register("BLE", counting)
        CrossTransportNoise.open("BLE", "k1", payload, peer, counting)
        assertEquals(1, calls)
    }

    @Test
    fun `unregistering a replaced opener keeps the newer one`() {
        val old = CrossTransportNoise.Opener { _, _ -> null }
        CrossTransportNoise.register("WIFI", old)
        CrossTransportNoise.register("WIFI") { _, _ -> result }
        CrossTransportNoise.unregister("WIFI", old)
        assertTrue(CrossTransportNoise.open("BLE", "k1", payload, peer, fails) is CrossTransportNoise.Outcome.Opened)
    }

    @Test
    fun `remembered packets are bounded`() {
        repeat(CrossTransportNoise.MAX_REMEMBERED + 10) { i ->
            CrossTransportNoise.open("BLE", "k$i", payload, peer) { _, _ -> result }
        }
        // The oldest key was evicted, so its copy is tried again instead of being called a duplicate.
        assertSame(CrossTransportNoise.Outcome.Failed, CrossTransportNoise.open("BLE", "k0", payload, peer, fails))
    }
}
