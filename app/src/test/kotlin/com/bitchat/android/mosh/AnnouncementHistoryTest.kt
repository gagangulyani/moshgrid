package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "From MoshGrid" in Chats (1.7.5): every announcement this phone got, newest first, kept on the phone. */
class AnnouncementHistoryTest {
    private fun a(id: String, at: Long, text: String = "Gates open at 6") = Announcements.Announcement(id, text, null, at)

    @Test fun `newest first, each announcement once`() {
        val h = AnnouncementHistory.add(AnnouncementHistory.add(emptyList(), a("1", 100)), a("2", 200))
        assertEquals(listOf("2", "1"), h.map { it.id })
        assertEquals(h, AnnouncementHistory.add(h, a("1", 100)))
    }

    @Test fun `keeps the newest 20`() {
        var h = emptyList<Announcements.Announcement>()
        repeat(25) { h = AnnouncementHistory.add(h, a("$it", it.toLong())) }
        assertEquals(20, h.size); assertEquals("24", h.first().id)
    }

    @Test fun `stored and read back, junk reads as empty`() {
        val h = listOf(a("2", 200, "1.7.5 is out"), Announcements.Announcement("1", "Hi", "https://moshgrid.vercel.app/changes", 100))
        assertEquals(h, AnnouncementHistory.decode(AnnouncementHistory.encode(h)))
        assertTrue(AnnouncementHistory.decode("not json").isEmpty())
        assertTrue(AnnouncementHistory.decode(null).isEmpty())
    }

    /** Release builds up to 1.7.10 wrote fields under letters (R8); they must still be read. */
    @Test
    fun history_saved_by_an_older_release_build_is_read_and_damaged_entries_are_dropped() {
        val json = """[{"a":"n-1","b":"Gates open at 6","c":"https://moshgrid.vercel.app/x","d":100},{"a":"n-2","b":"No link","d":90},{"a":"","b":"x"},{"b":"no id"},3,null]"""
        assertEquals(
            listOf(Announcements.Announcement("n-1", "Gates open at 6", "https://moshgrid.vercel.app/x", 100), Announcements.Announcement("n-2", "No link", null, 90)),
            AnnouncementHistory.decode(json))
    }

    @Test
    fun what_is_saved_uses_fixed_names() {
        assertEquals("""[{"id":"n-1","text":"hi","atSec":5}]""", AnnouncementHistory.encode(listOf(Announcements.Announcement("n-1", "hi", null, 5))))
    }
}
