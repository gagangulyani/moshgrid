package com.bitchat.android.services

/**
 * Remembers private messages that were sent but not yet confirmed by the friend's phone, so the
 * router can re-send them on another path. Pure: no Android, no I/O. [clock] must be monotonic.
 */
class DeliveryWatch(private val clock: () -> Long) {
    data class Overdue(
        val messageId: String,
        val peerId: String,
        val tried: Set<RoutePath>,
        val content: String,
        val recipientNickname: String
    )

    private class Entry(
        val peerId: String,
        val tried: MutableSet<RoutePath>,
        val sentAt: Long,
        val window: Long,
        val content: String,
        val recipientNickname: String
    )

    // Insertion order: the head is the oldest and is evicted first.
    private val entries = LinkedHashMap<String, Entry>()

    // Recently confirmed ids, so a send that races its own receipt is not watched again.
    private val confirmedIds = LinkedHashSet<String>()

    val size: Int
        @Synchronized get() = entries.size

    @Synchronized
    fun sent(messageId: String, peerId: String, path: RoutePath, content: String, recipientNickname: String) {
        if (messageId in confirmedIds) return
        val old = entries.remove(messageId)
        val tried = old?.tried ?: mutableSetOf()
        tried.add(path)
        val window = if (path == RoutePath.INTERNET) INTERNET_CONFIRM_MS else NEARBY_CONFIRM_MS
        entries[messageId] = Entry(peerId, tried, clock(), window, content, recipientNickname)
        dropOldest(entries.keys)
    }

    @Synchronized
    fun confirmed(messageId: String) {
        entries.remove(messageId)
        confirmedIds.add(messageId)
        dropOldest(confirmedIds)
    }

    /** Messages past their confirm window. They stay watched until [sent] again, [confirmed] or [giveUp]. */
    @Synchronized
    fun overdue(): List<Overdue> {
        val now = clock()
        entries.values.removeAll { now - it.sentAt > WATCH_TTL_MS }
        return entries.entries
            .filter { now - it.value.sentAt >= it.value.window }
            .map { (id, e) -> Overdue(id, e.peerId, e.tried.toSet(), e.content, e.recipientNickname) }
    }

    @Synchronized
    fun giveUp(messageId: String) {
        entries.remove(messageId)
    }

    private fun dropOldest(ids: MutableSet<String>) {
        val iterator = ids.iterator()
        while (ids.size > WATCH_MAX) {
            iterator.next()
            iterator.remove()
        }
    }

    companion object {
        const val NEARBY_CONFIRM_MS = 6_000L
        const val INTERNET_CONFIRM_MS = 12_000L
        const val WATCH_MAX = 500
        const val WATCH_TTL_MS = 600_000L
    }
}
