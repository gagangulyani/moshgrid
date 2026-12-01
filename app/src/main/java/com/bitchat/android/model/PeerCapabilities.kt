package com.bitchat.android.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Feature bits advertised in IdentityAnnouncement TLV 0x05.
 *
 * The wire representation matches iOS: a minimal little-endian bitfield that
 * always contains at least one byte. Unknown bits in the low 64 bits are kept
 * so a decode/re-encode cycle does not erase capabilities added by newer
 * clients.
 */
@Parcelize
data class PeerCapabilities(val rawValue: Long) : Parcelable {
    fun contains(capability: PeerCapabilities): Boolean =
        (rawValue and capability.rawValue) == capability.rawValue

    fun encoded(): ByteArray {
        var remaining = rawValue
        val bytes = mutableListOf<Byte>()
        do {
            bytes += remaining.toByte()
            remaining = remaining ushr 8
        } while (remaining != 0L)
        return bytes.toByteArray()
    }

    companion object {
        val NONE = PeerCapabilities(0)

        val PREKEYS = PeerCapabilities(1L shl 0)
        val WIFI_BULK = PeerCapabilities(1L shl 1)
        val GATEWAY = PeerCapabilities(1L shl 2)
        val GROUPS = PeerCapabilities(1L shl 3)
        val BOARD = PeerCapabilities(1L shl 4)
        val VOUCH = PeerCapabilities(1L shl 5)
        val MESH_DIAGNOSTICS = PeerCapabilities(1L shl 6)
        val BRIDGE = PeerCapabilities(1L shl 7)

        /** Noise-encrypted private BitchatFilePacket using payload type 0x20. */
        val PRIVATE_MEDIA = PeerCapabilities(1L shl 8)

        val PRIVATE_MEDIA_RECEIPTS = PeerCapabilities(1L shl 9)

        /** Reserved by iOS; decode it but do not advertise or act on it. */
        val NON_DESTRUCTIVE_NOISE_REPLACEMENT = PeerCapabilities(1L shl 10)

        /** Capabilities implemented by this Android build. */
        val LOCAL_SUPPORTED = PRIVATE_MEDIA

        // MoshGrid-only discovery hints (bits 48-55 are MoshGrid's, far from upstream's low bits).
        // Runtime state, not wire features: set from the phone's current Wi-Fi Aware / RTT probe and
        // sent only in announcement TLV 0x05, never in authenticated peer state 0x21. A friend uses
        // them to decide whether trying a Wi-Fi Aware link or ranging is worth it; never trusted for security.
        /** Wi-Fi Aware is on, supported and permitted on this phone right now. */
        val MOSH_WIFI_AWARE = PeerCapabilities(1L shl 48)
        /** This phone can answer and make Wi-Fi RTT ranging to Wi-Fi Aware peers (close-range Find). */
        val MOSH_WIFI_RTT = PeerCapabilities(1L shl 49)

        @Volatile private var runtimeHints = 0L

        /** From the Wi-Fi Aware probe. RTT ranging rides on Wi-Fi Aware, so it is never set without it. */
        fun setRuntimeHints(aware: Boolean, rtt: Boolean) {
            runtimeHints = (if (aware) MOSH_WIFI_AWARE.rawValue else 0L) or
                (if (aware && rtt) MOSH_WIFI_RTT.rawValue else 0L)
        }

        /** What this phone puts in its announcement now: implemented features plus current hints. */
        fun localAnnounced(): PeerCapabilities = PeerCapabilities(LOCAL_SUPPORTED.rawValue or runtimeHints)

        /**
         * Decode the low 64 bits and ignore any future extension bytes, which
         * is the same forward-compatible behavior used by iOS.
         */
        fun decode(data: ByteArray): PeerCapabilities {
            var rawValue = 0L
            data.take(8).forEachIndexed { index, byte ->
                rawValue = rawValue or ((byte.toLong() and 0xFF) shl (8 * index))
            }
            return PeerCapabilities(rawValue)
        }
    }
}

/** An announcement TLV not understood by this build, retained verbatim. */
@Parcelize
class UnknownAnnouncementTLV(
    val type: Int,
    val value: ByteArray
) : Parcelable {
    init {
        require(type in 0..0xFF) { "TLV type must fit in one byte" }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is UnknownAnnouncementTLV && type == other.type && value.contentEquals(other.value))

    override fun hashCode(): Int = 31 * type + value.contentHashCode()
}
