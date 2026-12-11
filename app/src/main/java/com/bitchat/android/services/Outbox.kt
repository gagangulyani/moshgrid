package com.bitchat.android.services

/**
 * The one outbox for my 1:1 text messages: every message stays here, under its own id, until the
 * friend's phone confirms it (Delivered or Read) or [TTL_MS] has passed. Media is not kept here.
 *
 * - Never left the phone (no path yet): due on every tick, so it goes as soon as a path appears.
 * - Left the phone without a receipt: tried again after [NEARBY_CONFIRM_MS] / [INTERNET_CONFIRM_MS],
 *   then backing off ([BACKOFF_MS], at most 5 min). [trigger] (friend heard, relay back, network change)
 *   pulls the next try forward, but not sooner than [TRIGGER_GAP_MS] after the last send.
 * - Each try takes the best path not yet tried in this round ([candidates]); once all usable paths
 *   were tried, a new round starts, so a later try may reuse a path.
 *
 * Pure: no Android, no I/O. [clock] is wall time (entries are saved across restarts).
 */
class Outbox(private val clock: () -> Long) {

    /** What the router needs to send one entry again. */
    data class Pending(
        val id: String,
        val conversationId: String,
        val content: String,
        val nickname: String,
        val sends: Int
    )

    private class Entry(
        val id: String,
        val conversationId: String,
        val content: String,
        val nickname: String,
        val createdAt: Long,
        var expiresAt: Long,
        var firstSentAt: Long? = null,
        var lastSentAt: Long? = null,
        var sends: Int = 0,
        val tried: MutableSet<RoutePath> = mutableSetOf(),
        var nextTryAt: Long = createdAt
    ) {
        // Written, or the last Send again: the status line's 90 s count from here. Not saved.
        var waitingSince: Long = createdAt

        fun pending() = Pending(id, conversationId, content, nickname, sends)
    }

    // Insertion order: the head is the oldest.
    private val entries = LinkedHashMap<String, Entry>()

    // Recently confirmed ids, so a send that races its own receipt is not queued again.
    private val confirmedIds = LinkedHashSet<String>()

    val size: Int
        @Synchronized get() = entries.size

    /** Queues a new message. Returns the ids dropped to make room (oldest of that conversation first). */
    @Synchronized
    fun add(id: String, conversationId: String, content: String, nickname: String): List<String> {
        if (id in confirmedIds || id in entries) return emptyList()
        val now = clock()
        entries[id] = Entry(id, conversationId, content, nickname, now, now + TTL_MS)
        val evicted = mutableListOf<String>()
        val same = entries.values.filter { it.conversationId.equals(conversationId, ignoreCase = true) }
        same.take((same.size - MAX_PER_CONVERSATION).coerceAtLeast(0)).forEach { entries.remove(it.id); evicted += it.id }
        while (entries.size > MAX_TOTAL) evicted += entries.remove(entries.keys.first())!!.id
        return evicted
    }

    /** "Send again": the same id is due now, with a fresh 24 h. False when it was already confirmed. */
    @Synchronized
    fun resend(id: String, conversationId: String, content: String, nickname: String): Boolean {
        if (id in confirmedIds) return false
        val now = clock()
        val e = entries[id] ?: Entry(id, conversationId, content, nickname, now, now + TTL_MS).also { entries[id] = it }
        e.expiresAt = now + TTL_MS
        e.waitingSince = now
        e.tried.clear()
        e.nextTryAt = now
        return true
    }

    /** When the outbox took [id] (written, or the last Send again); null when it isn't waiting here. */
    @Synchronized
    fun waitingSince(id: String): Long? = entries[id]?.waitingSince

    /** Entries whose next try is now, oldest first. */
    @Synchronized
    fun due(): List<Pending> {
        val now = clock()
        return entries.values.filter { it.nextTryAt <= now && now < it.expiresAt }.map { it.pending() }
    }

    /** Removes and returns entries past their 24 h. */
    @Synchronized
    fun takeExpired(): List<Pending> {
        val now = clock()
        val gone = entries.values.filter { now >= it.expiresAt }
        gone.forEach { entries.remove(it.id) }
        return gone.map { it.pending() }
    }

