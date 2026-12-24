package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R8: "Send where I am" on a ring reaches only a mutual friend I haven't paused, and only once I'm unlocked. Synthetic data. */
class RingAnswerTest {
    private val here = LocationUpdate(0.5, 0.25, 8f, 1_800_000_000_000L, 70)
    private val sent = mutableListOf<Pair<LocationUpdate, String>>()
    private fun send(p: LocationUpdate, to: String) { sent += p to to }

    @Test fun `a group member who isn't a friend gets no button and nothing is sent`() {
        assertFalse(RingAnswer.placeButton(isMutualFriend = false, isPaused = false))
        assertFalse(RingAnswer.sendWhereIAm("pRosa", mutualFriends = setOf("pBen", "pJo"), paused = emptySet(), here = here, send = ::send))
        assertTrue(sent.isEmpty())
    }

    @Test fun `a paused friend gets no button and nothing is sent`() {
        assertFalse(RingAnswer.placeButton(isMutualFriend = true, isPaused = true))
        assertFalse(RingAnswer.sendWhereIAm("pBen", setOf("pBen", "pJo"), paused = setOf("pBen"), here = here, send = ::send))
        assertTrue(sent.isEmpty())
    }

    @Test fun `a mutual friend gets one location, sent to the ringer only`() {
        assertTrue(RingAnswer.placeButton(isMutualFriend = true, isPaused = false))
        assertTrue(RingAnswer.sendWhereIAm("pBen", setOf("pBen", "pJo"), emptySet(), here, ::send))
        assertEquals(listOf(here to "pBen"), sent)
    }

    @Test fun `no fix yet, nothing is sent`() {
        assertFalse(RingAnswer.sendWhereIAm("pBen", setOf("pBen"), emptySet(), null, ::send))
        assertTrue(sent.isEmpty())
    }

    @Test fun `locked, nothing goes until the unlock succeeds`() {
        var unlockDone: ((Boolean) -> Unit)? = null
        var went = 0
        RingAnswer.whenUnlocked(locked = true, unlock = { unlockDone = it }) { went++ }
        assertEquals(0, went)
        unlockDone!!(true)
        assertEquals(1, went)
    }

    @Test fun `unlock cancelled, nothing goes`() {
        var went = 0
        RingAnswer.whenUnlocked(locked = true, unlock = { it(false) }) { went++ }
        assertEquals(0, went)
    }

    @Test fun `unlocked, it goes at once`() {
        var went = 0
        var asked = false
        RingAnswer.whenUnlocked(locked = false, unlock = { asked = true }) { went++ }
        assertEquals(1, went)
        assertFalse(asked)
    }
}
