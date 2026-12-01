package com.bitchat.android.mosh

/**
 * The one-time numbers my friend QR codes showed, kept for a day. Someone who scanned one can add me over
 * the internet by sending it back ([FriendInvite.ADDED_QR]); nobody else can know it.
 * [store] maps the number (hex) to when it was shown; [save] persists it (so a restart doesn't lose it).
 */
class QrNonceBook(
    private val clock: () -> Long,
    private val store: MutableMap<String, Long>,
    private val save: (Map<String, Long>) -> Unit = {},
) {
    @Synchronized fun remember(nonce: ByteArray) {
        prune()
        store[hex(nonce)] = clock()
        while (store.size > MAX) store.remove(store.minByOrNull { it.value }!!.key)
        save(HashMap(store))
    }

    @Synchronized fun wasIssued(nonce: ByteArray): Boolean {
        val at = store[hex(nonce)] ?: return false
        return clock() - at < KEEP_MS
    }

    private fun prune() { store.entries.removeAll { clock() - it.value >= KEEP_MS } }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    companion object {
        const val KEEP_MS = 24 * 60 * 60_000L
        private const val MAX = 200
    }
}
