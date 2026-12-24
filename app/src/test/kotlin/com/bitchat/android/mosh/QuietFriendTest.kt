package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 8.1 (board QuietJo): Jo's phone has gone quiet, with the last place and battery from then. Synthetic places near 0.5,0.25. */
class QuietFriendTest {
    private val min = 60_000L
    private val now = 1_000_000_000L
    private val me = LocationUpdate(0.5, 0.25, 5f, now, 80)
    /** About 210 m north of me. */
    private val joLast = LocationUpdate(0.5 + 210.4 / 111_195.0, 0.25, 8f, now - 40 * min, 12)
    private val bar = MeetingPoint("s1", joLast.lat + 5.0 / 111_195.0, joLast.lon, "The bar", now - 60 * min, "pBen", false)

    private fun quiet(heard: Long? = now - 40 * min, last: LocationUpdate? = joLast, spot: MeetingPoint? = bar, mine: LocationUpdate? = me) =
        QuietFriend.of("Jo", heard, last, mine, spot, now)

    @Test fun `quiet after 15 min, not before`() {
        assertNull(QuietFriend.of("Jo", now - 14 * min, joLast, me, null, now))
        assertEquals("Phone quiet for 16 min", QuietFriend.of("Jo", now - 16 * min, joLast, me, null, now)?.header)
        assertEquals("never heard counts as quiet", "Phone quiet", QuietFriend.of("Jo", null, null, me, null, now)?.header)
        assertEquals("a shorter rule (debug hook)", "Phone quiet for 1 min", QuietFriend.of("Jo", now - 70_000, null, me, null, now, quietMs = 30_000)?.header)
    }

    @Test fun `the board's words`() {
        val q = quiet()!!
        assertEquals("Phone quiet for 40 min", q.header)
        assertEquals("Jo's phone has gone quiet", q.title)
        assertEquals("Nothing from it for 40 minutes. It may be off, out of battery, or the phone stopped MoshGrid.", q.text)
        assertEquals("Last place, 40 min ago", q.placeLabel)
        assertEquals("210 m · by the bar", q.place)
        assertEquals("12%", q.battery)
        assertEquals("by the bar", q.placeWord)
        assertEquals("Nothing from it for 2 hours. It may be off, out of battery, or the phone stopped MoshGrid.", quiet(heard = now - 125 * min)!!.text)
        assertEquals("Phone quiet for 2 h", quiet(heard = now - 125 * min)!!.header)
    }

    @Test fun `the place word only near a labelled spot`() {
        assertEquals("210 m", quiet(spot = null)!!.place)
        assertEquals("far from the spot", "210 m", quiet(spot = bar.copy(lat = bar.lat + 100.0 / 111_195.0))!!.place)
        assertEquals("the default label is no word", "210 m", quiet(spot = bar.copy(label = MeetHere.DEFAULT_LABEL))!!.place)
        assertEquals("an ended spot is no word", "210 m", quiet(spot = bar.copy(cleared = true))!!.place)
        assertNull(quiet(spot = null)!!.placeWord)
    }

    @Test fun `no place`() {
        val q = quiet(last = null)!!
        assertNull(q.place); assertNull(q.placeLabel); assertNull(q.battery)
        assertEquals("no place of mine: the word, no distance", "by the bar", quiet(mine = null)!!.place)
        assertNull("no place of mine and no spot", quiet(mine = null, spot = null)!!.place)
    }

    @Test fun `no battery`() {
        assertNull(quiet(last = joLast.copy(batteryPct = 0))!!.battery)
    }
}
