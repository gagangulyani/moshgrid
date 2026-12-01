package com.bitchat.android.mosh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyQuoteTest {
    @Test fun `the first quote line is split from the body`() {
        val p = ReplyQuote.parse("↩ Jo: On my way\nSee you there")!!
        assertEquals("Jo", p.name); assertEquals("On my way", p.snippet); assertEquals("See you there", p.body)
    }

    @Test fun `a name containing a colon is resolved by the message it quotes`() {
        val p = ReplyQuote.parse("↩ Dr: Jo: hi there\nok")!!
        assertEquals("ok", p.body)
        // Every split is a candidate; the one that matches a real message wins.
        assertEquals(listOf("Dr" to "Jo: hi there", "Dr: Jo" to "hi there"), p.candidates)
        assertEquals("m1", ReplyQuote.resolve(p, listOf("m1" to "hi there"))?.first)
    }

    @Test fun `no quote line is not a reply`() {
        assertNull(ReplyQuote.parse("hello"))
        assertNull(ReplyQuote.parse("↩ no separator\nbody"))
    }

    @Test fun `snippet skips quote lines and the broadcast prefix, and is cut at 60`() {
        assertEquals("Meet at the bar", ReplyQuote.snippetOf("↩ Jo: earlier\nMeet at the bar"))
        assertEquals("Gates at 6", ReplyQuote.snippetOf("Broadcast to 3 friends: Gates at 6"))
        assertEquals("a".repeat(59) + "…", ReplyQuote.snippetOf("a".repeat(80)))
    }

    @Test fun `a quote matches the newest earlier message with that snippet`() {
        val msgs = listOf("m1" to "On my way", "m2" to "Something else", "m3" to "On my way")
        assertEquals("m3", ReplyQuote.findQuoted(msgs, "On my way"))
        assertEquals("m1", ReplyQuote.findQuoted(msgs.take(2), "On my way"))
    }

    @Test fun `a cut snippet matches by prefix`() {
        val long = "b".repeat(80)
        assertEquals("x", ReplyQuote.findQuoted(listOf("x" to long), ReplyQuote.snippetOf(long)))
    }

    @Test fun `no match is null, so a typed quote can't pose as a real one`() {
        assertNull(ReplyQuote.findQuoted(listOf("x" to "hi"), "I never said this"))
    }
}
