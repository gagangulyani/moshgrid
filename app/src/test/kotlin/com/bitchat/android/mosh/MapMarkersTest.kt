package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic coordinates, names and peer IDs only.
class MapMarkersTest {
    private val now = 10_000_000L
    private val ana = Friend("peer-a", "aa", "Ana", FriendStatus.FRIEND)
    private val ben = Friend("peer-b", "bb", "Ben", FriendStatus.FRIEND)
    private fun at(lat: Double, takenAt: Long) = LocationUpdate(lat, 0.0, 5f, takenAt, 50)

    private fun markers(
        friends: List<Friend> = listOf(ana, ben),
        locations: Map<String, LocationUpdate> = emptyMap(),
        me: LocationUpdate? = null,
        meeting: MeetingPoint? = null,
        help: Map<String, HelpAlert> = emptyMap(),
    ) = mapMarkers(friends, locations, me, meeting, help, now, "MP", "ME")

    @Test
    fun friend_with_location_is_named_on_the_map() {
        val m = markers(locations = mapOf("peer-a" to at(0.001, now - 60_000))).single()
        assertEquals("peer-a", m.id)
        assertEquals("Ana", m.name)
        assertEquals(MarkerKind.FRIEND, m.kind)
        assertFalse(m.stale)
    }

    @Test
    fun location_older_than_ten_minutes_is_old_but_keeps_the_name() {
        val m = markers(locations = mapOf("peer-b" to at(0.002, now - STALE_LOCATION_MS - 1))).single()
        assertEquals("Ben", m.name)
        assertTrue(m.stale)
    }

    @Test
    fun friend_without_location_has_no_pin() {
        assertTrue(markers().isEmpty())
    }

    @Test
    fun help_is_named_after_the_friend_and_has_its_own_id() {
        val h = HelpAlert("h1", 0.003, 0.0, 10f, "", now - 5_000)
        val m = markers(help = mapOf("peer-a" to h)).single()
        assertEquals(helpId("peer-a"), m.id)
        assertEquals("Ana", m.name)
        assertEquals(MarkerKind.HELP, m.kind)
        assertEquals("peer-a", m.peerID)
    }

    @Test
    fun meeting_point_uses_its_label_and_you_are_drawn_last() {
        val mp = MeetingPoint("p1", 0.004, 0.0, "Big tree", now, "me", cleared = false)
        val all = markers(me = at(0.0, now), meeting = mp, locations = mapOf("peer-a" to at(0.001, now)))
        assertEquals(listOf("MP", "peer-a", "ME"), all.map { it.id })
        assertEquals("Big tree", all.first().name)
        assertEquals(MarkerKind.ME, all.last().kind)
    }
}
