package com.bitchat.android.mosh

/** A location older than this is drawn faded with a "~" distance on the compass: they may have moved. */
const val STALE_AFTER_MS = 600_000L

/** Where someone sits seen from me: how far, which way (0 = north) and whether their fix is old. */
data class CompassDot(val distanceM: Double, val bearingDeg: Double, val stale: Boolean)

/** The Find compass's rules for one dot; the group compass uses the same. */
fun compassDot(me: LocationUpdate, them: LocationUpdate, now: Long): CompassDot =
    CompassDot(distanceM(me.lat, me.lon, them.lat, them.lon), bearingDeg(me.lat, me.lon, them.lat, them.lon),
        stale = now - them.takenAtMs > STALE_AFTER_MS)

/**
 * A group's compass (W7.1): which members are on it and why the others aren't. Only friends share
 * their location (docs/MOSH_GROUPS.md), so a member who isn't a friend is listed, never drawn.
 */
object GroupCompass {
    /** Older than this a direction is worse than none: off the compass, listed as "last seen". */
    const val HIDE_AFTER_MS = 3_600_000L

    enum class Why { NOT_SHARING, TOO_OLD, WAITING, NOT_FRIEND }

    data class Off(val name: String, val keyHex: String, val peerID: String?, val why: Why, val lastSeenMs: Long? = null)

    data class Split(val onCompass: List<Friend>, val off: List<Off>, val total: Int) {
        val countLine: String get() = "${onCompass.size} of $total on the compass"
    }

    /** Members other than me who haven't left, in roster order. */
    fun split(g: Group, myKey: String?, friends: List<Friend>, locations: Map<String, LocationUpdate>, now: Long): Split {
        val on = ArrayList<Friend>()
        val off = ArrayList<Off>()
        val members = g.roster.members.filter { it.noiseKeyHex != myKey && it.noiseKeyHex !in g.left }.distinctBy { it.noiseKeyHex }
        for (m in members) {
            val f = friends.firstOrNull { it.noiseKeyHex == m.noiseKeyHex && it.status != FriendStatus.NOT_FRIEND }
            val l = f?.let { locations[it.peerID] }
            when {
                f == null -> off += Off(m.name, m.noiseKeyHex, null, Why.NOT_FRIEND)
                f.status != FriendStatus.FRIEND -> off += Off(m.name, m.noiseKeyHex, null, Why.WAITING)
                l == null -> off += Off(f.displayName, m.noiseKeyHex, f.peerID, Why.NOT_SHARING)
                now - l.takenAtMs > HIDE_AFTER_MS -> off += Off(f.displayName, m.noiseKeyHex, f.peerID, Why.TOO_OLD, l.takenAtMs)
                else -> on += f
            }
        }
        return Split(on, off, members.size)
    }

    /** The small grey line after a name under the compass. */
    fun offLine(o: Off, now: Long, nextToYou: Boolean): String = when (o.why) {
        Why.NOT_SHARING -> if (nextToYou) "next to you" else "not sharing"
        Why.TOO_OLD -> "last seen " + ago(now - (o.lastSeenMs ?: now))
        Why.WAITING -> "hasn't added you yet"
        Why.NOT_FRIEND -> "not your friend"
    }

    private fun ago(ms: Long): String = if (ms < 3_600_000L) "${ms / 60_000} min ago" else "${ms / 3_600_000} h ago"
}
