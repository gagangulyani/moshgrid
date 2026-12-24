package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board Shade: every phone notification has a title of at most 30 letters and a text of at most 40. */
class NoteCopyTest {
    /** 40 letters, synthetic. */
    private val long = "Maximiliana-Alexandrina van den Heuvel-O"
    private fun len(s: String) = s.codePointCount(0, s.length)

    /** Every copy function, with a long name and long words where it takes them. */
    private fun all(n: String) = listOf(
        NoteCopy.help(n, "Red cap by the left bar next to the big screen and the toilets", false),
        NoteCopy.help(n, "", true), NoteCopy.helpStopped(n), NoteCopy.helpEnded(n),
        NoteCopy.calm(HelpCopy.RAN_OUT), NoteCopy.calm(HelpCopy.STILL_NEED),
        NoteCopy.coming(n), NoteCopy.finding(n), NoteCopy.staying(n), NoteCopy.flash(n),
        NoteCopy.meet(n, "Big tree", "90 m"), NoteCopy.meet(n, "The very long name of the spot", null), NoteCopy.meet(n, MeetHere.DEFAULT_LABEL, null),
        NoteCopy.group("Camp crew with a very long group name indeed", n, "Battery low, coming in 10 minutes, wait for me", 3),
        NoteCopy.request(n, true), NoteCopy.request(n, false), NoteCopy.accepted(n),
        NoteCopy.ring(listOf(n), "Camp crew with a long name: Meet up now"), NoteCopy.ring(listOf(n, long), null), NoteCopy.ring(listOf(n, "Jo", "Sam"), null),
        NoteCopy.service(3, true), NoteCopy.service(0, false), NoteCopy.service(1, true, listOf(n)), NoteCopy.service(1, true, listOf(n, "Jo")),
        NoteCopy.update("1.9.0-beta.12"), NoteCopy.news("Gates open at 16:00 today, not 15:00. The main entrance is closed."),
        NoteCopy.resumeLocation(), NoteCopy.back(n, "210 m"), NoteCopy.back(n, null),
    )

    @Test fun `every title fits 30 letters and every text 40, even with a 40-letter name`() {
        assertEquals(40, len(long))
        (all(long) + all("Jo")).forEach { c ->
            assertTrue("title too long: ${c.title}", len(c.title) <= NoteCopy.TITLE_MAX)
            c.text?.let { assertTrue("text too long: $it", len(it) <= NoteCopy.TEXT_MAX) }
            assertTrue("public title too long: ${c.publicTitle}", len(c.publicTitle) <= NoteCopy.TITLE_MAX)
            c.publicText?.let { assertTrue("public text too long: $it", len(it) <= NoteCopy.TEXT_MAX) }
        }
    }

    @Test fun `the board's words with short names (board Shade)`() {
        assertEquals("Priya needs help", NoteCopy.help("Priya", "", false).title)
        assertEquals(NoteCopy.Note("Jo is coming to you", "Can you stay where you are?", "A friend is coming to you"), NoteCopy.coming("Jo"))
        assertEquals(NoteCopy.Note("Ben wants to meet at Big tree", "90 m away", "A friend wants to meet"), NoteCopy.meet("Ben", "Big tree", "90 m"))
        assertEquals("Ben wants to meet up", NoteCopy.meet("Ben", MeetHere.DEFAULT_LABEL, null).title)
        assertEquals("Tap for the way there", NoteCopy.meet("Ben", "", null).text)
        assertEquals(NoteCopy.Note("Camp crew", "Sam: Battery low, coming in 10", "New group message"), NoteCopy.group("Camp crew", "Sam", "Battery low, coming in 10", 1))
        assertEquals(NoteCopy.Note("Maya wants to be friends", "Scanned your code", "Friend request"), NoteCopy.request("Maya", true))
        assertEquals("Used your link", NoteCopy.request("Maya", false).text)
        assertEquals(NoteCopy.Note("MoshGrid is on", "3 friends can see you", "MoshGrid is on"), NoteCopy.service(3, true))
        assertEquals("1 friend can see you", NoteCopy.service(1, true).text)
        assertEquals("Not sharing where you are", NoteCopy.service(3, false).text)
        assertEquals("News from MoshGrid", NoteCopy.news("Gates open").title)
        assertEquals("Ben is ringing", NoteCopy.ring(listOf("Ben"), null).title)
        assertEquals("Ben and Jo are ringing", NoteCopy.ring(listOf("Ben", "Jo"), null).title)
        assertEquals("Ben and 2 others are ringing", NoteCopy.ring(listOf("Ben", "Jo", "Sam"), null).title)
        assertEquals("E2Egang: Meet up now", NoteCopy.ring(listOf("Ben"), "E2Egang: Meet up now").text)
        assertEquals("Jo is back" to "Heard again, 210 m away", NoteCopy.back("Jo", "210 m").let { it.title to it.text })
        assertEquals("A friend is back", NoteCopy.back("Jo", "210 m").publicTitle)
    }

