package com.bitchat.android.mosh

/**
 * Ring limits, per friend and per rolling hour, kept by both sides: I can ring a friend
 * [MAX_PER_HOUR] times an hour; a friend's extra rings arrive as a quiet notification, not an alarm.
 */
class RingBook(private val clock: () -> Long) {
    private val sent = HashMap<String, ArrayDeque<Long>>()
    private val received = HashMap<String, ArrayDeque<Long>>()

    @Synchronized fun canRing(peer: String): Boolean = recent(sent, peer).size < MAX_PER_HOUR

    @Synchronized fun noteSent(peer: String) { recent(sent, peer).addLast(clock()) }

    /** When the next ring to [peer] is allowed, or null when it is allowed now. */
    @Synchronized fun nextAllowedAt(peer: String): Long? {
        val q = recent(sent, peer)
        return if (q.size < MAX_PER_HOUR) null else q.first() + HOUR_MS
    }

    /** True if this incoming ring may sound the alarm (and counts it). */
    @Synchronized fun acceptIncoming(peer: String): Boolean {
        val q = recent(received, peer)
        if (q.size >= MAX_PER_HOUR) return false
        q.addLast(clock())
        return true
    }

    private fun recent(map: HashMap<String, ArrayDeque<Long>>, peer: String): ArrayDeque<Long> {
        val q = map.getOrPut(peer) { ArrayDeque() }
        val now = clock()
        while (q.isNotEmpty() && now - q.first() >= HOUR_MS) q.removeFirst()
        return q
    }

    companion object {
        const val MAX_PER_HOUR = 3
        const val HOUR_MS = 60 * 60_000L
        const val RING_MS = 30_000L
        /** A ring older than this (a relay delivering late) rings nothing. */
        const val FRESH_MS = 2 * 60_000L

        fun isFresh(sentAtMs: Long, nowMs: Long): Boolean = nowMs - sentAtMs in -60_000L..FRESH_MS

        /** The alarm stops 30 s after the newest ring; never longer. */
        fun ringUntil(ringAtMs: List<Long>, nowMs: Long): Long = (ringAtMs.maxOrNull() ?: nowMs) + RING_MS
    }
}
