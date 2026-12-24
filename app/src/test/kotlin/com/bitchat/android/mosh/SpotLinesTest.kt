package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A meet-up is on (boards FindSpotOn, SpotMine, SpotEnd, FindSpot, SpotThere). */
class SpotLinesTest {
    @Test fun `the spot's face on the compass and the map`() {
        assertEquals("Big tree · 90 m", SpotLines.face("Big tree", 90.0))
        // Standing on it: "here", not "0 m" (its direction means nothing then).
        assertEquals("Big tree · here", SpotLines.face("Big tree", 0.0))
        assertEquals("Big tree · here", SpotLines.face("Big tree", 20.0))
        assertEquals("Big tree · 21 m", SpotLines.face("Big tree", 21.0))
    }

    @Test fun `who set it and until when`() {
        assertEquals("Yours, until 09:30", SpotLines.mine("09:30"))
        assertEquals("Set by Ben, until 09:30", SpotLines.setBy("Ben", "09:30"))
    }

    @Test fun `you're here within 20 m of the spot`() {
        assertTrue(SpotLines.isHere(0.0))
        assertTrue(SpotLines.isHere(20.0))
        assertFalse(SpotLines.isHere(21.0))
        assertFalse(SpotLines.isHere(null))
    }

    @Test fun `at the spot, who is with you and who is how far`() {
        assertEquals("Ben is with you. Jo is 40 m away.", SpotLines.there(listOf("Jo" to 40.0, "Ben" to 3.0)))
        assertEquals("Ben and Kai are with you.", SpotLines.there(listOf("Ben" to 3.0, "Kai" to 12.0)))
        // Nearest three only.
        assertEquals("Ben is with you. Jo is 40 m away. Priya is 64 m away.",
            SpotLines.there(listOf("Sam" to 310.0, "Priya" to 64.0, "Jo" to 40.0, "Ben" to 3.0)))
        assertEquals("Nobody else is here yet.", SpotLines.there(emptyList()))
    }

    @Test fun `ending it says who loses it`() {
        assertEquals("The spot disappears for Ben, Jo and Priya too.", SpotLines.endBody(listOf("Ben", "Jo", "Priya")))
        assertEquals("The spot disappears for Ben too.", SpotLines.endBody(listOf("Ben")))
        assertEquals("The spot disappears for your friends too.", SpotLines.endBody(emptyList()))
    }

    @Test fun `tell the setter I'm coming in a chat line (R2)`() {
        assertEquals("Tell Ben I'm coming", SpotLines.tellLabel("Ben"))
        assertEquals("On my way to Big tree", SpotLines.comingText("Big tree"))
        assertEquals("On my way to the meeting point", SpotLines.comingText("Meeting point"))
    }
}
