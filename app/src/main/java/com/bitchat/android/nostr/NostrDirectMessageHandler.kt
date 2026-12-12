package com.bitchat.android.nostr

import android.app.Application
import android.util.Log
import com.bitchat.android.favorites.FavoriteControlMessage
import com.bitchat.android.favorites.FavoritesPersistenceService
import com.bitchat.android.model.BitchatFilePacket
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.model.NoisePayload
import com.bitchat.android.model.NoisePayloadType
import com.bitchat.android.model.PrivateMessagePacket
import com.bitchat.android.protocol.BitchatPacket
import com.bitchat.android.services.ContactDirectory
import com.bitchat.android.services.ContactIdentityResolver
import com.bitchat.android.services.SeenMessageStore
import com.bitchat.android.ui.ChatState
import com.bitchat.android.ui.PrivateChatManager
import com.bitchat.android.ui.PrivateMessageOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

class NostrDirectMessageHandler(
    private val application: Application,
    private val state: ChatState,
    private val privateChatManager: PrivateChatManager,
    private val updateDeliveryStatus: (String, DeliveryStatus) -> Unit,
    private val scope: CoroutineScope,
    private val repo: GeohashRepository,
    private val dataManager: com.bitchat.android.ui.DataManager,
    private val seenStoreProvider: () -> SeenMessageStore = {
        SeenMessageStore.getInstance(application)
    },
    ackClock: () -> Long = System::currentTimeMillis
) {
    companion object { private const val TAG = "NostrDirectMessageHandler" }

    private val seenStore by lazy(seenStoreProvider)
    /** MoshGrid: pieces of photos and voice notes until each file is complete. */
    private val mediaAssembler = com.bitchat.android.mosh.ChunkAssembler(System::currentTimeMillis)

    // Simple event deduplication
    private val processedIds = ArrayDeque<String>()
    private val seen = HashSet<String>()
    private val max = 2000

    private fun dedupe(id: String): Boolean {
        if (seen.contains(id)) return true
        seen.add(id)
        processedIds.addLast(id)
        if (processedIds.size > max) {
            val old = processedIds.removeFirst()
            seen.remove(old)
        }
        return false
    }

    fun onGiftWrap(giftWrap: NostrEvent, geohash: String, identity: NostrIdentity) {
        scope.launch {
            try {
                if (dedupe(giftWrap.id)) return@launch

                val messageAge = System.currentTimeMillis() / 1000 - giftWrap.createdAt
                if (messageAge > 173700) return@launch // 48 hours + 15 mins

                val decryptResult = NostrProtocol.decryptPrivateMessage(giftWrap, identity)
                if (decryptResult == null) {
                    Log.w(TAG, "Failed to decrypt Nostr message")
                    return@launch
                }

                val (content, rawSenderPubkey, rumorTimestamp) = decryptResult
                val senderPubkey = rawSenderPubkey.lowercase()

                // If sender is blocked for geohash contexts, drop any events from this pubkey
                // Applies to both geohash DMs (geohash != "") and account DMs (geohash == "")
                if (dataManager.isGeohashUserBlocked(senderPubkey)) return@launch
                if (!content.startsWith(NostrEmbeddedBitChat.PREFIX)) return@launch

                val base64Content = content.removePrefix(NostrEmbeddedBitChat.PREFIX)
                val packetData = base64URLDecode(base64Content) ?: return@launch
                val packet = BitchatPacket.fromBinaryData(packetData) ?: return@launch

                if (packet.type != com.bitchat.android.protocol.MessageType.NOISE_ENCRYPTED.value) return@launch

                val noisePayload = NoisePayload.decode(packet.payload) ?: return@launch
                val messageTimestamp = Date(rumorTimestamp * 1000L)
                val convKey = "nostr_${senderPubkey.take(16)}"
                repo.putNostrKeyMapping(convKey, senderPubkey)
                com.bitchat.android.nostr.GeohashAliasRegistry.put(convKey, senderPubkey)
                if (geohash.isNotEmpty()) {
                    // Remember which geohash this conversation belongs to so we can subscribe on-demand
                    repo.setConversationGeohash(convKey, geohash)
                    GeohashConversationRegistry.set(convKey, geohash)
                }

                // Ensure sender appears in geohash people list even if they haven't posted publicly yet
                if (geohash.isNotEmpty()) {
                    // Cache a best-effort nickname and mark as participant
                    val cached = repo.getCachedNickname(senderPubkey)
                    if (cached == null) {
                        val base = repo.displayNameForNostrPubkeyUI(senderPubkey).substringBefore("#")
                        repo.cacheNickname(senderPubkey, base)
                    }
                    repo.updateParticipant(geohash, senderPubkey, messageTimestamp)
                }

                val senderNickname = repo.displayNameForNostrPubkeyUI(senderPubkey)
                val conversationID = ContactDirectory.canonicalConversationId(convKey)

                processNoisePayload(noisePayload, conversationID, senderNickname, messageTimestamp, senderPubkey, identity)

            } catch (e: Exception) {
                Log.e(TAG, "onGiftWrap error: ${e.message}")
            }
        }
    }

    /** Copies of one id acked at most once a minute (a lost ack makes the sender's outbox send the same id again). */
    private val ackGate = DeliveryAckGate(ackClock)

    /**
     * Sends a delivery ack over Nostr for every copy of [messageID], like Bluetooth does: a saved ack doesn't
     * stop it, since that ack may have been lost. Rate-limited per id by [ackGate].
     */
    private fun ackDeliveryOnce(messageID: String, senderPubkey: String, recipientIdentity: NostrIdentity) {
        if (!ackGate.tryAck(messageID)) return
        NostrTransport.getInstance(application).sendDeliveryAckGeohash(messageID, senderPubkey, recipientIdentity)
        seenStore.markDelivered(messageID)
    }

    private suspend fun processNoisePayload(
        payload: NoisePayload,
        conversationID: String,
        senderNickname: String,
        timestamp: Date,
        senderPubkey: String,
        recipientIdentity: NostrIdentity
    ) {
        when (payload.type) {
            NoisePayloadType.PRIVATE_MESSAGE -> {
                val pm = PrivateMessagePacket.decode(payload.data) ?: return
                val existingMessages = state.getPrivateChatsValue()[conversationID] ?: emptyList()
                if (existingMessages.any { it.id == pm.messageID }) {
                    // A late internet copy of a message that came another way (its ack may have been lost): ack once.
                    ackDeliveryOnce(pm.messageID, senderPubkey, recipientIdentity)
                    return
                }

                val favoriteControl = FavoriteControlMessage.parse(pm.content)
                if (favoriteControl != null) {
                    val admitted = handleFavoriteControl(
                        favoriteControl,
                        conversationID,
                        senderNickname,
                        timestamp,
                        senderPubkey
                    )
                    if (!admitted) return
                    ackDeliveryOnce(pm.messageID, senderPubkey, recipientIdentity)
                    return
                }

                if (!fromFriend(senderPubkey)) return

                val message = BitchatMessage(
                    id = pm.messageID,
                    sender = senderNickname,
                    content = com.bitchat.android.mosh.DeletedMessage.cleanIncoming(pm.content),
                    timestamp = timestamp,
                    isRelay = false,
                    isPrivate = true,
                    recipientNickname = state.getNicknameValue(),
                    senderPeerID = conversationID,
                    senderNostrPubkey = senderPubkey,
                    deliveryStatus = DeliveryStatus.Delivered(to = state.getNicknameValue() ?: "Unknown", at = Date())
                )

                val isViewing = com.bitchat.android.mosh.ChatFocus.isViewing(state.getSelectedPrivateChatPeerValue(), conversationID)
                val suppressUnread = seenStore.hasBeenReadLocally(pm.messageID)

                val admitted = withContext(Dispatchers.Main) {
                    privateChatManager.handleIncomingPrivateMessageDurably(
                        message = message,
                        suppressUnread = suppressUnread,
                        origin = PrivateMessageOrigin.NOSTR
                    )
                }
                if (!admitted) {
                    // Had it already (e.g. the chat was deleted here): no row comes back, but the sender's
                    // outbox should hear it arrived, or it keeps sending the same id for a day.
                    if (com.bitchat.android.services.AppStateStore.hasSeenMessage(pm.messageID)) {
                        ackDeliveryOnce(pm.messageID, senderPubkey, recipientIdentity)
                    }
                    return
                }

                ackDeliveryOnce(pm.messageID, senderPubkey, recipientIdentity)

                if (isViewing && !suppressUnread) {
                    val nostrTransport = NostrTransport.getInstance(application)
                    // Read receipts off (1.7.1 switch): read here, but no "seen" goes back.
                    if (com.bitchat.android.mosh.ReadReceipts.on()) {
                        nostrTransport.sendReadReceiptGeohash(pm.messageID, senderPubkey, recipientIdentity)
                    }
                    seenStore.markReadLocally(pm.messageID)
                    seenStore.markReadReceiptSent(pm.messageID)
                }
            }
            NoisePayloadType.DELIVERED -> {
                val messageId = String(payload.data, Charsets.UTF_8)
                com.bitchat.android.mosh.MessageStatusTimes.record(messageId, DeliveryStatus.Delivered(conversationID, Date()),
                    System.currentTimeMillis(), com.bitchat.android.mosh.Via.INTERNET)
                withContext(Dispatchers.Main) {
                    updateDeliveryStatus(
                        messageId,
                        DeliveryStatus.Delivered(conversationID, Date())
                    )
                }
            }
            NoisePayloadType.READ_RECEIPT -> {
                val messageId = String(payload.data, Charsets.UTF_8)
                withContext(Dispatchers.Main) {
                    updateDeliveryStatus(
                        messageId,
                        DeliveryStatus.Read(conversationID, Date())
                    )
                }
            }
            NoisePayloadType.ANNOUNCE -> Unit // only over Bluetooth; over the internet it comes from the relay directly
            NoisePayloadType.MEDIA_CHUNK -> {
                // MoshGrid: a piece of a friend's photo or voice note. Friends only; when all pieces are
                // in, it is the sender's message (same id), so ticks and read receipts work as for text.
                val friendKey = FavoritesPersistenceService.shared.findNoiseKey(senderPubkey) ?: return
                val friendPeer = com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(friendKey) ?: return
                if (!com.bitchat.android.mosh.MoshRuntime.isInitialised || !com.bitchat.android.mosh.MoshRuntime.friends.isFriend(friendPeer)) return
                val chunk = com.bitchat.android.mosh.MediaChunks.decode(payload.data) ?: return
                val (messageId, whole) = mediaAssembler.add(senderPubkey, chunk) ?: return
                val file = BitchatFilePacket.decode(whole) ?: return
                if (state.getPrivateChatsValue()[conversationID]?.any { it.id == messageId } == true) return
                val savedPath = com.bitchat.android.features.file.FileUtils.saveIncomingFile(application, file)
                val message = BitchatMessage(
                    id = messageId,
                    sender = senderNickname,
                    content = savedPath,
                    type = com.bitchat.android.features.file.FileUtils.messageTypeForMime(file.mimeType),
                    timestamp = timestamp,
                    isRelay = false,
                    isPrivate = true,
                    recipientNickname = state.getNicknameValue(),
                    senderPeerID = conversationID,
                    senderNostrPubkey = senderPubkey
                )
                val admitted = withContext(Dispatchers.Main) {
                    privateChatManager.handleIncomingPrivateMessageDurably(message = message, suppressUnread = false, origin = PrivateMessageOrigin.NOSTR)
                }
                if (!admitted) {
                    com.bitchat.android.features.file.FileUtils.deleteStoredMediaPaths(application, listOf(savedPath))
                    return
                }
                ackDeliveryOnce(messageId, senderPubkey, recipientIdentity)
            }
            NoisePayloadType.FILE_TRANSFER -> {
                if (!fromFriend(senderPubkey)) return
                // Properly handle encrypted file transfer
                val file = BitchatFilePacket.decode(payload.data)
                if (file != null) {
                    val uniqueMsgId = java.util.UUID.randomUUID().toString().uppercase()
                    val savedPath = com.bitchat.android.features.file.FileUtils.saveIncomingFile(application, file)
                    val message = BitchatMessage(
                        id = uniqueMsgId,
                        sender = senderNickname,
                        content = savedPath,
                        type = com.bitchat.android.features.file.FileUtils.messageTypeForMime(file.mimeType),
                        timestamp = timestamp,
                        isRelay = false,
                        isPrivate = true,
                        recipientNickname = state.getNicknameValue(),
                        senderPeerID = conversationID,
                        senderNostrPubkey = senderPubkey
                    )
                    Log.d(TAG, "📄 Saved Nostr encrypted incoming file to $savedPath (msgId=$uniqueMsgId)")
                    val admitted = withContext(Dispatchers.Main) {
                        privateChatManager.handleIncomingPrivateMessageDurably(
                            message = message,
                            suppressUnread = false,
                            origin = PrivateMessageOrigin.NOSTR
                        )
                    }
                    if (!admitted) {
                        com.bitchat.android.features.file.FileUtils.deleteStoredMediaPaths(
                            application,
                            listOf(savedPath)
                        )
                    }
                } else {
                    Log.w(TAG, "Failed to decode Nostr file transfer from $conversationID")
                }
            }
            NoisePayloadType.VERIFY_CHALLENGE,
            NoisePayloadType.VERIFY_RESPONSE,
            NoisePayloadType.VOICE_FRAME,
            NoisePayloadType.PEER_STATE -> Unit // Peer state is bound to a live mesh Noise generation.
            NoisePayloadType.FRIEND_INVITE -> {
                // MoshGrid: invite requests come from people who are not friends yet; MoshInvites checks the token.
                (com.bitchat.android.mosh.MoshCodec.decode(payload) as? com.bitchat.android.mosh.FriendInvite)
                    ?.let { com.bitchat.android.mosh.MoshInvites.onReceived(application, senderPubkey, it) }
            }
            NoisePayloadType.MESSAGE_DELETE -> {
                // MoshGrid 1.8: the sender deletes one of their messages here too (docs/MOSH_DELETE.md). The
                // seal's signer decides whose chat it is; applied only to a message they wrote. Every copy is
                // acked (a lost ack would otherwise leave the sender retrying until its cap).
                val delete = com.bitchat.android.mosh.MoshCodec.decode(payload) as? com.bitchat.android.mosh.MessageDelete ?: return
                // Only a friend's delete for a message not here yet is kept (a stranger could churn that list).
                val fromFriend = FavoritesPersistenceService.shared.findNoiseKey(senderPubkey)
                    ?.let { com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(it) }
                    ?.let { com.bitchat.android.mosh.MoshRuntime.isInitialised && com.bitchat.android.mosh.MoshRuntime.friends.isFriend(it) } == true
                if (com.bitchat.android.services.MessageDeletes.onReceived(application, conversationID, fromFriend, delete)) {
                    NostrTransport.getInstance(application).sendDeliveryAckGeohash(delete.deleteId, senderPubkey, recipientIdentity)
                }
            }
            NoisePayloadType.LOCATION,
            NoisePayloadType.MEETING_POINT,
            NoisePayloadType.HELP,
            NoisePayloadType.HELP_CANCEL,
            NoisePayloadType.GROUP_ROSTER,
            NoisePayloadType.GROUP_MESSAGE,
            NoisePayloadType.GROUP_RECEIPT,
            NoisePayloadType.RING,
            NoisePayloadType.FIND_FLASH,
            NoisePayloadType.FIND_SESSION,
            NoisePayloadType.PROFILE_PHOTO -> {
                // MoshGrid: map the Nostr sender back to their mesh peer ID, then friend-gate.
                // Group members who are not friends are found by the Nostr key their group's creator gave us.
                val noiseKey = com.bitchat.android.favorites.FavoritesPersistenceService.shared.findNoiseKey(senderPubkey)
                    ?: if (com.bitchat.android.mosh.MoshCodec.isGroupType(payload.type) || payload.type == NoisePayloadType.RING)
                        com.bitchat.android.mosh.MoshCodec.decode(payload)?.let { com.bitchat.android.mosh.MoshGroups.noiseKeyForNostr(senderPubkey, it) } else null
                val peerID = noiseKey?.let { com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(it) } ?: return
                com.bitchat.android.mosh.MoshInbox.receive(peerID, payload)
            }
        }
    }

    /** The Bluetooth path's rule ([com.bitchat.android.mosh.MoshInbox.takesChatFrom]) for a message signed by [senderPubkey]. */
    private fun fromFriend(senderPubkey: String): Boolean {
        val inbox = com.bitchat.android.mosh.MoshInbox
        if (inbox.friends == null) return true
        val key = FavoritesPersistenceService.shared.findNoiseKey(senderPubkey) ?: return false
        return inbox.takesChatFrom(com.bitchat.android.noise.NoisePeerIdentity.derivePeerID(key) ?: return false)
    }

    private suspend fun handleFavoriteControl(
        control: FavoriteControlMessage,
        conversationID: String,
        senderNickname: String,
        timestamp: Date,
        senderPubkey: String
    ): Boolean {
        return try {
            // Only the signer's own relationship can change: a note naming someone else's npub is about the signer.
            val senderNpub = com.bitchat.android.mosh.FriendHeal.trustedNpub(control.npub, ContactIdentityResolver.npubFromHex(senderPubkey))
            val noiseKey = senderNpub?.let { FavoritesPersistenceService.shared.findNoiseKey(it) }
                ?: FavoritesPersistenceService.shared.findNoiseKey(senderPubkey)

            if (noiseKey == null) {
                Log.w(TAG, "Favorite notification from Nostr sender without known Noise key: ${senderPubkey.take(16)}...")
                // MoshGrid: someone added me but I can't tell who over the internet; count it so it shows in monitoring.
                com.bitchat.android.mosh.MoshMonitor.event(application, "friend_note_blocked")
                return false
            }

            FavoritesPersistenceService.shared.updatePeerFavoritedUs(noiseKey, control.isFavorite)
            if (!control.isFavorite) com.bitchat.android.mosh.MoshRuntime.friendHeal?.onRemovedMe(noiseKey.joinToString("") { "%02x".format(it) })
            senderNpub?.let { FavoritesPersistenceService.shared.updateNostrPublicKey(noiseKey, it) }
            val targetConversationID = ContactDirectory.canonicalConversationId(conversationID)

            val relationship = FavoritesPersistenceService.shared.getFavoriteStatus(noiseKey)
            val displayName = relationship
                ?.peerNickname
                ?.takeUnless { it.equals("Unknown", ignoreCase = true) }
                ?: senderNickname
            val notice = com.bitchat.android.mosh.MoshNotices.friendChange(displayName, control.isFavorite, relationship?.isFavorite == true) ?: return true
            val systemMessage = BitchatMessage(
                sender = "system",
                content = notice,
                timestamp = timestamp,
                isRelay = false,
                isPrivate = true,
                senderPeerID = targetConversationID
            )

            withContext(Dispatchers.Main) {
                privateChatManager.handleIncomingPrivateMessageDurably(
                    message = systemMessage,
                    suppressUnread = true,
                    origin = PrivateMessageOrigin.NOSTR
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to handle Nostr favorite notification: ${e.message}")
            false
        }
    }

    private fun base64URLDecode(input: String): ByteArray? {
        return try {
            val padded = input.replace("-", "+")
                .replace("_", "/")
                .let { str ->
                    val padding = (4 - str.length % 4) % 4
                    str + "=".repeat(padding)
                }
            android.util.Base64.decode(padded, android.util.Base64.DEFAULT)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode base64url: ${e.message}")
            null
        }
    }
}
