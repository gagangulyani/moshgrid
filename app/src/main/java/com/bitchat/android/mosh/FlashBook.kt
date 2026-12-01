package com.bitchat.android.mosh

/**
 * The friend's side of "make them flash": asks waiting for a tap, and the one flash that is on.
 * Late, repeated or already-stopped asks do nothing. A flash ends by itself after [MAX_FLASH_MS].
 */
class FlashBook(private val clock: () -> Long) {
    private val pending = HashMap<String, FindFlash>()
    private val seen = LinkedHashSet<String>()
    private val stopped = LinkedHashSet<String>()
    private var active: Triple<String, FindFlash, Long>? = null

    /** True when this ask should prompt "Jo is looking for you". */
    @Synchronized fun onAsk(from: String, ask: FindFlash): Boolean {
        val key = "$from/${ask.flashId}"
        if (key in stopped || !remember(seen, key)) return false
        if (!RingBook.isFresh(ask.atMs, clock())) return false
        pending[from] = ask
        return true
    }

    /** True when it ended the flash that was on. */
    @Synchronized fun onStop(from: String, flashId: String): Boolean {
        remember(stopped, "$from/$flashId")
        if (pending[from]?.flashId == flashId) pending.remove(from)
        val a = active ?: return false
        if (a.first != from || a.second.flashId != flashId) return false
        active = null
        return true
    }

    @Synchronized fun pending(from: String): FindFlash? = pending[from]

    @Synchronized fun accept(from: String): FindFlash? {
        val ask = pending.remove(from) ?: return null
        active = Triple(from, ask, clock())
        return ask
    }

    @Synchronized fun decline(from: String): FindFlash? = pending.remove(from)

    @Synchronized fun active(): Pair<String, FindFlash>? {
        val a = active ?: return null
        if (clock() - a.third > MAX_FLASH_MS) { active = null; return null }
        return a.first to a.second
    }

    /** Ends the flash that is on, if any, and returns it (to tell the seeker). */
    @Synchronized fun end(): Pair<String, FindFlash>? = active().also { active = null }

    private fun remember(set: LinkedHashSet<String>, key: String): Boolean {
        val added = set.add(key)
        while (set.size > MAX_REMEMBERED) set.remove(set.first())
        return added
    }

    companion object {
        const val MAX_FLASH_MS = 10 * 60_000L
        private const val MAX_REMEMBERED = 200
    }
}
