package com.bitchat.android.services

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.BitchatMessageType
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.DeletedMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

// Synthetic names and ids only (AGENTS.md privacy rules).
class OrphanSendsTest {
    private val me = "1111222233334444"
    private val now = 10L * 24 * 60 * 60_000
    private val jo = "contact_jo"

    private fun mine(id: String, ageMs: Long, status: DeliveryStatus? = DeliveryStatus.Sending,
                     type: BitchatMessageType = BitchatMessageType.Message, content: String = "see you at the bar") =
        BitchatMessage(id = id, sender = "Ana", content = content, type = type, timestamp = Date(now - ageMs),
            isPrivate = true, recipientNickname = "Jo", senderPeerID = me, deliveryStatus = status)

    private fun pick(vararg m: BitchatMessage, conv: String = jo, inOutbox: Set<String> = emptySet()) =
        OrphanSends.pick(mapOf(conv to m.toList()), me, { it in inOutbox }, now)

    @Test fun `a message left sending or sent with no outbox entry goes back in the outbox`() {
        val p = pick(mine("a", 5 * 60_000), mine("b", 60 * 60_000, DeliveryStatus.Sent))
        assertEquals(listOf("a", "b"), p.requeue.map { it.id })
        assertEquals(jo, p.requeue.first().conversationId)
        assertEquals("see you at the bar", p.requeue.first().content)
        assertEquals("Jo", p.requeue.first().nickname)
        assertEquals(emptyList<String>(), p.fail)
    }

    @Test fun `older than the outbox's 24 h it shows Not sent instead`() {
        val p = pick(mine("old", Outbox.TTL_MS + 1))
        assertEquals(emptyList<OrphanSends.Orphan>(), p.requeue)
        assertEquals(listOf("old"), p.fail)
    }

    @Test fun `left alone - new, in the outbox, delivered, failed, media, deleted, from the friend, geohash chats`() {
        val p = pick(
            mine("new", OrphanSends.MIN_AGE_MS - 1),
            mine("queued", 5 * 60_000),
            mine("got", 5 * 60_000, DeliveryStatus.Delivered("Jo", Date(now))),
            mine("failed", 5 * 60_000, DeliveryStatus.Failed("x")),
            mine("photo", 5 * 60_000, type = BitchatMessageType.Image),
            mine("gone", 5 * 60_000, content = DeletedMessage.MARK),
            mine("theirs", 5 * 60_000).copy(senderPeerID = "contact_jo"),
            mine("sys", 5 * 60_000).copy(sender = "system"),
            inOutbox = setOf("queued"))
        assertEquals(emptyList<OrphanSends.Orphan>(), p.requeue)
        assertEquals(emptyList<String>(), p.fail)
        val geo = pick(mine("g", 5 * 60_000), conv = "nostr_0123456789abcdef")
        assertEquals(emptyList<OrphanSends.Orphan>(), geo.requeue)
        assertEquals(emptyList<String>(), geo.fail)
    }
}
