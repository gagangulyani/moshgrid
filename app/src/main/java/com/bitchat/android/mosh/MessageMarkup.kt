package com.bitchat.android.mosh

/**
 * WhatsApp-style message formatting, drawn only (what is sent never changes, so other apps show the
 * markers as typed). See docs/superpowers/specs/2026-12-02-message-formatting-design.md.
 *
 * Inline: *bold*, _italic_, ~strike~, `code`, ```mono```. An opening marker starts the text or follows a
 * space or punctuation and is followed by a non-space; a closing one follows a non-space and is followed
 * by the end, a space or punctuation. So 2*3*4, snake_case_name and file_names stay as typed.
 * Lines: "- " or "* " bullet, "1. " to "99. " numbered, "> " quote, ``` fences for a code block.
 */
object MessageMarkup {
    enum class Style { BOLD, ITALIC, STRIKE, CODE, MONO }
    enum class Kind { PLAIN, BULLET, NUMBER, QUOTE, CODE }
    data class Span(val start: Int, val end: Int, val style: Style)
    data class Inline(val text: String, val spans: List<Span>)
    /** One line to draw: [prefix] (e.g. "• ", "3. ") then [body] (still to be formatted inline, except CODE). */
    data class Line(val kind: Kind, val prefix: String, val body: String)

    private val INLINE = mapOf('*' to Style.BOLD, '_' to Style.ITALIC, '~' to Style.STRIKE)
    private val NUMBERED = Regex("^(\\d{1,2})\\. (.*)$")

    fun lines(raw: String): List<Line> {
        val src = raw.split('\n')
        val out = ArrayList<Line>(src.size)
        var i = 0
        while (i < src.size) {
            val line = src[i]
            if (line.trim() == "```") {
                val close = (i + 1 until src.size).firstOrNull { src[it].trim() == "```" }
                if (close != null) {
                    for (k in i + 1 until close) out += Line(Kind.CODE, "", src[k])
                    i = close + 1
                    continue
                }
            }
            out += when {
                line.startsWith("- ") || line.startsWith("* ") -> Line(Kind.BULLET, "• ", line.substring(2))
                line.startsWith("> ") -> Line(Kind.QUOTE, "", line.substring(2))
                else -> NUMBERED.matchEntire(line)?.let { Line(Kind.NUMBER, it.groupValues[1] + ". ", it.groupValues[2]) }
                    ?: Line(Kind.PLAIN, "", line)
            }
            i++
        }
        return out
    }

    /** Inline formatting for one stretch of plain text (no links or mentions inside it). Linear in practice. */
    fun inline(s: String): Inline {
        val text = StringBuilder(s.length)
        val spans = ArrayList<Span>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val fence = c == '`' && s.startsWith("```", i)
            val marker = if (fence) 3 else if (c == '`' || c in INLINE) 1 else 0
            if (marker > 0 && opens(s, i, marker)) {
                val close = findClose(s, i, marker)
                if (close > 0) {
                    val inner = s.substring(i + marker, close)
                    val start = text.length
                    if (c == '`') {
                        text.append(inner)
                        spans += Span(start, text.length, if (fence) Style.MONO else Style.CODE)
                    } else {
                        val nested = inline(inner)
                        text.append(nested.text)
                        nested.spans.forEach { spans += it.copy(start = it.start + start, end = it.end + start) }
                        spans += Span(start, text.length, INLINE.getValue(c))
                    }
                    i = close + marker
                    continue
                }
            }
            text.append(c)
            i++
        }
        return Inline(text.toString(), spans)
    }

    /** One line for chat lists and notifications: a reply's own text, markers removed. */
    /** A notification's full text: the reply's own words (no quote line), markers removed, lines kept. */
    fun notificationText(raw: String): String = plain(ReplyQuote.parse(raw)?.body ?: raw).trim()

    fun preview(raw: String): String = plain(ReplyQuote.parse(raw)?.body ?: raw).replace('\n', ' ').trim()

    /** Text without markers, for notifications, previews and screen readers. */
    fun plain(raw: String): String = lines(raw).joinToString("\n") { l ->
        l.prefix + if (l.kind == Kind.CODE) l.body else inline(l.body).text
    }

    private fun boundary(ch: Char?): Boolean = ch == null || ch.isWhitespace() || !(ch.isLetterOrDigit())

    private fun opens(s: String, i: Int, len: Int): Boolean {
        val before = s.getOrNull(i - 1)
        val after = s.getOrNull(i + len) ?: return false
        return (before == null || before.isWhitespace() || (boundary(before) && before != s[i])) &&
            !after.isWhitespace() && after != s[i]
    }

    private fun findClose(s: String, open: Int, len: Int): Int {
        val c = s[open]
        var j = open + len + 1
        while (j <= s.length - len) {
            if (s[j] == c && (len == 1 || s.startsWith("```", j))) {
                val before = s[j - 1]
                val after = s.getOrNull(j + len)
                if (!before.isWhitespace() && (after == null || (boundary(after) && after != c))) return j
            }
            j++
        }
        return -1
    }
}
