package com.bitchat.android.services

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.DeletedMessage

/**
 * My 1:1 text messages stuck at Sending / Sent with no outbox entry: written by 1.7.x (no outbox yet), so
 * after the upgrade they would show a clock forever with nothing retrying them. Younger than the
 * outbox's 24 h ([Outbox.TTL_MS]) they go back in the outbox under the same id; older ones are marked
 * Not sent, so "Tap to try again" shows. Pure: no Android, no I/O.
 */
object OrphanSends {
    /** Younger than this they may still be on their way into the outbox: left alone. */
    const val MIN_AGE_MS = 2 * 60_000L

    data class Orphan(val id: String, val conversationId: String, val content: String, val nickname: String)
    data class Pick(val requeue: List<Orphan>, val fail: List<String>)

    fun pick(
        chats: Map<String, List<BitchatMessage>>,
        myPeerID: String,
        inOutbox: (String) -> Boolean,
        nowMs: Long,
    ): Pick {
        val requeue = mutableListOf<Orphan>()
        val fail = mutableListOf<String>()
        chats.forEach { (conversationId, messages) ->
            // Geohash DMs never use the outbox.
            if (conversationId.startsWith("nostr_")) return@forEach
            messages.forEach { m ->
                if (m.senderPeerID != myPeerID || m.sender == "system") return@forEach
                if (m.deliveryStatus != DeliveryStatus.Sending && m.deliveryStatus != DeliveryStatus.Sent) return@forEach
                if (m.type != BitchatMessageType.Message || DeletedMessage.isDeleted(m)) return@forEach
                val age = nowMs - m.timestamp.time
                if (age < MIN_AGE_MS || inOutbox(m.id)) return@forEach
                if (age >= Outbox.TTL_MS) fail += m.id
                else requeue += Orphan(m.id, conversationId, m.content, m.recipientNickname ?: "")
            }
        }
        return Pick(requeue, fail)
    }
}
