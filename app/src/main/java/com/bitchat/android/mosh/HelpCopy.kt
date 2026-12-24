package com.bitchat.android.mosh

/** The words of Help's phone notifications and toasts (1.9: "Help" everywhere, never "alert"). Pure, so it can be tested. */
object HelpCopy {
    const val CHANNEL = "Friends who need help"
    const val CHANNEL_INFO = "A friend asked for help"
    const val ENDS_CHANNEL = "When a call for help ends"
    const val ENDS_CHANNEL_INFO = "A call for help was stopped or ended"

    /** They stopped it. On 1.8.0 that could also be MoshGrid being turned off, so it doesn't say they're fine. */
    fun stopped(name: String) = "$name stopped asking for help" to "Stop looking. Message them if unsure"
    /** Timed out after a day, or MoshGrid was turned off with it on. */
    fun ended(name: String) = "$name's call for help ended" to "They didn't say they're OK. Check in"
    val RAN_OUT = "Help ended after 24 hours" to "Friends are told it timed out"
    val STILL_NEED = "Still need help?" to "It stays on and ends after 24 hours"
    const val ALREADY_ENDED = "That call for help has ended."
    /** Going to a friend's help: the notification's button and the full screen's. */
    const val COMING = "I'm coming"
    /** [directionWords] as where someone comes from ("to your left": "from your left"). */
    fun fromWords(words: String): String = "from " + words.removePrefix("to ")
    /** [directionWords] after a distance ("64 m away, ahead of you"). */
    fun whereWords(words: String): String = if (words == "ahead") "ahead of you" else words

    /** Their note inside a line: "Red cap" reads "red cap", but a word in capitals ("DJ booth", "E2E") keeps them. */
    fun noteWords(note: String): String? = note.trim().takeIf { it.isNotEmpty() }
        ?.let { s -> if (s.substringBefore(' ').drop(1).any { it.isUpperCase() || it.isDigit() }) s else s.replaceFirstChar { it.lowercase() } }

    /** A friend's Help over everything (boards InHelp, InHelpLocked): title, the line under it, and the note. */
    data class InHelp(val title: String, val sub: String?, val note: String?)

    /**
     * Locked: only the name (lock screen rule: no distance, direction, place or note). [away]: "64 m", null when either
     * place is missing; [noPlace]: no place came with it; [minsAgo]: since it was last heard; [from]: [directionWords]
     * from where the phone points, null without a compass; [sameSpot]: within [SAME_PLACE_M].
     */
    fun inHelp(name: String, locked: Boolean, away: String?, noPlace: Boolean, minsAgo: Long, note: String, from: String? = null,
               sameSpot: Boolean = false): InHelp {
        val title = "$name needs help"
        if (locked) return InHelp(title, "Unlock to see where", null)
        val heard = if (minsAgo < 2) null else "heard $minsAgo min ago"
        // Within a few metres a way to go means nothing: "Right here", as on the friend page.
        val where = if (sameSpot && away != null) "Right here" else away?.let { a -> "$a away" + (from?.let { ", " + whereWords(it) } ?: "") }
        val sub = if (noPlace) "No place came with it" else listOfNotNull(where, heard)
            .joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { null }
        return InHelp(title, sub, noteWords(note)?.let { "Look for $it" })
    }
}
