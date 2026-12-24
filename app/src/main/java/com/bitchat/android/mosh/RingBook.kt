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

    /** What a group ring sends for the word picked: the wire reason, and a chat line for words 1.9.0 can't send yet. */
    data class GroupSend(val reason: Int, val chatLine: String?)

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

        /** What a ring asks for, in words (board RingGroup); null for a plain ring. */
        fun reasonText(reason: Int): String? = when (reason) {
            Ring.REASON_REGROUP -> "Come to me"
            Ring.REASON_CHECK_CHAT -> "Check the chat"
            Ring.REASON_MEETING_POINT -> "Go to the meeting spot"
            Ring.REASON_WHERE_ARE_YOU -> "Where are you?"
            Ring.REASON_LEAVING -> "We're leaving"
            else -> null
        }

        /**
         * 1.9.0 (R7): what the group ring sheet sends for each word. "Come to me" is today's regroup (1); "Where are you?"
         * and "We're leaving" go as a plain ring (0) plus a group chat line with the words, so 1.8 phones (which drop
         * reasons above 3) still ring. 1.9.1 sends 4 and 5. A reason 1.9.0 can't send never reaches the wire.
         */
        /** The sheet's three words, in the board's order (RingGroup). */
        val GROUP_CHOICES = listOf(Ring.REASON_WHERE_ARE_YOU, Ring.REASON_REGROUP, Ring.REASON_LEAVING)
        /** One-to-one rings carry no reason until 1.9.1. */
        const val ONE_TO_ONE_REASON = Ring.REASON_NONE
        fun groupSend(choice: Int): GroupSend = when (choice) {
            Ring.REASON_WHERE_ARE_YOU, Ring.REASON_LEAVING -> GroupSend(Ring.REASON_NONE, reasonText(choice))
            in Ring.REASON_NONE..Ring.REASON_MEETING_POINT -> GroupSend(choice, null)
            else -> GroupSend(Ring.REASON_NONE, null)
        }

        /** The group ring that goes on the wire for the sheet's [choice]: its reason is [groupSend]'s, never 4 or 5. */
        fun groupRing(ringId: String, choice: Int, groupId: String, nowMs: Long): Ring =
            Ring(ringId, Ring.RING, groupSend(choice).reason, Ring.REPLY_NONE, groupId, nowMs)

        /** The ring page's and notification's title (board InRing). */
        fun ringTitle(names: List<String>): String = when (names.size) {
            0, 1 -> "${names.firstOrNull() ?: "A friend"} is ringing"
            2 -> "${names[0]} and ${names[1]} are ringing"
            else -> "${names[0]} and ${names.size - 1} others are ringing"
        }

        /** Under it: the group, and why in quotes; null for a plain one-to-one ring. Decoded from 1.9.0, also one-to-one. */
        fun ringLine(groupName: String?, reason: Int): String? {
            val why = reasonText(reason)?.let { "\u201c$it\u201d" }
            return listOfNotNull(groupName, why).joinToString(" · ").ifEmpty { null }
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
                receivedMs != null -> "Ringing on $name's phone"
                nowMs - startedMs < CONFIRM_MS -> "Sending ring to $name… $clock"
                confirms -> "Not reached yet. $name may have no signal and no Bluetooth."
                else -> "Ring sent. $name's MoshGrid may be older and can't confirm."
            }
        }
    }
}
