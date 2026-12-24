package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Test

/** Task 6.8: when Jo coming into Bluetooth range is worth a quiet notification. Local only; synthetic peers. */
class NearbyWatchTest {
    private var now = 1_800_000_000_000L
    private val w = NearbyWatch { now }
    private val min = 60_000L
    private fun tick(inRange: Set<String>, watched: Set<String> = setOf("pJo"), looking: Set<String> = emptySet()) =
        w.tick(inRange, watched, looking)

    @Test fun `back in range after 10 minutes away, told once`() {
        assertEquals(emptyList<String>(), tick(emptySet()))          // first look: Jo is away
        now += 10 * min
        assertEquals(listOf("pJo"), tick(setOf("pJo")))
        now += min
        assertEquals(emptyList<String>(), tick(setOf("pJo")))        // still here: not again
    }

    @Test fun `away under 10 minutes is no news`() {
        tick(emptySet()); now += 10 * min; tick(setOf("pJo"))         // told
        now += 31 * min; tick(emptySet())
        now += 9 * min
        assertEquals(emptyList<String>(), tick(setOf("pJo")))
    }

    @Test fun `at most once per 30 minutes`() {
        tick(emptySet()); now += 10 * min
        assertEquals(listOf("pJo"), tick(setOf("pJo")))
        now += min; tick(emptySet())
        now += 10 * min
        assertEquals(emptyList<String>(), tick(setOf("pJo")))        // 11 min since told
        now += min; tick(emptySet())
        now += 19 * min
        assertEquals(listOf("pJo"), tick(setOf("pJo")))               // 31 min since told
    }

    @Test fun `only friends I asked about`() {
        tick(emptySet(), watched = setOf("pJo", "pSam")); now += 10 * min
        assertEquals(listOf("pJo"), tick(setOf("pJo", "pBen"), watched = setOf("pJo", "pSam")))
    }

    @Test fun `already in range when watching starts, no news`() {
        assertEquals(emptyList<String>(), tick(setOf("pJo")))
        now += 20 * min
        assertEquals(emptyList<String>(), tick(setOf("pJo")))
    }

    @Test fun `not while looking for them, Looking for rings instead`() {
        tick(emptySet()); now += 10 * min
        assertEquals(emptyList<String>(), tick(setOf("pJo"), looking = setOf("pJo")))
    }

    @Test fun `switched off and on again starts over`() {
        tick(emptySet()); now += 10 * min
        tick(emptySet(), watched = emptySet())                        // switched off: forgotten
        assertEquals(emptyList<String>(), tick(setOf("pJo")))        // on again with Jo here: no news
    }
}
