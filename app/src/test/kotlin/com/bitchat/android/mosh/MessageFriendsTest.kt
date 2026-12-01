package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** "Message friends" (1.6.1): one text to the friends I tick; each gets it in their own chat, marked so it isn't mistaken for a private message. */
class MessageFriendsTest {
    @Test fun everyoneTickedSaysAllFriends() = assertEquals("To all friends: Leaving at 11", MessageFriends.text("Leaving at 11", picked = 4, total = 4))
    @Test fun someTickedSaysSomeFriends() = assertEquals("To some friends: Leaving at 11", MessageFriends.text("Leaving at 11", picked = 2, total = 4))
    @Test fun oneTickedIsAPlainMessage() = assertEquals("Leaving at 11", MessageFriends.text("Leaving at 11", picked = 1, total = 4))
    @Test fun textIsTrimmed() = assertEquals("To all friends: hi", MessageFriends.text("  hi  ", picked = 3, total = 3))
}
