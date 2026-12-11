package com.bitchat.android.ui

import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.mosh.DeletedMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

// Synthetic names only (AGENTS.md privacy rules).
class DeletedQuoteTest {
    private fun m(id: String, from: String, text: String, t: Long) =
        BitchatMessage(id = id, sender = from, content = text, timestamp = Date(t), isPrivate = true, senderPeerID = from)

    private fun quotes(vararg ms: BitchatMessage) = resolveQuotes(ms.toList(), isMine = { it.sender == "me" }, nameOf = { "Jo" })

    @Test fun `a reply to a message deleted for everyone quotes Deleted message, not the old text`() {
        val q = quotes(
            m("t1", "jo", DeletedMessage.MARK, 1),
            m("r1", "me", "↩ Jo: see you at the bar\nok", 2))
        val v = q.getValue("r1")
        assertEquals("Deleted message", v.snippet)
        assertEquals("Jo", v.name)
        assertEquals("t1", v.targetId)
        assertEquals("ok", v.body)
    }

    @Test fun `with nothing deleted an unmatched quote stays plain text`() {
        assertNull(quotes(m("t1", "jo", "hi", 1), m("r1", "me", "↩ Jo: see you at the bar\nok", 2))["r1"])
    }

    @Test fun `a quote that still matches keeps its text`() {
        val q = quotes(m("t0", "jo", DeletedMessage.MARK, 0), m("t1", "jo", "hi", 1), m("r1", "me", "↩ Jo: hi\nok", 2))
        assertEquals("hi", q.getValue("r1").snippet)
    }
}
