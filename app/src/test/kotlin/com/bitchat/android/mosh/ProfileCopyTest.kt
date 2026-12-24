package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/** Task 6.1, the friend page (boards Profile, ProfileWaiting, RemoveFriend, BlockFriend). Synthetic names. */
class ProfileCopyTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = 1_800_000_000_000L - 1_800_000_000_000L % 86_400_000L + 12 * 3_600_000L   // noon UTC

    @Test fun `how far and how fresh`() {
        assertEquals("130 m away, just now", ProfileCopy.away(130.0, 20_000))
        assertEquals("1.2 km away, 5 min ago", ProfileCopy.away(1_234.0, 5 * 60_000))
        assertEquals("130 m away, 2 h ago", ProfileCopy.away(130.0, 2 * 3_600_000))
        assertEquals("Right here, just now", ProfileCopy.away(5.0, 0))
        assertNull(ProfileCopy.away(null, null))
    }

    @Test fun `waiting for them, when I asked and why it matters`() {
        assertEquals("Hasn't accepted yet. Asked today.", ProfileCopy.asked(now - 3_600_000, now, utc))
        assertEquals("Hasn't accepted yet. Asked yesterday.", ProfileCopy.asked(now - 86_400_000, now, utc))
        assertEquals("Hasn't accepted yet. Asked 3 days ago.", ProfileCopy.asked(now - 3 * 86_400_000L, now, utc))
        assertEquals("Hasn't accepted yet.", ProfileCopy.asked(null, now, utc))
        assertEquals("Until Kai accepts, you can't find each other, and your call for help won't reach Kai.", ProfileCopy.waitingWhy("Kai"))
    }

    @Test fun `remove and block say what happens`() {
        assertEquals("Remove Jo?", ProfileCopy.removeTitle("Jo"))
        assertEquals("You stop seeing each other on Find, and can't call each other for help. Jo gets no message, " +
            "but will see you're no longer friends. To only hide where you are, use the switch instead.", ProfileCopy.removeBody("Jo"))
        assertEquals("Block Jo?", ProfileCopy.blockTitle("Jo"))
        assertEquals("Jo is removed and can't message, ring or ask to be friends again. Jo gets no message, " +
            "but will see you're no longer friends.", ProfileCopy.blockBody("Jo"))
    }
}
