package com.bitchat.android.mosh

/**
 * Words on the pages a friend's call opens (boards InRing, InComing, Waiting). Lock screen rule: while [locked] a page
 * shows no distance, direction, place or note (LockedCopyTest).
 */
object CallCopy {
    data class Page(val title: String, val sub: String?, val note: String?)

    /** "Ben is ringing" and why ([RingBook.ringLine]); a ring carries no place, so locked or not it reads the same. */
    fun inRing(title: String, line: String?, locked: Boolean) = Page(title, line, null)

    fun inComing(name: String, locked: Boolean) =
        Page("$name is coming to you", "Can you stay where you are?", if (locked) null else "$name sees where you are for up to 15 minutes.")

    /** I'm staying put and [name] is on the way: how far ([away]) and from where ([from]) only once unlocked. */
    fun waiting(name: String, away: String?, from: String?, locked: Boolean): Page {
        val where = if (locked || away == null) null else away + (from?.let { " · Coming from $it" } ?: "")
        return Page(name, "On the way to you", where)
    }
}
