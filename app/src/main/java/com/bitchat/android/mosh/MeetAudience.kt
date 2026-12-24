package com.bitchat.android.mosh

/**
 * R5: who gets my meet-up. Meet me here from a group saves its members ([MoshPrefs.meetAudience]); from Find it is
 * cleared, so every friend I share with gets it. Sending, re-sending and End all go through [recipients]. Pure.
 */
object MeetAudience {
    /** A group's audience: its members who are mutual friends, minus friends I stopped sharing with. */
    fun of(members: Set<String>, mutual: Set<String>, paused: Set<String>): Set<String> = members intersect mutual - paused

    /** Who a meeting point (set or ended) goes to: [mutual] friends in [saved] (all when null), never a paused one. */
    fun recipients(saved: Set<String>?, mutual: List<String>, paused: Set<String>): List<String> =
        mutual.filter { allows(saved, it) && it !in paused }

    fun allows(saved: Set<String>?, to: String): Boolean = saved == null || to in saved

    /**
     * Who the Meet me here sheet names: (who gets it, friends left out because I paused them). A new meet-up from a
     * group's Find goes to [group] (its member IDs), from Find to every friend; [moving] keeps the [saved] audience, so
     * Move it names the people the moved spot really goes to, whichever Find page it was opened from.
     */
    fun sheet(moving: Boolean, group: Set<String>?, saved: Set<String>?, mutual: List<String>, paused: Set<String>): Pair<List<String>, List<String>> {
        val wanted = if (moving) saved else group
        return mutual.filter { allows(wanted, it) }.partition { it !in paused }
    }

    /** The names End's dialog says the spot disappears for: the same people End is sent to. */
    fun endNames(saved: Set<String>?, mutual: List<String>, paused: Set<String>, name: (String) -> String?): List<String> =
        recipients(saved, mutual, paused).mapNotNull(name)
}
