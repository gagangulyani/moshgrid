package com.bitchat.android.mosh

/** What each row on You says under its name (1.9, board You). Pure, so it can be tested. */
object YouLines {
    /** Who can see me: "3 of 4 friends", with " · until 06:00" while that is set. */
    fun whoSees(share: Boolean, friends: Int, paused: Int, until: String? = null): String {
        val who = when {
            !share -> return "Nobody"
            friends == 0 -> "Friends, once you add some"
            paused == 0 -> if (friends == 1) "1 friend" else "All $friends friends"
            else -> "${friends - paused} of $friends friends"
        }
        return if (until != null) "$who · ${until.replaceFirstChar { it.lowercase() }}" else who
    }

    fun phoneCheck(broken: Int): String = when (broken) {
        0 -> "All good"
        1 -> "1 thing to fix"
        else -> "$broken things to fix"
    }

    /** Saved maps (name to bytes), newest first: "Amsterdam, 84 MB". */
    fun maps(maps: List<Pair<String, Long>>): String = when (maps.size) {
        0 -> "For when there's no signal"
        1 -> "${maps[0].first}, ${OfflineMapMath.sizeWords(maps[0].second)}"
        else -> "${maps[0].first} and ${maps.size - 1} more, ${OfflineMapMath.sizeWords(maps.sumOf { it.second })}"
    }

    fun blocked(n: Int): String = when (n) {
        0 -> "Nobody"
        1 -> "1 person"
        else -> "$n people"
    }
}
