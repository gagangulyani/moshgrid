package com.bitchat.android.mosh

/**
 * Both sides of a search (1.7.5, [FindSession]). As the friend being found: asks waiting for an answer,
 * and the searches I agreed to (each lasts at most [MAX_MS]). As the seeker: my ask per friend and its answer.
 * 1.8: my ask goes again ([due]) until their phone says it got it, they answer, or the search ends.
 */
class FindSessionBook(private val clock: () -> Long) {
    /**
     * My search for one friend. [reachedAtMs]: when their phone said it showed the alert (0: not yet).
     * [sends]: start copies sent so far; [lastNetAtMs]: when a copy last went over the internet too.
     */
    data class Mine(val sessionId: String, val state: Int, val startedAtMs: Long, val reachedAtMs: Long = 0L,
                    val sends: Int = 0, val lastNetAtMs: Long = 0L) {
        /** Still asking and no word from their phone: send the start again. */
        val waiting: Boolean get() = state == ASKING && reachedAtMs == 0L
        companion object { const val ASKING = 0; const val STAYING = 1; const val NOT_NOW = 2 }
    }

    /** What a start from a friend does here: alert me, answer "got it" again (already alerted), or nothing. */
    enum class Ask { ALERT, REPEAT, IGNORE }

    /** One copy of my start to send now; [withInternet] false: nearby only. */
    data class Send(val peer: String, val session: FindSession, val withInternet: Boolean)

    private val asks = HashMap<String, FindSession>()
    /** When each waiting ask alerted me: it stays answerable for [MAX_MS] from then (1.8; was 2 min). */
    private val askedAt = HashMap<String, Long>()
    private val declinedAt = HashMap<String, Long>()
    private val active = HashMap<String, Pair<FindSession, Long>>()   // seeker -> (search, until)
    private val seen = LinkedHashSet<String>()
    private val ended = LinkedHashSet<String>()
    private val mine = HashMap<String, Mine>()

    /**
     * [Ask.ALERT] when this start should prompt "Jo is coming to find you" (once per search). A late copy is
     * checked before the search counts as seen, so a fresh copy of it still alerts (1.8). A repeat alerts nothing
     * and changes nothing: the ask already lasts as long as their search can.
     */
    @Synchronized fun onAsk(from: String, s: FindSession): Ask {
        val key = "$from/${s.sessionId}"
        if (key in ended || !RingBook.isFresh(s.atMs, clock())) return Ask.IGNORE
        if (!add(seen, key)) return Ask.REPEAT
        asks[from] = s; askedAt[from] = clock()
        return Ask.ALERT
    }

    /** [from]'s ask waiting for my answer belongs to [sessionId] (a stop for another search must not hide it). */
    @Synchronized fun isAsk(from: String, sessionId: String): Boolean = asks[from]?.sessionId == sessionId

    /**
     * 1.8.1: the app restarted since [from] asked, and only the notification still knows the ask's id. Takes it back
     * as waiting. Does nothing for an ask this run already knows: answered, ended or still here.
     */
    @Synchronized fun restoreAsk(from: String, sessionId: String) {
        val key = "$from/$sessionId"
        if (key in ended || asks[from] != null || !add(seen, key)) return
        asks[from] = FindSession(sessionId, FindSession.START, clock()); askedAt[from] = clock()
    }

    @Synchronized fun accept(from: String): FindSession? {
        val s = pending(from)
        asks.remove(from)
        if (s == null) return null
        active[from] = s to clock() + MAX_MS
        return s
    }

    @Synchronized fun decline(from: String): FindSession? { declinedAt[from] = clock(); return asks.remove(from) }

    /** I told [from] "not now" in the last 15 minutes: a new ask shows, but doesn't ring. */
    @Synchronized fun askQuietly(from: String): Boolean = declinedAt[from]?.let { clock() - it in 0 until QUIET_AFTER_NO_MS } == true

    /** The id of [from]'s ask still waiting for my answer (the ringing screen shows only then), or null. */
    @Synchronized fun pendingAsk(from: String): String? = pending(from)?.sessionId

    /** Until when [from]'s waiting ask lasts (0: none), for its notification. */
    @Synchronized fun askUntil(from: String): Long = if (from in asks) (askedAt[from] ?: 0L) + MAX_MS else 0L

    private fun pending(from: String): FindSession? = asks[from]?.takeIf { clock() < (askedAt[from] ?: 0L) + MAX_MS }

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

    /** [from] is no friend any more: they get nothing further. */
    @Synchronized fun forget(from: String) { asks.remove(from); active.remove(from); mine.remove(from) }

    /** The id of the search I'm staying put for, or null. */
    @Synchronized fun staying(from: String): String? = active[from]?.first?.sessionId

    /** I tapped Stop on "Staying put for Jo". */
    @Synchronized fun stopStaying(from: String): FindSession? = active.remove(from)?.first

    @Synchronized fun seekers(): List<String> { expire(); return active.keys.toList() }

    @Synchronized fun beingFoundUntil(): Long { expire(); return active.values.maxOfOrNull { it.second } ?: 0L }

    /** My search for [peer]: the running one, or a new one (also after they said not now). */
    @Synchronized fun startMine(peer: String): String =
        mine[peer]?.takeIf { it.state != Mine.NOT_NOW }?.sessionId
            ?: java.util.UUID.randomUUID().toString().take(12).also { mine[peer] = Mine(it, Mine.ASKING, clock()) }

