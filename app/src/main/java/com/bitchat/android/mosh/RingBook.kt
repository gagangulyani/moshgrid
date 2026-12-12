package com.bitchat.android.mosh

/**
 * Ring timing, per friend. Since 1.6 there is no hourly cap: I can ring a friend again as soon as the
 * last ring ends ([RING_MS]). The friend being rung protects themselves with "Silence <name> 1 h"
 * ([silence]) or the global "Let friends ring me" switch.
 */
class RingBook(private val clock: () -> Long) {
    private val lastSent = HashMap<String, Long>()
    private val silencedUntil = HashMap<String, Long>()

    @Synchronized fun canRing(peer: String): Boolean = nextAllowedAt(peer) == null

    @Synchronized fun noteSent(peer: String) { lastSent[peer] = clock() }

    /** When the next ring to [peer] is allowed (the current one ends), or null when it is allowed now. */
    @Synchronized fun nextAllowedAt(peer: String): Long? {
        val at = lastSent[peer] ?: return null
        // Never blocked by a ring "in the future": the phone's clock was set back.
        return (at + RING_MS).takeIf { it > clock() && at <= clock() }
    }

    /** Rings from [peer] arrive quietly for [SILENCE_MS]. */
    @Synchronized fun silence(peer: String) { silencedUntil[peer] = clock() + SILENCE_MS }

    @Synchronized fun isSilenced(peer: String): Boolean = (silencedUntil[peer] ?: 0L) > clock()

    companion object {
        const val RING_MS = 30_000L
        const val SILENCE_MS = 60 * 60_000L
        /** No RECEIVED by now: the ring hasn't reached their phone (yet). */
        const val CONFIRM_MS = 20_000L
        /** A ring older than this (a relay delivering late) rings nothing. */
        const val FRESH_MS = 2 * 60_000L

        fun isOver(startedMs: Long, nowMs: Long): Boolean = nowMs - startedMs !in 0..RING_MS + 5_000L

        fun isFresh(sentAtMs: Long, nowMs: Long): Boolean = nowMs - sentAtMs in -60_000L..FRESH_MS

        /** The alarm stops 30 s after the newest ring; never longer. */
        fun ringUntil(ringAtMs: List<Long>, nowMs: Long): Long = (ringAtMs.maxOrNull() ?: nowMs) + RING_MS

        /** Rings come from friends, or (1.6) from a fellow member of the group the ring names. */
        fun accepts(isFriend: Boolean, groupId: String, senderInThatGroup: Boolean): Boolean =
            isFriend || (groupId.isNotEmpty() && senderInThatGroup)

        /** What a group ring asks for, in words; null for a plain ring. */
        fun reasonText(reason: Int): String? = when (reason) {
            Ring.REASON_REGROUP -> "Meet up now"
            Ring.REASON_CHECK_CHAT -> "Check the chat"
            Ring.REASON_MEETING_POINT -> "Go to the meeting point"
            else -> null
        }

        fun isRinging(startedMs: Long, nowMs: Long, answered: Boolean, stopped: Boolean): Boolean =
            !answered && !stopped && nowMs - startedMs < RING_MS

        /**
         * What the ringer sees in the chat. [receivedMs]: when their phone said it is ringing (null: not yet);
         * [confirms]: this friend has confirmed a ring before (a 1.6 phone), so silence after 20 s means "not reached".
         */
        fun statusLine(name: String, startedMs: Long, nowMs: Long, receivedMs: Long?, quiet: Boolean,
                       answeredReply: Int?, stopped: Boolean, confirms: Boolean): String {
            val s = ((nowMs - startedMs) / 1000).coerceAtLeast(0)
            val clock = "0:%02d".format(s.coerceAtMost(59))
            return when {
                answeredReply == Ring.REPLY_OK -> "$name: I'm OK"
                answeredReply == Ring.REPLY_ON_MY_WAY -> "$name: On my way"
                answeredReply != null -> "$name picked up"
                stopped -> "You stopped ringing $name."
                nowMs - startedMs >= RING_MS && receivedMs != null -> "No answer from $name."
                receivedMs != null && quiet -> "Reached $name's phone, but rings from you are silenced there."
                receivedMs != null -> "Ringing on $name's phone · $clock"
                nowMs - startedMs < CONFIRM_MS -> "Sending ring to $name… $clock"
                confirms -> "Not reached yet. $name may have no signal and no Bluetooth."
                else -> "Ring sent. $name's MoshGrid may be older and can't confirm."
            }
        }
    }
}
