package com.bitchat.android.mosh

/**
 * A friend's battery, as their last location update carried it (1.8, W5.4). Nothing new on the wire: every
 * [LocationUpdate] has had it since 1.0, so 1.7.x friends show it too. Only friends get location updates, and
 * pausing location (all, or for one friend) stops it too. 0 means their phone couldn't read the level.
 */
object FriendBattery {
    const val LOW_PCT = 15

    fun isLow(pct: Int): Boolean = pct in 1..LOW_PCT

    /** "battery 64%" / "battery low, 9%", or null when there is nothing to show. */
    fun label(pct: Int): String? = when {
        pct !in 1..100 -> null
        isLow(pct) -> "battery low, $pct%"
        else -> "battery $pct%"
    }

    /** " · battery 64%" to append to a line, or "". */
    fun suffix(pct: Int): String = label(pct)?.let { " · $it" } ?: ""

    /** The label on a line of its own. */
    fun line(pct: Int): String? = label(pct)?.replaceFirstChar { it.uppercase() }
}
