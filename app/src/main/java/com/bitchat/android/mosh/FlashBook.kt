package com.bitchat.android.mosh

/**
 * The friend's side of "light up their phone": asks waiting for a tap, and the one light that is on.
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

    /** The ask from [from] still waiting; it rings for at most [RingBook.FRESH_MS] (1.7.5). */
    @Synchronized fun pending(from: String): FindFlash? = waiting(from)

    private fun waiting(from: String): FindFlash? {
        val ask = pending[from] ?: return null
        if (RingBook.isFresh(ask.atMs, clock())) return ask
        pending.remove(from)
        return null
    }

    /** True when a stop for [flashId] is about the ask now waiting (so its prompt should go). */
    @Synchronized fun stopClearsPrompt(from: String, flashId: String): Boolean = pending[from]?.flashId == flashId

    @Synchronized fun accept(from: String): FindFlash? = waiting(from)?.let { acceptReplacing(from, it.flashId)?.first }

    /**
     * Starts the flash for the ask [flashId] from [from] (it must be the one waiting), and returns it
     * with the flash it replaces, if any (that friend must be told it stopped).
     */
    @Synchronized fun acceptReplacing(from: String, flashId: String): Pair<FindFlash, Pair<String, FindFlash>?>? {
        val ask = waiting(from)?.takeIf { it.flashId == flashId } ?: return null
        pending.remove(from)
        val replaced = active?.let { it.first to it.second }
        active = Triple(from, ask, clock())
        return ask to replaced
    }

    @Synchronized fun decline(from: String): FindFlash? = pending.remove(from)

    @Synchronized fun active(): Pair<String, FindFlash>? {
        val a = active ?: return null
        if (clock() - a.third > MAX_FLASH_MS) return null
        return a.first to a.second
    }

    /** Ends the flash that is on (or just ran out), if any, and returns it (to tell the seeker). */
    @Synchronized fun end(): Pair<String, FindFlash>? = active?.let { it.first to it.second }.also { active = null }

    /** The flash ran past [MAX_FLASH_MS] and must be ended. */
    @Synchronized fun expired(): Boolean = active?.let { clock() - it.third > MAX_FLASH_MS } == true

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
