package com.bitchat.android.services

/**
 * My "delete for everyone" requests for 1:1 text messages (docs/MOSH_DELETE.md), kept until the friend's
 * phone acks the request's own id ([confirmed]) or the retries run out. Same idea as [Outbox], but capped:
 * at most [MAX_SENDS] tries, backing off to once an hour, and never past [TTL_MS]. Finished entries stay
 * (up to [MAX_ENTRIES]) so the deleted bubble can say "Deleted for Jo" or "Couldn't reach Jo".
 *
 * Pure: no Android, no I/O. [clock] is wall time (entries are saved across restarts).
 */
class DeleteOutbox(private val clock: () -> Long) {

    enum class State(val stored: String) { WAITING("waiting"), DONE("done"), GAVE_UP("gave_up") }

    data class Pending(val deleteId: String, val targetId: String, val conversationId: String, val sends: Int)

    private class Entry(
        val deleteId: String,
        val targetId: String,
        val conversationId: String,
        val createdAt: Long,
        var expiresAt: Long,
        var sends: Int = 0,
        var state: State = State.WAITING,
        var lastSentAt: Long? = null,
        var nextTryAt: Long = createdAt,
    ) {
        fun pending() = Pending(deleteId, targetId, conversationId, sends)
    }

    // Insertion order: the head is the oldest.
    private val entries = LinkedHashMap<String, Entry>()

    /** Queues a delete for [targetId]. False when that message already has one. */
    @Synchronized
    fun add(deleteId: String, targetId: String, conversationId: String): Boolean {
        if (deleteId in entries || entries.values.any { it.targetId == targetId }) return false
        if (entries.size >= MAX_ENTRIES) {
            val drop = entries.values.firstOrNull { it.state != State.WAITING } ?: entries.values.first()
            entries.remove(drop.deleteId)
        }
        val now = clock()
        entries[deleteId] = Entry(deleteId, targetId, conversationId, now, now + TTL_MS)
        return true
    }

    /** Waiting deletes whose next try is now, oldest first. */
    @Synchronized
    fun due(): List<Pending> {
        val now = clock()
        return entries.values.filter {
            it.state == State.WAITING && it.sends < MAX_SENDS && it.nextTryAt <= now && now < it.expiresAt
        }.map { it.pending() }
    }

    /** [deleteId] left the phone (one try, any paths): schedule the next one. */
    @Synchronized
    fun sent(deleteId: String) {
        val e = entries[deleteId] ?: return
        val now = clock()
        e.sends += 1
        e.lastSentAt = now
        e.nextTryAt = now + BACKOFF_MS[(e.sends - 1).coerceAtMost(BACKOFF_MS.size - 1)]
    }

    /** The friend's phone acked [deleteId]. True when it was waiting here. */
    @Synchronized
    fun confirmed(deleteId: String): Boolean {
        val e = entries[deleteId] ?: return false
        if (e.state == State.DONE) return false
        e.state = State.DONE
        return true
    }

    /** Waiting deletes past 24 h, or whose last try's wait is over with no tries left: now given up. */
    @Synchronized
    fun takeGivenUp(): List<Pending> {
        val now = clock()
        val gone = entries.values.filter {
            it.state == State.WAITING && (now >= it.expiresAt || (it.sends >= MAX_SENDS && now >= it.nextTryAt))
        }
        gone.forEach { it.state = State.GAVE_UP }
        return gone.map { it.pending() }
    }

    /** A path to [conversationId] (everyone when null) may have opened: try again soon. */
    @Synchronized
    fun trigger(conversationId: String?) {
        entries.values
            .filter { it.state == State.WAITING && (conversationId == null || it.conversationId.equals(conversationId, ignoreCase = true)) }
            .forEach { e ->
                val last = e.lastSentAt ?: return@forEach
                e.nextTryAt = minOf(e.nextTryAt, last + TRIGGER_GAP_MS)
            }
    }

    /** "Turn on" after "Turn off MoshGrid": the time off doesn't count against waiting deletes' 24 h. */
    @Synchronized
    fun extendDeadlines(byMs: Long) {
        if (byMs <= 0) return
        entries.values.filter { it.state == State.WAITING }.forEach { it.expiresAt += byMs }
    }

