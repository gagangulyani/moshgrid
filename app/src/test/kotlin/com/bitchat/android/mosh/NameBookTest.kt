package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameBookTest {
    private var now = 1_000_000L
    private val saved = HashMap<String, String>()
    private fun book() = NameBook(object : NameBook.Store {
        override fun read(key: String) = saved[key]
        override fun write(key: String, value: String?) { if (value == null) saved.remove(key) else saved[key] = value }
        override fun clear() = saved.clear()
    }, { now })

    private val both = listOf("ben", "jo")

    @Test fun friends_hear_a_new_name_again_each_day_for_two_weeks() {
        val b = book()
        assertEquals(both, b.due("Sam", both))
        b.told("ben", "Sam")
        assertEquals(emptyList<String>(), b.due("Sam", both))   // ben has it, jo was just tried
        now += NameBook.TRY_EVERY_MS
        assertEquals(listOf("jo"), b.due("Sam", both))
        assertEquals("a new name goes out at once", listOf("ben"), b.due("Sam | my", listOf("ben")))
        b.told("ben", "Sam | my")
        repeat(NameBook.SENDS - 1) {
            assertEquals(emptyList<String>(), b.due("Sam | my", listOf("ben")))
            now += NameBook.AGAIN_MS
            assertEquals(listOf("ben"), book().due("Sam | my", listOf("ben")))   // also after a restart
            b.told("ben", "Sam | my")
        }
        now += 30 * NameBook.AGAIN_MS
        assertEquals(emptyList<String>(), b.due("Sam | my", listOf("ben")))
    }

    @Test fun an_old_note_does_not_bring_an_old_name_back() {
        val b = book()
        assertTrue(b.isNewer("ben", 900_000L)); assertFalse(b.isNewer("ben", 800_000L)); assertFalse(b.isNewer("ben", 900_000L))
        // Their clock is an hour ahead: the newer name stays when both notes come again later.
        val hour = 3_600_000L
        assertTrue(b.isNewer("ben", now + hour)); assertTrue(b.isNewer("ben", now + hour + 1)); now += 1_000
        assertFalse(b.isNewer("ben", now - 1_000 + hour))
        assertFalse("a clock days ahead", b.isNewer("ben", now + 3 * NameBook.CLOCK_AHEAD_MS))
    }
}
