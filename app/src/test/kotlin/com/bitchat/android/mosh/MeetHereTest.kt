package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetHereTest {
    private fun me(at: Long, accuracy: Float = 10f) = LocationUpdate(0.5, 0.25, accuracy, at, 0)

    @Test
    fun an_old_rough_or_missing_position_is_refused() {
        assertEquals(MeetHere.Spot.NONE, MeetHere.spot(null, 0))
        assertEquals(MeetHere.Spot.OLD, MeetHere.spot(me(0), 121_000))
        assertEquals(MeetHere.Spot.ROUGH, MeetHere.spot(me(0, 80f), 1_000))
        assertEquals(MeetHere.Spot.GOOD, MeetHere.spot(me(0), 60_000))
    }

    @Test
    fun says_who_sees_it_and_who_does_not() {
        assertEquals("Ben, Priya and Sam will see this exact place until 09:00, or until you remove it. " +
            "Not Jo: you stopped sharing your location with Jo.", MeetHere.who(listOf("Ben", "Priya", "Sam"), listOf("Jo"), "09:00"))
        assertEquals("Ben will see this exact place until 09:00, or until you remove it.", MeetHere.who(listOf("Ben"), emptyList(), "09:00"))
        assertTrue(MeetHere.who(listOf("Ben", "Priya", "Sam", "Kai", "Maya"), emptyList(), "09:00").startsWith("Ben, Priya, Sam and 2 more will"))
    }

    @Test
    fun friends_are_told_once_in_ten_minutes_and_never_about_an_old_spot() {
        val p = MeetingPoint("m", 0.5, 0.25, "", 0, "a", false)
        assertTrue(MeetingNotifier.tells(p, 1_000, null))
        assertFalse(MeetingNotifier.tells(p, 2_000, 1_000))
        assertTrue(MeetingNotifier.tells(p, 601_000, 1_000))
        assertFalse(MeetingNotifier.tells(p, 2 * 3_600_000L + 1, null))
        assertFalse(MeetingNotifier.tells(p.copy(cleared = true), 1_000, null))
    }
}
