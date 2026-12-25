package com.bitchat.android.ui.mosh

/**
 * 1.9 Chats (boards Main, ChatsMany): search and the chips only once the list is too long to look through, and a
 * short line under a name with no messages yet. Every chat shows, also one deleted in 1.8 (Ruling R1).
 */
internal object ChatsListRules {
    enum class Chip(val label: String) { ALL("All"), UNREAD("Unread"), GROUPS("Groups") }

    fun searchShown(rows: Int): Boolean = rows > SEARCH_FROM

    fun keeps(chip: Chip, unread: Int, isGroup: Boolean): Boolean = when (chip) {
        Chip.ALL -> true
        Chip.UNREAD -> unread > 0
        Chip.GROUPS -> isGroup
    }

    /** Whether a row is on the list. Without search on screen, a query or chip left over from a longer list does nothing. */
    fun shown(rows: Int, query: String, chip: Chip, name: String, unread: Int, isGroup: Boolean): Boolean =
        !searchShown(rows) || (name.contains(query.trim(), ignoreCase = true) && keeps(chip, unread, isGroup))

    /** Where row [rowIndex] sits in the Chats list: after the header and banners, and the search and chips when shown. */
    fun listIndex(rowIndex: Int, searching: Boolean): Int = if (rowIndex < 0) -1 else rowIndex + if (searching) 4 else 2

    /** [justAdded]: the person I just scanned or asked (board Added). */
    fun emptyLine(name: String, isGroup: Boolean, mutual: Boolean, justAdded: Boolean = false): String = when {
        justAdded && !isGroup -> if (mutual) "Added. Say hi!" else "Added. Waiting for $name to accept"
        isGroup -> if (mutual) "Group made. Say hi." else "You're no longer in this group"
        mutual -> "Tap to say hi"
        else -> "Waiting for $name to accept"
    }
}
