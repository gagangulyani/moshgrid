package com.bitchat.android.mosh

/** The words of Help's phone notifications and toasts (1.9: "Help" everywhere, never "alert"). Pure, so it can be tested. */
object HelpCopy {
    const val CHANNEL = "Friends who need help"
    const val CHANNEL_INFO = "A friend asked for help"
    const val ENDS_CHANNEL = "When a call for help ends"
    const val ENDS_CHANNEL_INFO = "A call for help was stopped or ended"

    /** They stopped it. On 1.8.0 that could also be MoshGrid being turned off, so it doesn't say they're fine. */
    fun stopped(name: String) = "$name stopped asking for help" to "You can stop looking. Message them if you're not sure."
    /** Timed out after a day, or MoshGrid was turned off with it on. */
    fun ended(name: String) = "$name's call for help ended" to "They didn't say they're OK. Check on them."
    val RAN_OUT = "Help ended after 24 hours" to "Friends are told it timed out, not that you're OK."
    val STILL_NEED = "Still need help?" to "It stays on if you do nothing, and ends after 24 hours."
    const val ALREADY_ENDED = "That call for help has ended."

    /** Their note inside a line: "Red cap" reads "red cap", but a word in capitals ("DJ booth", "E2E") keeps them. */
    fun noteWords(note: String): String? = note.trim().takeIf { it.isNotEmpty() }
        ?.let { s -> if (s.substringBefore(' ').drop(1).any { it.isUpperCase() || it.isDigit() }) s else s.replaceFirstChar { it.lowercase() } }

    /** A friend's Help over everything (boards InHelp, InHelpLocked): title, the line under it, and the note. */
    data class InHelp(val title: String, val sub: String?, val note: String?)

    /**
     * Locked: only the name (lock screen rule: no distance, direction, place or note). [away]: "64 m", null when either
     * place is missing; [noPlace]: no place came with it; [minsAgo]: since it was last heard.
     */
    fun inHelp(name: String, locked: Boolean, away: String?, noPlace: Boolean, minsAgo: Long, note: String): InHelp {
        val title = "$name needs help"
        if (locked) return InHelp(title, "Unlock to see where", null)
        val heard = if (minsAgo < 2) null else "heard $minsAgo min ago"
        val sub = if (noPlace) "No place came with it" else listOfNotNull(away?.let { "$it away" }, heard).joinToString(" · ")
            .replaceFirstChar { it.uppercase() }.ifEmpty { null }
        return InHelp(title, sub, noteWords(note)?.let { "Look for: $it" })
    }
}