    @Test fun `a friend's Help says what to look for, or where to tap`() {
        assertEquals("Red cap", NoteCopy.help("Priya", "red cap", false).text)
        assertEquals("DJ booth", NoteCopy.help("Priya", "DJ booth", false).text)
        assertEquals("Tap to see where", NoteCopy.help("Priya", " ", false).text)
        assertEquals("No place came with it", NoteCopy.help("Priya", "", true).text)
    }

    @Test fun `Looking for Jo shows on the service notification (8_3)`() {
        assertEquals("Looking for Jo" to "Rings when Jo is found", NoteCopy.service(2, true, listOf("Jo")).let { it.title to it.text })
        assertEquals("Looking for 2 friends", NoteCopy.service(2, true, listOf("Jo", "Sam")).title)
        assertEquals("MoshGrid is on", NoteCopy.service(2, true, listOf("Jo")).publicTitle)
    }

    @Test fun `a long name is cut with dots, keeping its start and its end`() {
        val t = NoteCopy.help(long, "", false).title
        assertTrue(t, t.startsWith("Maximiliana") && t.endsWith(" needs help") && t.contains("…"))
        assertEquals("Maximiliana…", NoteCopy.cut("Maximiliana Alexandrina", 12))
        assertEquals("short stays", "Jo", NoteCopy.name("Jo", 10))
    }

    @Test fun `two long names that start the same stay told apart (Risk 8)`() {
        val a = "Maximiliana-Alexandrina van den Heuvel"; val b = "Maximiliana-Alexandrina van den Visser"
        assertNotEquals(NoteCopy.help(a, "", false).title, NoteCopy.help(b, "", false).title)
        assertNotEquals(NoteCopy.request(a, true).title, NoteCopy.request(b, true).title)
        assertNotEquals(NoteCopy.coming(a).title, NoteCopy.coming(b).title)
    }

    @Test fun `an emoji in a name is never split in half`() {
        val n = "Priya 🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸🎸"
        val t = NoteCopy.help(n, "", false).title
        assertTrue(len(t) <= NoteCopy.TITLE_MAX)
        t.forEachIndexed { i, c ->
            if (Character.isHighSurrogate(c)) assertTrue("half an emoji: $t", i + 1 < t.length && Character.isLowSurrogate(t[i + 1]))
            if (Character.isLowSurrogate(c)) assertTrue("half an emoji: $t", i > 0 && Character.isHighSurrogate(t[i - 1]))
        }
    }

    @Test fun `two long names keep the verb`() {
        for ((a, b) in listOf("Maximiliana" to "Bartholomew", "Jo" to "Bartholomew-Oosterhout", "Christopher" to "Sam")) {
            val t = NoteCopy.ring(listOf(a, b), null).title
            assertTrue(t, t.endsWith(" are ringing"))
            assertTrue(t, t.codePointCount(0, t.length) <= NoteCopy.TITLE_MAX)
        }
        assertTrue(NoteCopy.ring(listOf("Jo", "Bartholomew-Oosterhout"), null).title.startsWith("Jo and Bartho"))
    }

    @Test fun `MoshGrid was off, for every length, fits the title`() {
        for (m in listOf(15L, 59L, 60L, 23 * 60L, 24 * 60L)) {
            val t = NoteCopy.stopped(m).title
            assertTrue("$m: $t", t.codePointCount(0, t.length) <= NoteCopy.TITLE_MAX)
        }
        assertEquals("MoshGrid was off for 59 min", NoteCopy.stopped(59).title)
        assertEquals("MoshGrid was off for 2 h", NoteCopy.stopped(120).title)
    }
}
