package com.bitchat.android.mosh

/**
 * 1.9 (board QuietAsk): "Ask friends who were near Jo". Mutual friends with a recent place, each with how far they were
 * from Jo's last place; ticked when within [NEAR_M]. Someone next to me is "With you" and not ticked (I'd see Jo too).
 * The ask is a normal chat message: no wire change. Pure, so it can be tested.
 */
object QuietAsk {
    const val NEAR_M = 200.0
    /** A friend's place older than this says nothing about where Jo was. */
    const val RECENT_MS = 2 * 3_600_000L

    /** [line]: "Was 30 m from Jo", "With you", or null when Jo's last place is unknown. */
    data class Row(val peerID: String, val name: String, val line: String?, val ticked: Boolean, val fromJoM: Double?)

    fun rows(joPeer: String, joLast: LocationUpdate?, friends: List<Friend>, places: Map<String, LocationUpdate>, me: LocationUpdate?,
             nowMs: Long): List<Row> {
        val jo = friends.firstOrNull { it.peerID == joPeer }?.displayName ?: "them"
        return friends.filter { it.status == FriendStatus.FRIEND && it.peerID != joPeer }.mapNotNull { f ->
            val p = places[f.peerID]?.takeIf { nowMs - it.takenAtMs in 0..RECENT_MS } ?: return@mapNotNull null
            val withMe = me != null && SpotLines.isHere(distanceM(me.lat, me.lon, p.lat, p.lon))
            val fromJo = joLast?.let { distanceM(it.lat, it.lon, p.lat, p.lon) }
            Row(f.peerID, f.displayName,
                if (withMe) "With you" else fromJo?.let { "Was ${distanceWords(it)} from $jo" },
                ticked = !withMe && fromJo != null && fromJo <= NEAR_M, fromJoM = fromJo)
        }.sortedBy { it.fromJoM ?: Double.MAX_VALUE }
    }

    /** What each picked friend gets, as a normal chat message. [placeWord]: "by the bar" ([QuietFriend.placeWord]). */
    fun text(name: String, placeWord: String?, quietMinutes: Long?): String = when {
        placeWord != null && quietMinutes != null -> "Have you seen $name? Last place was $placeWord, ${QuietFriend.short(quietMinutes)} ago."
        quietMinutes != null -> "Have you seen $name? Their phone went quiet ${QuietFriend.short(quietMinutes)} ago."
        else -> "Have you seen $name? Their phone has gone quiet."
    }

    fun button(names: List<String>): String = if (names.isEmpty()) "Ask" else "Ask " + Notices.names(names)
}
