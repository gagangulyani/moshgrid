package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Broadcast (1.7): one text to the friends I tick; each gets it in their own chat, marked as a broadcast to N friends. */
class MessageFriendsTest {
    @Test fun twoOrMoreTickedSaysBroadcastToN() = assertEquals("Broadcast to 4 friends: Leaving at 11", MessageFriends.text("Leaving at 11", picked = 4, total = 4))
    @Test fun someTickedStillSaysHowMany() = assertEquals("Broadcast to 2 friends: Leaving at 11", MessageFriends.text("Leaving at 11", picked = 2, total = 4))
    @Test fun oneTickedIsAPlainMessage() = assertEquals("Leaving at 11", MessageFriends.text("Leaving at 11", picked = 1, total = 4))
    @Test fun textIsTrimmed() = assertEquals("Broadcast to 3 friends: hi", MessageFriends.text("  hi  ", picked = 3, total = 3))

    @Test fun parsesTheNewPrefix() = assertEquals(MessageFriends.Parsed(5, "Last train is 11:40"), MessageFriends.parse("Broadcast to 5 friends: Last train is 11:40"))
    @Test fun parsesTheOldAllFriendsPrefix() = assertEquals(MessageFriends.Parsed(null, "Leaving at 11"), MessageFriends.parse("To all friends: Leaving at 11"))
    @Test fun parsesTheOldSomeFriendsPrefix() = assertEquals(MessageFriends.Parsed(null, "Leaving at 11"), MessageFriends.parse("To some friends: Leaving at 11"))
    @Test fun aPlainMessageIsNotABroadcast() = assertNull(MessageFriends.parse("Leaving at 11"))
    @Test fun aCountThatIsNotANumberIsNotABroadcast() = assertNull(MessageFriends.parse("Broadcast to x friends: hi"))
    @Test fun roundTrips() = assertEquals(MessageFriends.Parsed(6, "Water point by gate 3"), MessageFriends.parse(MessageFriends.text("Water point by gate 3", 6, 6)))
}
