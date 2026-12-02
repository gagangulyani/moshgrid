package com.bitchat.android.mosh

import com.bitchat.android.mosh.MessageMarkup.Kind
import com.bitchat.android.mosh.MessageMarkup.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMarkupTest {
    private fun styled(s: String) = MessageMarkup.inline(s).let { r -> r.text to r.spans.map { Triple(r.text.substring(it.start, it.end), it.style, 0).let { t -> t.first to t.second } } }

    @Test fun `bold italic strike code and mono`() {
        assertEquals("hi there" to listOf("there" to Style.BOLD), styled("hi *there*"))
        assertEquals("so cool" to listOf("cool" to Style.ITALIC), styled("so _cool_"))
        assertEquals("not this" to listOf("this" to Style.STRIKE), styled("not ~this~"))
        assertEquals("run ls -a" to listOf("ls -a" to Style.CODE), styled("run `ls -a`"))
        assertEquals("x = 1" to listOf("x = 1" to Style.MONO), styled("```x = 1```"))
    }

    @Test fun `markers combine`() {
        val (text, spans) = styled("*_both_*")
        assertEquals("both", text)
        assertEquals(setOf("both" to Style.BOLD, "both" to Style.ITALIC), spans.toSet())
    }

    @Test fun `markers inside words and numbers stay as typed`() {
        assertEquals("2*3*4" to emptyList<Pair<String, Style>>(), styled("2*3*4"))
        assertEquals("snake_case_name" to emptyList<Pair<String, Style>>(), styled("snake_case_name"))
        assertEquals("my_file_v2.txt" to emptyList<Pair<String, Style>>(), styled("my_file_v2.txt"))
    }

    @Test fun `empty, spaced or unmatched markers stay as typed`() {
        for (s in listOf("**", "* *", "*hi", "hi*", "_ x_", "~ ~", "a * b * c")) {
            assertEquals(s, MessageMarkup.inline(s).text)
            assertTrue(s, MessageMarkup.inline(s).spans.isEmpty())
        }
    }

    @Test fun `punctuation around markers is fine`() {
        assertEquals("(wow)!" to listOf("wow" to Style.BOLD), styled("(*wow*)!"))
    }

    @Test fun `code is literal inside`() {
        assertEquals("a *b* c" to listOf("a *b* c" to Style.CODE), styled("`a *b* c`"))
    }

    @Test fun `lines become bullets, numbers and quotes`() {
        val lines = MessageMarkup.lines("- milk\n* bread\n12. eggs\n> be there\nplain\n-not a bullet")
        assertEquals(listOf(Kind.BULLET, Kind.BULLET, Kind.NUMBER, Kind.QUOTE, Kind.PLAIN, Kind.PLAIN), lines.map { it.kind })
        assertEquals(listOf("milk", "bread", "eggs", "be there", "plain", "-not a bullet"), lines.map { it.body })
        assertEquals("12. ", lines[2].prefix)
        assertEquals("• ", lines[0].prefix)
    }

    @Test fun `three digit numbers are not a list`() {
        assertEquals(Kind.PLAIN, MessageMarkup.lines("123. no").single().kind)
    }

    @Test fun `a fenced block keeps its lines as code`() {
        val lines = MessageMarkup.lines("look:\n```\na *b*\n  c\n```\nend")
        assertEquals(listOf(Kind.PLAIN, Kind.CODE, Kind.CODE, Kind.PLAIN), lines.map { it.kind })
        assertEquals(listOf("look:", "a *b*", "  c", "end"), lines.map { it.body })
    }

    @Test fun `an unclosed fence is plain text`() {
        assertEquals(listOf("```", "x"), MessageMarkup.lines("```\nx").map { it.body })
        assertTrue(MessageMarkup.lines("```\nx").all { it.kind == Kind.PLAIN })
    }

    @Test fun `plain text for previews has no markers`() {
        assertEquals("• milk\nso cool\nbe there", MessageMarkup.plain("- milk\nso _cool_\n> be there"))
    }

    @Test fun `a long message made of markers finishes and never grows`() {
        val s = "*_~".repeat(3000)
        val r = MessageMarkup.inline(s)
        assertTrue(r.text.length <= s.length)
        assertTrue(r.spans.all { it.start in 0..it.end && it.end <= r.text.length })
    }

    @Test fun `notification text drops the quote line and markers but keeps line breaks`() {
        val raw = "↩ Priya: meet at the bar\n*Yes*, on my way:\n- left gate\n- then _straight_"
        assertEquals("Yes, on my way:\n• left gate\n• then straight", MessageMarkup.notificationText(raw))
    }
}
