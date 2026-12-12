package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.8.1: the notification's buttons carry the search id, so they still work after the app restarted. */
class FindSessionSavedIdTest {
    private var now = 1_000_000L
    private val book = FindSessionBook { now }
    private fun ask(id: String) = FindSession(id, FindSession.START, now)

    @Test fun `stay here works from the saved id after a restart, once, and doesn't ring again`() {
        assertNull(book.accept("jo"))
        book.restoreAsk("jo", "s1")
        assertEquals("s1", book.accept("jo")?.sessionId)
        assertEquals("s1", book.staying("jo"))
        book.restoreAsk("jo", "s1")
        assertNull(book.accept("jo"))
        assertEquals(FindSessionBook.Ask.REPEAT, book.onAsk("jo", ask("s1")))
    }

    @Test fun `an ask that ended or was answered is not taken back`() {
        book.onEnd("jo", "s1"); book.restoreAsk("jo", "s1")
        assertNull(book.accept("jo"))
        book.onAsk("jo", ask("s2")); book.decline("jo"); book.restoreAsk("jo", "s2")
        assertNull(book.accept("jo"))
    }

    @Test fun `the ask on record wins over the saved id`() {
        book.onAsk("jo", ask("s2")); book.restoreAsk("jo", "s1")
        assertEquals("s2", book.accept("jo")?.sessionId)
    }

    @Test fun `a removed friend is forgotten on both sides`() {
        book.onAsk("jo", ask("s1")); book.accept("jo"); book.startMine("jo"); book.forget("jo")
        assertEquals(emptyList<String>(), book.seekers() + book.finding())
    }
}
