package com.bitchat.android.mosh

/** The chat's "jump to latest" button (1.8, W5.4): when to follow new messages, and how many came in below. */
object JumpToLatest {
    /**
     * Top-to-bottom list: the reader is at the end when the last or second-to-last item shows (one of slack, so a
     * message that just arrived below doesn't read as "scrolled up" before the list follows it).
     */
    fun atEnd(lastVisibleIndex: Int, totalItems: Int): Boolean = totalItems == 0 || lastVisibleIndex >= totalItems - 2

    /**
     * Others' messages after [anchorId] (the newest message when the reader scrolled up). [messages] = id to
     * "mine", oldest first. 0 when there is no anchor or it is gone (cleared or deleted).
     */
    fun newBelow(messages: List<Pair<String, Boolean>>, anchorId: String?): Int {
        val at = anchorId?.let { id -> messages.indexOfFirst { it.first == id } } ?: return 0
        if (at < 0) return 0
        return messages.subList(at + 1, messages.size).count { !it.second }
    }

    fun badge(count: Int): String? = when {
        count <= 0 -> null
        count > 99 -> "99+"
        else -> "$count"
    }

    fun label(count: Int): String = when {
        count <= 0 -> "Jump to latest"
        count == 1 -> "1 new message. Jump to latest"
        else -> "$count new messages. Jump to latest"
    }
}
