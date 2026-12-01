package com.bitchat.android.wifiaware

/**
 * How many Wi-Fi Aware data links a phone holds at once, and who gets them.
 *
 * Bluetooth is the always-on backbone; each held Wi-Fi Aware link keeps the Wi-Fi radio awake, and
 * most chips allow only a few at a time anyway. So at most [MAX_LINKS] links (open or opening),
 * and friends come first: a friend may take an established link held by a stranger.
 */
object AwareLinkBudget {
    const val MAX_LINKS = 2

    sealed interface Decision {
        data object Open : Decision
        data object Refuse : Decision
        /** Close the link to [victim] (a stranger), then open this one. */
        data class OpenEvicting(val victim: String) : Decision
    }

    fun decide(peer: String, linked: Set<String>, pending: Set<String>, isFriend: (String) -> Boolean): Decision {
        if (peer in linked || peer in pending) return Decision.Open
        if ((linked + pending).size < MAX_LINKS) return Decision.Open
        if (!isFriend(peer)) return Decision.Refuse
        val victim = linked.sorted().firstOrNull { !isFriend(it) } ?: return Decision.Refuse
        return Decision.OpenEvicting(victim)
    }
}
