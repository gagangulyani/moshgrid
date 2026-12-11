package com.bitchat.android.mosh

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Help improve MoshGrid": keeps a search's result only after the user's yes (1.7.5), and since 1.7.6 sends the
 * kept lines to MoshGrid's own server ([ENDPOINT], source in server/improve/) in a batch 2 to 8 hours after the
 * first unsent one, so a batch can't be tied to when a gig ended. A yes given in 1.7.5 said nothing is sent, so
 * those phones keep collecting but send nothing until the user says yes to sending ([needsSendAnswer]).
 */
object MoshImprove {
    const val ENDPOINT = "https://improve.gagangulyani.com/v1/find"
    /** Debug builds point this at a local test server (TestHookDriver); release builds never change it. */
    @Volatile var endpoint: String = ENDPOINT

    /** What is kept and sent. A new line is added here (and in the privacy policy) when we keep something new of this kind. */
    val KEPT = listOf(
        "How each Find search went: found or not, how long it took (1-3 min, 3-10 min...), how close the signal got, " +
            "how old their location was, and whether you asked them to light up and what they answered.",
        "The MoshGrid version.",
    )
    /** Never kept or sent, whatever is added later. */
    const val NEVER = "Never your location or where you walked, names, friends, messages, photos, phone number or the time of day."
    const val WHERE = "Sent to MoshGrid's own server a few hours later, over the internet, without your IP address. " +
        "Kept there for 180 days. Turning this off deletes what's on this phone and stops sending."
    /** For phones that said yes to keeping but not to sending. */
    const val PHONE_ONLY = "Kept on this phone only: nothing is sent. Turning this off deletes what was kept."
    /** For phones that said yes in 1.7.5, when nothing was sent yet. */
    const val ASK_SEND = "MoshGrid can now receive these lines, to learn whether Find works in real crowds. " +
        "They go to MoshGrid's own server a few hours later, without your IP address, and are kept there for 180 days."

    private const val HOUR = 3_600_000L
    private const val MAX_UNSENT = 50

    fun randomDelayMs(): Long = 2 * HOUR + (Math.random() * 6 * HOUR).toLong()

    fun record(prefs: MoshPrefs, r: FindResults.Result, now: Long = System.currentTimeMillis(), delayMs: () -> Long = ::randomDelayMs) {
        if (!prefs.improveOptIn) return
        val book = FindResults.Book(prefs.findResultLines)
        book.add(r)
        prefs.findResultLines = book.all().map { it.line() }
        if (prefs.improveSend) queue(prefs, listOf(r.line()), now, delayMs)
    }

    fun stored(prefs: MoshPrefs): List<FindResults.Result> = FindResults.Book(prefs.findResultLines).all()

    fun unsent(prefs: MoshPrefs): List<String> = prefs.improveUnsent

    /**
     * Yes or no from setup or the switch in You. Their wording includes sending, so a yes covers it.
     * Saying no (or turning it off) deletes what was kept and what was waiting.
     */
    fun setOptIn(prefs: MoshPrefs, on: Boolean) {
        prefs.improveOptIn = on
        prefs.improveSend = on
        prefs.improveSendAsked = true
        if (!on) {
            prefs.findResultLines = emptyList()
            prefs.improveUnsent = emptyList()
            prefs.improveSendAtMs = 0
        }
    }

    /** A yes from 1.7.5 (keep only) that hasn't been asked about sending yet. */
    fun needsSendAnswer(prefs: MoshPrefs): Boolean = prefs.improveOptIn && !prefs.improveSendAsked

    /** The answer to [ASK_SEND]. Yes also queues what was already kept. */
    fun answerSend(prefs: MoshPrefs, yes: Boolean, now: Long = System.currentTimeMillis(), delayMs: () -> Long = ::randomDelayMs) {
        prefs.improveSendAsked = true
        prefs.improveSend = yes
        if (yes) queue(prefs, prefs.findResultLines, now, delayMs)
    }

    fun due(prefs: MoshPrefs, now: Long): Boolean =
        prefs.improveSend && prefs.improveUnsent.isNotEmpty() && prefs.improveSendAtMs in 1..now

    fun batchBody(prefs: MoshPrefs): String = batchBody(prefs.improveUnsent)

    private fun batchBody(lines: List<String>): String =
        org.json.JSONObject().put("v", 1).put("results", org.json.JSONArray(lines)).toString().replace("\\/", "/")

    /**
     * After a send of [sent] (the oldest lines of the queue): [code] is the HTTP status, null when no answer came.
     * 2xx: sent. Other 4xx: the server will never take it, so drop it. 408, 429, 5xx, no answer: again in an hour.
     */
    fun onSent(prefs: MoshPrefs, sent: List<String>, code: Int?, now: Long, delayMs: () -> Long = ::randomDelayMs) {
        val done = code != null && code in 200..499 && code != 408 && code != 429
        if (!done) { prefs.improveSendAtMs = now + HOUR; return }
        val rest = prefs.improveUnsent.drop(sent.size)
        prefs.improveUnsent = rest
        prefs.improveSendAtMs = if (rest.isEmpty()) 0 else now + delayMs()
    }

    private fun queue(prefs: MoshPrefs, lines: List<String>, now: Long, delayMs: () -> Long) {
        if (lines.isEmpty()) return
        prefs.improveUnsent = (prefs.improveUnsent + lines).takeLast(MAX_UNSENT)
        if (prefs.improveSendAtMs == 0L) prefs.improveSendAtMs = now + delayMs()
    }

    @Volatile private var sending = false

    /** From the ticker (a background thread): sends the waiting batch when it's due and Internet is on. */
    fun tick(context: Context) {
        val prefs = MoshRuntime.prefs
        if (sending || !prefs.internet || !due(prefs, System.currentTimeMillis())) return
        sending = true
        try {
            val lines = prefs.improveUnsent.take(MAX_UNSENT)
            val code = runCatching { post(endpoint, batchBody(lines)) }
                .onFailure { MoshMonitor.event(context, "improve_send_failed", e = it) }.getOrNull()
            onSent(prefs, lines, code, System.currentTimeMillis())
        } finally { sending = false }
    }

    private fun post(url: String, body: String): Int {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15_000; c.readTimeout = 15_000; c.instanceFollowRedirects = false
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("User-Agent", "MoshGrid")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            c.responseCode
        } finally { c.disconnect() }
    }
}
