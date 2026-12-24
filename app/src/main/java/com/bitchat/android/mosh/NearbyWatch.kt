package com.bitchat.android.mosh

/**
 * "Tell me when Jo is nearby" (task 6.8, boards ProfileNearby, NearbyIn, NearbyShade). Local only: nothing is sent.
 * Fed once a minute with the watched friends who are connected over Bluetooth now (no extra scanning), it says who just
 * came back into range after at least [AWAY_MS] out of it, at most once per [QUIET_MS] each, and never a friend I'm
 * Looking for (Phase 8 rings for those). A friend first seen already in range is no news, so switching it on next to Jo,
 * or MoshGrid restarting, tells nothing.
 */
class NearbyWatch(private val clock: () -> Long) {
    /** Per watched friend: since when out of range, or null while in range. */
    private val outSince = HashMap<String, Long?>()
    private val lastTold = HashMap<String, Long>()

    @Synchronized
    fun tick(inRange: Set<String>, watched: Set<String>, looking: Set<String>): List<String> {
        val now = clock()
        outSince.keys.retainAll(watched); lastTold.keys.retainAll(watched)
        val tell = mutableListOf<String>()
        for (peer in watched) {
            val known = peer in outSince
            if (peer !in inRange) { if (!known || outSince[peer] == null) outSince[peer] = now; continue }
            val away = outSince[peer]
            outSince[peer] = null
            if (!known || away == null || now - away < AWAY_MS || peer in looking) continue
            if (lastTold[peer]?.let { now - it < QUIET_MS } == true) continue
            lastTold[peer] = now
            tell += peer
        }
        return tell
    }

    @Synchronized fun clear() { outSince.clear(); lastTold.clear() }

    companion object {
        const val AWAY_MS = 10 * 60_000L
        const val QUIET_MS = 30 * 60_000L
    }
}
