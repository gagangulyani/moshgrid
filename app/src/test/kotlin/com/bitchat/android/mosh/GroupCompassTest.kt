package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCompassTest {
    private val now = 1_800_000_000_000L
    private val me = "aa01"
    private fun member(key: String, name: String) = GroupMember(key, "", name)
    private fun friend(key: String, name: String, status: FriendStatus = FriendStatus.FRIEND) = Friend("p$key", key, name, status)
    private fun at(lat: Double, lon: Double, ageMs: Long = 0L) = LocationUpdate(lat, lon, 5f, now - ageMs, 80)

    private val group = Group(
        GroupRoster("g1", "Squad", me, 1L, listOf(
            member(me, "Me"), member("bb02", "Priya"), member("cc03", "Jo"), member("dd04", "Sam"),
            member("ee05", "Ravi"), member("ff06", "Meera"), member("1107", "Kabir"),
        )),
        left = setOf("1107"),
    )
    private val friends = listOf(
        friend("bb02", "Priya"), friend("cc03", "Jo"), friend("dd04", "Sam"),
        friend("ee05", "Ravi", FriendStatus.WAITING_FOR_THEM), friend("9999", "Not in group"),
    )

    @Test
    fun `friends sharing a fresh or faded location are on the compass, others are listed with why`() {
        val locations = mapOf(
            "pbb02" to at(0.501, 0.25),                       // fresh
            "pcc03" to at(0.5, 0.251, ageMs = 20 * 60_000L),  // 20 min: on, faded
            "pdd04" to at(0.5, 0.249, ageMs = 2 * 3_600_000L), // 2 h: too old
            "p9999" to at(0.5, 0.25),
        )
        val s = GroupCompass.split(group, me, friends, locations, now)
        assertEquals(listOf("pbb02", "pcc03"), s.onCompass.map { it.peerID })
        assertEquals(5, s.total)   // me and Kabir (left) don't count
        assertEquals("2 of 5 on the compass", s.countLine)
        assertEquals(listOf("Sam" to GroupCompass.Why.TOO_OLD, "Ravi" to GroupCompass.Why.WAITING, "Meera" to GroupCompass.Why.NOT_FRIEND),
            s.off.map { it.name to it.why })
        assertEquals("pdd04", s.off.first().peerID)
    }

    @Test
    fun `a friend with no location is not sharing`() {
        val s = GroupCompass.split(group, me, friends, emptyMap(), now)
        assertTrue(s.onCompass.isEmpty())
        assertEquals(GroupCompass.Why.NOT_SHARING, s.off.first { it.name == "Priya" }.why)
        assertEquals("0 of 5 on the compass", s.countLine)
    }

    @Test
    fun `the reason lines are short and plain`() {
        fun line(why: GroupCompass.Why, seen: Long? = null, next: Boolean = false) =
            GroupCompass.offLine(GroupCompass.Off("Jo", "cc03", "pcc03", why, seen), now, next)
        assertEquals("not sharing", line(GroupCompass.Why.NOT_SHARING))
        assertEquals("next to you", line(GroupCompass.Why.NOT_SHARING, next = true))
        assertEquals("last seen 48 min ago", line(GroupCompass.Why.TOO_OLD, now - 48 * 60_000L))
        assertEquals("last seen 3 h ago", line(GroupCompass.Why.TOO_OLD, now - 3 * 3_600_000L - 5_000))
        assertEquals("hasn't added you yet", line(GroupCompass.Why.WAITING))
        assertEquals("not your friend", line(GroupCompass.Why.NOT_FRIEND))
    }

    @Test
    fun `an hour old is still on, just over is off`() {
        val on = GroupCompass.split(group, me, friends, mapOf("pbb02" to at(0.5, 0.25, GroupCompass.HIDE_AFTER_MS)), now)
        assertEquals(listOf("pbb02"), on.onCompass.map { it.peerID })
        val off = GroupCompass.split(group, me, friends, mapOf("pbb02" to at(0.5, 0.25, GroupCompass.HIDE_AFTER_MS + 1)), now)
        assertTrue(off.onCompass.isEmpty())
    }

    @Test
    fun `compass dots use the Find compass rules - bearing, distance, faded after 10 minutes`() {
        val mine = at(0.5, 0.25)
        val north = compassDot(mine, at(0.501, 0.25), now)
        assertEquals(0.0, north.bearingDeg, 0.01)
        assertEquals(111.3, north.distanceM, 0.5)
        assertFalse(north.stale)
        val east = compassDot(mine, at(0.5, 0.251, ageMs = STALE_AFTER_MS + 1), now)
        assertEquals(90.0, east.bearingDeg, 0.01)
        assertTrue(east.stale)
        assertFalse(compassDot(mine, at(0.5, 0.251, ageMs = STALE_AFTER_MS), now).stale)
    }
}
