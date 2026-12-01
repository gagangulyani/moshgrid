package com.bitchat.android.mosh

import android.content.SharedPreferences
import com.bitchat.android.model.DeliveryStatus
import com.google.gson.Gson

/**
 * My sent broadcasts, for the history on the Broadcast screen: the text, when, and each friend's message ID
 * (peerID to messageID) so "N got it" can be read from the messages' delivery status. Keeps the last [MAX].
 */
class BroadcastBook(private val prefs: SharedPreferences, private val clock: () -> Long) {
    data class Broadcast(val text: String, val sentAtMs: Long, val ids: Map<String, String>)

    private class Stored(val items: List<Broadcast>? = null)

    private val gson = Gson()

    fun add(text: String, ids: Map<String, String>) {
        val next = (recent() + Broadcast(text, clock(), ids)).takeLast(MAX)
        prefs.edit().putString(KEY, gson.toJson(Stored(next))).apply()
    }

    /** Oldest first, newest last. A damaged or missing store reads as empty. */
    @Suppress("SENSELESS_COMPARISON")
    fun recent(): List<Broadcast> = runCatching {
        prefs.getString(KEY, null)?.let { gson.fromJson(it, Stored::class.java)?.items }
            // Gson leaves missing fields null; drop anything incomplete.
            ?.filter { it != null && it.text != null && it.ids != null }
    }.getOrNull() ?: emptyList()

    /** Panic wipe. */
    fun wipe() { prefs.edit().remove(KEY).commit() }

    companion object {
        const val MAX = 50
        private const val KEY = "broadcasts_v1"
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
 * Who is ticked when the Broadcast screen opens. Only the friends unticked last time are remembered, so the first
 * time everyone is ticked, a friend added since starts ticked, and a friend removed since is dropped silently.
 */
fun broadcastPicks(friends: List<String>, unticked: Set<String>): Set<String> = friends.filter { it !in unticked }.toSet()

/** What to remember after picking: the friends left unticked. */
fun broadcastUnticked(friends: List<String>, picked: Set<String>): Set<String> = friends.filter { it !in picked }.toSet()
