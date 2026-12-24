package com.bitchat.android.mosh

/** A new group's name (R6, board NewGroup): no name field, so it is made from the members and changed with Rename. */
object GroupNames {
    /** "Ben, Jo, Priya", A to Z; past the roster's name limit, "Ben, Jo and 4 more". */
    fun fromMembers(names: List<String>): String {
        val all = names.map { it.trim() }.filter { it.isNotEmpty() }.sortedWith(String.CASE_INSENSITIVE_ORDER)
        if (all.isEmpty()) return "Group"
        fun fits(s: String) = s.toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES
        all.joinToString(", ").let { if (fits(it)) return it }
        for (n in all.size - 1 downTo 1) {
            val s = all.take(n).joinToString(", ") + " and ${all.size - n} more"
            if (fits(s)) return s
        }
        // One very long name: cut it.
        var first = all[0]
        // By whole letters: a cut through an emoji's two halves would leave half of it.
        while (first.isNotEmpty() && !fits(first)) first = first.substring(0, first.offsetByCodePoints(first.length, -1))
        return first.trimEnd().ifEmpty { "Group" }
    }
}

/** The group pages' lines (boards GroupChat, MessageInfo, GroupInfo, GroupStranger). */
object GroupLines {
    /** Under the group's name: me first ("You, Ben, Jo, Sam"). [others]: the members still in it, not me. */
    fun header(others: List<String>): String = (listOf("You") + others).joinToString(", ")

    /** Under my message: "Read by 2" once anyone read it, else null (the ticks say the rest). */
    fun readBy(status: Collection<MemberStatus>): String? =
        status.count { it.state == GroupDelivery.READ }.takeIf { it > 0 }?.let { "Read by $it" }

    /** "Who has it": one member's state, [time] when it changed. */
    fun whoHasIt(state: GroupDelivery, time: String, left: Boolean): String = when {
        left -> "Left"
        state == GroupDelivery.READ -> "Read $time"
        state == GroupDelivery.DELIVERED -> "Got it $time"
        state == GroupDelivery.SENT -> "Sent"
        else -> "Waiting for signal. We keep trying"
    }

    /**
     * Under a member's name in Group info: [away] is "Nearby" or "130 m away" for a friend with a fresh place;
     * [heardMinAgo] how long since their phone was heard. Someone who isn't my friend gets no place.
     */
    fun member(me: Boolean, made: Boolean, left: Boolean, friend: Boolean, away: String?, heardMinAgo: Int?): String = when {
        me -> "You"
        left -> "Left the group"
        made -> "Made this group"
        !friend -> "Not your friend"
        away != null -> away
        heardMinAgo != null -> "Last heard $heardMinAgo min ago"
        else -> "Friend"
    }

    /** Tapping someone in the group who isn't my friend. "Ask to be friends" needs a wire change: 1.9.1 (owner's answer 5). */
    fun stranger(group: String): String = "In $group. You can't find each other yet."
}

/** What Group info offers: Rename and Add people only to the creator, who is the only one whose roster counts. */
object GroupInfoActions {
    enum class Act { RENAME, ADD_PEOPLE, MUTE }

    fun of(creator: Boolean, closed: Boolean, members: Int): List<Act> = if (closed) emptyList() else listOfNotNull(
        Act.RENAME.takeIf { creator },
        Act.ADD_PEOPLE.takeIf { creator && members < MoshCodec.MAX_GROUP_MEMBERS },
        Act.MUTE,
    )
}
