package com.bitchat.android.services

/**
 * Remembers private messages that were sent but not yet confirmed by the friend's phone, so the
 * router can re-send them on another path. Pure: no Android, no I/O. [clock] must be monotonic.
 */
class DeliveryWatch(private val clock: () -> Long) {
    data class Overdue(val messageId: String, val peerId: String, val tried: Set<RoutePath>)

    private class Entry(val peerId: String, val tried: MutableSet<RoutePath>, var sentAt: Long, var window: Long)

    // Insertion order: the head is the oldest and is evicted first.
    private val entries = LinkedHashMap<String, Entry>()

    val size: Int
        @Synchronized get() = entries.size

    @Synchronized
    fun sent(messageId: String, peerId: String, path: RoutePath) {
        val old = entries.remove(messageId)
        val tried = old?.tried ?: mutableSetOf()
        tried.add(path)
        val window = if (path == RoutePath.INTERNET) INTERNET_CONFIRM_MS else NEARBY_CONFIRM_MS
        entries[messageId] = Entry(peerId, tried, clock(), window)
        while (entries.size > WATCH_MAX) {
            val head = entries.keys.iterator()
            head.next()
            head.remove()
        }
    }

    @Synchronized
    fun confirmed(messageId: String) {
        entries.remove(messageId)
    }

    /** Messages past their confirm window. They stay watched until [sent] again, [confirmed] or [giveUp]. */
    @Synchronized
    fun overdue(): List<Overdue> {
        val now = clock()
        entries.values.removeAll { now - it.sentAt > WATCH_TTL_MS }
        return entries.entries
            .filter { now - it.value.sentAt >= it.value.window }
            .map { Overdue(it.key, it.value.peerId, it.value.tried.toSet()) }
    }

    @Synchronized
    fun giveUp(messageId: String) {
        entries.remove(messageId)
    }

    companion object {
        const val NEARBY_CONFIRM_MS = 6_000L
        const val INTERNET_CONFIRM_MS = 12_000L
        const val WATCH_MAX = 500
        const val WATCH_TTL_MS = 600_000L
    }
}
