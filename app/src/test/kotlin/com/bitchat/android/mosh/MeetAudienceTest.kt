package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/** R5: Meet me here from a group goes only to its members, and End reaches the same people. */
class MeetAudienceTest {
    private val mutual = listOf("pBen", "pJo", "pPriya", "pSam")

    @Test fun `a group's audience is its members who are mutual friends, minus those I paused`() {
        val a = MeetAudience.of(members = setOf("pBen", "pJo", "pSam", "pStranger"), mutual = mutual.toSet(), paused = setOf("pSam"))
        assertEquals(setOf("pBen", "pJo"), a)
    }

    @Test fun `no saved audience, every mutual friend I share with`() {
        assertEquals(listOf("pBen", "pJo", "pPriya"), MeetAudience.recipients(null, mutual, paused = setOf("pSam")))
        assertTrue(MeetAudience.allows(null, "pPriya"))
    }

    @Test fun `a saved group audience, only them, and End goes to the same people`() {
        val saved = setOf("pBen", "pJo")
        val set = MeetAudience.recipients(saved, mutual, paused = emptySet())
        assertEquals(listOf("pBen", "pJo"), set)
        // End is the same record cleared, sent while the same audience is saved.
        assertEquals(set, MeetAudience.recipients(saved, mutual, paused = emptySet()))
        assertFalse(MeetAudience.allows(saved, "pPriya"))
        // Someone paused after the spot was set gets neither.
        assertEquals(listOf("pBen"), MeetAudience.recipients(saved, mutual, paused = setOf("pJo")))
        // Someone no longer a friend gets nothing.
        assertEquals(listOf("pJo"), MeetAudience.recipients(saved, listOf("pJo", "pPriya"), paused = emptySet()))
    }
}
