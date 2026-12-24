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
    fun says_who_sees_it_and_who_does_not_in_the_board_words() {
        // Board MeetHere.
        assertEquals("Ben, Jo and Priya see this spot until 09:30. Not Sam: you stopped sharing with Sam.",
            MeetHere.who(listOf("Ben", "Jo", "Priya"), listOf("Sam"), "09:30"))
        // Board MeetGroup.
        assertEquals("Ben and Jo see this spot until 09:30. Not Sam: you stopped sharing with Sam.",
            MeetHere.who(listOf("Ben", "Jo"), listOf("Sam"), "09:30"))
        assertEquals("Ben sees this spot until 09:30.", MeetHere.who(listOf("Ben"), emptyList(), "09:30"))
        assertEquals("Ben sees this spot until 09:30. Not Sam or Kai: you stopped sharing with them.",
            MeetHere.who(listOf("Ben"), listOf("Sam", "Kai"), "09:30"))
        assertTrue(MeetHere.who(listOf("Ben", "Priya", "Sam", "Kai", "Maya"), emptyList(), "09:30").startsWith("Ben, Priya, Sam and 2 more see"))
    }

    @Test
    fun the_send_button_names_one_or_two_and_counts_more() {
        assertEquals("Send to 3 friends", MeetHere.sendLabel(listOf("Ben", "Jo", "Priya")))
        assertEquals("Send to Ben and Jo", MeetHere.sendLabel(listOf("Ben", "Jo")))
        assertEquals("Send to Ben", MeetHere.sendLabel(listOf("Ben")))
    }

    @Test
    fun the_chip_word_is_the_label_and_always_fits_the_wire() {
        assertEquals(listOf("Main stage", "Bar", "Food", "Toilets", "Entrance"), MeetHere.CHIPS)
        MeetHere.CHIPS.forEach { assertEquals(it, MeetHere.label(it)) }
        assertEquals("Meeting point", MeetHere.label(null))
        assertEquals("Meeting point", MeetHere.label("  "))
        val long = MeetHere.label("Ü".repeat(80))
        assertTrue(long.toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES)
        assertTrue(long.isNotEmpty() && long.all { it == 'Ü' })
        MeetHere.CHIPS.forEach { assertTrue(MeetHere.label(it).toByteArray(Charsets.UTF_8).size <= MoshCodec.MAX_LABEL_BYTES) }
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

/** Board MeetWait: no spot good enough to send yet, so the sheet only offers ways to get one. */
class MeetWaitTest {
    private val wait = listOf(MeetHere.Do.PICK_ON_MAP, MeetHere.Do.TRY_AGAIN)

    @Test fun `an old or missing or rough fix waits, with Pick it on the map and Try again`() {
        listOf(MeetHere.Spot.OLD, MeetHere.Spot.NONE, MeetHere.Spot.ROUGH).forEach { s ->
            val h = MeetHere.head(s, locationOn = true, picked = false)
            org.junit.Assert.assertEquals("Not sure where you are yet", h.title)
            org.junit.Assert.assertEquals("A wrong spot is worse than none. Wait a moment, or pick the spot yourself.", h.line)
            org.junit.Assert.assertEquals(wait, h.wait)
        }
    }

    @Test fun `location off offers Turn on location instead of Try again`() {
        val h = MeetHere.head(MeetHere.Spot.OLD, locationOn = false, picked = false)
        org.junit.Assert.assertEquals("Your location is off", h.title)
        org.junit.Assert.assertEquals("Turn it on, or pick the spot yourself.", h.line)
        org.junit.Assert.assertEquals(listOf(MeetHere.Do.PICK_ON_MAP, MeetHere.Do.TURN_ON_LOCATION), h.wait)
    }

    @Test fun `a good fix or a picked spot sends, no waiting`() {
        org.junit.Assert.assertEquals(MeetHere.Head("Where are you?", "Friends get the way to this spot.", emptyList()),
            MeetHere.head(MeetHere.Spot.GOOD, true, false))
        org.junit.Assert.assertEquals(MeetHere.Head("What's it near?", "Friends get the way to this spot.", emptyList()),
            MeetHere.head(MeetHere.Spot.NONE, false, picked = true))
    }
}