    /** Paths to try now, best first: those of [order] not tried in this round; a new round when none are left. */
    @Synchronized
    fun candidates(id: String, order: List<RoutePath>): List<RoutePath> {
        val e = entries[id] ?: return emptyList()
        val untried = order.filterNot { it in e.tried }
        if (untried.isNotEmpty()) return untried
        e.tried.clear()
        return order
    }

    /** [id] left the phone on [paths] (one try, maybe on two paths at once): schedule the next try. */
    @Synchronized
    fun sent(id: String, vararg paths: RoutePath) {
        val e = entries[id] ?: return
        if (paths.isEmpty()) return
        val now = clock()
        e.tried += paths
        e.sends += 1
        e.firstSentAt = e.firstSentAt ?: now
        e.lastSentAt = now
        e.nextTryAt = now + if (e.sends == 1) {
            if (RoutePath.INTERNET in paths) INTERNET_CONFIRM_MS else NEARBY_CONFIRM_MS
        } else {
            BACKOFF_MS[(e.sends - 2).coerceAtMost(BACKOFF_MS.size - 1)]
        }
    }

    /** The friend's phone has it. Returns ms since the first send when it was here and had left the phone. */
    @Synchronized
    fun confirmed(id: String): Long? {
        val e = entries.remove(id)
        confirmedIds.add(id)
        while (confirmedIds.size > MAX_TOTAL) confirmedIds.remove(confirmedIds.first())
        return e?.firstSentAt?.let { clock() - it }
    }

    /** A path may have opened (for [conversationId], or for everyone when null): try again soon, best path first. */
    @Synchronized
    fun trigger(conversationId: String?) {
        entries.values
            .filter { conversationId == null || it.conversationId.equals(conversationId, ignoreCase = true) }
            .forEach { e ->
                val last = e.lastSentAt ?: return@forEach
                e.tried.clear()
                e.nextTryAt = minOf(e.nextTryAt, last + TRIGGER_GAP_MS)
            }
    }

    @Synchronized
    fun forget(ids: Set<String>) { ids.forEach { entries.remove(it) } }

    @Synchronized
    fun forgetConversation(conversationId: String) {
        entries.values.removeAll { it.conversationId.equals(conversationId, ignoreCase = true) }
    }

    /** Hook for "Turn off": the time MoshGrid was off does not count against the 24 h. */
    @Synchronized
    fun extendDeadlines(byMs: Long) {
        if (byMs <= 0) return
        entries.values.forEach { it.expiresAt += byMs }
    }

    @Synchronized
    fun conversations(): Set<String> = entries.values.mapTo(linkedSetOf()) { it.conversationId }

    @Synchronized
    fun records(): List<OutboxRecord> = entries.values.map {
        OutboxRecord(it.id, it.conversationId, it.content, it.nickname, it.createdAt, it.expiresAt, it.firstSentAt, it.sends)
    }

    /** Loads saved entries (fail closed: a record missing anything is dropped). All are due at once. */
    @Synchronized
    fun restore(records: List<OutboxRecord>) {
        records.forEach { r ->
            val id = r.id?.takeIf(String::isNotBlank) ?: return@forEach
            val conv = r.conversationId?.takeIf(String::isNotBlank) ?: return@forEach
            val content = r.content ?: return@forEach
            val created = r.createdAt ?: return@forEach
            val expires = r.expiresAt ?: return@forEach
            val sends = r.sends?.takeIf { it >= 0 } ?: return@forEach
            if (id in entries || id in confirmedIds) return@forEach
            entries[id] = Entry(id, conv, content, r.nickname.orEmpty(), created, expires,
                firstSentAt = r.firstSentAt, lastSentAt = null, sends = sends, nextTryAt = Long.MIN_VALUE)
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        confirmedIds.clear()
    }

    companion object {
        const val TTL_MS = 24 * 60 * 60_000L
        const val NEARBY_CONFIRM_MS = 4_000L
        const val INTERNET_CONFIRM_MS = 12_000L
        val BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L, 300_000L)
        const val TRIGGER_GAP_MS = 5_000L
        const val MAX_PER_CONVERSATION = 100
        const val MAX_TOTAL = 500

        /** Counter name for how long a message took to be confirmed (names only, no ids). */
        fun bucket(ms: Long): String = when {
            ms < 10_000 -> "dm_delivered_10s"
            ms < 30_000 -> "dm_delivered_30s"
            ms < 120_000 -> "dm_delivered_2m"
            else -> "dm_delivered_late"
        }
    }
}
