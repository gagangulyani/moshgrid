package com.bitchat.android.mosh

import android.content.SharedPreferences
import com.bitchat.android.model.DeliveryStatus
import com.bitchat.android.mosh.SavedJson.dict
import com.bitchat.android.mosh.SavedJson.list
import com.bitchat.android.mosh.SavedJson.long
import com.bitchat.android.mosh.SavedJson.obj
import com.bitchat.android.mosh.SavedJson.pick
import com.bitchat.android.mosh.SavedJson.str
import com.google.gson.JsonObject

/**
 * My sent broadcasts, for the history on the Broadcast screen: the text, when, and each friend's message ID
 * (peerID to messageID) so "N got it" can be read from the messages' delivery status. Keeps the last [MAX].
 */
class BroadcastBook(private val prefs: SharedPreferences, private val clock: () -> Long) {
    data class Broadcast(val text: String, val sentAtMs: Long, val ids: Map<String, String>)

    /** Read from prefs once; afterwards changed only through [add] and [wipe]. */
    private var cache: List<Broadcast>? = null

    @Synchronized
    fun add(text: String, ids: Map<String, String>) {
        val next = (recent() + Broadcast(text, clock(), ids)).takeLast(MAX)
        cache = next
        prefs.edit().putString(KEY, encode(next)).apply()
    }

    /** Oldest first, newest last. A damaged or missing store reads as empty. */
    @Synchronized
    fun recent(): List<Broadcast> = cache ?: load().also { cache = it }

    private fun load(): List<Broadcast> = runCatching { decode(prefs.getString(KEY, null)) }.getOrNull() ?: emptyList()

    /** Panic wipe. */
    @Synchronized
    fun wipe() { cache = emptyList(); prefs.edit().remove(KEY).commit() }

    companion object {
        const val MAX = 50
        private const val KEY = "broadcasts_v1"

        /** Fixed names, not reflection (1.7.11, see [SavedJson]): release builds read the old form back empty. */
        internal fun encode(items: List<Broadcast>): String = JsonObject().apply {
            add("items", SavedJson.array(items.map { b ->
                JsonObject().apply {
                    addProperty("text", b.text); addProperty("sentAtMs", b.sentAtMs)
                    add("ids", JsonObject().apply { b.ids.forEach { (k, v) -> addProperty(k, v) } })
                }
            }))
        }.toString()

        /** A damaged or missing store reads as empty; anything incomplete is dropped. */
        internal fun decode(json: String?): List<Broadcast> = SavedJson.parse(json).obj()?.pick("items", "a").list { e ->
            val o = e.obj() ?: return@list null
            Broadcast(o.pick("text", "a").str() ?: return@list null, o.pick("sentAtMs", "b").long() ?: 0L, o.pick("ids", "c").dict { it.str() })
        }
    }
}

/** How many recipients' phones confirmed the broadcast: Delivered, PartiallyDelivered or Read. */
fun gotIt(b: BroadcastBook.Broadcast, status: (String) -> DeliveryStatus?): Int = b.ids.values.count {
    when (status(it)) {
        is DeliveryStatus.Delivered, is DeliveryStatus.PartiallyDelivered, is DeliveryStatus.Read -> true
        else -> false
    }
}

/**
 * The meta line under a sent broadcast: "To 6 · 6 got it · 20:14". When any recipient's status is unknown
 * (its message is gone or not readable), the got-it part is left out rather than showing a count that may be low.
 */
fun broadcastMeta(b: BroadcastBook.Broadcast, time: String, status: (String) -> DeliveryStatus?): String {
    val known = b.ids.values.all { status(it) != null }
    return if (known) "To ${b.ids.size} · ${gotIt(b, status)} got it · $time" else "To ${b.ids.size} · $time"
}

/**
 * One broadcast's sends, as each friend's result comes in (their message ID, or null when it was not sent).
 * [settle] returns the outcome once, when every recipient has a result; later or repeated results are ignored.
 */
class BroadcastSends(private val recipients: List<String>) {
    data class Outcome(val ids: Map<String, String>, val notSent: List<String>)

    private val results = HashMap<String, String?>()
    private var done = false

    @Synchronized
    fun settle(peerID: String, messageId: String?): Outcome? {
        if (done || peerID !in recipients || peerID in results) return null
        results[peerID] = messageId
        if (results.size < recipients.size) return null
        done = true
        return Outcome(
            ids = recipients.mapNotNull { p -> results[p]?.let { p to it } }.toMap(),
            notSent = recipients.filter { results[it] == null },
        )
    }
}

/** "Not sent to Ben", "Not sent to Ben and Jo", "Not sent to 3 friends"; null when everyone got it. */
fun notSentLine(names: List<String>): String? = when (names.size) {
    0 -> null
    1 -> "Not sent to ${names[0]}"
    2 -> "Not sent to ${names[0]} and ${names[1]}"
    else -> "Not sent to ${names.size} friends"
}

/**
 * Who is ticked when the Broadcast screen opens. Only the friends unticked last time are remembered, so the first
 * time everyone is ticked, a friend added since starts ticked, and a friend removed since is dropped silently.
 */
fun broadcastPicks(friends: List<String>, unticked: Set<String>): Set<String> = friends.filter { it !in unticked }.toSet()

/** What to remember after picking: the friends left unticked. */
fun broadcastUnticked(friends: List<String>, picked: Set<String>): Set<String> = friends.filter { it !in picked }.toSet()
