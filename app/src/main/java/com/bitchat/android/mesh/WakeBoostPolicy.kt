package com.bitchat.android.mesh

import com.bitchat.android.util.AppConstants

/**
 * Wake on contact (1.8, W2.2). When a friend is heard but not linked to us (their advert in a scan, or a packet
 * of theirs relayed by other phones), Bluetooth scans without pauses for [windowMs] and announces once, so the
 * link forms as soon as they are in range. One boost at a time for everyone; pure rules, [PowerManager] applies them.
 *
 * Android silently throttles an app that starts more than 5 scans in 30 s. A boost changes the scan schedule
 * (paused to continuous), which costs at most one scan start; boosts are at least [windowMs] (60 s) apart, so a
 * boost adds at most one start to any 30 s. The scanner's own 6.5 s spacing stays the hard limit.
 */
internal class WakeBoostPolicy(
    private val windowMs: Long = WINDOW_MS,
    private val friendCooldownMs: Long = FRIEND_COOLDOWN_MS,
    private val maxPerHour: Int = MAX_PER_HOUR,
) {
    enum class Decision { STARTED, COVERED, FRIEND_COOLDOWN, HOURLY_CAP, BLOCKED }

    private var endsAt: Long? = null
    private val starts = ArrayDeque<Long>()
    private val lastFor = HashMap<String, Long>()
    private val waitingForLink = HashSet<String>()

    /** A friend not linked to us was heard at [nowMs] (a monotonic clock). [blocked]: see [isBlocked]. */
    @Synchronized
    fun onFriendHeard(peerID: String, nowMs: Long, blocked: Boolean = false): Decision {
        if (blocked) return Decision.BLOCKED
        lastFor.entries.removeAll { nowMs - it.value >= friendCooldownMs }
        val coolingDown = peerID in lastFor
        if (isActiveLocked(nowMs)) {
            if (!coolingDown) lastFor[peerID] = nowMs
            waitingForLink += peerID
            return Decision.COVERED
        }
        if (coolingDown) return Decision.FRIEND_COOLDOWN
        lastFor[peerID] = nowMs
        while (starts.isNotEmpty() && nowMs - starts.first() >= HOUR_MS) starts.removeFirst()
        if (starts.size >= maxPerHour) return Decision.HOURLY_CAP
        starts.addLast(nowMs)
        endsAt = nowMs + windowMs
        waitingForLink.clear()
        waitingForLink += peerID
        return Decision.STARTED
    }

    @Synchronized
    fun isActive(nowMs: Long): Boolean = isActiveLocked(nowMs)

    @Synchronized
    fun endsAt(): Long? = endsAt

    /** Friends heard during the running boost who are now in [direct]; each is reported once. */
    @Synchronized
    fun linked(direct: Set<String>, nowMs: Long): Set<String> {
        if (!isActiveLocked(nowMs)) return emptySet()
        val hit = waitingForLink.filterTo(HashSet()) { it in direct }
        waitingForLink -= hit
        return hit
    }

    private fun isActiveLocked(nowMs: Long): Boolean = endsAt?.let { nowMs < it } == true

    companion object {
        const val WINDOW_MS: Long = 60_000L
        const val FRIEND_COOLDOWN_MS: Long = 3 * 60_000L
        const val MAX_PER_HOUR: Int = 10
        private const val HOUR_MS: Long = 60 * 60_000L

        /** No boost while MoshGrid is turned off, at a gig (it already scans without pauses) or on critical battery. */
        fun isBlocked(off: Boolean, atAGig: Boolean, batteryPercent: Int): Boolean =
            off || atAGig || batteryPercent <= AppConstants.Power.CRITICAL_BATTERY_PERCENT
    }
}
