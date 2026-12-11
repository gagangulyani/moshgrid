package com.bitchat.android.mesh

import com.bitchat.android.mesh.WakeBoostPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WakeBoostPolicyTest {

    private val priya = "a1b2c3d4e5f60718"
    private val jo = "1122334455667788"

    @Test
    fun `first time a friend is heard starts a 60 s boost`() {
        val p = WakeBoostPolicy()
        assertEquals(Decision.STARTED, p.onFriendHeard(priya, 1_000L))
        assertTrue(p.isActive(1_000L))
        assertTrue(p.isActive(60_999L))
        assertFalse(p.isActive(61_000L))
        assertEquals(61_000L, p.endsAt())
    }

    @Test
    fun `a second friend during a boost is covered by it, no second boost`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        assertEquals(Decision.COVERED, p.onFriendHeard(jo, 30_000L))
        assertEquals(60_000L, p.endsAt())
    }

    @Test
    fun `the same friend boosts at most once per 3 minutes`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        assertEquals(Decision.FRIEND_COOLDOWN, p.onFriendHeard(priya, 61_000L))
        assertEquals(Decision.FRIEND_COOLDOWN, p.onFriendHeard(priya, 179_999L))
        assertEquals(Decision.STARTED, p.onFriendHeard(priya, 180_000L))
    }

    @Test
    fun `a friend covered by someone else's boost waits its own cooldown`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        p.onFriendHeard(jo, 50_000L)
        assertEquals(Decision.FRIEND_COOLDOWN, p.onFriendHeard(jo, 70_000L))
        assertEquals(Decision.STARTED, p.onFriendHeard(jo, 230_000L))
    }

    @Test
    fun `another friend after the boost ended starts a new one`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        assertEquals(Decision.STARTED, p.onFriendHeard(jo, 60_000L))
    }

    @Test
    fun `at most 10 boosts in any hour`() {
        val p = WakeBoostPolicy()
        // 12 different friends, one every 61 s: the 11th is refused.
        val decisions = (0 until 12).map { i -> p.onFriendHeard("f$i", i * 61_000L) }
        assertEquals(10, decisions.count { it == Decision.STARTED })
        assertEquals(Decision.HOURLY_CAP, decisions[10])
        // An hour after the first boost, one more is allowed.
        assertEquals(Decision.STARTED, p.onFriendHeard("late", 3_600_000L))
    }

    @Test
    fun `a friend refused by the cap is not reported again for 3 minutes`() {
        val p = WakeBoostPolicy(maxPerHour = 1)
        p.onFriendHeard(priya, 0L)
        assertEquals(Decision.HOURLY_CAP, p.onFriendHeard(jo, 61_000L))
        assertEquals(Decision.FRIEND_COOLDOWN, p.onFriendHeard(jo, 62_000L))
    }

    @Test
    fun `blocked (turned off, at a gig, low battery) changes nothing`() {
        val p = WakeBoostPolicy()
        assertEquals(Decision.BLOCKED, p.onFriendHeard(priya, 0L, blocked = true))
        assertFalse(p.isActive(0L))
        // Not counted against the friend's cooldown either.
        assertEquals(Decision.STARTED, p.onFriendHeard(priya, 1_000L))
    }

    @Test
    fun `gate - off, at a gig and critical battery block, anything else is open`() {
        assertTrue(WakeBoostPolicy.isBlocked(off = true, atAGig = false, batteryPercent = 80))
        assertTrue(WakeBoostPolicy.isBlocked(off = false, atAGig = true, batteryPercent = 80))
        assertTrue(WakeBoostPolicy.isBlocked(off = false, atAGig = false, batteryPercent = 10))
        assertFalse(WakeBoostPolicy.isBlocked(off = false, atAGig = false, batteryPercent = 11))
    }

    @Test
    fun `friends heard during a boost who then link up are reported once`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        p.onFriendHeard(jo, 10_000L)
        assertEquals(setOf(priya), p.linked(setOf(priya, "stranger"), 20_000L))
        assertEquals(emptySet<String>(), p.linked(setOf(priya), 21_000L))
        assertEquals(setOf(jo), p.linked(setOf(priya, jo), 30_000L))
    }

    @Test
    fun `links after the boost ended are not counted`() {
        val p = WakeBoostPolicy()
        p.onFriendHeard(priya, 0L)
        assertEquals(emptySet<String>(), p.linked(setOf(priya), 60_000L))
    }

    @Test
    fun `boosts never start within 30 s of each other and never more than 10 an hour, whatever is heard`() {
        // Android throttles an app that starts more than 5 scans in 30 s. A boost costs at most one scan
        // start (going from the paused schedule to the continuous one), so no two boosts in 30 s keeps the
        // boost's share of that budget at one.
        val rnd = Random(7)
        val p = WakeBoostPolicy()
        val starts = mutableListOf<Long>()
        var t = 0L
        repeat(20_000) {
            t += rnd.nextLong(0L, 5_000L)
            val friend = "f${rnd.nextInt(30)}"
            if (p.onFriendHeard(friend, t) == Decision.STARTED) starts += t
        }
        assertTrue(starts.size > 10)
        starts.zipWithNext().forEach { (a, b) -> assertTrue("$a then $b", b - a >= 30_000L) }
        starts.forEach { s -> assertTrue(starts.count { it >= s && it < s + 3_600_000L } <= 10) }
    }
}
