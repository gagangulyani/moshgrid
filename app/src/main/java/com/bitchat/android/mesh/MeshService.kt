package com.bitchat.android.mesh

import com.bitchat.android.model.BitchatFilePacket

/**
 * One friend's nearby links. lastSeen values are wall-clock ms from [PeerInfo.lastSeen].
 * Direct = our own radio link to the friend's phone ([PeerInfo.isDirectConnection]), not through other phones.
 */
data class MeshLink(
    val wifiReady: Boolean,
    val wifiLastSeenMs: Long?,
    val bleReady: Boolean,
    val bleLastSeenMs: Long?,
    val wifiDirect: Boolean = false,
    val bleDirect: Boolean = false
)

/**
 * Transport-agnostic mesh service API for UI and routing layers.
 */
interface MeshService {
    val myPeerID: String
    var delegate: MeshDelegate?

    fun startServices()
    fun stopServices()

    fun sendMessage(content: String, mentions: List<String> = emptyList(), channel: String? = null)
    fun sendPrivateMessage(content: String, recipientPeerID: String, recipientNickname: String, messageID: String? = null)
    /**
     * MoshGrid: send a private message on one nearby [path] only. Returns false when that transport
     * cannot take it now (not connected, no session, or not a mesh path), so the router can try the next.
     */
    fun sendPrivateMessageVia(
        path: com.bitchat.android.services.RoutePath,
        content: String,
        recipientPeerID: String,
        recipientNickname: String,
        messageID: String
    ): Boolean = false
    fun sendReadReceipt(messageID: String, recipientPeerID: String, readerNickname: String)
    fun sendDeliveryAck(messageID: String, recipientPeerID: String) {}
    /** MoshGrid: send a friend-only payload over this transport. Returns false when this transport cannot. */
    fun sendMoshPayload(payload: com.bitchat.android.model.NoisePayload, recipientPeerID: String): Boolean = false
    fun sendFavoriteNotification(peerID: String, isFavorite: Boolean) {}
    fun sendVerifyChallenge(peerID: String, noiseKeyHex: String, nonceA: ByteArray)
    fun sendVerifyResponse(peerID: String, noiseKeyHex: String, nonceA: ByteArray)
    fun sendFileBroadcast(file: BitchatFilePacket)
    fun sendFilePrivate(recipientPeerID: String, file: BitchatFilePacket)
    fun sendVoiceFrame(recipientPeerID: String?, payload: ByteArray)
    fun prepareFilePrivate(
        recipientPeerID: String,
        file: BitchatFilePacket,
        transferId: String,
        allowLegacyFallback: Boolean
    ): PrivateMediaPreparation
    fun cancelFileTransfer(transferId: String): Boolean

    fun sendBroadcastAnnounce()
    fun sendAnnouncementToPeer(peerID: String)

    fun getPeerNicknames(): Map<String, String>
    fun getPeerRSSI(): Map<String, Int>
    fun getActivePeerCount(): Int
    fun hasEstablishedSession(peerID: String): Boolean
    fun getSessionState(peerID: String): com.bitchat.android.noise.NoiseSession.NoiseSessionState
    fun initiateNoiseHandshake(peerID: String)
    fun getPeerFingerprint(peerID: String): String?
    fun getPeerInfo(peerID: String): PeerInfo?
    /** MoshGrid: per-transport readiness for path choice. Transports without Wi-Fi report it as Bluetooth. */
    fun linkFor(peerID: String): MeshLink {
        val info = getPeerInfo(peerID)
        return MeshLink(false, null, hasEstablishedSession(peerID) && info?.isConnected == true, info?.lastSeen,
            bleDirect = info?.isDirectConnection == true)
    }
    fun updatePeerInfo(
        peerID: String,
        nickname: String,
        noisePublicKey: ByteArray,
        signingPublicKey: ByteArray,
        isVerified: Boolean
    ): Boolean
    fun getIdentityFingerprint(): String
    fun getStaticNoisePublicKey(): ByteArray?
    fun shouldShowEncryptionIcon(peerID: String): Boolean
    fun getEncryptedPeers(): List<String>

    fun getDeviceAddressForPeer(peerID: String): String?
    fun getDeviceAddressToPeerMapping(): Map<String, String>
    fun printDeviceAddressesForPeers(): String
    fun getDebugStatus(): String

    fun clearAllInternalData()
    /** Returns true only when every transport's persistent identity was wiped from disk. */
    fun clearAllEncryptionData(): Boolean
}
