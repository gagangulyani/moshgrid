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

    @Test fun friends_hear_a_new_name_until_it_went_out_once() {
        val b = book()
        assertEquals(emptyList<String>(), b.due("Sam", listOf("ben", "jo")))   // they have it from the invite
        assertEquals(listOf("ben", "jo"), b.due("Sammy", listOf("ben", "jo")))
        b.told("ben", "Sammy")
        assertEquals(emptyList<String>(), b.due("Sammy", listOf("ben", "jo")))  // just tried
        now += NameBook.TRY_EVERY_MS
        assertEquals(listOf("jo"), book().due("Sammy", listOf("ben", "jo")))
    }

    @Test fun an_old_note_does_not_bring_an_old_name_back() {
        val b = book()
        assertTrue(b.isNewer("ben", 900_000L)); assertFalse(b.isNewer("ben", 800_000L)); assertFalse(b.isNewer("ben", 900_000L))
        // A clock that is ahead can't block every later name.
        assertTrue(b.isNewer("ben", 99_000_000L)); now += 1_000; assertTrue(b.isNewer("ben", now))
    }
}
