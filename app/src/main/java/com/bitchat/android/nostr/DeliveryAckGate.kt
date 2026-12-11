package com.bitchat.android.nostr

/**
 * At most one delivery ack per message id per [windowMs]. A duplicate internet copy means the sender
 * didn't hear the last ack, so it gets acked again, but a burst of copies doesn't send a burst of acks.
 * In memory only (a restart may ack once more). Pure: [clock] is injected.
 */
class DeliveryAckGate(
    private val clock: () -> Long,
    private val windowMs: Long = 60_000L,
    private val maxIds: Int = 2_000
) {
    private val lastAck = LinkedHashMap<String, Long>()

    /** True when [id] may be acked now (and records it). */
    @Synchronized
    fun tryAck(id: String): Boolean {
        val now = clock()
        val last = lastAck[id]
        if (last != null && now - last < windowMs) return false
        lastAck.remove(id)
        lastAck[id] = now
        while (lastAck.size > maxIds) lastAck.remove(lastAck.keys.first())
        return true
    }
}
