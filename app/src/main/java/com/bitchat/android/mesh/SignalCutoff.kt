package com.bitchat.android.mesh

/**
 * The saver modes ignore weak adverts (below [PowerManager.getRSSIThreshold]) so a crowd of far phones
 * doesn't eat the link slots. A friend is never ignored for a weak signal: walking toward them, the link
 * should form as soon as their advert is heard at all (1.8, W2.1). Costs no battery: the scan runs anyway.
 */
object SignalCutoff {
    enum class Verdict { CONNECT, CONNECT_FRIEND_BELOW_CUTOFF, IGNORE }

    /** [isFriend] is only asked below the cutoff, so the friend list isn't read for every advert. */
    fun judge(rssi: Int, cutoff: Int, isFriend: () -> Boolean): Verdict = when {
        rssi >= cutoff -> Verdict.CONNECT
        isFriend() -> Verdict.CONNECT_FRIEND_BELOW_CUTOFF
        else -> Verdict.IGNORE
    }
}

/**
 * Friends' peer IDs, read at most once per [refreshMs] (a scan can report dozens of adverts a second, and the
 * friend list sits in encrypted storage). A friend added a moment ago is known within [refreshMs].
 */
class FriendIdCache(
    private val refreshMs: Long = 10_000L,
    private val clock: () -> Long,
    private val load: () -> Set<String>,
) {
    @Volatile private var ids: Set<String> = emptySet()
    @Volatile private var readAt: Long? = null

    fun isFriend(peerID: String?): Boolean {
        if (peerID == null) return false
        val now = clock()
        val last = readAt
        if (last == null || now - last >= refreshMs || now < last) {
            ids = runCatching(load).getOrDefault(emptySet())
            readAt = now
        }
        return peerID in ids
    }

    companion object {
        /** MoshGrid's friends (any status but "not a friend"), on the phone's monotonic clock. */
        fun moshFriends() = FriendIdCache(clock = { android.os.SystemClock.elapsedRealtime() }) {
            val runtime = com.bitchat.android.mosh.MoshRuntime
            if (runtime.isInitialised) runtime.friends.friends().map { it.peerID }.toSet() else emptySet()
        }
    }
}
