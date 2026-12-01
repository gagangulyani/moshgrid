package com.bitchat.android.mesh

import com.bitchat.android.noise.NoiseDecryptionResult
import java.util.concurrent.ConcurrentHashMap

/**
 * Each transport (Bluetooth, Wi-Fi Aware) keeps its own Noise sessions, but private packets are
 * bridged between transports. A copy sealed under one transport's session can therefore arrive on
 * the other, where its own session cannot open it. Counting that as a decrypt failure would reset
 * a healthy session after three bridged packets.
 *
 * This lets any registered transport open such a copy, and remembers which packets were opened so a
 * later copy of the same packet is a duplicate (it would fail the replay window), not a failure.
 * Opening still needs an established session with that peer: nothing here weakens authentication.
 */
object CrossTransportNoise {
    const val MAX_REMEMBERED = 2048

    fun interface Opener {
        fun open(payload: ByteArray, peerID: String): NoiseDecryptionResult?
    }

    sealed interface Outcome {
        data class Opened(val result: NoiseDecryptionResult) : Outcome
        data object Duplicate : Outcome
        data object Failed : Outcome
    }

    private val openers = ConcurrentHashMap<String, Opener>()
    private val lock = Any()
    private val opened = object : LinkedHashMap<String, Unit>(256, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > MAX_REMEMBERED
    }

    fun register(transportId: String, opener: Opener) {
        openers[transportId] = opener
    }

    /** Removes [opener] only if it is still the one registered, so a stopped service can't remove its successor. */
    fun unregister(transportId: String, opener: Opener) {
        openers.remove(transportId, opener)
    }

    /**
     * Opens a private packet addressed to us. [packetKey] identifies the packet across transports
     * (sender plus packet ID, TTL excluded). [own] is the receiving transport's session.
     */
    fun open(ownTransportId: String?, packetKey: String, payload: ByteArray, peerID: String, own: Opener): Outcome =
        synchronized(lock) {
            if (opened.containsKey(packetKey)) return Outcome.Duplicate
            val result = own.open(payload, peerID)
                ?: openers.entries.firstNotNullOfOrNull { (id, opener) ->
                    if (id == ownTransportId) null else opener.open(payload, peerID)
                }
                ?: return Outcome.Failed
            opened[packetKey] = Unit
            Outcome.Opened(result)
        }

    fun resetForTesting() {
        openers.clear()
        synchronized(lock) { opened.clear() }
    }
}
