package com.bitchat.android.mosh

import java.util.TimeZone

/** The friend page's words (task 6.1, boards Profile, ProfileWaiting, RemoveFriend, BlockFriend). */
object ProfileCopy {
    /** "130 m away, just now"; null with no place from them. */
    fun away(distanceM: Double?, ageMs: Long?): String? {
        if (distanceM == null || ageMs == null) return null
        val far = if (distanceM <= SAME_PLACE_M) "Right here" else distanceWords(distanceM) + " away"
        val mins = ageMs.coerceAtLeast(0) / 60_000
        val age = if (mins < 1) "just now" else if (mins < 60) "$mins min ago" else "${mins / 60} h ago"
        return "$far, $age"
    }

    /** Board ProfileWaiting: when I asked ([atMs]: when I added them; null if unknown). */
    fun asked(atMs: Long?, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        if (atMs == null) return "Hasn't accepted yet."
        val days = Math.floorDiv(nowMs + zone.getOffset(nowMs), DAY_MS) - Math.floorDiv(atMs + zone.getOffset(atMs), DAY_MS)
        val ago = when { days <= 0 -> "today"; days == 1L -> "yesterday"; else -> "$days days ago" }
        return "Hasn't accepted yet. Asked $ago."
    }

    fun waitingWhy(name: String) = "Until $name accepts, you can't find each other, and your call for help won't reach $name."

    fun removeTitle(name: String) = "Remove $name?"
    fun removeBody(name: String) = "You stop seeing each other on Find, and can't call each other for help. $name gets no message, " +
        "but will see you're no longer friends. To only hide where you are, use the switch instead."
    fun blockTitle(name: String) = "Block $name?"
    fun blockBody(name: String) = "$name is removed and can't message, ring or ask to be friends again. $name gets no message, " +
        "but will see you're no longer friends."

    private const val DAY_MS = 86_400_000L
}
