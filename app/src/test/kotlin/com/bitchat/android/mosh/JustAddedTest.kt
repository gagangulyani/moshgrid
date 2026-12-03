package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** After I add someone, Chats shows them highlighted for a short while (1.7.5). */
class JustAddedTest {
    private val book = JustAdded.Book()

    @Test fun `the person I just added is shown`() {
        book.mark("AB12", "Priya", atMs = 1_000)
        assertEquals("Priya", book.current(1_000)?.name)
        assertEquals("ab12", book.current(1_000)?.noiseKeyHex)
    }

    @Test fun `it goes after two minutes or when dismissed`() {
        book.mark("ab12", "Priya", atMs = 0)
        assertEquals("Priya", book.current(JustAdded.SHOW_MS - 1)?.name)
        assertNull(book.current(JustAdded.SHOW_MS))
        book.mark("ab12", "Priya", atMs = 0)
        book.dismiss()
        assertNull(book.current(1))
    }

    @Test fun `a newer add replaces the older one`() {
        book.mark("ab12", "Priya", atMs = 0)
        book.mark("cd34", "Jo", atMs = 10)
        assertEquals("Jo", book.current(20)?.name)
    }

    @Test fun `a blank name still shows someone`() {
        book.mark("ab12", "  ", atMs = 0)
        assertEquals("your new friend", book.current(0)?.name)
    }

    @Test fun `each add gets its own number so the same person twice opens Chats twice`() {
        book.mark("ab12", "Priya", atMs = 0); val first = book.current(0)!!.seq
        book.mark("ab12", "Priya", atMs = 5)
        assert(book.current(5)!!.seq > first)
    }
}
