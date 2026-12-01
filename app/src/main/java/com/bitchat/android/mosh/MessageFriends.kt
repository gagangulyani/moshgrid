package com.bitchat.android.mosh

/**
 * Broadcast (1.7, was "Message friends" in 1.6.1): one text to the friends I tick, each as their own private message.
 * The first words say it went to N friends, so nobody mistakes it for a message only to them. A message to one
 * friend is plain. Older phones sent "To all friends: " or "To some friends: ", still shown as a broadcast.
 */
object MessageFriends {
    /** A received broadcast: how many friends it went to (null for the 1.6 prefixes) and the text without the prefix. */
    data class Parsed(val count: Int?, val text: String)

    private val NEW = Regex("^Broadcast to (\\d{1,4}) friends: ", RegexOption.DOT_MATCHES_ALL)
    private val OLD = listOf("To all friends: ", "To some friends: ")

    fun text(text: String, picked: Int, total: Int): String {
        val t = text.trim()
        return if (picked <= 1) t else "Broadcast to $picked friends: $t"
    }

    fun parse(body: String): Parsed? {
        NEW.find(body)?.let { m -> return Parsed(m.groupValues[1].toInt(), body.substring(m.range.last + 1)) }
        OLD.firstOrNull { body.startsWith(it) }?.let { return Parsed(null, body.removePrefix(it)) }
        return null
    }
}
