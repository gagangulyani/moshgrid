package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.4 (board FoundRing): "Jo is found", by which route and how far; locked, the name only. */
class FoundCopyTest {
    private val places = Regex("\\d+\\s?(m|km)\\b|range|away|ahead|behind|left|right", RegexOption.IGNORE_CASE)

    @Test fun `over Bluetooth`() {
        assertEquals(FoundCopy.Page("Jo is found", "In Bluetooth range, about 30 m"), FoundCopy.page("Jo", LookingFor.Route.BLUETOOTH, "30 m", false))
        assertEquals("In Bluetooth range", FoundCopy.page("Jo", LookingFor.Route.BLUETOOTH, null, false).sub)
    }

    @Test fun `heard again over the internet`() {
        assertEquals(FoundCopy.Page("Jo is found", "Heard again, 210 m away"), FoundCopy.page("Jo", LookingFor.Route.HEARD, "210 m", false))
        assertEquals("Heard again", FoundCopy.page("Jo", LookingFor.Route.HEARD, null, false).sub)
    }

    @Test fun `locked: only who`() {
        for (r in LookingFor.Route.entries) {
            val p = FoundCopy.page("Jo", r, "30 m", locked = true)
            assertEquals(FoundCopy.Page("Jo is found", "Unlock to see where"), p)
            assertFalse(places.containsMatchIn(p.title + " " + p.sub))
        }
    }

    @Test fun `the notification is short and its lock screen version names nobody`() {
        val n = FoundCopy.note("Maximiliana-Alexandrina van den Heuvel-Oo", LookingFor.Route.BLUETOOTH, "30 m")
        assertTrue(n.title.length <= NoteCopy.TITLE_MAX && (n.text?.length ?: 0) <= NoteCopy.TEXT_MAX)
        assertEquals("A friend is found" to "Unlock to see where", n.publicTitle to n.publicText)
        assertEquals("Jo is found" to "Heard again, 210 m away", FoundCopy.note("Jo", LookingFor.Route.HEARD, "210 m").let { it.title to it.text })
    }
}
