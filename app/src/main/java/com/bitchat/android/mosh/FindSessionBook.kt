package com.bitchat.android.mosh

/**
 * Both sides of a search (1.7.5, [FindSession]). As the friend being found: asks waiting for an answer,
 * and the searches I agreed to (each lasts at most [MAX_MS]). As the seeker: my ask per friend and its answer.
 */
class FindSessionBook(private val clock: () -> Long) {
    data class Mine(val sessionId: String, val state: Int, val startedAtMs: Long) {
        companion object { const val ASKING = 0; const val STAYING = 1; const val NOT_NOW = 2 }
    }

    private val asks = HashMap<String, FindSession>()
    private val active = HashMap<String, Pair<FindSession, Long>>()   // seeker -> (search, until)
    private val seen = LinkedHashSet<String>()
    private val ended = LinkedHashSet<String>()
    private val mine = HashMap<String, Mine>()

    /** True when this ask should prompt "Jo is coming to find you". */
    @Synchronized fun onAsk(from: String, s: FindSession): Boolean {
        val key = "$from/${s.sessionId}"
        if (key in ended || !add(seen, key)) return false
        if (!RingBook.isFresh(s.atMs, clock())) return false
        asks[from] = s
        return true
    }

    @Synchronized fun accept(from: String): FindSession? {
        val s = asks.remove(from)?.takeIf { RingBook.isFresh(it.atMs, clock()) } ?: return null
        active[from] = s to clock() + MAX_MS
        return s
    }

    @Synchronized fun decline(from: String): FindSession? = asks.remove(from)

    /** The id of [from]'s ask still waiting for my answer (the ringing screen shows only then), or null. */
    @Synchronized fun pendingAsk(from: String): String? = asks[from]?.takeIf { RingBook.isFresh(it.atMs, clock()) }?.sessionId

    /** I'm staying put for [from] right now. */
    @Synchronized fun isFindingMe(from: String): Boolean { expire(); return from in active }

    /** Found or stop from the seeker. True when it ended a search I was staying put for. */
    @Synchronized fun onEnd(from: String, sessionId: String): Boolean {
        add(ended, "$from/$sessionId")
        if (asks[from]?.sessionId == sessionId) asks.remove(from)
        if (active[from]?.first?.sessionId != sessionId) return false
        active.remove(from)
        return true
    }

    /** I tapped Stop on "Staying put for Jo". */
    @Synchronized fun stopStaying(from: String): FindSession? = active.remove(from)?.first

    @Synchronized fun seekers(): List<String> { expire(); return active.keys.toList() }

    @Synchronized fun beingFoundUntil(): Long { expire(); return active.values.maxOfOrNull { it.second } ?: 0L }

    @Synchronized fun startMine(peer: String): String =
        mine[peer]?.sessionId ?: java.util.UUID.randomUUID().toString().take(12).also { mine[peer] = Mine(it, Mine.ASKING, clock()) }

    @Synchronized fun onAnswer(from: String, s: FindSession) {
        val m = mine[from]?.takeIf { it.sessionId == s.sessionId } ?: return
        mine[from] = when (s.kind) {
            FindSession.ACCEPTED -> m.copy(state = Mine.STAYING)
            FindSession.NOT_NOW -> m.copy(state = Mine.NOT_NOW)
            FindSession.STOP -> m.copy(state = Mine.NOT_NOW)
            else -> m
        }
    }

    @Synchronized fun mine(peer: String): Mine? = mine[peer]

    @Synchronized fun endMine(peer: String): Mine? = mine.remove(peer)

    /** The friends I'm finding right now (Find open on them). */
    @Synchronized fun finding(): List<String> = mine.keys.toList()

    private fun expire() { val now = clock(); active.entries.removeAll { it.value.second <= now } }

    private fun add(set: LinkedHashSet<String>, key: String): Boolean {
        val added = set.add(key)
        if (set.size > 500) set.remove(set.first())
        return added
    }

    companion object { const val MAX_MS = 15 * 60_000L }
}
