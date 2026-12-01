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
        /** [byTransportId] is the transport whose session opened it; that transport must handle it. */
        data class Opened(val result: NoiseDecryptionResult, val byTransportId: String?) : Outcome
        data object Duplicate : Outcome
        data object Failed : Outcome
    }

    private val openers = ConcurrentHashMap<String, Opener>()
    private val handlers = ConcurrentHashMap<String, suspend (com.bitchat.android.model.RoutedPacket, NoiseDecryptionResult) -> Boolean>()

    /** The transport's own processing of an opened packet (its MessageHandler), for hand-offs. */
    fun registerHandler(transportId: String, handler: suspend (com.bitchat.android.model.RoutedPacket, NoiseDecryptionResult) -> Boolean) {
        handlers[transportId] = handler
    }

    /** Lets [transportId] process a packet its session opened but another transport received. False if it is gone. */
    suspend fun handOff(transportId: String, routed: com.bitchat.android.model.RoutedPacket, result: NoiseDecryptionResult): Boolean =
        handlers[transportId]?.invoke(routed, result) ?: false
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
            own.open(payload, peerID)?.let { opened[packetKey] = Unit; return Outcome.Opened(it, ownTransportId) }
            for ((id, opener) in openers) {
                if (id == ownTransportId) continue
                val result = opener.open(payload, peerID) ?: continue
                opened[packetKey] = Unit
                return Outcome.Opened(result, id)
            }
            Outcome.Failed
        }

    fun resetForTesting() {
        openers.clear()
        handlers.clear()
        synchronized(lock) { opened.clear() }
    }
}
