package com.bitchat.android.mosh

/**
 * A reply carries the quoted message as its first line: "↩ Name: snippet" (since 1.6; older apps show
 * the line as text). The name is only a hint: the receiving phone finds the real message the snippet
 * belongs to and names its sender itself, so a typed "↩ Bob:" line can't pose as Bob's message.
 */
object ReplyQuote {
    const val MARK = "↩ "
    private const val MAX = 60
    private val BROADCAST = Regex("^Broadcast to \\d+ friends?: ")

    data class Parsed(val candidates: List<Pair<String, String>>, val body: String) {
        val name: String get() = candidates.first().first
        val snippet: String get() = candidates.first().second
    }

    fun parse(content: String): Parsed? {
        if (!content.startsWith(MARK)) return null
        val nl = content.indexOf('\n')
        val line = (if (nl < 0) content else content.substring(0, nl)).removePrefix(MARK)
        val body = if (nl < 0) "" else content.substring(nl + 1)
        val candidates = ArrayList<Pair<String, String>>()
        var at = line.indexOf(": ")
        while (at > 0) {
            candidates += line.substring(0, at) to line.substring(at + 2)
            at = line.indexOf(": ", at + 2)
        }
        return if (candidates.isEmpty()) null else Parsed(candidates, body)
    }

    /** What a reply to [content] quotes: its first real line, without the broadcast label, at most 60 characters. */
    fun snippetOf(content: String): String {
        val line = content.lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith(MARK) }.orEmpty()
            .replace(BROADCAST, "")
        val plain = MessageMarkup.plain(line)
        return if (plain.length > MAX) plain.take(MAX - 1) + "…" else plain
    }

    /** The newest message (id, text), oldest first in [messages], whose snippet is [snippet]; null if none. */
    fun findQuoted(messages: List<Pair<String, String>>, snippet: String): String? =
        messages.lastOrNull { (_, text) -> matches(snippetOf(text), snippet) }?.first

    /** The (message id, quoted name hint) for [p], trying each way its line could split. */
    fun resolve(p: Parsed, messages: List<Pair<String, String>>): Pair<String, String>? =
        p.candidates.firstNotNullOfOrNull { (name, snip) -> findQuoted(messages, snip)?.let { it to name } }

    private fun matches(own: String, quoted: String): Boolean =
        own == quoted || (quoted.endsWith("…") && own.startsWith(quoted.dropLast(1))) ||
            (own.endsWith("…") && quoted.endsWith("…") && own == quoted)
}
