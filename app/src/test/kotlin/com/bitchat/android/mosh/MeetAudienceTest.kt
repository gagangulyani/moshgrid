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

    private val group = setOf("pBen", "pJo")

    @Test fun `a new meet-up names its own page's people`() {
        assertEquals(listOf("pBen", "pJo", "pPriya") to listOf("pSam"), MeetAudience.sheet(false, null, saved = group, mutual, setOf("pSam")))
        assertEquals(listOf("pBen") to listOf("pJo"), MeetAudience.sheet(false, group, saved = null, mutual, setOf("pJo")))
    }

    @Test fun `Move it names who the moved spot goes to, not the page it was opened from`() {
        // Set from Find (every friend), moved from the group's Find: still every friend.
        assertEquals(listOf("pBen", "pJo", "pPriya", "pSam") to emptyList<String>(), MeetAudience.sheet(true, group, saved = null, mutual, emptySet()))
        // Set from the group, moved from Find: still only the group.
        assertEquals(listOf("pBen", "pJo") to emptyList<String>(), MeetAudience.sheet(true, null, saved = group, mutual, emptySet()))
        assertEquals(listOf("pBen") to listOf("pJo"), MeetAudience.sheet(true, null, saved = group, mutual, setOf("pJo", "pSam")))
        // What Move it names is what the send path uses.
        assertEquals(MeetAudience.recipients(null, mutual, setOf("pSam")), MeetAudience.sheet(true, group, null, mutual, setOf("pSam")).first)
    }

    @Test fun `End names everyone it reaches, also friends outside the group page`() {
        val names = mapOf("pBen" to "Ben", "pJo" to "Jo", "pPriya" to "Priya", "pSam" to "Sam")
        assertEquals(listOf("Ben", "Jo", "Priya"), MeetAudience.endNames(null, mutual, setOf("pSam"), names::get))
        assertEquals(listOf("Ben", "Jo"), MeetAudience.endNames(group, mutual, emptySet(), names::get))
    }
}
