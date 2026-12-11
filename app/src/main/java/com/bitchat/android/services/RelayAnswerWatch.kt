package com.bitchat.android.services

/**
 * Is our own relay really answering? An open socket on a crowded network can accept sends and never reply.
 * Gift wraps sent to our relay should get an OK within [OK_WAIT_MS]. Two misses in a row mark the relay
 * "not answering"; that state holds for at least [HOLD_DOWN_MS] and clears once an OK has come back.
 * With nothing sent yet, the relay counts as answering. Pure: no Android, no I/O. [clock] must be monotonic.
 */
class RelayAnswerWatch(private val clock: () -> Long, private val onDown: () -> Unit = {}) {
    private val pending = LinkedHashMap<String, Long>()
    private var misses = 0
    private var downSince: Long? = null
    private var lastOkAt: Long? = null

    @Synchronized
    fun sent(eventId: String) {
        pending.putIfAbsent(eventId, clock())
        while (pending.size > MAX_PENDING) pending.remove(pending.keys.first())
    }

    @Synchronized
    fun ok(eventId: String) {
        if (pending.remove(eventId) == null) return
        misses = 0
        lastOkAt = clock()
    }

    @Synchronized
    fun answering(): Boolean {
        val now = clock()
        val late = pending.entries.filter { now - it.value > OK_WAIT_MS }
        late.forEach { pending.remove(it.key) }
        misses += late.size
        if (misses >= MISSES_TO_DOWN && downSince == null) { downSince = now; runCatching(onDown) }
        val since = downSince ?: return true
        val ok = lastOkAt
        if (ok != null && ok > since && now - since >= HOLD_DOWN_MS) {
            downSince = null
            misses = 0
            return true
        }
        return false
    }

    @Synchronized
    fun reset() {
        pending.clear(); misses = 0; downSince = null; lastOkAt = null
    }

    companion object {
        const val OK_WAIT_MS = 8_000L
        const val MISSES_TO_DOWN = 2
        const val HOLD_DOWN_MS = 30_000L
        private const val MAX_PENDING = 200
    }
}