    @Synchronized
    fun stateOf(targetId: String): State? = entries.values.firstOrNull { it.targetId == targetId }?.state

    /** Target message id to state, for the deleted bubbles. */
    @Synchronized
    fun states(): Map<String, State> = entries.values.associate { it.targetId to it.state }

    @Synchronized
    fun records(): List<DeleteRecord> = entries.values.map {
        DeleteRecord(it.deleteId, it.targetId, it.conversationId, it.createdAt, it.expiresAt, it.sends, it.state.stored)
    }

    /** Loads saved entries (fail closed: a record missing anything is dropped). Waiting ones are due at once. */
    @Synchronized
    fun restore(records: List<DeleteRecord>) {
        records.forEach { r ->
            val id = r.deleteId?.takeIf(String::isNotBlank) ?: return@forEach
            val target = r.targetId?.takeIf(String::isNotBlank) ?: return@forEach
            val conv = r.conversationId?.takeIf(String::isNotBlank) ?: return@forEach
            val created = r.createdAt ?: return@forEach
            val expires = r.expiresAt ?: return@forEach
            val sends = r.sends?.takeIf { it >= 0 } ?: return@forEach
            val state = State.entries.firstOrNull { it.stored == r.state } ?: return@forEach
            if (id in entries || entries.values.any { it.targetId == target }) return@forEach
            entries[id] = Entry(id, target, conv, created, expires, sends, state, nextTryAt = Long.MIN_VALUE)
        }
    }

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        const val TTL_MS = 24 * 60 * 60_000L
        /** Waits after each try: 15 s up to an hour, then hourly. */
        val BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 1_800_000L, 3_600_000L)
        /** About 12 hours of tries: at most this many copies of one delete go out on each path. */
        const val MAX_SENDS = 20
        const val TRIGGER_GAP_MS = 5_000L
        const val MAX_ENTRIES = 300
    }
}

/**
 * Deletes that arrived before the message they delete (the delete came over Bluetooth, the message is
 * still on a relay). The message is dropped when it arrives, if it comes from the same chat. Kept
 * [KEEP_MS] (longer than a relay keeps a message), at most [MAX]. Pure, like [DeleteOutbox].
 */
class EarlyDeletes(private val clock: () -> Long) {
    private class Entry(val conversationId: String, val atMs: Long)
    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun remember(targetId: String, conversationId: String) {
        prune()
        if (targetId in entries) return
        entries[targetId] = Entry(conversationId, clock())
        // One chat can't push out the others' early deletes: it drops its own oldest first.
        val same = entries.filterValues { it.conversationId.equals(conversationId, ignoreCase = true) }.keys
        same.take((same.size - MAX_PER_CONVERSATION).coerceAtLeast(0)).forEach { entries.remove(it) }
        while (entries.size > MAX) entries.remove(entries.keys.first())
    }

    /** True when a message [targetId] arriving in [conversationId] was deleted by its sender before it came. */
    @Synchronized
    fun drops(targetId: String, conversationId: String): Boolean {
        prune()
        return entries[targetId]?.conversationId?.equals(conversationId, ignoreCase = true) == true
    }

    @Synchronized
    fun records(): List<EarlyDeleteRecord> = entries.map { (id, e) -> EarlyDeleteRecord(id, e.conversationId, e.atMs) }

    @Synchronized
    fun restore(records: List<EarlyDeleteRecord>) {
        records.forEach { r ->
            val id = r.targetId?.takeIf(String::isNotBlank) ?: return@forEach
            val conv = r.conversationId?.takeIf(String::isNotBlank) ?: return@forEach
            val at = r.atMs ?: return@forEach
            if (id !in entries) entries[id] = Entry(conv, at)
        }
        prune()
        while (entries.size > MAX) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun clear() = entries.clear()

    private fun prune() {
        val now = clock()
        entries.values.removeAll { now - it.atMs >= KEEP_MS }
    }

    companion object {
        const val KEEP_MS = 5 * 24 * 60 * 60_000L
        const val MAX = 1_000
        const val MAX_PER_CONVERSATION = 200
    }
}