    /**
     * "Ring again" (1.8, W3.4): a new search for [peer] with a new id, so their phone alerts again (also a 1.7.x
     * phone: it rings once per search id). Only while they haven't said they're staying put, and not sooner than
     * [RING_AGAIN_AFTER_MS] after the search (or the last ring again) started. Returns the new id, or null.
     * The old search isn't stopped on their phone: the new ask replaces it there.
     */
    @Synchronized fun ringAgain(peer: String): String? {
        val m = mine[peer] ?: return null
        if (!canRingAgain(m, clock())) return null
        return java.util.UUID.randomUUID().toString().take(12).also { mine[peer] = Mine(it, Mine.ASKING, clock()) }
    }

    @Synchronized fun onAnswer(from: String, s: FindSession) {
        val m = mine[from]?.takeIf { it.sessionId == s.sessionId } ?: return
        mine[from] = when (s.kind) {
            FindSession.ACCEPTED -> m.copy(state = Mine.STAYING)
            FindSession.NOT_NOW -> m.copy(state = Mine.NOT_NOW)
            FindSession.STOP -> m.copy(state = Mine.NOT_NOW)
            FindSession.RECEIVED -> if (m.reachedAtMs == 0L) m.copy(reachedAtMs = clock()) else m
            else -> m
        }
    }

    /** The start copies to send now, each with a fresh time; the schedule is [resendAtMs]. */
    @Synchronized fun due(): List<Send> {
        val now = clock()
        return mine.entries.toList().mapNotNull { (peer, m) ->
            if (!m.waiting || now >= m.startedAtMs + MAX_MS) return@mapNotNull null
            val at = resendAtMs(m.sends) ?: return@mapNotNull null
            if (now < m.startedAtMs + at) return@mapNotNull null
            // Slots missed while the phone slept count as sent: one copy now, not a burst.
            var n = m.sends + 1
            while (resendAtMs(n)?.let { now >= m.startedAtMs + it } == true) n++
            val net = m.lastNetAtMs == 0L || now - m.lastNetAtMs >= NET_EVERY_MS
            mine[peer] = m.copy(sends = n, lastNetAtMs = if (net) now else m.lastNetAtMs)
            Send(peer, FindSession(m.sessionId, FindSession.START, now), net)
        }
    }

    /** My searches that ran their 15 minutes: forgotten here, returned so the caller can send stop. */
    @Synchronized fun expired(): List<Pair<String, Mine>> {
        val now = clock()
        val gone = mine.entries.filter { now >= it.value.startedAtMs + MAX_MS }.map { it.key to it.value }
        gone.forEach { mine.remove(it.first) }
        return gone
    }


    @Synchronized fun mine(peer: String): Mine? = mine[peer]

    @Synchronized fun endMine(peer: String): Mine? = mine.remove(peer)

    /** The friends I'm finding right now (since 1.8 also with the Finding page closed); not those who said not now. */
    @Synchronized fun finding(): List<String> = mine.filterValues { it.state != Mine.NOT_NOW }.keys.toList()

    /** Panic wipe: forget both sides. */
    @Synchronized fun clear() { asks.clear(); askedAt.clear(); active.clear(); seen.clear(); ended.clear(); mine.clear() }

    private fun expire() { val now = clock(); active.entries.removeAll { it.value.second <= now } }

    private fun add(set: LinkedHashSet<String>, key: String): Boolean {
        val added = set.add(key)
        if (set.size > 500) set.remove(set.first())
        return added
    }

    companion object {
        const val MAX_MS = 15 * 60_000L
        const val QUIET_AFTER_NO_MS = 15 * 60_000L
        /** A copy over the internet at most this often; nearby copies go every time. */
        const val NET_EVERY_MS = 60_000L
        private val EARLY_MS = longArrayOf(0, 5_000, 15_000, 30_000, 45_000, 60_000, 75_000, 90_000, 105_000, 120_000)

        /** When copy [n] (0 = the first) of a start goes, from the search's start: then every minute; null past [MAX_MS]. */
        fun resendAtMs(n: Int): Long? {
            val at = if (n < EARLY_MS.size) EARLY_MS[n] else EARLY_MS.last() + (n - EARLY_MS.size + 1) * 60_000L
            return at.takeIf { it < MAX_MS }
        }

        /** "Ring again" shows this long after a search (or the last ring again) started: at most once a minute. */
        const val RING_AGAIN_AFTER_MS = 60_000L

        fun canRingAgain(m: Mine, nowMs: Long): Boolean = m.state != Mine.STAYING && nowMs - m.startedAtMs >= RING_AGAIN_AFTER_MS

        /**
         * One line under their name on the arrow page (1.9 boards FindTelling, FindTold, FindNo). 1.7.x phones never
         * say "got it": after 20 s they read "Sent", never "not reached".
         */
        fun statusLine(name: String, m: Mine, nowMs: Long): String = when {
            m.state == Mine.STAYING -> "$name is waiting for you"
            m.state == Mine.NOT_NOW -> "$name can't wait there now"
            m.reachedAtMs > 0L -> "$name's phone got it"
            nowMs - m.startedAtMs < RingBook.CONFIRM_MS -> "Telling $name you're coming"
            else -> "Sent to $name"
        }
    }
}
