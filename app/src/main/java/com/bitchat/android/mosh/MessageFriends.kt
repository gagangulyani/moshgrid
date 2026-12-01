package com.bitchat.android.mosh

/**
 * "Message friends" (1.6.1): one text to the friends I tick, each as their own private message. The first words say
 * it went to more than one person, so nobody mistakes it for a message only to them. A message to one friend is plain.
 */
object MessageFriends {
    fun text(text: String, picked: Int, total: Int): String {
        val t = text.trim()
        return when {
            picked <= 1 -> t
            picked >= total -> "To all friends: $t"
            else -> "To some friends: $t"
        }
    }
}
